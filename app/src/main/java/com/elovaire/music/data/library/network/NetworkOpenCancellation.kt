package elovaire.music.droidbeauty.app.data.library.network

import java.io.InterruptedIOException

/** Owns the currently opening connection so closing a read can cancel a reconnect. */
internal class NetworkOpenCancellation {
    private val lock = Any()
    private var cancelled = false
    private var disconnect: (() -> Unit)? = null

    fun attach(action: () -> Unit) {
        val reject = synchronized(lock) {
            if (cancelled) true else {
                disconnect = action
                false
            }
        }
        if (reject) {
            action()
            throw InterruptedIOException("Network open was cancelled")
        }
    }

    fun detach() {
        synchronized(lock) { disconnect = null }
    }

    fun cancel() {
        val action = synchronized(lock) {
            cancelled = true
            disconnect.also { disconnect = null }
        }
        action?.invoke()
    }
}
