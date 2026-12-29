package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import java.io.IOException
import java.io.InputStream
import java.nio.file.NoSuchFileException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal sealed interface OfflineTransferResult {
    data object Superseded : OfflineTransferResult
    data class Published(val fileName: String, val previousFileName: String?) : OfflineTransferResult
}

/** Transfers an original representation. Scheduling, source-removal coordination and reconciliation own its lifecycle. */
internal class OfflineTransferEngine(
    private val dao: OfflineDownloadDao,
    private val files: OfflineMediaFileStore,
    private val registry: NetworkFileSystemRegistry,
    private val freeSpaceReserveBytes: Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    init { require(freeSpaceReserveBytes >= 0L) }

    // Preserve the original failure, including cancellation and fatal errors, across bookkeeping.
    @Suppress("TooGenericExceptionCaught")
    suspend fun transfer(itemKey: String, requestId: String): OfflineTransferResult = withContext(ioDispatcher) {
        OfflineItemCoordination.withItem(itemKey) {
            // WorkManager and playback use the app process; after its death no old transfer
            // survives. The shared lock also serializes separate engine instances in this process.
            dao.recoverAbandoned(itemKey, requestId)
            if (dao.claim(itemKey, requestId) != 1) return@withItem OfflineTransferResult.Superseded
            try {
                transferClaimed(itemKey, requestId)
            } catch (failure: Throwable) {
                try {
                    withContext(NonCancellable) {
                        if (failure is CancellationException) {
                            dao.defer(itemKey, requestId)
                        } else {
                            val classification = classifyOfflineTransferFailure(failure)
                            dao.recordFailure(itemKey, requestId, classification.state.name, classification.kind)
                        }
                    }
                } catch (deferFailure: Throwable) {
                    if (deferFailure !== failure) failure.addSuppressed(deferFailure)
                }
                throw failure
            }
        }
    }

    private suspend fun transferClaimed(itemKey: String, requestId: String): OfflineTransferResult {
        val media = dao.media(itemKey) ?: return OfflineTransferResult.Superseded
        val resource = OfflineMediaIdentity.resource(media)
        val source = registry.source(media.sourceId) ?: throw networkSourceChangedFailure()
        if (!source.enabled || OfflineMediaIdentity.sourceScope(source) != media.sourceScope ||
            OfflineMediaIdentity.itemKey(source, resource) != itemKey) throw networkSourceChangedFailure()
        val job = dao.download(itemKey)?.takeIf { it.requestId == requestId }
            ?: return OfflineTransferResult.Superseded
        val initial = openMedia(media, 0, -1, null)
        if (initial.readIdentity == null && source.protocol in setOf(NetworkLibraryProtocol.Sftp,
                NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin)) {
            return try { transferWithoutRevision(itemKey, requestId, media, source, job, initial) }
            finally { initial.close() }
        }
        var identity: NetworkReadIdentity? = null
        var stage: String? = null
        var total = 0L
        var revisionKey = ""
        try {
            val current = initial.readIdentity ?: throw OfflineRevisionUnavailableException()
            if (!current.source.enabled || OfflineMediaIdentity.sourceScope(current.source) != media.sourceScope ||
                OfflineMediaIdentity.itemKey(current.source, resource) != itemKey) throw networkSourceChangedFailure()
            identity = current
            total = when (val revision = current.revision) {
                is NetworkWebDavRevision -> revision.totalLength
                is NetworkSmbRevision -> revision.totalLength
                is NetworkServerRevision -> revision.totalLength
            }
            if (total <= 0L || initial.length != total) throw OfflineRevisionUnavailableException()
            revisionKey = OfflineMediaIdentity.revisionKey(current, resource)
            val prepared = prepareStage(job, itemKey, requestId, revisionKey, total)
                ?: return OfflineTransferResult.Superseded
            stage = prepared.name
            if (!copyPreparedStage(itemKey, requestId, media, prepared, total, initial, current)) {
                return OfflineTransferResult.Superseded
            }
        } finally { initial.close() }

        val current = checkNotNull(identity)
        val stageName = checkNotNull(stage)
        registry.requireCurrentReadIdentity(current)
        // A server may supply a strong validator while ignoring Range. A full
        // conditional request still verifies that validator without requiring
        // byte-range support, and its response is closed after the headers.
        val verificationLength = if (current.revision is NetworkServerRevision) -1L else 1L
        openMedia(media, 0, verificationLength, current).use { verification ->
            if (verification.readIdentity?.revision != current.revision) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Offline source revision changed")
            }
        }
        val context = coroutineContext
        val completed = files.commit(stageName, total) {
            context.ensureActive()
            registry.requireCurrentReadIdentity(current)
        }
        registry.requireCurrentReadIdentity(current)
        val hash = completed.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val published = dao.publish(itemKey, requestId, stageName, revisionKey, completed.name, completed.sizeBytes, hash)
        // A crash or cancellation around the Room commit may leave an unreferenced file;
        // reconciliation must decide whether it is safe to remove it.
        return if (published.published) OfflineTransferResult.Published(completed.name, published.previousFileName)
        else OfflineTransferResult.Superseded
    }

    private suspend fun copyPreparedStage(
        itemKey: String,
        requestId: String,
        media: OfflineMediaEntity,
        stage: PreparedOfflineStage,
        total: Long,
        initial: NetworkReadHandle,
        identity: NetworkReadIdentity,
    ): Boolean {
        val remaining = total - stage.offset
        if (remaining <= 0L) return true
        if (stage.offset == 0L) {
            return copyChunks(itemKey, requestId, stage.name, stage.offset, total, initial.input) {
                registry.requireCurrentReadIdentity(identity)
            }
        }
        initial.close()
        return openMedia(media, stage.offset, remaining, identity).use { resumed ->
            if (resumed.length != remaining || resumed.readIdentity?.revision != identity.revision) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Offline source revision changed")
            }
            copyChunks(itemKey, requestId, stage.name, stage.offset, total, resumed.input) {
                registry.requireCurrentReadIdentity(identity)
            }
        }
    }

    /** A validator-less transfer is never resumed: two complete reads must agree before publication. */
    private suspend fun transferWithoutRevision(
        itemKey: String,
        requestId: String,
        media: OfflineMediaEntity,
        source: NetworkLibrarySource,
        job: OfflineDownloadEntity,
        initial: NetworkReadHandle,
    ): OfflineTransferResult {
        val total = initial.length?.takeIf { it > 0L } ?: throw OfflineRevisionUnavailableException()
        val sourceGeneration = registry.sourceGeneration(source.id)
        val credentialGeneration = registry.credentialGeneration(source)
        val transportGeneration = registry.networkGeneration()
        fun requireCurrent() {
            registry.requireListingAccess()
            if (!registry.isCurrent(source, sourceGeneration) || registry.credentialGeneration(source) != credentialGeneration ||
                registry.networkGeneration() != transportGeneration
            ) throw networkSourceChangedFailure()
        }
        requireCurrent()
        // A fresh revision key makes a previously interrupted stage ineligible for resume.
        val revisionKey = "verified-local-snapshot-${UUID.randomUUID()}"
        val stage = prepareStage(job, itemKey, requestId, revisionKey, total) ?: return OfflineTransferResult.Superseded
        val firstDigest = MessageDigest.getInstance("SHA-256")
        if (!copyChunks(itemKey, requestId, stage.name, 0, total, DigestInputStream(initial.input, firstDigest), ::requireCurrent)) {
            return OfflineTransferResult.Superseded
        }
        initial.close()
        val expectedDigest = firstDigest.digest()
        val verificationDigest = MessageDigest.getInstance("SHA-256")
        val context = coroutineContext
        openMedia(media, 0, -1, null).use { verification ->
            if (verification.length != total) throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Remote media changed during verification")
            val buffer = ByteArray(64 * 1024)
            var remaining = total
            while (remaining > 0L) {
                context.ensureActive()
                requireCurrent()
                val count = verification.input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count <= 0) throw NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "Remote verification ended early")
                verificationDigest.update(buffer, 0, count)
                remaining -= count
            }
        }
        if (!MessageDigest.isEqual(expectedDigest, verificationDigest.digest())) {
            throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Remote media changed during verification")
        }
        requireCurrent()
        val completed = files.commit(stage.name, total) { context.ensureActive(); requireCurrent() }
        if (!MessageDigest.isEqual(expectedDigest, completed.sha256)) throw IOException("Offline staging data changed")
        requireCurrent()
        val hash = completed.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val published = dao.publish(itemKey, requestId, stage.name, revisionKey, completed.name, completed.sizeBytes, hash)
        return if (published.published) OfflineTransferResult.Published(completed.name, published.previousFileName)
        else OfflineTransferResult.Superseded
    }

    private fun openMedia(media: OfflineMediaEntity, position: Long, length: Long, expected: NetworkReadIdentity?): NetworkReadHandle =
        when (val resource = OfflineMediaIdentity.resource(media)) {
            is NetworkResourceReference.FilePath -> registry.openBlocking(media.sourceId, resource.path, position, length,
                NetworkReadPurpose.Download, expected)
            is NetworkResourceReference.ServerItem -> registry.openServerItemBlocking(media.sourceId, resource.itemId, position, length,
                NetworkReadPurpose.Download, expected)
        }

    private suspend fun prepareStage(
        job: OfflineDownloadEntity,
        itemKey: String,
        requestId: String,
        revisionKey: String,
        total: Long,
    ): PreparedOfflineStage? {
        val oldStage = job.stageName
        if (oldStage != null && job.revisionKey == revisionKey && job.totalBytes == total &&
            job.downloadedBytes in 0..total) {
            val actualSize = try { files.stageSize(oldStage) } catch (_: NoSuchFileException) { -1L }
            if (actualSize >= job.downloadedBytes) {
                if (actualSize != job.downloadedBytes) files.truncateStage(oldStage, job.downloadedBytes)
                return PreparedOfflineStage(oldStage, job.downloadedBytes)
            }
        }
        return OfflineItemCoordination.withStorage {
            val newStage = files.createStage()
            val changed = if (oldStage == null) {
                dao.attachStage(itemKey, requestId, newStage, revisionKey, total)
            } else {
                dao.replaceStage(itemKey, requestId, oldStage, newStage, revisionKey, total)
            }
            if (changed != 1) {
                files.discardStage(newStage)
                return@withStorage null
            }
            if (oldStage != null) files.discardStage(oldStage)
            PreparedOfflineStage(newStage, 0)
        }
    }

    private suspend fun copyChunks(
        itemKey: String, requestId: String, stage: String, start: Long, total: Long,
        input: InputStream, checkCurrent: () -> Unit,
    ): Boolean {
        val context = coroutineContext
        var offset = start
        val requiredInput = RequiredNetworkInput(input)
        val buffer = files.newAppendBuffer()
        while (offset < total) {
            context.ensureActive()
            checkCurrent()
            val length = minOf(CHUNK_BYTES, total - offset)
            val available = files.availableBytes()
            if (available < freeSpaceReserveBytes || length > available - freeSpaceReserveBytes) {
                throw OfflineStorageReserveException()
            }
            offset = files.append(stage, offset, offset + length, requiredInput, buffer) {
                context.ensureActive()
                checkCurrent()
            }
            if (dao.checkpoint(itemKey, requestId, stage, offset) != 1) return false
        }
        return true
    }

    private companion object {
        const val CHUNK_BYTES = 512L * 1024
    }
}

