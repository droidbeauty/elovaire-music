package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody

internal data class ServerOriginalRevision(val etag: String, val totalLength: Long)

internal class ServerOriginalRead(
    val input: InputStream,
    val length: Long?,
    val revision: ServerOriginalRevision?,
    private val response: Closeable,
) : Closeable {
    override fun close() = response.close()
}

/** Keeps response bodies owned by a session so invalidation closes active streams as well as idle sockets. */
internal class ServerReadTracker : Closeable {
    private val reads = mutableSetOf<Closeable>()
    private var closed = false

    fun track(read: ServerOriginalRead): ServerOriginalRead =
        ServerOriginalRead(read.input, read.length, read.revision, trackResource(read))

    fun trackResource(resource: Closeable): Closeable {
        val released = AtomicBoolean(false)
        lateinit var tracked: Closeable
        tracked = Closeable {
            if (released.compareAndSet(false, true)) {
                try { resource.close() } finally { synchronized(reads) { reads.remove(tracked) } }
            }
        }
        synchronized(reads) {
            if (!closed) {
                reads += tracked
                return tracked
            }
        }
        tracked.close()
        throw IOException("Server session is closed")
    }

    // Continue closing other response bodies after an individual close fails.
    @Suppress("TooGenericExceptionCaught")
    override fun close() {
        val active = synchronized(reads) {
            if (closed) return
            closed = true
            reads.toList().also { reads.clear() }
        }
        var failure: Exception? = null
        active.forEach { resource ->
            try { resource.close() } catch (closeFailure: Exception) {
                val previous = failure
                if (previous == null) failure = closeFailure else previous.addSuppressed(closeFailure)
            }
        }
        failure?.let { throw it }
    }
}

/** Image responses are bounded before decoding and must never be treated as media streams. */
internal fun readServerArtwork(response: Response): ByteArray {
    if (response.code != 200) throw serverHttpFailure(response.code)
    if (response.header("Content-Range") != null) throw IOException("Incomplete server artwork")
    val body = response.body
    val type = body.contentType()?.toString()?.substringBefore(';')?.lowercase()
    if (type != null && !type.startsWith("image/") && type != "application/octet-stream") {
        throw IOException("Server returned a non-image response")
    }
    if (body.contentLength() > MAX_SERVER_ARTWORK_BYTES) throw IOException("Server artwork is too large")
    val source = body.source()
    sanitizedServerRead { source.request(MAX_SERVER_ARTWORK_BYTES + 1) }
    if (source.buffer.size > MAX_SERVER_ARTWORK_BYTES) throw IOException("Server artwork is too large")
    return sanitizedServerRead { source.readByteArray() }.also {
        if (it.isEmpty()) throw IOException("Server artwork response is empty")
    }
}

private const val MAX_SERVER_ARTWORK_BYTES = 8L * 1024 * 1024

internal fun openServerOriginal(
    client: OkHttpClient,
    request: Request.Builder,
    position: Long,
    length: Long,
    expected: ServerOriginalRevision?,
): ServerOriginalRead {
    require(position >= 0L && (length == -1L || length > 0L))
    val end = if (length > 0L) try {
        Math.addExact(position, length - 1L)
    } catch (_: ArithmeticException) {
        throw IOException("Invalid server byte range")
    } else null
    request.header("Accept-Encoding", "identity")
    if (position > 0L || length > 0L || expected != null) {
        request.header("Range", "bytes=$position-${end ?: ""}")
    }
    expected?.let { request.header("If-Match", it.etag) }
    // Some server protocols put authentication in query parameters. Never propagate
    // transport errors that can include the request URL or headers.
    val response = try {
        client.newCall(request.build()).execute()
    } catch (_: SocketTimeoutException) {
        throw SocketTimeoutException("Server media request timed out")
    } catch (_: InterruptedIOException) {
        throw InterruptedIOException("Server media request interrupted")
    } catch (_: IOException) {
        throw IOException("Server media connection failed")
    }
    var ownershipTransferred = false
    try {
        val result = serverOriginalFromResponse(response, position, end, length, expected)
        ownershipTransferred = true
        return result
    } finally {
        if (!ownershipTransferred) response.close()
    }
}

private fun serverOriginalFromResponse(
    response: Response,
    position: Long,
    end: Long?,
    length: Long,
    expected: ServerOriginalRevision?,
): ServerOriginalRead {
    if (response.code != 200 && response.code != 206) {
        throw serverHttpFailure(response.code)
    }
    if (response.headers("Content-Encoding").any { !it.equals("identity", ignoreCase = true) }) {
        throw IOException("Server returned encoded media")
    }
    val body = response.body
    val mediaType = body.contentType()?.toString()?.substringBefore(';')?.lowercase()
    if (isServerDocument(mediaType)) throw IOException("Server returned a non-media response")
    val bodyLength = body.contentLength().takeIf { it >= 0L }
    val range = validatedServerRange(response, position, end, bodyLength)
    val total = if (response.code == 206) range?.totalLength else bodyLength
    val tags = response.headers("ETag")
    if (tags.size > 1) throw IOException("Ambiguous server media revision")
    val etag = tags.singleOrNull()?.trim()?.takeIf(STRONG_ETAG::matches)
    val revision = if (etag != null && total != null) ServerOriginalRevision(etag, total) else null
    if (expected != null && revision != expected) throw IOException("Server media revision changed")
    val available = if (response.code == 206) range?.length else bodyLength
    if (length > 0L && available != null && available > length) throw IOException("Server ignored the byte range")
    val input = serverOriginalInput(body, position, available ?: length, exact = available != null)
    return ServerOriginalRead(input, available, revision, response)
}

