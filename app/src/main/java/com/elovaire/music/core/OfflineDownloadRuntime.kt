package elovaire.music.droidbeauty.app.core

import android.content.Context
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineCollectionQueueItem
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceReference
import elovaire.music.droidbeauty.app.data.library.network.OfflineCollectionWork
import elovaire.music.droidbeauty.app.data.library.network.OfflineDownloadWork
import elovaire.music.droidbeauty.app.data.library.network.OfflineItemCoordination
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.OfflineRemovalWork
import elovaire.music.droidbeauty.app.data.library.network.enqueueOfflineFileReconciliation
import elovaire.music.droidbeauty.app.data.library.network.enqueueOfflineRemovalSweep
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class OfflineDownloadRuntime(
    private val applicationContext: Context,
    private val appDispatchers: AppDispatchers,
    private val optionalScope: CoroutineScope,
    private val backendDiagnostics: BackendDiagnosticsRuntime,
    private val releaseStarted: AtomicBoolean,
    private val networkSourceStore: NetworkLibrarySourceStore,
) {
    private val offlineRecoveryStarted = AtomicBoolean(false)

    suspend fun reconcileOfflineOwnership(sourceId: String, source: NetworkLibrarySource?) {
        val offlineDatabase = ElovaireDatabase.create(applicationContext)
        try {
            val keepScope = source?.let(OfflineMediaIdentity::sourceScope)
            if (offlineDatabase.offlineDownloadDao().removeObsoleteSourcePins(sourceId, keepScope) > 0) {
                try {
                    enqueueOfflineRemovalSweep(applicationContext).result.get()
                } catch (failure: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException("Offline cleanup scheduling interrupted").apply { initCause(failure) }
                } catch (failure: ExecutionException) {
                    throw IllegalStateException("Offline cleanup scheduling failed", failure.cause ?: failure)
                }
            }
        } finally {
            offlineDatabase.close()
        }
    }

    internal suspend fun queueOfflineDownload(
        sourceId: String, path: String, songId: Long, ownerKind: String, ownerId: String,
    ): String = queueOfflineResource(sourceId, NetworkResourceReference.FilePath(path), songId, ownerKind, ownerId)

    internal suspend fun queueOfflineResource(
        sourceId: String, resource: NetworkResourceReference, songId: Long, ownerKind: String, ownerId: String,
    ): String = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        val collectionOwner = ownerKind in setOf("album", "playlist")
        if (collectionOwner) require(ownerId.toLongOrNull()?.toString() == ownerId)
        OfflineItemCoordination.withSource(sourceId) {
            val source = networkSourceStore.sources.value.firstOrNull { it.id == sourceId && it.enabled }
                ?: throw IllegalArgumentException("Offline source is unavailable")
            val itemKey = OfflineMediaIdentity.itemKey(source, resource)
            val offlineDatabase = ElovaireDatabase.create(applicationContext)
            try {
                val dao = offlineDatabase.offlineDownloadDao()
                OfflineItemCoordination.withOwnership(itemKey) {
                    dao.enqueue(
                        offlineMedia(itemKey, source, resource, songId),
                        OfflinePinEntity(itemKey, ownerKind, ownerId), UUID.randomUUID().toString(),
                    )
                }
                val download = checkNotNull(dao.download(itemKey))
                if (download.state in setOf(OfflineDownloadState.Queued.name, OfflineDownloadState.Downloading.name,
                        OfflineDownloadState.RetryableFailure.name)) {
                    if (collectionOwner) OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId).result.get()
                    else OfflineDownloadWork.enqueue(applicationContext, itemKey, download.requestId).result.get()
                }
                itemKey
            } finally {
                offlineDatabase.close()
            }
        }
    }

    internal suspend fun queueOfflineCollection(ownerKind: String, ownerId: Long, songs: List<Song>): Int =
        withContext(appDispatchers.io) {
            check(!releaseStarted.get()) { "App services are shutting down" }
            require(ownerKind in setOf("album", "playlist"))
            val remote = songs.filter { NetworkResourceUri.isNetworkUri(it.uri) }
            require(remote.isNotEmpty()) { "Collection has no remote tracks" }
            val sourceIds = remote.map { requireNotNull(NetworkResourceUri.sourceId(it.uri)) }
            OfflineItemCoordination.withSources(sourceIds) {
                val sources = networkSourceStore.sources.value.filter { it.enabled }.associateBy { it.id }
                val items = remote.map { song ->
                    val sourceId = requireNotNull(NetworkResourceUri.sourceId(song.uri))
                    val resource = requireNotNull(NetworkResourceUri.resource(song.uri))
                    val source = sources[sourceId] ?: throw IllegalArgumentException("Offline source is unavailable")
                    val itemKey = OfflineMediaIdentity.itemKey(source, resource)
                    OfflineCollectionQueueItem(
                        offlineMedia(itemKey, source, resource, song.id),
                        UUID.randomUUID().toString(),
                    )
                }
                val offlineDatabase = ElovaireDatabase.create(applicationContext)
                try {
                    OfflineItemCoordination.withOwnerships(items.map { it.media.itemKey }) {
                        offlineDatabase.offlineDownloadDao().enqueueCollection(items, ownerKind, ownerId.toString())
                    }
                    OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId.toString()).result.get()
                    items.map { it.media.itemKey }.distinct().size
                } finally {
                    offlineDatabase.close()
                }
            }
        }

    private fun offlineMedia(itemKey: String, source: NetworkLibrarySource, resource: NetworkResourceReference, songId: Long) =
        OfflineMediaEntity(itemKey, source.id, OfflineMediaIdentity.sourceScope(source),
            (resource as? NetworkResourceReference.FilePath)?.path.orEmpty(), songId,
            serverItemId = (resource as? NetworkResourceReference.ServerItem)?.itemId)

    internal suspend fun removeOfflinePin(itemKey: String, ownerKind: String, ownerId: String): Boolean =
        withContext(appDispatchers.io) {
            check(!releaseStarted.get()) { "App services are shutting down" }
            val offlineDatabase = ElovaireDatabase.create(applicationContext)
            try {
                val result = offlineDatabase.offlineDownloadDao().removePinWithResult(itemKey, ownerKind, ownerId)
                result.cleanupRequestId?.let { requestId ->
                    OfflineRemovalWork.enqueue(applicationContext, itemKey, requestId).result.get()
                }
                result.removed
            } finally {
                offlineDatabase.close()
            }
        }

    internal suspend fun removeOfflineCollection(ownerKind: String, ownerId: Long): Int = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        require(ownerKind in setOf("album", "playlist"))
        val database = ElovaireDatabase.create(applicationContext)
        try {
            val removed = database.offlineDownloadDao().removeCollection(ownerKind, ownerId.toString())
            if (removed > 0) enqueueOfflineRemovalSweep(applicationContext).result.get()
            removed
        } finally { database.close() }
    }

    internal suspend fun retryOfflineCollection(ownerKind: String, ownerId: Long): Int = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        require(ownerKind in setOf("album", "playlist"))
        val database = ElovaireDatabase.create(applicationContext)
        try {
            val queued = database.offlineDownloadDao().queueCollectionRetries(ownerKind, ownerId.toString(), UUID.randomUUID().toString())
            if (queued > 0) OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId.toString()).result.get()
            queued
        } finally { database.close() }
    }

    internal suspend fun pauseOfflineDownload(itemKey: String): Boolean = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        val offlineDatabase = ElovaireDatabase.create(applicationContext)
        try {
            val requestId = offlineDatabase.offlineDownloadDao().pauseAndGetRequest(itemKey)
            if (requestId != null) OfflineDownloadWork.cancel(applicationContext, itemKey, requestId).result.get()
            requestId != null
        } finally {
            offlineDatabase.close()
        }
    }

    internal suspend fun retryOfflineDownload(itemKey: String): Boolean = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        val offlineDatabase = ElovaireDatabase.create(applicationContext)
        try {
            val requestId = UUID.randomUUID().toString()
            val dao = offlineDatabase.offlineDownloadDao()
            if (!dao.hasNonCollectionPin(itemKey)) return@withContext false
            val queued = dao.queueRetry(itemKey, requestId) == 1 || dao.queueRefresh(itemKey, requestId) == 1
            if (queued) OfflineDownloadWork.enqueue(applicationContext, itemKey, requestId).result.get()
            queued
        } finally {
            offlineDatabase.close()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun startOfflineDownloadRecovery() {
        if (!offlineRecoveryStarted.compareAndSet(false, true)) return
        optionalScope.launch(appDispatchers.io) {
            var offlineDatabase: ElovaireDatabase? = null
            try {
                offlineDatabase = ElovaireDatabase.create(applicationContext)
                var afterItemKey = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingDownloads(afterItemKey)
                    if (page.isEmpty()) break
                    page.forEach { download ->
                        OfflineDownloadWork.enqueue(applicationContext, download.itemKey, download.requestId).result.get()
                    }
                    afterItemKey = page.last().itemKey
                }
                var afterKind = ""
                var afterOwnerId = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingCollectionOwners(afterKind, afterOwnerId)
                    if (page.isEmpty()) break
                    page.forEach { owner ->
                        OfflineCollectionWork.enqueue(applicationContext, owner.ownerKind, owner.ownerId).result.get()
                    }
                    afterKind = page.last().ownerKind
                    afterOwnerId = page.last().ownerId
                }
                afterItemKey = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingRemovals(afterItemKey)
                    if (page.isEmpty()) break
                    page.forEach { removal ->
                        OfflineRemovalWork.enqueue(applicationContext, removal.itemKey, removal.requestId).result.get()
                    }
                    afterItemKey = page.last().itemKey
                }
                enqueueOfflineFileReconciliation(applicationContext).result.get()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                offlineRecoveryStarted.set(false)
                if (!releaseStarted.get()) backendDiagnostics.recordWorkerFailure("offline-download-recovery", failure)
            } finally {
                offlineDatabase?.close()
            }
        }
    }

}
