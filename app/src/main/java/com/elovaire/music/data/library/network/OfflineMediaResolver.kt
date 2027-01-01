package elovaire.music.droidbeauty.app.data.library.network

import android.database.sqlite.SQLiteException
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Resolves only locally authorized, pinned and integrity-verified snapshots without network access. */
internal class OfflineMediaResolver(
    private val sources: NetworkLibrarySourceStore,
    private val credentials: NetworkCredentialStore,
    private val dao: OfflineDownloadDao,
    private val files: OfflineMediaFileStore,
    private val onUnavailableFile: (Throwable) -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun open(
        sourceId: String, path: String, position: Long, length: Long, expectedRevisionKey: String? = null,
    ): OfflineResolvedRead? = openResource(sourceId, NetworkResourceReference.FilePath(path), position, length, expectedRevisionKey)

    suspend fun openServerItem(
        sourceId: String, itemId: String, position: Long, length: Long, expectedRevisionKey: String? = null,
    ): OfflineResolvedRead? = openResource(sourceId, NetworkResourceReference.ServerItem(itemId), position, length, expectedRevisionKey)

    private suspend fun openResource(
        sourceId: String, resource: NetworkResourceReference, position: Long, length: Long, expectedRevisionKey: String?,
    ): OfflineResolvedRead? {
        val handoff = AtomicReference<OfflineResolvedRead?>()
        try {
            Closeable { handoff.getAndSet(null)?.close() }.use {
                val result = withContext(ioDispatcher) {
                    require(position >= 0L && (length == -1L || length >= 0L))
                    val source = sources.sources.value.firstOrNull { it.id == sourceId && it.enabled } ?: return@withContext null
                    val sourceGeneration = sources.generation(sourceId)
                    val credentialGeneration = credentials.generation(source.credentialKey)
                    val itemKey = OfflineMediaIdentity.itemKey(source, resource)
                    val media = dao.playableMedia(itemKey) ?: return@withContext null
                    if (!permitsOfflineRead(media, source, sourceId, resource)) return@withContext null
                    val metadata = snapshotMetadata(media, expectedRevisionKey) ?: return@withContext null
                    val context = coroutineContext
                    val checkCurrent = {
                        if (!sources.isCurrent(source, sourceGeneration) ||
                            credentials.generation(source.credentialKey) != credentialGeneration) throw networkSourceChangedFailure()
                    }
                    checkCurrent()
                    val lease = try {
                        files.readLease(metadata.name)
                    } catch (failure: IllegalArgumentException) {
                        onUnavailableFile(failure)
                        null
                    } ?: return@withContext null
                    var handedOff = false
                    try {
                        val handle = files.openVerified(metadata.name, metadata.size, metadata.hash, position, length, checkCurrent) {
                            context.ensureActive()
                        }
                        var handleTransferred = false
                        Closeable { if (!handleTransferred) handle.close() }.use {
                            context.ensureActive()
                            checkCurrent()
                            if (dao.playableMedia(itemKey) != media) {
                                handle.close()
                                handleTransferred = true
                                null
                            } else {
                                context.ensureActive()
                                checkCurrent()
                                OfflineResolvedRead(handle, metadata.revisionKey, lease).also {
                                    handoff.set(it)
                                    handedOff = true
                                    handleTransferred = true
                                }
                            }
                        }
                    } catch (failure: NetworkRemoteIoException) {
                        throw failure
                    } catch (failure: IOException) {
                        onUnavailableFile(failure)
                        null
                    } catch (failure: IllegalArgumentException) {
                        onUnavailableFile(failure)
                        null
                    } finally {
                        if (!handedOff) lease.close()
                    }
                }
                handoff.set(null)
                return result
            }
        } catch (failure: SQLiteException) {
            onUnavailableFile(failure)
            return null
        }
    }

    private fun permitsOfflineRead(
        media: OfflineMediaEntity,
        source: NetworkLibrarySource,
        sourceId: String,
        resource: NetworkResourceReference,
    ): Boolean {
        if (media.sourceId != sourceId || media.sourceScope != OfflineMediaIdentity.sourceScope(source) ||
            runCatching { OfflineMediaIdentity.resource(media) }.getOrNull() != resource) return false
        val credential = credentials.read(source.id, source.credentialKey) as? NetworkCredentialReadResult.Available
            ?: return false
        return credential.credentials.username.trim() == source.username.trim()
    }

    private fun snapshotMetadata(media: OfflineMediaEntity, expectedRevisionKey: String?): OfflineSnapshotMetadata? {
        val hash = media.sha256?.decodeOfflineSha256() ?: run {
            onUnavailableFile(IOException("Offline snapshot metadata is invalid"))
            return null
        }
        val size = media.sizeBytes?.takeIf { it >= 0L } ?: run {
            onUnavailableFile(IOException("Offline snapshot metadata is invalid"))
            return null
        }
        val name = media.fileName ?: return null
        val revisionKey = media.revisionKey?.takeIf(String::isNotBlank) ?: return null
        if (expectedRevisionKey != null && revisionKey != expectedRevisionKey) return null
        return OfflineSnapshotMetadata(hash, size, name, revisionKey)
    }
}

private class OfflineSnapshotMetadata(
    val hash: ByteArray,
    val size: Long,
    val name: String,
    val revisionKey: String,
)

internal class OfflineResolvedRead(
    private val handle: OfflineFileHandle,
    val revisionKey: String,
    private val lease: java.io.Closeable,
) : java.io.Closeable {
    val input get() = handle.input
    val length get() = handle.length
    override fun close() {
        try { handle.close() } finally { lease.close() }
    }
}

internal fun String.decodeOfflineSha256(): ByteArray? {
    if (length != 64 || any { it !in '0'..'9' && it !in 'a'..'f' }) return null
    return ByteArray(32) { index ->
        ((this[index * 2].digitToInt(16) shl 4) or this[index * 2 + 1].digitToInt(16)).toByte()
    }
}
