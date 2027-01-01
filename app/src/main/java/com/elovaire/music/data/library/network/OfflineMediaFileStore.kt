package elovaire.music.droidbeauty.app.data.library.network

import android.system.Os
import android.system.OsConstants
import elovaire.music.droidbeauty.app.platform.availableStorageBytes
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Private immutable offline files. Database ownership and revision validation are handled separately. */
internal class OfflineMediaFileStore(private val directory: File) {
    private val storageRoot = directory.absoluteFile.normalize()

    /** All methods perform blocking file I/O and must run on an I/O dispatcher. */
    fun createStage(): String {
        ensureDirectory()
        val name = "${UUID.randomUUID()}$STAGING_SUFFIX"
        Files.createFile(resolve(name, STAGING_SUFFIX).toPath())
        syncDirectory()
        return name
    }

    fun stageSize(stageName: String): Long = withStage(stageName) { stage ->
        val path = stage.toPath()
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attributes.isRegularFile) throw IOException("Offline staging file is unavailable")
        attributes.size()
    }

    /** Discard bytes written after the last durable database checkpoint following a crash. */
    fun truncateStage(stageName: String, checkpoint: Long) = withStage(stageName) { stage ->
        require(checkpoint >= 0L)
        FileChannel.open(stage.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
            if (channel.size() < checkpoint) throw IOException("Offline staging file is shorter than its checkpoint")
            channel.truncate(checkpoint)
            channel.force(true)
        }
    }

    fun discardStage(stageName: String) = withStage(stageName) { stage ->
        discardRegularFile(stage)
    }

    fun readLease(name: String): java.io.Closeable? =
        OfflineFileLeases.read(leaseKey(name))

    fun deleteLease(name: String): java.io.Closeable? =
        OfflineFileLeases.delete(leaseKey(name))

    /** Call only with a deletion lease for this file. */
    fun discardMedia(name: String) {
        discardRegularFile(resolve(name, MEDIA_SUFFIX))
    }

    private fun discardRegularFile(file: File) {
        val path = file.toPath()
        try {
            val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (!attributes.isRegularFile) throw IOException("Offline media file is unavailable")
        } catch (_: java.nio.file.NoSuchFileException) {
            return
        }
        if (Files.deleteIfExists(path)) syncDirectory()
    }

    fun mediaNameForStage(stageName: String): String {
        resolve(stageName, STAGING_SUFFIX)
        return stageName.removeSuffix(STAGING_SUFFIX) + MEDIA_SUFFIX
    }

    private fun leaseKey(name: String): String = resolve(name, MEDIA_SUFFIX).path

    fun availableBytes(): Long = directory.availableStorageBytes()

    fun newAppendBuffer() = ByteArray(BUFFER_SIZE)

    fun append(
        stageName: String,
        expectedOffset: Long,
        expectedTotal: Long,
        input: InputStream,
        checkCancelled: () -> Unit = {},
    ): Long = append(stageName, expectedOffset, expectedTotal, input, newAppendBuffer(), checkCancelled)

    /** Append through expectedTotal, which may be a bounded checkpoint before the final file length. */
    fun append(
        stageName: String,
        expectedOffset: Long,
        expectedTotal: Long,
        input: InputStream,
        buffer: ByteArray,
        checkCancelled: () -> Unit,
    ): Long = withStage(stageName) { file ->
        require(expectedOffset >= 0L && expectedTotal >= expectedOffset && buffer.isNotEmpty())
        FileChannel.open(file.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
            if (channel.size() != expectedOffset) throw IOException("Offline staging offset changed")
            channel.position(expectedOffset)
            val bytes = ByteBuffer.wrap(buffer)
            var position = expectedOffset
            var synced = false
            java.io.Closeable { if (!synced) channel.force(true) }.use {
                while (position < expectedTotal) {
                    checkCancelled()
                    val wanted = minOf(buffer.size.toLong(), expectedTotal - position).toInt()
                    val count = input.read(buffer, 0, wanted)
                    if (count < 0) throw IOException("Offline transfer ended early")
                    if (count == 0 || count > wanted) throw IOException("Offline transfer made invalid progress")
                    bytes.clear()
                    bytes.limit(count)
                    while (bytes.hasRemaining()) {
                        checkCancelled()
                        if (channel.write(bytes) <= 0) throw IOException("Offline storage made no progress")
                    }
                    position += count
                }
                channel.force(true)
                synced = true
                position
            }
        }
    }

    /** The returned digest proves local integrity, not a server-provided content hash. */
    fun commit(stageName: String, expectedTotal: Long, checkCancelled: () -> Unit = {}): OfflineStoredFile =
        withStage(stageName) { stage ->
            require(expectedTotal >= 0L)
            val digest = FileChannel.open(stage.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
                val hash = channel.snapshotDigest(expectedTotal, checkCancelled)
                    ?: throw IOException("Offline staging length changed")
                channel.force(true)
                hash
            }
            checkCancelled()
            val name = stageName.removeSuffix(STAGING_SUFFIX) + MEDIA_SUFFIX
            val completed = resolve(name, MEDIA_SUFFIX)
            if (Files.exists(completed.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Offline destination already exists")
            }
            Files.move(stage.toPath(), completed.toPath(), StandardCopyOption.ATOMIC_MOVE)
            syncDirectory()
            OfflineStoredFile(name, expectedTotal, digest)
        }

    fun verify(name: String, expectedSize: Long, expectedDigest: ByteArray, checkCancelled: () -> Unit = {}): Boolean {
        if (expectedSize < 0L || expectedDigest.size != DIGEST_SIZE) return false
        val file = resolve(name, MEDIA_SUFFIX)
        return try {
            FileChannel.open(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
                val digest = channel.snapshotDigest(expectedSize, checkCancelled) ?: return false
                MessageDigest.isEqual(expectedDigest, digest)
            }
        } catch (_: java.nio.file.NoSuchFileException) {
            false
        }
    }

    // Stop at the recorded boundary even if the file grows during verification.
    private inline fun FileChannel.snapshotDigest(expected: Long, checkCurrent: () -> Unit): ByteArray? {
        if (size() != expected) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(minOf(BUFFER_SIZE.toLong(), expected).toInt())
        var remaining = expected
        while (remaining > 0L) {
            checkCurrent()
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), remaining).toInt())
            val count = read(buffer)
            if (count < 0) return null
            if (count == 0) throw IOException("Offline file read made no progress")
            digest.update(buffer.array(), 0, count)
            remaining -= count
        }
        checkCurrent()
        return if (size() == expected) digest.digest() else null
    }

    /** Hash and read from the same descriptor so a replaced path cannot substitute another file. */
    fun openVerified(
        name: String,
        expectedSize: Long,
        expectedDigest: ByteArray,
        position: Long,
        length: Long,
        checkCurrent: () -> Unit = {},
        checkCancelled: () -> Unit = {},
    ): OfflineFileHandle {
        require(expectedSize >= 0L && expectedDigest.size == DIGEST_SIZE && position >= 0L && (length == -1L || length >= 0L))
        if (position > expectedSize) throw NetworkRangeException("Offline position is beyond the snapshot")
        val channel = FileChannel.open(resolve(name, MEDIA_SUFFIX).toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
        var handedOff = false
        java.io.Closeable { if (!handedOff) channel.close() }.use {
            val digest = channel.snapshotDigest(expectedSize) {
                checkCancelled()
                checkCurrent()
            }
            if (digest == null || !MessageDigest.isEqual(expectedDigest, digest)) {
                throw IOException("Offline snapshot failed integrity verification")
            }
            checkCurrent()
            channel.position(position)
            val available = expectedSize - position
            val boundedLength = if (length < 0L) available else minOf(length, available)
            val input = object : InputStream() {
                private val delegate = Channels.newInputStream(channel)
                private var remaining = boundedLength
                private val single = ByteArray(1)

                override fun skip(n: Long): Long {
                    if (n <= 0L) return 0L
                    checkCurrent()
                    val step = minOf(n, remaining)
                    if (step == 0L) return 0L
                    if (channel.size() != expectedSize) throw IOException("Offline snapshot length changed")
                    channel.position(channel.position() + step)
                    remaining -= step
                    checkCurrent()
                    return step
                }

                override fun read(): Int {
                    return if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff
                }
                override fun read(bytes: ByteArray, offset: Int, count: Int): Int {
                    if (offset < 0 || count < 0 || offset > bytes.size || count > bytes.size - offset) throw IndexOutOfBoundsException()
                    if (count == 0) return 0
                    checkCurrent()
                    if (remaining == 0L) return -1
                    val result = delegate.read(bytes, offset, minOf(count.toLong(), remaining).toInt())
                    if (result <= 0) throw IOException("Offline snapshot ended early")
                    checkCurrent()
                    remaining -= result
                    return result
                }
                override fun close() = delegate.close()
            }
            return OfflineFileHandle(input, boundedLength).also { handedOff = true }
        }
    }

    private inline fun <T> withStage(name: String, operation: (File) -> T): T {
        val stage = resolve(name, STAGING_SUFFIX)
        if (!activeStages.add(stage)) throw IOException("Offline staging file is already in use")
        return try { operation(stage) } finally { activeStages.remove(stage) }
    }

    private fun ensureDirectory() {
        val created = !directory.exists() && directory.mkdirs()
        if (!Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Offline storage directory is unavailable")
        }
        if (created) syncDirectory(checkNotNull(directory.parentFile))
    }

    private fun resolve(name: String, suffix: String): File {
        require(isOfflineFileName(name, suffix)) { "Invalid offline storage name" }
        return File(storageRoot, name)
    }

    private fun syncDirectory(target: File = directory) {
        val descriptor = Os.open(target.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(descriptor) } finally { Os.close(descriptor) }
    }

    private companion object {
        val activeStages = ConcurrentHashMap.newKeySet<File>()
        const val STAGING_SUFFIX = ".partial"
        const val MEDIA_SUFFIX = ".media"
        const val BUFFER_SIZE = 64 * 1024
        const val DIGEST_SIZE = 32
    }
}

internal fun isOfflineFileName(name: String, suffix: String): Boolean =
    name.length == 36 + suffix.length && name.endsWith(suffix) && (0 until 36).all { i ->
        when (i) {
            8, 13, 18, 23 -> name[i] == '-'
            else -> name[i] in '0'..'9' || name[i] in 'a'..'f'
        }
    }

internal data class OfflineStoredFile(val name: String, val sizeBytes: Long, val sha256: ByteArray)

internal class OfflineFileHandle(val input: InputStream, val length: Long) : java.io.Closeable {
    override fun close() = input.close()
}
