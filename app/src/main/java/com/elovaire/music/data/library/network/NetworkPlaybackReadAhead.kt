package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.io.InputStream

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
    @Volatile private var closed = false

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 0xff
    }

    override fun read(destination: ByteArray, offset: Int, length: Int): Int {
        if (offset < 0 || length < 0 || offset > destination.size || length > destination.size - offset) {
            throw IndexOutOfBoundsException()
        }
        if (length == 0) return 0
        checkCurrent()
        if (cursor == limit) {
            if (fetched >= this.length) return -1
            if (limit == buffer.size && buffer.size < MAX_WINDOW) {
                buffer = ByteArray(minOf(buffer.size * 2, MAX_WINDOW))
            }
            val requested = minOf(buffer.size.toLong(), this.length - fetched).toInt()
            val count = upstream.read(buffer, 0, requested)
            if (count < 0) return -1
            if (count == 0 || count > requested) throw IOException("Invalid network read length")
            // Keep the exhausted window empty until a refill succeeds.
            cursor = 0
            limit = count
            fetched += count
        }
        checkCurrent()
        val count = minOf(length, limit - cursor)
        buffer.copyInto(destination, offset, cursor, cursor + count)
        cursor += count
        return count
    }

    private fun checkCurrent() {
        if (closed || !isCurrent()) {
            throw if (closed) networkSourceChangedFailure() else failure()
        }
    }

    override fun close() {
        if (!closed) {
            closed = true
            upstream.close()
        }
    }

    private companion object {
        const val INITIAL_WINDOW = 16 * 1024
        const val MAX_WINDOW = 256 * 1024
    }
}
