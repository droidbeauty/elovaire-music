package elovaire.music.droidbeauty.app.data.playback

import android.util.AtomicFile
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicBoolean

/** Sidecar digests detect missing, truncated, or changed disposable cache spans. */
@UnstableApi
internal class NetworkCacheIntegrity(private val cacheDirectory: File, private val digestDirectory: File) {
    private val pending = ThreadLocal<PendingDigest?>()
    private val digestFailureReported = AtomicBoolean(false)

    fun <T> withPending(value: PendingDigest?, block: () -> T): T {
        pending.set(value)
        return try { block() } finally { pending.remove() }
    }

    fun onSpanAdded(span: CacheSpan) {
        val expected = pending.get() ?: return
        if (span.key != expected.key || span.position != expected.position || span.length != expected.length) return
        val file = span.file ?: return
        try {
            if (!digestDirectory.isDirectory && !digestDirectory.mkdirs()) {
                reportDigestFailure("directory unavailable")
                return
            }
            val atomic = AtomicFile(digestFile(file))
            val output = atomic.startWrite()
            try {
                output.write(expected.digest)
                atomic.finishWrite(output)
            } catch (failure: IOException) {
                atomic.failWrite(output)
                reportDigestFailure(failure.javaClass.simpleName)
            }
        } catch (failure: IOException) {
            // A missing digest makes this span unusable; playback falls back to the source.
            reportDigestFailure(failure.javaClass.simpleName)
        }
    }

    private fun reportDigestFailure(reason: String) {
        if (digestFailureReported.compareAndSet(false, true)) {
            Log.w("NetworkCacheIntegrity", "Cache integrity metadata could not be stored: $reason")
        }
    }

    fun onSpanRemoved(span: CacheSpan) {
        span.file?.let { digestFile(it).delete() }
    }

    fun onSpanTouched(old: CacheSpan, new: CacheSpan) {
        val oldFile = old.file ?: return
        val newFile = new.file ?: return
        if (oldFile != newFile) {
            val oldDigest = digestFile(oldFile)
            if (oldDigest.exists() && !oldDigest.renameTo(digestFile(newFile))) oldDigest.delete()
        }
    }

    /** Return the exact bounded bytes whose digest was verified, never reopening the span path. */
    fun readVerified(file: File): ByteArray {
        val root = cacheDirectory.canonicalFile.path + File.separator
        if (!file.canonicalFile.path.startsWith(root)) throw Cache.CacheException("Invalid cache span location")
        val digestFile = digestFile(file)
        val expected = try {
            FileInputStream(digestFile).use { stream ->
                val bytes = ByteArray(DIGEST_SIZE)
                var offset = 0
                while (offset < bytes.size) {
                    val count = stream.read(bytes, offset, bytes.size - offset)
                    if (count < 0) throw IOException("Incomplete cache digest")
                    offset += count
                }
                if (stream.read() != -1) throw IOException("Invalid cache digest")
                bytes
            }
        } catch (failure: IOException) {
            throw Cache.CacheException("Cache span digest is unavailable", failure)
        }
        val bytes = try {
            readSpan(file)
        } catch (failure: IOException) {
            throw Cache.CacheException("Cache span cannot be read", failure)
        }
        var verified = false
        try {
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
            if (!MessageDigest.isEqual(expected, actual)) throw Cache.CacheException("Cache span failed integrity verification")
            verified = true
            return bytes
        } finally {
            if (!verified) VerifiedSpanBuffers.release(bytes)
        }
    }

    private fun readSpan(file: File): ByteArray =
        FileChannel.open(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
            val size = channel.size()
            if (size < 0 || size > CACHE_FRAGMENT_BYTES) throw IOException("Cache span exceeds verified buffer limit")
            val bytes = VerifiedSpanBuffers.acquire(size.toInt())
            var complete = false
            try {
                readSpanBytes(channel, bytes)
                complete = true
                bytes
            } finally {
                if (!complete) VerifiedSpanBuffers.release(bytes)
            }
        }