private fun isServerDocument(mediaType: String?): Boolean = when (mediaType) {
    null -> false
    "text/html", "application/json", "application/xml", "text/xml" -> true
    else -> mediaType.endsWith("+json") || mediaType.endsWith("+xml")
}

private fun validatedServerRange(
    response: Response,
    position: Long,
    end: Long?,
    bodyLength: Long?,
): WebDavContentRange? {
    if (response.code == 200) {
        if (position != 0L || response.header("Content-Range") != null) throw IOException("Server ignored the byte range")
        return null
    }
    val range = parseWebDavContentRange(response.headers("Content-Range").singleOrNull())
        ?: throw IOException("Server returned an invalid byte range")
    val last = range.totalLength?.minus(1L)
    val expectedEnd = if (last == null || end == null) last else minOf(last, end)
    val validLength = range.length != null && (bodyLength == null || bodyLength == range.length)
    val exceedsRequest = end != null && range.end > end
    val wrongEnd = expectedEnd != null && range.end != expectedEnd
    if (!validLength || range.start != position || exceedsRequest || wrongEnd) {
        throw IOException("Server returned an invalid byte range")
    }
    return range
}

private fun isServerErrorPayload(prefix: String, position: Long): Boolean = when {
    prefix.startsWith("<?xml", ignoreCase = true) ->
        position == 0L || prefix.contains("<subsonic-response", ignoreCase = true)
    prefix.startsWith('{') -> prefix.drop(1).trimStart().startsWith("\"subsonic-response\"")
    else -> prefix.startsWith("<subsonic-response", ignoreCase = true) ||
        prefix.startsWith("<!doctype html", ignoreCase = true) || prefix.startsWith("<html", ignoreCase = true)
}

private fun serverOriginalInput(body: ResponseBody, position: Long, bound: Long, exact: Boolean): InputStream {
    val source = body.source()
    val probeSize = if (bound > 0) minOf(bound, 128L) else 128L
    sanitizedServerRead { source.request(probeSize) }
    if (source.buffer.size == 0L) throw IOException("Server returned empty media")
    // Most probes start with binary audio or a container signature.
    val prefix = when (source.buffer[0L].toInt() and 0xff) {
        '<'.code, '{'.code, 0xef, 9, 10, 13, 32 ->
            source.buffer.snapshot(minOf(source.buffer.size, probeSize).toInt()).utf8()
                .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        else -> ""
    }
    // A seek can land on XML metadata inside an audio file. Still reject explicit server errors.
    if (isServerErrorPayload(prefix, position)) throw IOException("Server returned a non-media response")
    val input = body.byteStream()
    return object : InputStream() {
        private var remaining = bound

        override fun read(): Int {
            if (remaining == 0L) return -1
            val value = sanitizedServerRead { input.read() }
            consumed(if (value < 0) -1 else 1)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (offset < 0 || length < 0 || offset > buffer.size - length) throw IndexOutOfBoundsException()
            if (length == 0) return 0
            if (remaining == 0L) return -1
            val count = sanitizedServerRead { input.read(buffer, offset, limited(length)) }
            consumed(count)
            return count
        }

        private fun limited(count: Int) = if (remaining in 0L until count.toLong()) remaining.toInt() else count

        private fun consumed(count: Int) {
            if (remaining < 0L) return
            if (count < 0 && exact) throw IOException("Incomplete server media range")
            if (count > 0) remaining -= count
        }

        override fun skip(n: Long): Long {
            if (n <= 0L || remaining == 0L) return 0L
            val skipped = sanitizedServerRead { input.skip(if (remaining < 0L) n else minOf(n, remaining)) }
            if (remaining > 0L) remaining -= skipped
            return skipped
        }

        override fun available(): Int = limited(input.available())
        override fun close() = input.close()
    }
}

private val STRONG_ETAG = Regex("\"[\\x21\\x23-\\x7E\\x80-\\xFF]*\"")

internal inline fun <T> sanitizedServerRead(read: () -> T): T = try {
    read()
} catch (_: SocketTimeoutException) {
    throw SocketTimeoutException("Server media read timed out")
} catch (_: InterruptedIOException) {
    throw InterruptedIOException("Server media read interrupted")
} catch (_: IOException) {
    throw IOException("Server media read failed")
}
