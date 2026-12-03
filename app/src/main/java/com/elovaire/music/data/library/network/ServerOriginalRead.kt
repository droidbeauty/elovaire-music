package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.FilterInputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class ServerOriginalRevision(val etag: String, val totalLength: Long)

internal class ServerOriginalRead(
    val input: InputStream,
    val length: Long?,
    val revision: ServerOriginalRevision?,
    private val response: Response,
) : Closeable {
    override fun close() = response.close()
}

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
    try {
        if (response.code != 200 && response.code != 206) {
            throw IOException("Server media request failed with HTTP ${response.code}")
        }
        val encoding = response.header("Content-Encoding")
        if (encoding != null && !encoding.equals("identity", ignoreCase = true)) {
            throw IOException("Server returned encoded media")
        }
        val body = response.body ?: throw IOException("Server media response is empty")
        val mediaType = body.contentType()?.toString()?.substringBefore(';')?.lowercase()
        if (mediaType == "text/html" || mediaType == "application/json" ||
            mediaType == "application/xml" || mediaType == "text/xml"
        ) throw IOException("Server returned a non-media response")
        val bodyLength = body.contentLength().takeIf { it >= 0L }
        val range = if (response.code == 206) parseWebDavContentRange(response.header("Content-Range")) else null
        if (response.code == 206 && (range == null || range.start != position ||
                (end != null && range.end > end) || (bodyLength != null && bodyLength != range.length))
        ) throw IOException("Server returned an invalid byte range")
        if (response.code == 200 && position != 0L) throw IOException("Server ignored the byte range")
        val total = if (response.code == 206) range?.totalLength else bodyLength
        val etag = response.header("ETag")?.trim()?.takeIf(STRONG_ETAG::matches)
        val revision = if (etag != null && total != null) ServerOriginalRevision(etag, total) else null
        if (expected != null && revision != expected) throw IOException("Server media revision changed")
        val available = if (response.code == 206) range?.length else bodyLength
        if (length > 0L && available != null && available > length) throw IOException("Server ignored the byte range")
        val source = body.source()
        source.request(128)
        val prefix = source.peek().readUtf8(minOf(source.buffer.size, 128L)).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (prefix.startsWith("<?xml", ignoreCase = true) || prefix.startsWith("<subsonic-response", ignoreCase = true) ||
            prefix.startsWith("{\"subsonic-response\"")
        ) throw IOException("Server returned a non-media response")
        val input = object : FilterInputStream(body.byteStream()) {
            override fun read(): Int = sanitizedServerRead { super.read() }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                sanitizedServerRead { super.read(buffer, offset, length) }
        }
        return ServerOriginalRead(input, available, revision, response)
    } catch (failure: Throwable) {
        response.close()
        throw failure
    }
}

private val STRONG_ETAG = Regex("\"[\\x21\\x23-\\x7E\\x80-\\xFF]*\"")

private inline fun <T> sanitizedServerRead(read: () -> T): T = try {
    read()
} catch (_: SocketTimeoutException) {
    throw SocketTimeoutException("Server media read timed out")
} catch (_: InterruptedIOException) {
    throw InterruptedIOException("Server media read interrupted")
} catch (_: IOException) {
    throw IOException("Server media read failed")
}
