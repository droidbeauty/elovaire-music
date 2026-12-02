package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.util.UnstableApi
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Schedules durable cache cleanup without holding source mutations or playback open. */
@UnstableApi
internal class NetworkPlaybackCacheRuntime(
    private val cache: NetworkPlaybackCache,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val onCleanupFailure: (Throwable) -> Unit,
) {
    private val lock = Any()
    private var cleanupJob: Job? = null
    private var requested = false
    private var closing = false

    /** Call on an I/O thread before a source or its credentials can change. */
    fun beginSourceMutation(sourceId: String): Closeable {
        val guard = synchronized(lock) {
            check(!closing) { "Network playback cache runtime is closing" }
            cache.beginSourceMutation(sourceId)
        }
        val closed = AtomicBoolean(false)
        return Closeable {
            if (closed.compareAndSet(false, true)) {
                try { guard.close() } finally { requestCleanup() }
            }
        }
    }

    /** Safe to call at startup and after every mutation; concurrent requests are coalesced. */
    fun requestCleanup() {
        val job = synchronized(lock) {
            if (closing) return
            requested = true
            if (cleanupJob != null) return
            scope.launch(ioDispatcher, start = CoroutineStart.LAZY) { cleanupLoop() }.also { cleanupJob = it }
        }
        job.start()
    }

    private suspend fun cleanupLoop() {
        try {
            while (true) {
                synchronized(lock) { requested = false }
                try {
                    cache.recoverPendingRemovals()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    onCleanupFailure(failure)
                }
                synchronized(lock) {
                    if (!requested || closing) {
                        cleanupJob = null
                        return
                    }
                }
            }
        } finally {
            val current = kotlinx.coroutines.currentCoroutineContext()[Job]
            synchronized(lock) {
                if (cleanupJob === current) cleanupJob = null
            }
        }
    }

    /** Waits for the current cleanup request, including requests coalesced into it. */
    suspend fun awaitCleanup() {
        val job = synchronized(lock) { cleanupJob }
        job?.join()
    }

    /** Cancel maintenance first, then release the cache after its readers close. */
    suspend fun closeWhenIdle() {
        val job = synchronized(lock) {
            closing = true
            cleanupJob
        }
        job?.cancel()
        job?.join()
        cache.closeWhenIdle()
    }
}
