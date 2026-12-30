package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.SimpleCache
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkSmbRevision
import elovaire.music.droidbeauty.app.data.library.network.NetworkServerRevision
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceReference
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkWebDavRevision
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaFileStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadHandle
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import elovaire.music.droidbeauty.app.data.library.network.networkSourceChangedFailure
import elovaire.music.droidbeauty.app.core.releaseBestEffort
import java.io.Closeable
import elovaire.music.droidbeauty.app.platform.availableStorageBytes
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Owns one disposable Media3 cache; pinned offline media must use separate storage. */
@UnstableApi
internal class NetworkPlaybackCache(
    context: Context,
    maximumBytes: Long,
    private val freeSpaceReserveBytes: Long,
    private val directory: File = File(context.applicationContext.cacheDir, "remote-audio-v1"),
    private val cleanupJournal: NetworkCacheCleanupJournal = NetworkCacheCleanupJournal(context),
    private val cacheEnabled: () -> Boolean = { true },
) {
    private val appContext = context.applicationContext
    private val integrity = NetworkCacheIntegrity(directory, File(directory.parentFile, "${directory.name}-digests"))
    private val snapshotDirectory = File(directory.parentFile, "${directory.name}-snapshots")
    private val lock = Any()
    private var cache: SimpleCache? = null
    private var maximumBytes = maximumBytes
    private var evictor: NetworkCacheEvictor? = null
    private var database: StandaloneDatabaseProvider? = null
    private var leases = 0
    private val snapshots = mutableSetOf<SnapshotLease>()
    private var reservedSnapshotBytes = 0L
    @Volatile private var snapshotWritesBlocked = false
    private var snapshotDirectoryPrepared = false
    private val sourceLeases = mutableMapOf<String, Int>()
    private val maintenanceMutex = Mutex()
    private val recoveryMutex = Mutex()
    private val pendingRemovals = cleanupJournal.read().toMutableMap()
    private val sourceMutations = mutableMapOf<String, Int>()
    private var recoveryWaiter: CompletableDeferred<Unit>? = null
    private var blockedSource: String? = null
    private var clearing = false
    private var maintenanceActive = false
    private var maintenanceWaiter: CompletableDeferred<Unit>? = null
    private var closing = false
    private val idle = CompletableDeferred<Unit>()

    init {
        require(maximumBytes >= 2L * 1024 * 1024)
        require(freeSpaceReserveBytes >= 0L)
    }

    /** Call on an I/O thread; failure leaves normal network playback available. */
    fun acquire(sourceId: String): Lease? = synchronized(lock) {
        if (closing || clearing || snapshots.isNotEmpty()) return null
        if (blockedSource == sourceId || sourceId in pendingRemovals || !canWriteCache()) return null
        val existing = try {
            openCache()
        } catch (_: IOException) {
            return null
        } catch (_: IllegalStateException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
        leases++
        sourceLeases[sourceId] = (sourceLeases[sourceId] ?: 0) + 1
        Lease(existing, integrity, ::canWriteOrdinaryCache) { releaseLease(sourceId) }
    }

    /** Reserve disposable storage before starting either full remote read; call on an I/O thread. */
    fun reserveSnapshot(sourceId: String, size: Long): SnapshotLease? = synchronized(lock) {
        if (size <= 0L || closing || clearing) return null
        if (blockedSource == sourceId || sourceId in pendingRemovals || !canWriteCache()) return null
        // Existing cache writers check this before each bounded fragment. Reserve room for
        // one fragment per active writer that may already have passed its check.
        snapshotWritesBlocked = true
        try {
            // Opening the cache takes its process-wide directory lock before orphan cleanup.
            openCache()
            if (!snapshotDirectoryPrepared) {
                if (snapshotDirectory.exists() && !snapshotDirectory.deleteRecursively()) return null
                snapshotDirectoryPrepared = true
            }
            val occupied = Math.addExact(Math.addExact(cacheTreeBytes(directory), integrity.digestBytes()),
                cacheTreeBytes(snapshotDirectory))
            val writerHeadroom = Math.multiplyExact((leases - snapshots.size).toLong(), SNAPSHOT_WRITER_HEADROOM_BYTES)
            val committed = Math.addExact(occupied, Math.addExact(reservedSnapshotBytes, writerHeadroom))
            if (committed > maximumBytes) return null
            val availableBudget = maximumBytes - committed
            val usableSpace = directory.parentFile?.availableStorageBytes() ?: return null
            if (availableBudget < size || usableSpace <= freeSpaceReserveBytes ||
                Math.addExact(size, writerHeadroom) > usableSpace - freeSpaceReserveBytes
            ) return null
            val snapshotPath = File(snapshotDirectory, UUID.randomUUID().toString())
            val lease = SnapshotLease(sourceId, snapshotPath, ::canWriteCache) { released ->
                releaseSnapshot(released, size)
            }
            snapshots.add(lease)
            reservedSnapshotBytes += size
            leases++
            sourceLeases[sourceId] = (sourceLeases[sourceId] ?: 0) + 1
            lease
        } catch (_: IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: ArithmeticException) {
            null
        } finally {
            if (snapshots.isEmpty()) snapshotWritesBlocked = false
        }
    }

    /** Stops new leases for this source and removes its disposable spans after active readers close. */
    suspend fun removeSourceWhenIdle(sourceId: String) {
        require(sourceId.isNotBlank())
        maintain(sourceId)
    }

    /** Stops new leases and removes disposable spans after all readers close. */
    suspend fun clearWhenIdle() = maintain(null)

    /** Apply a new byte limit after readers and in-progress cache writes have closed. */
    suspend fun resizeWhenIdle(maximumBytes: Long) {
        require(maximumBytes >= 2L * 1024 * 1024)
        maintain(sourceId = null, newMaximumBytes = maximumBytes)
    }

    /** Persist before changing or removing a source; pending sources bypass the cache. Call on an I/O thread. */
    fun markSourceForRemoval(sourceId: String) = synchronized(lock) {
        require(sourceId.isNotBlank())
        check(!closing) { "Network playback cache is closing" }
        val previous = pendingRemovals[sourceId]
        pendingRemovals[sourceId] = UUID.randomUUID().toString()
        snapshots.filter { it.sourceId == sourceId }.forEach(SnapshotLease::invalidate)
        var persisted = false
        try {
            cleanupJournal.write(pendingRemovals)
            recoveryWaiter?.complete(Unit)
            persisted = true
        } finally {
            // Keep the source blocked in this process even when persistence failed. The
            // source mutation must fail too, because cleanup cannot yet be recovered.
            if (!persisted && previous != null) pendingRemovals[sourceId] = previous
        }
    }

    /** Hold until the source mutation finishes so recovery cannot unblock the old account early. */
    fun beginSourceMutation(sourceId: String): Closeable = synchronized(lock) {
        markSourceForRemoval(sourceId)
        sourceMutations[sourceId] = (sourceMutations[sourceId] ?: 0) + 1
        val closed = AtomicBoolean(false)
        Closeable {
            if (closed.compareAndSet(false, true)) synchronized(lock) {
                val remaining = checkNotNull(sourceMutations[sourceId]) - 1
                if (remaining == 0) sourceMutations.remove(sourceId) else sourceMutations[sourceId] = remaining
                recoveryWaiter?.complete(Unit)
            }
        }
    }

    /** Retry after startup or a mutation; a cancelled or failed pass leaves its marker durable. */
    suspend fun recoverPendingRemovals() = recoveryMutex.withLock {
        while (true) {
            val (next, waiter) = synchronized(lock) {
                if (pendingRemovals.isEmpty()) return@withLock
                val candidate = pendingRemovals.entries.firstOrNull { it.key !in sourceMutations }?.toPair()
                if (candidate == null) {
                    null to CompletableDeferred<Unit>().also { recoveryWaiter = it }
                } else {
                    candidate to null
                }
            }
            if (next == null) {
                try { checkNotNull(waiter).await() } finally {
                    synchronized(lock) { if (recoveryWaiter === waiter) recoveryWaiter = null }
                }
                continue
            }
            removeSourceWhenIdle(next.first)
            synchronized(lock) {
                if (pendingRemovals[next.first] == next.second) {
                    val remaining = pendingRemovals.toMutableMap().also { it.remove(next.first) }
                    cleanupJournal.write(remaining)
                    pendingRemovals.remove(next.first)
                }
            }
        }
    }

    /** Counts cache and digest files, including in-progress writes; call on an I/O thread. */
    fun usageBytes(): Long = synchronized(lock) {
        check(!closing) { "Network playback cache is closing" }
        val mediaBytes = cacheTreeBytes(directory)
        val digestBytes = integrity.digestBytes()
        val snapshotBytes = cacheTreeBytes(snapshotDirectory)
        if (digestBytes > Long.MAX_VALUE - mediaBytes || snapshotBytes > Long.MAX_VALUE - mediaBytes - digestBytes) {
            Long.MAX_VALUE
        } else mediaBytes + digestBytes + snapshotBytes
    }

    private suspend fun maintain(sourceId: String?, newMaximumBytes: Long? = null) = maintenanceMutex.withLock {
        if (newMaximumBytes != null && synchronized(lock) { maximumBytes == newMaximumBytes }) return@withLock
        val retired = synchronized(lock) {
            check(!closing) { "Network playback cache is closing" }
            maintenanceActive = true
            if (sourceId == null) clearing = true else blockedSource = sourceId
            snapshots.filter { sourceId == null || it.sourceId == sourceId }.onEach(SnapshotLease::invalidate)
        }
        try {
            closeSnapshots(retired)
            val waiter = synchronized(lock) {
                val active = if (sourceId == null) leases else sourceLeases[sourceId] ?: 0
                if (active == 0) null else CompletableDeferred<Unit>().also { maintenanceWaiter = it }
            }
            waiter?.await()
            synchronized(lock) {
                if (newMaximumBytes != null) {
                    maximumBytes = newMaximumBytes
                    cache?.let { existing ->
                        synchronized(existing) { checkNotNull(evictor).resize(existing, newMaximumBytes) }
                    }
                } else if (sourceId == null) {
                    deleteAllCache()
                } else {
                    val existing = cache ?: if (directory.isDirectory) openCache() else null
                    if (existing != null) {
                        val prefix = networkCacheSourcePrefix(sourceId)
                        existing.keys.filter { it.startsWith(prefix) }.forEach { key ->
                            val files = existing.getCachedSpans(key).mapNotNull { it.file }
                            files.forEach { file ->
                                integrity.removeDigest(file)
                                if (file.exists() && !file.delete()) throw IOException("Unable to remove a cache span")
                            }
                            existing.removeResource(key)
                        }
                    }
                }
            }
        } finally {
            synchronized(lock) {
                maintenanceWaiter = null
                blockedSource = null
                clearing = false
                maintenanceActive = false
                signalShutdownIfIdle()
            }
        }
    }

    private fun deleteAllCache() {
        val provider = database ?: StandaloneDatabaseProvider(appContext)
        val previous = cache
        cache = null
        evictor = null
        try {
            previous?.release()
            SimpleCache.delete(directory, provider)
            if (directory.exists()) throw IOException("Unable to clear playback cache")
            integrity.clearDigests()
        } finally {
            database = null
            provider.close()
        }
    }

    private fun openCache(): SimpleCache {
        cache?.let { return it }
        val provider = StandaloneDatabaseProvider(appContext)
        var candidate: SimpleCache? = null
        var initialized = false
        try {
            val createdEvictor = NetworkCacheEvictor(maximumBytes, MAX_SPANS, integrity)
            val created = SimpleCache(directory, createdEvictor, provider)
            candidate = created
            created.checkInitialization()
            integrity.reconcile(created)
            database = provider
            cache = created
            evictor = createdEvictor
            initialized = true
            return created
        } finally {
            if (!initialized) {
                runCatching { candidate?.release() }
                runCatching { provider.close() }
            }
        }
    }

    /** Call from an I/O coroutine after playback has been stopped. */
    suspend fun closeWhenIdle() {
        val retired = synchronized(lock) {
            closing = true
            snapshots.toList().onEach(SnapshotLease::invalidate)
        }
        closeSnapshots(retired)
        synchronized(lock) {
            signalShutdownIfIdle()
        }
        idle.await()
        synchronized(lock) {
            try {
                cache?.release()
            } finally {
                cache = null
                evictor = null
                database?.close()
                database = null
            }
        }
    }

    private fun canWriteCache(): Boolean = cacheEnabled() &&
        directory.parentFile?.availableStorageBytes()?.let { it > freeSpaceReserveBytes } == true

    private fun canWriteOrdinaryCache(): Boolean = !snapshotWritesBlocked && canWriteCache()

    private fun releaseLease(sourceId: String) = synchronized(lock) {
        check(leases > 0)
        leases--
        val remaining = checkNotNull(sourceLeases[sourceId]) - 1
        if (remaining == 0) sourceLeases.remove(sourceId) else sourceLeases[sourceId] = remaining
        if ((clearing && leases == 0) || (blockedSource == sourceId && remaining == 0)) {
            maintenanceWaiter?.complete(Unit)
        }
        signalShutdownIfIdle()
    }

    private fun releaseSnapshot(snapshot: SnapshotLease, size: Long) {
        synchronized(lock) {
            if (!snapshots.remove(snapshot)) return
            reservedSnapshotBytes -= size
            if (snapshots.isEmpty()) snapshotWritesBlocked = false
            releaseLease(snapshot.sourceId)
        }
    }

    private fun closeSnapshots(retired: List<SnapshotLease>) {
        releaseBestEffort(*retired.map { snapshot -> { snapshot.close() } }.toTypedArray())
    }

    private fun signalShutdownIfIdle() {
        if (closing && leases == 0 && !maintenanceActive) idle.complete(Unit)
    }

    internal class Lease(
        val cache: Cache,
        val integrity: NetworkCacheIntegrity,
        val canWriteCache: () -> Boolean,
        private val release: () -> Unit,
    ) : Closeable {
        private val closed = AtomicBoolean(false)
        override fun close() {
            if (closed.compareAndSet(false, true)) release()
        }
    }

    /** A logical snapshot outlives individual reads; revocation waits for active I/O to finish. */
    internal class SnapshotLease(
        val sourceId: String,
        private val directory: File,
        private val storageAllowed: () -> Boolean,
        private val release: (SnapshotLease) -> Unit,
    ) : Closeable {
        val files = OfflineMediaFileStore(directory)
        private val valid = AtomicBoolean(true)
        private val lock = Any()
        private var operations = 0
        private var closed = false
        private var disposed = false
        private var transport: NetworkReadHandle? = null

        fun checkCurrent() {
            if (!valid.get()) throw networkSourceChangedFailure()
            if (!storageAllowed()) throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Playback snapshot storage is unavailable")
        }

        fun operation(): Closeable = synchronized(lock) {
            checkCurrent()
            operations++
            val finished = AtomicBoolean(false)
            Closeable {
                if (finished.compareAndSet(false, true)) {
                    val dispose = synchronized(lock) {
                        operations--
                        claimDisposal()
                    }
                    if (dispose) dispose()
                }
            }
        }

        fun invalidate() { valid.set(false) }

        fun isValid(): Boolean = valid.get()

        /** Called on the loader thread so cancellation can close a blocked transport on I/O. */
        fun trackTransport(handle: NetworkReadHandle) {
            val accepted = synchronized(lock) {
                if (!valid.get() || closed) false else {
                    transport = handle
                    true
                }
            }
            if (!accepted) {
                handle.close()
                throw networkSourceChangedFailure()
            }
        }

        fun clearTransport() = synchronized(lock) { transport = null }

        override fun close() {
            invalidate()
            val (activeTransport, dispose) = synchronized(lock) {
                closed = true
                transport to claimDisposal()
            }
            try { activeTransport?.close() } finally { if (dispose) dispose() }
        }

        private fun claimDisposal(): Boolean {
            if (!closed || operations != 0 || disposed) return false
            disposed = true
            return true
        }

        private fun dispose() {
            try {
                clearTransport()
                if (directory.exists() && !directory.deleteRecursively()) throw IOException("Unable to remove playback snapshot")
            } finally {
                release(this)
            }
        }
    }

    private companion object {
        const val MAX_SPANS = 4_096
        // Covers one in-flight cache fragment and its bookkeeping per writer.
        const val SNAPSHOT_WRITER_HEADROOM_BYTES = 4L * 1024 * 1024
    }
}

/** A digest keeps paths, validators, and account details out of persisted cache keys. */
internal fun networkPlaybackCacheKey(identity: NetworkReadIdentity, path: String): String {
    val source = identity.source
    val revision = when (val value = identity.revision) {
        is NetworkWebDavRevision -> listOf("webdav", value.resourceUrl.orEmpty(), value.etag, value.totalLength.toString())
        is NetworkSmbRevision -> listOf("smb", value.fileId.toString(), value.creationTime.toString(),
            value.writeTime.toString(), value.changeTime.toString(), value.totalLength.toString())
        is NetworkServerRevision -> throw IllegalArgumentException("Server items require a server item cache key")
    }
    val fields = listOf("remote-original-v1", source.id, NetworkSourceIdentity.locationFingerprint(source),
        source.username, source.credentialKey, path) + revision
    val digest = MessageDigest.getInstance("SHA-256")
    fields.forEach { field ->
        val bytes = field.toByteArray(Charsets.UTF_8)
        digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
        digest.update(bytes)
    }
    return networkCacheSourcePrefix(source.id) + digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal fun networkPlaybackCacheKey(identity: NetworkReadIdentity, resource: NetworkResourceReference): String = when (resource) {
    is NetworkResourceReference.FilePath -> networkPlaybackCacheKey(identity, resource.path)
    is NetworkResourceReference.ServerItem -> {
        val revision = identity.revision as? NetworkServerRevision
            ?: throw IllegalArgumentException("Server item revision is unavailable")
        require(revision.itemId == resource.itemId)
        val source = identity.source
        val fields = listOf("remote-server-original-v1", source.id, NetworkSourceIdentity.locationFingerprint(source),
            source.username, source.credentialKey, resource.itemId, revision.representation, revision.etag, revision.totalLength.toString())
        val digest = MessageDigest.getInstance("SHA-256")
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
            digest.update(bytes)
        }
        networkCacheSourcePrefix(source.id) + digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

internal fun networkCacheSourcePrefix(sourceId: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(sourceId.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) } + "."
}
