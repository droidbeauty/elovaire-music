package elovaire.music.droidbeauty.app.data.library.network

import android.net.Uri
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

internal enum class OfflineTrackTransferState {
    Queued, Downloading, RetryableFailure, WaitingForAuthentication, WaitingForPermission,
    WaitingForStorage, Failed, Paused, Complete, Removing, Unknown,
}

internal enum class OfflineSnapshotAvailability { None, Checking, Verified, MissingOrCorrupt, AuthorizationUnavailable }

internal data class OfflineTrackStatus(
    val itemKey: String,
    val sourceEnabled: Boolean,
    val downloadState: OfflineTrackTransferState?,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val failureKind: String?,
    val snapshot: OfflineSnapshotAvailability,
    val explicitlyPinned: Boolean,
    val pinCount: Int,
) {
    val isAvailableOffline: Boolean
        get() = sourceEnabled && pinCount > 0 && snapshot == OfflineSnapshotAvailability.Verified
}

/** Observed only while a consumer needs a track; a completed snapshot is verified before it is labeled available. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class OfflineTrackStatusReader(
    private val sources: NetworkLibrarySourceStore,
    private val credentials: NetworkCredentialStore,
    private val dao: OfflineDownloadDao,
    private val files: OfflineMediaFileStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val verificationSlots = Semaphore(2)
    private val active = mutableMapOf<Access, Observation>()

    private data class Access(
        val source: NetworkLibrarySource,
        val resource: NetworkResourceReference,
        val sourceGeneration: Long,
        val credentialGeneration: Long,
    )

    private inner class Observation(access: Access) {
        var consumers = 0
        val scope = CoroutineScope(ioDispatcher)
        val updates = statuses(access)
            .map { Result.success(it) }
            .catch { emit(Result.failure(it)) }
            .shareIn(scope, SharingStarted.Lazily, replay = 1)
    }

    fun observe(uri: Uri): Flow<OfflineTrackStatus?> {
        if (!NetworkResourceUri.isNetworkUri(uri)) return flowOf(null)
        val sourceId = NetworkResourceUri.sourceId(uri) ?: return flowOf(null)
        val resource = NetworkResourceUri.resource(uri) ?: return flowOf(null)
        return combine(sources.sources, credentials.changes) { list, _ ->
            list.firstOrNull { it.id == sourceId }?.let { source ->
                Access(source, resource, sources.generation(sourceId), credentials.generation(source.credentialKey))
            }
        }.distinctUntilChanged().flatMapLatest { access ->
            if (access == null) flowOf(null) else observeCurrent(access)
        }
    }

    private fun observeCurrent(access: Access): Flow<OfflineTrackStatus> = flow {
        val observation = synchronized(active) {
            active.getOrPut(access) { Observation(access) }.also { it.consumers++ }
        }
        try {
            observation.updates.collect { result ->
                if (access.isCurrent()) emit(result.getOrThrow())
            }
        } finally {
            val last = synchronized(active) {
                if (--observation.consumers == 0) active.remove(access) else null
            }
            last?.scope?.cancel()
        }
    }

    private fun Access.isCurrent(): Boolean = sources.isCurrent(source, sourceGeneration) &&
        credentials.generation(source.credentialKey) == credentialGeneration

    private fun statuses(access: Access): Flow<OfflineTrackStatus> = channelFlow {
        val (source, resource) = access
        val key = OfflineMediaIdentity.itemKey(source, resource)
        val scope = OfflineMediaIdentity.sourceScope(source)
        val records = dao.observeTrack(key).distinctUntilChanged()
            .shareIn(this, SharingStarted.Eagerly, replay = 1)
        val snapshots = records.map { it?.media }.distinctUntilChanged().flatMapLatest { media ->
            val matches = media == null || (media.itemKey == key && media.sourceId == source.id &&
                media.sourceScope == scope && try {
                    OfflineMediaIdentity.resource(media) == resource
                } catch (_: IllegalArgumentException) {
                    false
                })
            when {
                !matches -> flowOf(media to OfflineSnapshotAvailability.MissingOrCorrupt)
                !source.enabled -> flowOf(media to OfflineSnapshotAvailability.AuthorizationUnavailable)
                else -> verifySnapshot(access, media).map { availability -> media to availability }
            }
        }
        combine(records, snapshots) { record, checked ->
            val media = record?.media
            val availability = when {
                checked.first != media -> OfflineSnapshotAvailability.Checking
                else -> checked.second
            }
            OfflineTrackStatus(
                itemKey = key,
                sourceEnabled = source.enabled,
                downloadState = record?.downloadState?.let { state ->
                    OfflineTrackTransferState.entries.firstOrNull { it.name == state } ?: OfflineTrackTransferState.Unknown
                },
                downloadedBytes = record?.transferBytes ?: 0L,
                totalBytes = record?.transferTotal,
                failureKind = record?.transferFailure,
                snapshot = availability,
                explicitlyPinned = record?.explicitlyPinned ?: false,
                pinCount = record?.pinCount ?: 0,
            )
        }.collect { send(it) }
    }

    private fun verifySnapshot(access: Access, media: OfflineMediaEntity?): Flow<OfflineSnapshotAvailability> = flow {
        if (media?.fileName == null && media?.sizeBytes == null && media?.sha256 == null && media?.revisionKey == null) {
            emit(OfflineSnapshotAvailability.None)
            return@flow
        }
        val name = media.fileName
        val size = media.sizeBytes
        val digest = media.sha256?.decodeOfflineSha256()
        if (name == null || size == null || digest == null || media.revisionKey.isNullOrBlank()) {
            emit(OfflineSnapshotAvailability.MissingOrCorrupt)
            return@flow
        }
        emit(OfflineSnapshotAvailability.Checking)
        val availability = verificationSlots.withPermit {
            val source = access.source
            val context = currentCoroutineContext()
            val credential = credentials.read(source.id, source.credentialKey) as? NetworkCredentialReadResult.Available
            if (credential == null || credential.credentials.username.trim() != source.username.trim() ||
                !access.isCurrent()) {
                OfflineSnapshotAvailability.AuthorizationUnavailable
            } else {
                val valid = try {
                    files.verify(name, size, digest) {
                        context.ensureActive()
                        if (!access.isCurrent()) throw networkSourceChangedFailure()
                    }
                } catch (_: IllegalArgumentException) {
                    false
                } catch (_: IOException) {
                    // A temporary read error does not prove that the stored snapshot is corrupt.
                    return@withPermit if (access.isCurrent()) OfflineSnapshotAvailability.MissingOrCorrupt
                    else OfflineSnapshotAvailability.AuthorizationUnavailable
                }
                when {
                    !access.isCurrent() -> OfflineSnapshotAvailability.AuthorizationUnavailable
                    valid -> OfflineSnapshotAvailability.Verified
                    else -> {
                        context.ensureActive()
                        dao.markSnapshotUnavailable(media.itemKey, name, size, checkNotNull(media.sha256), media.revisionKey)
                        OfflineSnapshotAvailability.MissingOrCorrupt
                    }
                }
            }
        }
        emit(availability)
    }
}
