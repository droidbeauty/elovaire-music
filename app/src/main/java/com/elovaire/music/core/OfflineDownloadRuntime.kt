package elovaire.music.droidbeauty.app.core

import android.content.Context
import androidx.work.await
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class OfflineCommandDrain(private val releaseStarted: AtomicBoolean) {
    private var active = 0
    private val completion = CompletableDeferred<Unit>()

    fun drain(): Deferred<Unit> = synchronized(this) {
        check(releaseStarted.get())
        if (active == 0) completion.complete(Unit)
        completion
    }

    suspend fun <T> run(block: suspend () -> T): T {
        synchronized(this) {
            check(!releaseStarted.get()) { "App services are shutting down" }
            active++
        }
        return try {
            block()
        } finally {
            synchronized(this) {
                active--
                if (active == 0 && releaseStarted.get()) completion.complete(Unit)
            }
        }
    }
}

internal class OfflineDownloadRuntime(
    private val applicationContext: Context,
    private val appDispatchers: AppDispatchers,
    private val optionalScope: CoroutineScope,
    private val backendDiagnostics: BackendDiagnosticsRuntime,
    private val releaseStarted: AtomicBoolean,
    private val networkSourceStore: NetworkLibrarySourceStore,
    private val dao: OfflineDownloadDao,
) {
    private val offlineRecoveryStarted = AtomicBoolean(false)

    private val commands = OfflineCommandDrain(releaseStarted)

    fun drain() = commands.drain()

    private suspend fun <T> command(block: suspend () -> T): T = withContext(appDispatchers.io) {
        commands.run(block)
    }

    suspend fun reconcileOfflineOwnership(sourceId: String, source: NetworkLibrarySource?) = command {
        val keepScope = source?.let(OfflineMediaIdentity::sourceScope)
        if (dao.removeObsoleteSourcePins(sourceId, keepScope) > 0) {
            enqueueOfflineRemovalSweep(applicationContext).await()
        }
    }

    internal suspend fun queueOfflineDownload(
        sourceId: String, path: String, songId: Long, ownerKind: String, ownerId: String,
    ): String = queueOfflineResource(sourceId, NetworkResourceReference.FilePath(path), songId, ownerKind, ownerId)

    internal suspend fun queueOfflineResource(
        sourceId: String, resource: NetworkResourceReference, songId: Long, ownerKind: String, ownerId: String,
    ): String = command {
        val collectionOwner = ownerKind in setOf("album", "playlist")
        if (collectionOwner) require(ownerId.toLongOrNull()?.toString() == ownerId)
        OfflineItemCoordination.withSource(sourceId) {
            val source = networkSourceStore.sources.value.firstOrNull { it.id == sourceId && it.enabled }
                ?: throw IllegalArgumentException("Offline source is unavailable")
            val itemKey = OfflineMediaIdentity.itemKey(source, resource)
            OfflineItemCoordination.withOwnership(itemKey) {
                dao.enqueue(
                    offlineMedia(itemKey, source, resource, songId),
                    OfflinePinEntity(itemKey, ownerKind, ownerId), UUID.randomUUID().toString(),
                )
            }
            val download = checkNotNull(dao.download(itemKey))
            if (download.state in setOf(OfflineDownloadState.Queued.name, OfflineDownloadState.Downloading.name,
                    OfflineDownloadState.RetryableFailure.name)) {
                if (collectionOwner) OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId).await()
                else OfflineDownloadWork.enqueue(applicationContext, itemKey, download.requestId).await()
            }
            itemKey
        }
    }

    internal suspend fun queueOfflineCollection(ownerKind: String, ownerId: Long, songs: List<Song>): Int =
        command {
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
                val itemKeys = items.mapTo(linkedSetOf()) { it.media.itemKey }
                OfflineItemCoordination.withOwnerships(itemKeys) {
                    dao.enqueueCollection(items, ownerKind, ownerId.toString())
                }
                OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId.toString()).await()
                itemKeys.size
            }
        }

    private fun offlineMedia(itemKey: String, source: NetworkLibrarySource, resource: NetworkResourceReference, songId: Long) =
        OfflineMediaEntity(itemKey, source.id, OfflineMediaIdentity.sourceScope(source),
            (resource as? NetworkResourceReference.FilePath)?.path.orEmpty(), songId,
            serverItemId = (resource as? NetworkResourceReference.ServerItem)?.itemId)

    internal suspend fun removeOfflinePin(itemKey: String, ownerKind: String, ownerId: String): Boolean =
        command {
            val result = dao.removePinWithResult(itemKey, ownerKind, ownerId)
            result.cleanupRequestId?.let { requestId ->
                OfflineRemovalWork.enqueue(applicationContext, itemKey, requestId).await()
            }
            result.removed
        }

    internal suspend fun removeOfflineCollection(ownerKind: String, ownerId: Long): Int = command {
        require(ownerKind in setOf("album", "playlist"))
        val removed = dao.removeCollection(ownerKind, ownerId.toString())
        if (removed > 0) enqueueOfflineRemovalSweep(applicationContext).await()
        removed
    }

    internal suspend fun retryOfflineCollection(ownerKind: String, ownerId: Long): Int = command {
        require(ownerKind in setOf("album", "playlist"))
        val queued = dao.queueCollectionRetries(ownerKind, ownerId.toString(), UUID.randomUUID().toString())
        if (queued > 0) OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId.toString()).await()
        queued
    }

    internal suspend fun pauseOfflineDownload(itemKey: String): Boolean = command {
        val requestId = dao.pauseAndGetRequest(itemKey)
        if (requestId != null) OfflineDownloadWork.cancel(applicationContext, itemKey, requestId).await()
        requestId != null
    }

    internal suspend fun retryOfflineDownload(itemKey: String): Boolean = command {
        val requestId = UUID.randomUUID().toString()
        val queued = dao.queueTrackRetry(itemKey, requestId)
        if (queued) OfflineDownloadWork.enqueue(applicationContext, itemKey, requestId).await()
        queued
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
                        OfflineDownloadWork.enqueue(applicationContext, download.itemKey, download.requestId).await()
                    }
                    afterItemKey = page.last().itemKey
                }
                var afterKind = ""
                var afterOwnerId = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingCollectionOwners(afterKind, afterOwnerId)
                    if (page.isEmpty()) break
                    page.forEach { owner ->
                        OfflineCollectionWork.enqueue(applicationContext, owner.ownerKind, owner.ownerId).await()
                    }
                    afterKind = page.last().ownerKind
                    afterOwnerId = page.last().ownerId
                }
                afterItemKey = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingRemovals(afterItemKey)
                    if (page.isEmpty()) break
                    page.forEach { removal ->
                        OfflineRemovalWork.enqueue(applicationContext, removal.itemKey, removal.requestId).await()
                    }
                    afterItemKey = page.last().itemKey
                }
                enqueueOfflineFileReconciliation(applicationContext).await()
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
