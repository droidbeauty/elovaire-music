package elovaire.music.droidbeauty.app.data.library.network

import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** A bounded sequential window for playback handles; seeking opens a fresh handle. */
internal class NetworkPlaybackReadAhead(
    private val upstream: InputStream,
    private val length: Long,
    private val failure: () -> NetworkRemoteIoException = { networkSourceChangedFailure() },
    private val isCurrent: () -> Boolean = { true },
) : InputStream() {
    private var buffer = ByteArray(INITIAL_WINDOW)
    private var cursor = 0
    private var limit = 0
    private var fetched = 0L
    private val closed = AtomicBoolean()
    private var invalidation: NetworkRemoteIoException? = null

    override fun read(): Int {
        if (!ensureBuffered()) return -1
        return buffer[cursor++].toInt() and 0xff
    }

    override fun read(destination: ByteArray, offset: Int, length: Int): Int {
        if (offset < 0 || length < 0 || offset > destination.size || length > destination.size - offset) {
            throw IndexOutOfBoundsException()
        }
        if (length == 0) return 0
        if (!ensureBuffered()) return -1
        val count = minOf(length, limit - cursor)
        buffer.copyInto(destination, offset, cursor, cursor + count)
        cursor += count
        return count
    }

    private fun ensureBuffered(): Boolean {
        checkCurrent()
        if (cursor < limit) return true
        if (fetched >= length) return false
        if (limit == buffer.size && buffer.size < MAX_WINDOW) {
            buffer = ByteArray(minOf(buffer.size * 2, MAX_WINDOW))
        }
        val requested = minOf(buffer.size.toLong(), length - fetched).toInt()
        val count = upstream.read(buffer, 0, requested)
        checkCurrent()
        if (count == -1) throw NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "SMB media ended early")
        if (count !in 1..requested) throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Invalid SMB read length")
        cursor = 0
        limit = count
        fetched += count
        return true
    }

    private fun checkCurrent() {
        if (closed.get()) throw networkSourceChangedFailure()
        invalidation?.let { throw it }
        if (!isCurrent()) throw failure().also { invalidation = it }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) upstream.close()
    }

    private companion object {
        const val INITIAL_WINDOW = 16 * 1024
        const val MAX_WINDOW = 256 * 1024
    }
}
