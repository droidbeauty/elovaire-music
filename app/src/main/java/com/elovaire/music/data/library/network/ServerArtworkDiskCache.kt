package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.artwork.ArtworkCacheEntry
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.locks.ReentrantLock

/** Bounded, account-scoped artwork snapshots; these are not pinned audio downloads. */
internal class ServerArtworkDiskCache(context: Context, private val clock: AppClock = AndroidAppClock) {
    private val root = context.applicationContext.filesDir.resolve("server_artwork_v1")

    fun read(reference: ServerArtworkReference): ByteArray? = synchronized(diskLock) {
        prepareLocked()
        val file = target(reference)
        if (!file.isFile || file.length() !in 1..MAX_FILE_BYTES) return@synchronized null
        try {
            file.readBytes().takeIf { it.size.toLong() in 1..MAX_FILE_BYTES }?.also { file.setLastModified(clock.wallTimeMs()) }
        } catch (_: IOException) { null }
    }

    fun remove(reference: ServerArtworkReference) = synchronized(diskLock) { target(reference).delete(); Unit }

    fun store(reference: ServerArtworkReference, bytes: ByteArray, isCurrent: () -> Boolean) = synchronized(diskLock) {
        prepareLocked()
        if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES || !isCurrent()) return@synchronized
        val target = target(reference)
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
        val directory = root.resolve(networkFingerprint(sourceId))
        if (directory.exists() && !directory.deleteRecursively()) throw IOException("Unable to remove server artwork")
    }

    fun <T> withArtworkLock(reference: ServerArtworkReference, block: () -> T): T {
        val lock = artworkLocks[(target(reference).path.hashCode() and Int.MAX_VALUE) % artworkLocks.size]
        try { lock.lockInterruptibly() } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Server artwork request interrupted").apply { initCause(interrupted) }
        }
        return try { block() } finally { lock.unlock() }
    }

    private fun target(reference: ServerArtworkReference): File = root.resolve(networkFingerprint(reference.sourceId))
        .resolve(networkFingerprint(reference.sourceScope)).resolve(key(reference))

    private fun key(reference: ServerArtworkReference): String = networkFingerprint(
        listOf("server-artwork-v1", reference.artworkId, reference.inventoryGeneration.toString())
            .joinToString("") { "${it.length}:$it" },
    )

    private fun prepareLocked() {
        if (root.absolutePath !in initializedRoots) {
            trimLocked()
            initializedRoots.add(root.absolutePath)
        }
    }

    private fun trimLocked() {
        val files = root.listFiles().orEmpty().filter(File::isDirectory)
            .flatMap { it.listFiles().orEmpty().filter(File::isDirectory) }
            .flatMap { it.listFiles().orEmpty().filter(File::isFile) }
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
