package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shared across app-owned database and file-store instances in the app process. */
internal object OfflineItemCoordination {
    private val sourceLocks = Array(64) { Mutex() }
    private val itemLocks = Array(64) { Mutex() }
    private val ownershipLocks = Array(64) { Mutex() }
    private val storageLock = Mutex()

    suspend fun <T> withSource(sourceId: String, block: suspend () -> T): T =
        sourceLocks[(sourceId.hashCode() and Int.MAX_VALUE) % sourceLocks.size].withLock { block() }

    suspend fun <T> withItem(itemKey: String, block: suspend () -> T): T =
        itemLocks[(itemKey.hashCode() and Int.MAX_VALUE) % itemLocks.size].withLock { block() }

    suspend fun <T> withOwnership(itemKey: String, block: suspend () -> T): T =
        ownershipLocks[(itemKey.hashCode() and Int.MAX_VALUE) % ownershipLocks.size].withLock { block() }

    suspend fun <T> withStorage(block: suspend () -> T): T = storageLock.withLock { block() }
}

/** A deletion permit excludes new readers and is granted only after existing readers close. */
internal object OfflineFileLeases {
    private data class State(var readers: Int = 0, var deleting: Boolean = false)
    private val states = mutableMapOf<String, State>()

    fun read(key: String): Closeable? = synchronized(states) {
        val state = states.getOrPut(key) { State() }
        if (state.deleting) return@synchronized null
        state.readers++
        lease(key, deleting = false)
    }

    fun delete(key: String): Closeable? = synchronized(states) {
        val state = states.getOrPut(key) { State() }
        if (state.deleting || state.readers != 0) return@synchronized null
        state.deleting = true
        lease(key, deleting = true)
    }

    private fun lease(key: String, deleting: Boolean): Closeable {
        val closed = AtomicBoolean(false)
        return Closeable {
            if (closed.compareAndSet(false, true)) synchronized(states) {
                val state = checkNotNull(states[key])
                if (deleting) state.deleting = false else state.readers--
                if (!state.deleting && state.readers == 0) states.remove(key)
            }
        }
    }
}
