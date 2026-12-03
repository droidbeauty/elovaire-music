package elovaire.music.droidbeauty.app.data.library.network

import android.net.Uri
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlinx.coroutines.withContext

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
    fun observe(uri: Uri): Flow<OfflineTrackStatus?> {
        if (!NetworkResourceUri.isNetworkUri(uri)) return flowOf(null)
        val sourceId = NetworkResourceUri.sourceId(uri) ?: return flowOf(null)
        val resource = NetworkResourceUri.resource(uri) ?: return flowOf(null)
        return combine(sources.sources, credentials.changes) { list, _ ->
            val source = list.firstOrNull { it.id == sourceId }
            source to source?.let { credentials.generation(it.credentialKey) }
        }.distinctUntilChanged()
            .flatMapLatest { (source, _) ->
                if (source == null) return@flatMapLatest flowOf(null)
                val key = OfflineMediaIdentity.itemKey(source, resource)
                channelFlow {
                    val records = dao.observeTrack(key).distinctUntilChanged()
                        .shareIn(this, SharingStarted.Eagerly, replay = 1)
                    val snapshots = records.map { it?.media }.distinctUntilChanged().flatMapLatest { media ->
                        verifySnapshot(source, media).map { availability -> media to availability }
                    }
                    combine(records, snapshots) { record, checked ->
                        val media = record?.media
                        val identityMatches = media == null || (media.sourceId == source.id &&
                            media.sourceScope == OfflineMediaIdentity.sourceScope(source) &&
                            runCatching { OfflineMediaIdentity.resource(media) }.getOrNull() == resource)
                        val availability = when {
                            !identityMatches -> OfflineSnapshotAvailability.MissingOrCorrupt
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
            }
    }

    private fun verifySnapshot(source: NetworkLibrarySource, media: OfflineMediaEntity?): Flow<OfflineSnapshotAvailability> = flow {
        if (media?.fileName == null && media?.sizeBytes == null && media?.sha256 == null && media?.revisionKey == null) {
            emit(OfflineSnapshotAvailability.None)
            return@flow
        }
        val name = media.fileName
        val size = media.sizeBytes
        val digest = media.sha256?.decodeOfflineSha256()
        if (name == null || size == null || digest == null || media.revisionKey == null) {
            emit(OfflineSnapshotAvailability.MissingOrCorrupt)
            return@flow
        }
        emit(OfflineSnapshotAvailability.Checking)
        val availability = withContext(ioDispatcher) {
            val context = currentCoroutineContext()
            val generation = credentials.generation(source.credentialKey)
            val credential = credentials.read(source.id, source.credentialKey) as? NetworkCredentialReadResult.Available
            if (credential == null || credential.credentials.username.trim() != source.username.trim() ||
                credentials.generation(source.credentialKey) != generation) {
                OfflineSnapshotAvailability.AuthorizationUnavailable
            } else {
                val valid = try {
                    files.verify(name, size, digest) {
                        context.ensureActive()
                        if (credentials.generation(source.credentialKey) != generation) throw networkSourceChangedFailure()
                    }
                } catch (_: IllegalArgumentException) {
                    false
                } catch (_: IOException) {
                    false
                }
                when {
                    credentials.generation(source.credentialKey) != generation -> OfflineSnapshotAvailability.AuthorizationUnavailable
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
