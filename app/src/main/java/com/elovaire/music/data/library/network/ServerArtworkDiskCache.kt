package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.artwork.ArtworkCacheEntry
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.locks.ReentrantLock

/** Bounded, account-scoped artwork snapshots; these are not pinned audio downloads. */
internal class ServerArtworkDiskCache(context: Context, private val clock: AppClock = AndroidAppClock) {
    private val root = context.applicationContext.filesDir.resolve("server_artwork_v1")

    fun read(reference: ServerArtworkReference): ByteArray? = synchronized(diskLock) {
        prepareLocked()
        val file = target(reference)
        if (file.hasLinkedParent() || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return@synchronized null
        try {
            FileChannel.open(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
                val size = channel.size()
                if (size !in 1..MAX_FILE_BYTES) return@synchronized null
                val buffer = ByteBuffer.allocate(size.toInt())
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer) <= 0) return@synchronized null
                }
                if (channel.size() != size) return@synchronized null
                file.setLastModified(clock.wallTimeMs())
                buffer.array()
            }
        } catch (_: IOException) { null }
    }

    private fun File.hasLinkedParent(): Boolean {
        val scope = parentFile ?: return true
        val source = scope.parentFile ?: return true
        return Files.isSymbolicLink(root.toPath()) || Files.isSymbolicLink(source.toPath()) ||
            Files.isSymbolicLink(scope.toPath())
    }

    fun remove(reference: ServerArtworkReference) {
        synchronized(diskLock) {
            val file = target(reference)
            if (!file.hasLinkedParent()) file.delete()
        }
    }

    fun store(reference: ServerArtworkReference, bytes: ByteArray, isCurrent: () -> Boolean) = synchronized(diskLock) {
        prepareLocked()
        if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES || !isCurrent()) return@synchronized
        val target = target(reference)
        if (target.hasLinkedParent()) throw IOException("Invalid server artwork directory")
        val directory = target.parentFile ?: throw IOException("Invalid server artwork cache path")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Unable to create server artwork cache")
        val temporary = File.createTempFile("art-", ".tmp", directory)
        try {
            FileOutputStream(temporary).use { output -> output.write(bytes); output.fd.sync() }
            if (!isCurrent()) return@synchronized
            if (!temporary.renameTo(target)) throw IOException("Unable to commit server artwork")
            target.setLastModified(clock.wallTimeMs())
            trimLocked()
        } finally {
            temporary.delete()
        }
    }

    fun purgeSource(sourceId: String) = synchronized(diskLock) {
        if (Files.isSymbolicLink(root.toPath())) throw IOException("Invalid server artwork root")
        val directory = root.resolve(networkFingerprint(sourceId))
        if (Files.notExists(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) return@synchronized
        // Never follow a stale link into another account's cache.
        Files.walkFileTree(directory.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
        Unit
    }

    fun <T> withArtworkLock(reference: ServerArtworkReference, block: () -> T): T {
        val lock = artworkLocks[(target(reference).path.hashCode() and Int.MAX_VALUE) % artworkLocks.size]
        try { lock.lockInterruptibly() } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Server artwork request interrupted").apply { initCause(interrupted) }
        }
        return try { block() } finally { lock.unlock() }
    }

    // A single request takes a lock, reads and may replace the same file.
    @Volatile private var lastTarget: Pair<ServerArtworkReference, File>? = null

    private fun target(reference: ServerArtworkReference): File {
        lastTarget?.let { if (it.first === reference) return it.second }
        val key = networkFieldFingerprint("server-artwork-v1", reference.artworkId, reference.inventoryGeneration.toString())
        val file = root.resolve(networkFingerprint(reference.sourceId))
            .resolve(networkFingerprint(reference.sourceScope)).resolve(key)
        lastTarget = reference to file
        return file
    }

    private fun prepareLocked() {
        if (root.absolutePath !in initializedRoots) {
            trimLocked()
            initializedRoots.add(root.absolutePath)
        }
    }

    private fun trimLocked() {
        if (Files.isSymbolicLink(root.toPath())) return
        fun File.directories() = listFiles().orEmpty().filter { Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS) }
        val files = root.directories()
            .flatMap { it.directories() }
            .flatMap { it.listFiles().orEmpty().filter { file -> Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) } }
        val valid = files.mapNotNull { file ->
            val size = file.length()
            if (file.name.endsWith(".tmp") || size !in 1..MAX_FILE_BYTES) {
                file.delete()
                null
            } else {
                ArtworkCacheEntry(file, size)
            }
        }
        var total = valid.sumOf { it.size }
        var count = valid.size
        if (count <= MAX_FILES && total <= MAX_CACHE_BYTES) return
        for (entry in valid.sortedBy { it.modified }) {
            if (entry.file.delete()) {
                count--
                total -= entry.size
                if (count <= MAX_FILES && total <= MAX_CACHE_BYTES) break
            }
        }
    }

    private companion object {
        val diskLock = Any()
        val initializedRoots = mutableSetOf<String>()
        val artworkLocks = Array(64) { ReentrantLock() }
        const val MAX_FILE_BYTES = 8L * 1024 * 1024
        const val MAX_CACHE_BYTES = 128L * 1024 * 1024
        const val MAX_FILES = 256
    }
}