private data class PreparedOfflineStage(val name: String, val offset: Long)

/** The file writer requests only bytes known to exist; an EOF here is a transient short read. */
private class RequiredNetworkInput(private val upstream: InputStream) : InputStream() {
    override fun read(): Int {
        val one = ByteArray(1)
        read(one, 0, 1)
        return one[0].toInt() and 0xff
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return try {
            val count = upstream.read(buffer, offset, length)
            if (count < 0) throw NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "Offline transfer ended early")
            count
        } catch (failure: IOException) {
            if (failure is NetworkRemoteIoException) throw failure
            // Android's HTTP stream can report a truncated response body as a
            // ProtocolException rather than EOF. At this point headers and revision
            // are already validated, so a later attempt can safely revalidate and resume.
            throw NetworkRemoteIoException(offlineBodyReadFailureKind(failure), "Offline source read failed", failure)
        }
    }
}

internal fun offlineBodyReadFailureKind(failure: IOException): RemoteIoFailureKind = when {
    failure is java.io.EOFException -> RemoteIoFailureKind.ConnectionReset
    failure is java.net.ProtocolException && failure.message.equals("unexpected end of stream", ignoreCase = true) ->
        RemoteIoFailureKind.ConnectionReset
    else -> failure.remoteIoFailureKind()
}
