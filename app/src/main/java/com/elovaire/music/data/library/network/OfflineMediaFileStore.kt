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
    private val activeStages = ConcurrentHashMap.newKeySet<String>()

    /** All methods perform blocking file I/O and must run on an I/O dispatcher. */
    fun createStage(): String {
        ensureDirectory()
        val name = "${UUID.randomUUID()}$STAGING_SUFFIX"
        Files.createFile(resolve(name, STAGING_SUFFIX).toPath())
        syncDirectory()
        return name
    }

    fun stageSize(stageName: String): Long = withStage(stageName) {
        val path = resolve(stageName, STAGING_SUFFIX).toPath()
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attributes.isRegularFile) throw IOException("Offline staging file is unavailable")
        FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
            .use(FileChannel::size)
    }

    /** Discard bytes written after the last durable database checkpoint following a crash. */
    fun truncateStage(stageName: String, checkpoint: Long) = withStage(stageName) {
        require(checkpoint >= 0L)
        FileChannel.open(resolve(stageName, STAGING_SUFFIX).toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
            if (channel.size() < checkpoint) throw IOException("Offline staging file is shorter than its checkpoint")
            channel.truncate(checkpoint)
            channel.force(true)
        }
    }

    fun discardStage(stageName: String) = withStage(stageName) {
        if (Files.deleteIfExists(resolve(stageName, STAGING_SUFFIX).toPath())) syncDirectory()
    }

    fun readLease(name: String): java.io.Closeable? =
        OfflineFileLeases.read(leaseKey(name))

    fun deleteLease(name: String): java.io.Closeable? =
        OfflineFileLeases.delete(leaseKey(name))

    /** Call only with a deletion lease for this file. */
    fun discardMedia(name: String) {
        val path = resolve(name, MEDIA_SUFFIX).toPath()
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

    private fun leaseKey(name: String): String = resolve(name, MEDIA_SUFFIX).absoluteFile.normalize().path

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
    ): Long = withStage(stageName) {
        require(expectedOffset >= 0L && expectedTotal >= expectedOffset)
        val file = resolve(stageName, STAGING_SUFFIX)
        FileChannel.open(file.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
            if (channel.size() != expectedOffset) throw IOException("Offline staging offset changed")
            channel.position(expectedOffset)
            var position = expectedOffset
            var synced = false
            java.io.Closeable { if (!synced) channel.force(true) }.use {
                while (position < expectedTotal) {
                    checkCancelled()
                    val wanted = minOf(buffer.size.toLong(), expectedTotal - position).toInt()
                    val count = input.read(buffer, 0, wanted)
                    if (count < 0) throw IOException("Offline transfer ended early")
                    if (count == 0 || count > wanted) throw IOException("Offline transfer made invalid progress")
                    val bytes = ByteBuffer.wrap(buffer, 0, count)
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
        withStage(stageName) {
            require(expectedTotal >= 0L)
            val stage = resolve(stageName, STAGING_SUFFIX)
            val digest = MessageDigest.getInstance("SHA-256")
            FileChannel.open(stage.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
                if (channel.size() != expectedTotal) throw IOException("Offline staging length is incomplete")
                val buffer = ByteBuffer.allocate(BUFFER_SIZE)
                var readBytes = 0L
                while (true) {
                    checkCancelled()
                    buffer.clear()
                    val count = channel.read(buffer)
                    if (count < 0) break
                    if (count == 0) throw IOException("Offline staging read made no progress")
                    readBytes = Math.addExact(readBytes, count.toLong())
                    buffer.flip()
                    digest.update(buffer)
                }
                if (readBytes != expectedTotal || channel.size() != expectedTotal) {
                    throw IOException("Offline staging length changed")
                }
                channel.force(true)
            }
            checkCancelled()
            val name = stageName.removeSuffix(STAGING_SUFFIX) + MEDIA_SUFFIX
            val completed = resolve(name, MEDIA_SUFFIX)
            if (Files.exists(completed.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Offline destination already exists")
            }
            Files.move(stage.toPath(), completed.toPath(), StandardCopyOption.ATOMIC_MOVE)
            syncDirectory()
            OfflineStoredFile(name, expectedTotal, digest.digest())
        }

    fun verify(name: String, expectedSize: Long, expectedDigest: ByteArray, checkCancelled: () -> Unit = {}): Boolean {
        if (expectedSize < 0L || expectedDigest.size != DIGEST_SIZE) return false
        val file = resolve(name, MEDIA_SUFFIX)
        val digest = MessageDigest.getInstance("SHA-256")
        return try {
            FileChannel.open(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
                if (channel.size() != expectedSize) return false
                val buffer = ByteBuffer.allocate(BUFFER_SIZE)
                var countBytes = 0L
                while (true) {
                    checkCancelled()
                    buffer.clear()
                    val count = channel.read(buffer)
                    if (count < 0) break
                    if (count == 0) throw IOException("Offline file read made no progress")
                    countBytes = Math.addExact(countBytes, count.toLong())
                    buffer.flip()
                    digest.update(buffer)
                }
                countBytes == expectedSize && channel.size() == expectedSize &&
                    MessageDigest.isEqual(expectedDigest, digest.digest())
            }
        } catch (_: IOException) {
            false
        }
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
            if (channel.size() != expectedSize) throw IOException("Offline snapshot length is invalid")
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteBuffer.allocate(BUFFER_SIZE)
            var readBytes = 0L
            while (true) {
                checkCancelled()
                checkCurrent()
                buffer.clear()
                val count = channel.read(buffer)
                if (count < 0) break
                if (count == 0) throw IOException("Offline snapshot read made no progress")
                readBytes = Math.addExact(readBytes, count.toLong())
                buffer.flip()
                digest.update(buffer)
            }
            if (readBytes != expectedSize || channel.size() != expectedSize ||
                !MessageDigest.isEqual(expectedDigest, digest.digest())) {
                throw IOException("Offline snapshot failed integrity verification")
            }
            checkCurrent()
            channel.position(position)
            val available = expectedSize - position
            val boundedLength = if (length < 0L) available else minOf(length, available)
            val input = object : InputStream() {
                private val delegate = Channels.newInputStream(channel)
                private var remaining = boundedLength
                override fun read(): Int {
                    val single = ByteArray(1)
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

    private inline fun <T> withStage(name: String, operation: () -> T): T {
        resolve(name, STAGING_SUFFIX)
        check(activeStages.add(name)) { "Offline staging file is already in use" }
        return try { operation() } finally { activeStages.remove(name) }
    }

    private fun ensureDirectory() {
        val created = !directory.exists() && directory.mkdirs()
        if (!Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Offline storage directory is unavailable")
        }
        if (created) syncDirectory(checkNotNull(directory.parentFile))
    }

    private fun resolve(name: String, suffix: String): File {
        val id = name.removeSuffix(suffix)
        require(name.endsWith(suffix) && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)) {
            "Invalid offline storage name"
        }
        return File(directory, name)
    }

    private fun syncDirectory(target: File = directory) {
        val descriptor = Os.open(target.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(descriptor) } finally { Os.close(descriptor) }
    }

    private companion object {
        const val STAGING_SUFFIX = ".partial"
        const val MEDIA_SUFFIX = ".media"
        const val BUFFER_SIZE = 64 * 1024
        const val DIGEST_SIZE = 32
    }
}

internal data class OfflineStoredFile(val name: String, val sizeBytes: Long, val sha256: ByteArray)

internal class OfflineFileHandle(val input: InputStream, val length: Long) : java.io.Closeable {
    override fun close() = input.close()
}
