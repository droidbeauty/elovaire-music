package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

internal data class NetworkRangeResolution(
    val availableBytes: Long,
    val exposedLength: Long,
)

internal fun resolveNetworkRange(
    totalLength: Long,
    position: Long,
    requestedLength: Long,
): NetworkRangeResolution {
    require(totalLength >= 0L)
    require(position >= 0L)
    require(requestedLength == -1L || requestedLength >= 0L)
    if (position > totalLength) throw NetworkRangeException("Network read position is outside the resource")
    val availableBytes = totalLength - position
    return NetworkRangeResolution(
        availableBytes = availableBytes,
        exposedLength = if (requestedLength >= 0L) minOf(requestedLength, availableBytes) else availableBytes,
    )
}

internal class NetworkRangeInputStream(
    private var position: Long,
    private var remaining: Long,
    private val closeFile: () -> Unit = {},
    private val readAt: (Long, ByteArray, Int, Int) -> Int,
) : InputStream() {
    private val single = ByteArray(1)
    private val closed = AtomicBoolean()

    private fun checkOpen() {
        if (closed.get()) throw IOException("Network file is closed")
    }

    // Both SMB and SFTP read at an absolute position. Never fetch discarded bytes.
    override fun skip(n: Long): Long {
        checkOpen()
        val count = n.coerceIn(0L, remaining)
        position += count
        remaining -= count
        return count
    }

    override fun read(): Int =
        if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (offset < 0 || length < 0 || length > buffer.size - offset) throw IndexOutOfBoundsException()
        if (length == 0) return 0
        checkOpen()
        if (remaining == 0L) return -1
        val requested = minOf(length.toLong(), remaining).toInt()
        val count = readAt(position, buffer, offset, requested)
        if (count == -1) {
            throw NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "Network file ended early")
        }
        if (count !in 1..requested) {
            throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Invalid network file read length")
        }
        checkOpen()
        position += count
        remaining -= count
        return count
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) closeFile()
    }
}