    private fun readSpanBytes(channel: FileChannel, bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) throw IOException("Cache span made no read progress")
        }
        if (channel.size() != bytes.size.toLong()) throw IOException("Cache span length changed")
    }

    fun reconcile(cache: Cache) {
        val live = cache.keys.flatMap { cache.getCachedSpans(it) }.mapNotNull { it.file?.name }.toHashSet()
        digestDirectory.listFiles()?.forEach { file ->
            val name = file.name.removeSuffix(DIGEST_SUFFIX)
            if (!file.name.endsWith(DIGEST_SUFFIX) || name !in live) file.delete()
        }
    }

    fun removeDigest(file: File) {
        val digest = digestFile(file)
        if (digest.exists() && !digest.delete()) throw IOException("Unable to remove a cache digest")
    }

    fun clearDigests() {
        if (digestDirectory.exists() && !digestDirectory.deleteRecursively()) {
            throw IOException("Unable to clear cache digests")
        }
    }

    fun digestBytes(): Long = cacheTreeBytes(digestDirectory)

    private fun digestFile(file: File) = File(digestDirectory, file.name + DIGEST_SUFFIX)

    internal data class PendingDigest(val key: String, val position: Long, val length: Long, val digest: ByteArray)
    private companion object {
        const val DIGEST_SIZE = 32
        const val DIGEST_SUFFIX = ".sha256"
    }
}

@UnstableApi
internal class NetworkCacheEvictor(
    private var maximumBytes: Long,
    private val maximumSpans: Int,
    private val integrity: NetworkCacheIntegrity,
) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { left, right ->
        val time = left.lastTouchTimestamp.compareTo(right.lastTouchTimestamp)
        if (time != 0) time else left.compareTo(right)
    }
    private var bytes = 0L

    /** Caller holds the SimpleCache monitor, as for the normal cache callbacks. */
    fun resize(cache: Cache, maximumBytes: Long) {
        this.maximumBytes = maximumBytes
        evict(cache, 0, 0)
    }

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length, 1)
    }
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        integrity.onSpanAdded(span)
        spans.add(span)
        bytes += span.length
        evict(cache, 0, 0)
    }
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span)) bytes -= span.length
        integrity.onSpanRemoved(span)
    }
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        if (spans.remove(oldSpan)) bytes -= oldSpan.length
        integrity.onSpanTouched(oldSpan, newSpan)
        spans.add(newSpan)
        bytes += newSpan.length
    }
    private fun evict(cache: Cache, requiredBytes: Long, requiredSpans: Int) {
        while (spans.isNotEmpty() && (requiredBytes > maximumBytes - bytes || spans.size + requiredSpans > maximumSpans)) {
            cache.removeSpan(spans.first())
        }
    }
}

