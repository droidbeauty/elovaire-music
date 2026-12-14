package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

internal class BoundedDigest(val size: Long, private val hash: ByteArray) {
    fun matches(other: BoundedDigest): Boolean = size == other.size && MessageDigest.isEqual(hash, other.hash)
}

internal fun InputStream.sha256UpTo(maximum: Long): BoundedDigest? {
    require(maximum >= 0)
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        if (Thread.currentThread().isInterrupted) throw IOException("Digest read interrupted")
        val remaining = maximum - total
        val count = read(buffer, 0, if (remaining < buffer.size) remaining.toInt() + 1 else buffer.size)
        if (count < 0) return BoundedDigest(total, digest.digest())
        if (count == 0) throw IOException("Digest read made no progress")
        if (count > remaining) return null
        digest.update(buffer, 0, count)
        total += count
    }
}
