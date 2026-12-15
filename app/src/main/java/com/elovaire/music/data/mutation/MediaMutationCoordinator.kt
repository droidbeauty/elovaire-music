package elovaire.music.droidbeauty.app.data.mutation

import android.net.Uri
import java.io.Closeable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex

/** Serializes destructive media replacement per target while allowing independent files to proceed. */
internal class MediaMutationRuntime : Closeable {
    private val registryLock = Any()
    private val targetLocks = mutableMapOf<String, TargetLock>()
    private var released = false
    private var admitted = 0
    private val drained = CompletableDeferred<Unit>()

    suspend fun <T> withTarget(
        uri: Uri,
        block: suspend () -> T,
    ): T = withTargets(listOf(uri), block)

    suspend fun <T> withTargets(
        uris: Collection<Uri>,
        block: suspend () -> T,
    ): T {
        val keys = uris.asSequence()
            .map(Uri::toString)
            .distinct()
            .sorted()
            .toList()
        val locks = synchronized(registryLock) {
            check(!released) { "Media mutation runtime is released." }
            admitted++
            keys.map { key -> targetLocks.getOrPut(key, ::TargetLock).also { it.references++ } }
        }
        var acquired = 0
        return try {
            for (target in locks) {
                target.mutex.lock()
                acquired++
            }
            currentCoroutineContext().ensureActive()
            block()
        } finally {
            for (index in acquired - 1 downTo 0) locks[index].mutex.unlock()
            val finished = synchronized(registryLock) {
                locks.forEachIndexed { index, target ->
                    if (--target.references == 0) targetLocks.remove(keys[index])
                }
                admitted--
                released && admitted == 0
            }
            if (finished) drained.complete(Unit)
        }
    }

    internal fun activeTargetLockCount(): Int = synchronized(registryLock) { targetLocks.size }

    fun closeAndDrain(): Deferred<Unit> {
        val finished = synchronized(registryLock) {
            released = true
            admitted == 0
        }
        if (finished) drained.complete(Unit)
        return drained
    }

    override fun close() {
        closeAndDrain()
    }

    private class TargetLock {
        val mutex = Mutex()
        var references: Int = 0
    }
}