@UnstableApi
internal class NetworkCacheSink(
    cache: Cache,
    private val integrity: NetworkCacheIntegrity,
    private val canWriteCache: () -> Boolean,
) : DataSink {
    private val sink = CacheDataSink.Factory().setCache(cache).setFragmentSize(FRAGMENT_BYTES).createDataSink()
    private var key = ""
    private var position = 0L
    private var fragmentBytes = 0L
    private var digest = MessageDigest.getInstance("SHA-256")
    private var failed = false

    override fun open(dataSpec: DataSpec) {
        if (!canWriteCache()) throw Cache.CacheException("Cache writes are unavailable")
        key = requireNotNull(dataSpec.key)
        position = dataSpec.position
        fragmentBytes = 0
        digest = MessageDigest.getInstance("SHA-256")
        failed = false
        sink.open(dataSpec.buildUpon().setFlags(dataSpec.flags or DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build())
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        var cursor = offset
        var remaining = length
        try {
            while (remaining > 0) {
                if (!canWriteCache()) throw Cache.CacheException("Cache writes are unavailable")
                if (fragmentBytes == FRAGMENT_BYTES) {
                    val complete = NetworkCacheIntegrity.PendingDigest(key, position, fragmentBytes, digest.digest())
                    position = Math.addExact(position, fragmentBytes)
                    fragmentBytes = 0
                    digest = MessageDigest.getInstance("SHA-256")
                    val count = minOf(remaining.toLong(), FRAGMENT_BYTES).toInt()
                    integrity.withPending(complete) { sink.write(buffer, cursor, count) }
                    digest.update(buffer, cursor, count)
                    fragmentBytes += count
                    cursor += count
                    remaining -= count
                } else {
                    val count = minOf(remaining.toLong(), FRAGMENT_BYTES - fragmentBytes).toInt()
                    sink.write(buffer, cursor, count)
                    digest.update(buffer, cursor, count)
                    fragmentBytes += count
                    cursor += count
                    remaining -= count
                }
            }
        } catch (failure: IOException) {
            failed = true
            throw failure
        }
    }

    override fun close() {
        val complete = if (!failed && fragmentBytes > 0) {
            NetworkCacheIntegrity.PendingDigest(key, position, fragmentBytes, digest.digest())
        } else null
        integrity.withPending(complete) { sink.close() }
    }

    private companion object { const val FRAGMENT_BYTES = CACHE_FRAGMENT_BYTES.toLong() }
}

@UnstableApi
internal class VerifiedCacheFileDataSource(private val integrity: NetworkCacheIntegrity) : BaseDataSource(false) {
    private var data: ByteArray? = null
    private var position = 0
    private var remaining = 0L
    private var currentUri: android.net.Uri? = null

    @Synchronized
    override fun open(dataSpec: DataSpec): Long {
        check(data == null) { "Cache span is already open" }
        val path = dataSpec.uri.path ?: throw Cache.CacheException("Invalid cache span")
        transferInitializing(dataSpec)
        val verified = integrity.readVerified(File(path))
        if (dataSpec.position > verified.size.toLong()) {
            VerifiedSpanBuffers.release(verified)
            throw Cache.CacheException("Cache span position is out of range")
        }
        position = dataSpec.position.toInt()
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) verified.size.toLong() - position else dataSpec.length
        data = verified
        currentUri = dataSpec.uri
        transferStarted(dataSpec)
        return remaining
    }

    @Synchronized
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (offset < 0 || length < 0 || offset > buffer.size - length) throw IndexOutOfBoundsException()
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val verified = checkNotNull(data) { "Cache span is not open" }
        val count = minOf(length.toLong(), remaining, (verified.size - position).toLong()).toInt()
        if (count <= 0) throw Cache.CacheException("Cache span ended early")
        verified.copyInto(buffer, offset, position, position + count)
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    @Synchronized
    override fun getUri(): android.net.Uri? = currentUri

    @Synchronized
    override fun close() {
        currentUri = null
        if (data != null) {
            val released = checkNotNull(data)
            data = null
            VerifiedSpanBuffers.release(released)
            remaining = 0
            position = 0
            transferEnded()
        }
    }
}

private const val CACHE_FRAGMENT_BYTES = 2 * 1024 * 1024

// Only cleared buffers are retained, and at most two full-sized spans stay idle.
private object VerifiedSpanBuffers {
    private val buffers = ArrayDeque<ByteArray>()
    fun acquire(size: Int): ByteArray = if (size == CACHE_FRAGMENT_BYTES) {
        synchronized(buffers) { if (buffers.isEmpty()) null else buffers.removeFirst() } ?: ByteArray(size)
    } else ByteArray(size)
    fun release(bytes: ByteArray) {
        if (bytes.size != CACHE_FRAGMENT_BYTES) return
        bytes.fill(0)
        synchronized(buffers) { if (buffers.size < 2) buffers.addLast(bytes) }
    }
}

/** Includes in-progress files and never follows symbolic links outside the cache. */
internal fun cacheTreeBytes(directory: File): Long {
    if (!directory.exists()) return 0L
    var total = 0L
    Files.walkFileTree(directory.toPath(), object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
            if (attributes.isRegularFile) {
                val size = attributes.size().coerceAtLeast(0L)
                total = if (size > Long.MAX_VALUE - total) Long.MAX_VALUE else total + size
            }
            return FileVisitResult.CONTINUE
        }
    })
    return total
}
