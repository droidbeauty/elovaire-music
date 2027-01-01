package elovaire.music.droidbeauty.app.data.library.network


import elovaire.music.droidbeauty.app.core.runBestEffort
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker

internal class WebDavNetworkFileSystem(
    private val resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
    private val propFindClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        .writeTimeout(TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        .build(),
    private val connectionFactory: (URL) -> HttpURLConnection = { url ->
        url.openConnection() as? HttpURLConnection ?: throw IOException("Unsupported WebDAV connection")
    },
) : NetworkFileSystem {
    override val supportsDirectoryListing: Boolean get() = true
    private val activeConnections = ConcurrentHashMap<HttpURLConnection, String>()
    private val activePropFindCalls = ConcurrentHashMap<Call, String>()
    private val released = AtomicBoolean(false)
    private val conditionalWriter = WebDavConditionalWriter(propFindClient)

    override fun probeBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
    ): NetworkProbeResult {
        checkNotReleased()
        return networkOperationResult(
            attempt = {
                val root = NetworkPathPolicy.validateRelativePath(source.shareOrPath)
                    ?: throw IOException("Invalid WebDAV root path")
                requireWebDavDirectory(propFind(source, credentials, root, depth = 0), root)
                NetworkProbeResult(NetworkAvailability.Available)
            },
            onFailure = { failure ->
                NetworkProbeResult(classifyFailure(failure), failure::class.simpleName)
            },
        )
    }

    override fun listBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        maxEntries: Int,
        maxDepth: Int,
    ): NetworkListingResult {
        checkNotReleased()
        require(maxEntries > 0)
        val root = NetworkPathPolicy.validateRelativePath(source.shareOrPath)
            ?: throw IOException("Invalid WebDAV root path")
        return walkNetworkDirectories(root, NetworkLibraryProtocol.WebDav, maxEntries, maxDepth) { directory ->
            listDirectoryBlocking(source, credentials, directory)
        }
    }

    override fun listDirectoryBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        directory: String,
    ): List<NetworkDirectoryChild> {
        checkNotReleased()
        val root = NetworkPathPolicy.validateRelativePath(source.shareOrPath)
            ?: throw IOException("Invalid WebDAV root path")
        val normalized = NetworkPathPolicy.validateRelativePath(directory)
            ?: throw IOException("Invalid WebDAV directory path")
        if (root.isNotEmpty() && normalized != root && !normalized.startsWith("$root/")) {
            throw IOException("WebDAV directory is outside the configured root")
        }
        val entries = propFind(source, credentials, normalized, depth = 1)
        requireWebDavDirectory(entries, normalized)
        return entries.asSequence().filter { it.path != normalized }
            .map { NetworkDirectoryChild(it, canDescend = it.isDirectory) }.toList()
    }

    override fun openBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        position: Long,
        length: Long,
    ): NetworkReadHandle = openWithRevision(source, credentials, path, position, length, null)

    internal fun openWithRevision(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        position: Long,
        length: Long,
        expected: NetworkWebDavRevision?,
        cancellation: NetworkOpenCancellation? = null,
    ): NetworkReadHandle {
        checkNotReleased()
        require(position >= 0L)
        require(length == -1L || length >= 0L)
        if (length == 0L) return NetworkReadHandle.empty()
        val requestedEnd = if (length > 0L) {
            position.checkedRangeEnd(length)
        } else {
            null
        }
        val requestsRange = position > 0L || length > 0L || expected != null
        val connection = try {
            executeGet(
                source = source,
                credentials = credentials,
                path = path,
                range = if (requestsRange) "bytes=$position-${requestedEnd ?: ""}" else null,
                expectedEtag = expected?.etag,
                cancellation = cancellation,
            )
        } catch (failure: Throwable) {
            cancellation?.detach()
            throw failure
        }
        var input: InputStream? = null
        var requestResource: Closeable? = null
        try {
            if (released.get()) throw IllegalStateException("WebDAV file system is released")
            val status = connection.responseCode
            if (status == HTTP_RANGE_NOT_SATISFIABLE) {
                return handleUnsatisfiedRange(connection, expected, position)
            }
            requireIdentityResponse(connection, status)
            val responseLength = connection.contentLengthLong.takeIf { it >= 0L }
            val handleLength: Long?
            val totalLength: Long?
            when (status) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    val contentRange = validatedContentRange(connection, position, requestedEnd, responseLength)
                    val rangeLength = checkNotNull(contentRange.length)
                    totalLength = contentRange.totalLength
                    handleLength = if (length >= 0L) minOf(length, rangeLength) else rangeLength
                    input = LimitedInputStream(connection.openInputStreamOrDisconnect(), handleLength, exact = true)
                }
                HttpURLConnection.HTTP_OK -> {
                    if (position > 0L) {
                        throw NetworkRangeUnsupportedException("WebDAV server did not honor the requested byte range")
                    }
                    if (connection.getHeaderField("Content-Range") != null) {
                        throw IOException("WebDAV returned a partial file as a full response")
                    }
                    totalLength = responseLength
                    val boundedLength = if (length >= 0L) {
                        minOf(length, responseLength ?: length)
                    } else {
                        responseLength
                    }
                    val stream = connection.openInputStreamOrDisconnect()
                    input = stream
                    if (boundedLength != null) input = limitWebDavRead(stream, boundedLength, exact = responseLength != null)
                    handleLength = boundedLength
                }
                else -> throw IOException("WebDAV media request returned unsupported HTTP $status")
            }
            val etag = connection.getHeaderField("ETag")?.trim()?.takeIf(STRONG_ETAG::matches)
            validateExpectedRevision(connection, expected, status, etag, totalLength)
            val revision = if (etag != null && totalLength != null) NetworkWebDavRevision(etag, totalLength, connection.url.toExternalForm()) else null
            val activeRequest = resourceTracker.acquire(BackendResourceKind.ActiveWebDavRequest)
            requestResource = activeRequest
            val handle = NetworkReadHandle(
                input = checkNotNull(input),
                length = handleLength,
                webDavRevision = revision,
                closeHandle = {
                    try {
                        disconnect(connection)
                    } finally {
                        activeRequest.close()
                    }
                },
            )
            input = null
            requestResource = null
            return handle
        } catch (failure: Throwable) {
            try {
                input?.close()
            } catch (closeFailure: Throwable) {
                failure.addSuppressed(closeFailure)
            }
            try {
                requestResource?.close()
            } catch (closeFailure: Throwable) {
                failure.addSuppressed(closeFailure)
            }
            disconnect(connection)
            throw failure
        } finally {
            cancellation?.detach()
        }
    }

    private fun requireIdentityResponse(connection: HttpURLConnection, status: Int) {
        if (status !in 200..299) throw WebDavHttpException(status, connection.getHeaderField("Retry-After"))
        val encoding = connection.getHeaderField("Content-Encoding")?.trim()
        if (!encoding.isNullOrEmpty() && !encoding.equals("identity", ignoreCase = true)) {
            throw IOException("WebDAV media response used an unsupported content encoding")
        }
    }

    private fun validateExpectedRevision(
        connection: HttpURLConnection,
        expected: NetworkWebDavRevision?,
        status: Int,
        etag: String?,
        totalLength: Long?,
    ) {
        if (expected != null) {
            if (status != HttpURLConnection.HTTP_PARTIAL || etag != expected.etag ||
                totalLength != expected.totalLength || expected.resourceUrl == null ||
                connection.url.toExternalForm() != expected.resourceUrl) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "WebDAV media revision changed")
            }
        }
    }

    private fun handleUnsatisfiedRange(
        connection: HttpURLConnection,
        expected: NetworkWebDavRevision?,
        position: Long,
    ): NetworkReadHandle {
        if (expected != null) throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "WebDAV media revision changed")
        val totalLength = parseUnsatisfiedContentRange(connection.getHeaderField("Content-Range"))
        disconnect(connection)
        if (totalLength != null && position == totalLength) {
            return NetworkReadHandle(input = ByteArrayInputStream(ByteArray(0)), length = 0L, closeHandle = {})
        }
        if (totalLength != null && position > totalLength) {
            throw NetworkRangeException("WebDAV read position is outside the file")
        }
        throw IOException("WebDAV media range is not satisfiable")
    }

    private fun validatedContentRange(
        connection: HttpURLConnection,
        position: Long,
        requestedEnd: Long?,
        responseLength: Long?,
    ): WebDavContentRange {
        val contentRange = parseWebDavContentRange(connection.getHeaderField("Content-Range"))
        val rangeLength = contentRange?.length
        val valid = contentRange != null && contentRange.start == position && rangeLength != null &&
            (requestedEnd == null || contentRange.end <= requestedEnd) &&
            (responseLength == null || responseLength == rangeLength) &&
            (contentRange.totalLength == null || contentRange.end == minOf(
                requestedEnd ?: Long.MAX_VALUE, contentRange.totalLength - 1L,
            ))
        if (!valid) throw IOException("WebDAV server returned an invalid Content-Range")
        return checkNotNull(contentRange)
    }

    override fun replaceBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        expectedOriginal: File,
        replacement: File,
        operationId: String,
        recordTemporary: (String) -> Unit,
        resolveTemporary: () -> Unit,
        onCommitStarting: () -> Unit,
    ) {
        checkNotReleased()
        val resource = resourceTracker.acquire(BackendResourceKind.ActiveWebDavRequest)
        try {
            conditionalWriter.replace(source, credentials, path, expectedOriginal, replacement, operationId,
                recordTemporary, resolveTemporary, onCommitStarting)
        } finally {
            resource.close()
        }
    }

    override fun cleanupTemporaryBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        targetPath: String,
        temporaryPath: String,
        operationId: String,
        expectedFiles: List<File>,
        onDeleteStarting: () -> Unit,
    ) {
        checkNotReleased()
        val resource = resourceTracker.acquire(BackendResourceKind.ActiveWebDavRequest)
        try {
            conditionalWriter.cleanupTemporary(source, credentials, targetPath, temporaryPath, operationId,
                expectedFiles, onDeleteStarting)
        } finally {
            resource.close()
        }
    }

    override fun invalidate(sourceId: String) {
        activeConnections.entries.filter { it.value == sourceId }.forEach { disconnect(it.key) }
        activePropFindCalls.entries.filter { it.value == sourceId }.forEach { it.key.cancel() }
    }

    override fun invalidateAll() {
        activeConnections.keys.toList().forEach(::disconnect)
        activePropFindCalls.keys.toList().forEach(Call::cancel)
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        conditionalWriter.close()
        invalidateAll()
    }

    private fun propFind(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        depth: Int,
    ): List<NetworkFileEntry> {
        val requestResource = resourceTracker.acquire(BackendResourceKind.ActiveWebDavRequest)
        return try {
            executePropFind(source, credentials, path, depth)
        } finally {
            requestResource.close()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun executeGet(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        range: String?,
        expectedEtag: String?,
        cancellation: NetworkOpenCancellation?,
    ): HttpURLConnection {
        checkNotReleased()
        val relative = NetworkPathPolicy.requireWebDavFile(source, path)
        var url = NetworkPathPolicy.webDavResourceUrl(source.server, relative)
            ?: throw IOException("WebDAV requires an HTTPS server URL")
        val visited = hashSetOf(url.toString())
        var redirects = 0
        while (true) {
            val connection = openConnection(url, credentials, source.id)
            try {
                cancellation?.attach { disconnect(connection) }
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (range != null) connection.setRequestProperty("Range", range)
                if (expectedEtag != null) connection.setRequestProperty("If-Match", expectedEtag)
                connection.connect()
                val status = connection.responseCode
                if (status !in REDIRECT_STATUSES) return connection
                val next = connection.getHeaderField("Location")
                    ?.let { resolveRedirect(url, it, source) }
                disconnect(connection)
                if (++redirects > MAX_REDIRECTS || next == null || !visited.add(next.toString())) {
                    throw NetworkRedirectException("WebDAV redirect policy rejected the response")
                }
                url = next
            } catch (failure: IOException) {
                disconnect(connection)
                throw failure
            } catch (failure: RuntimeException) {
                disconnect(connection)
                throw failure
            }
        }
    }

    private fun executePropFind(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        depth: Int,
    ): List<NetworkFileEntry> {
        checkNotReleased()
        var url = NetworkPathPolicy.webDavResourceUrl(source.server, path)
            ?: throw IOException("WebDAV requires an HTTPS server URL")
        val visited = hashSetOf(url.toString())
        val requestBody = PROPFIND_BODY.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())
        var redirects = 0
        while (true) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", basicAuth(credentials))
                .header("Accept", "application/xml, text/xml, */*")
                .header("Depth", depth.toString())
                .method("PROPFIND", requestBody)
                .build()
            val call = propFindClient.newCall(request)
            activePropFindCalls[call] = source.id
            try {
                if (released.get()) {
                    call.cancel()
                    throw IllegalStateException("WebDAV file system is released")
                }
                call.execute().use { response ->
                    val status = response.code
                    if (status !in REDIRECT_STATUSES) {
                        return parsePropFindResponse(response, source, path)
                    }
                    val next = response.header("Location")?.let { resolveRedirect(url, it, source) }
                    if (++redirects > MAX_REDIRECTS || next == null || !visited.add(next.toString())) {
                        throw NetworkRedirectException("WebDAV redirect policy rejected the response")
                    }
                    url = next
                }
            } finally {
                activePropFindCalls.remove(call)
            }
        }
    }

    private fun parsePropFindResponse(response: Response, source: NetworkLibrarySource, path: String): List<NetworkFileEntry> {
        if (response.code !in 200..299) throw WebDavHttpException(response.code)
        val body = response.body
        return parseMultiStatus(body.byteStream(), source, path)
    }

    private fun openConnection(url: URL, credentials: NetworkCredentials, sourceId: String): HttpURLConnection {
        checkNotReleased()
        if (!url.protocol.equals("https", ignoreCase = true)) throw IOException("WebDAV requires HTTPS")
        return connectionFactory(url).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = false
            setRequestProperty("Authorization", basicAuth(credentials))
            setRequestProperty("Accept", "application/xml, text/xml, */*")
        }.also { connection ->
            activeConnections[connection] = sourceId
            if (released.get()) {
                disconnect(connection)
                throw IllegalStateException("WebDAV file system is released")
            }
        }
    }

    private fun HttpURLConnection.openInputStreamOrDisconnect(): InputStream = try {
        inputStream
    } catch (failure: IOException) {
        disconnect(this)
        throw failure
    } catch (failure: RuntimeException) {
        disconnect(this)
        throw failure
    }

    private fun checkNotReleased() {
        check(!released.get()) { "WebDAV file system is released" }
    }

    private fun disconnect(connection: HttpURLConnection?) {
        if (connection == null) return
        activeConnections.remove(connection)
        runBestEffort { connection.disconnect() }
    }

    private fun resolveRedirect(current: URL, location: String, source: NetworkLibrarySource): URL? {
        val resolved = runCatching { java.net.URI(current.toString()).resolve(location) }.getOrNull() ?: return null
        if (
            !resolved.scheme.equals("https", ignoreCase = true) ||
            resolved.host.isNullOrBlank() ||
            resolved.userInfo != null ||
            resolved.query != null ||
            resolved.fragment != null
        ) return null
        val origin = runCatching { java.net.URI(source.server.trim()) }.getOrNull() ?: return null
        val resolvedPort = resolved.port.takeIf { it >= 0 } ?: 443
        val originPort = origin.port.takeIf { it >= 0 } ?: 443
        if (!resolved.host.equals(origin.host, ignoreCase = true) || resolvedPort != originPort) return null
        val decodedPath = NetworkPathPolicy.decodeUriPath(resolved.rawPath ?: return null) ?: return null
        val configuredRoot = NetworkPathPolicy.webDavConfiguredRoot(source) ?: return null
        if (
            configuredRoot.isNotEmpty() &&
            decodedPath != configuredRoot &&
            !decodedPath.startsWith("$configuredRoot/")
        ) return null
        return runCatching {
            val suffix = if (resolved.rawPath.endsWith('/') && decodedPath.isNotEmpty()) "/" else ""
            URL("https://${resolved.rawAuthority}/${NetworkPathPolicy.encodePath(decodedPath)}$suffix")
        }.getOrNull()
    }

    internal fun parseMultiStatus(
        input: InputStream,
        source: NetworkLibrarySource,
        requestedPath: String,
    ): List<NetworkFileEntry> = WebDavMultistatusReader(requestedPath, listingResolver(source, requestedPath))
        .read(WebDavBoundedInputStream(input, MAX_PROPFIND_BYTES))

    internal fun hrefToPath(href: String, source: NetworkLibrarySource, requestedPath: String): String? =
        listingResolver(source, requestedPath)(href)

    private fun listingResolver(source: NetworkLibrarySource, requestedPath: String): (String) -> String? {
        val requestUrl = NetworkPathPolicy.webDavResourceUrl(source.server, requestedPath) ?: return { null }
        val base = URL("${requestUrl.toString().trimEnd('/')}/")
        val baseOrigin = URL(source.server)
        val basePath = NetworkPathPolicy.decodeUriPath(java.net.URI(source.server).rawPath.orEmpty()).orEmpty()
        val configuredRoot = NetworkPathPolicy.webDavConfiguredRoot(source) ?: return { null }
        val rootPrefix = "$configuredRoot/"
        val basePrefix = "$basePath/"
        return fun(href: String): String? {
            val resolved = runCatching { URL(base, href) }.getOrNull() ?: return null
            if (
                !resolved.protocol.equals("https", true) ||
                resolved.userInfo != null || resolved.query != null || resolved.ref != null
            ) return null
            if (!resolved.host.equals(baseOrigin.host, true) || effectivePort(resolved) != effectivePort(baseOrigin)) return null
            val resolvedPath = runCatching { java.net.URI(resolved.toString()).rawPath }
                .getOrNull()?.let(NetworkPathPolicy::decodeUriPath) ?: return null
            if (configuredRoot.isNotEmpty() && resolvedPath != configuredRoot && !resolvedPath.startsWith(rootPrefix)) {
                return null
            }
            return when {
                basePath.isEmpty() -> resolvedPath
                resolvedPath == basePath -> ""
                resolvedPath.startsWith(basePrefix) -> resolvedPath.substring(basePrefix.length)
                else -> null
            }
        }
    }

    private fun effectivePort(url: URL): Int = url.port.takeIf { it >= 0 } ?: 443

    private fun basicAuth(credentials: NetworkCredentials): String {
        return "Basic " + Base64.getEncoder().encodeToString(
            "${credentials.username}:${credentials.password}".toByteArray(Charsets.UTF_8),
        )
    }

    private fun classifyFailure(failure: Throwable): NetworkAvailability =
        failure.remoteIoFailureKind().toNetworkAvailability()

    private companion object {
        const val MAX_PROPFIND_BYTES = 16 * 1024 * 1024
        const val TIMEOUT_MS = 12_000
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val MAX_REDIRECTS = 3
        val STRONG_ETAG = Regex("\"[^\"\\x00-\\x20\\x7f]*\"")
        val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        const val PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8" ?>
            <D:propfind xmlns:D="DAV:">
                <D:prop>
                    <D:getcontentlength/>
                    <D:getlastmodified/>
                    <D:getcontenttype/>
                    <D:getetag/>
                    <D:resourcetype/>
                </D:prop>
            </D:propfind>
        """
    }
}

private fun requireWebDavDirectory(entries: List<NetworkFileEntry>, path: String) {
    if (entries.none { it.path == path && it.isDirectory }) {
        throw IOException("WebDAV response does not confirm the requested directory")
    }
}

internal data class WebDavContentRange(
    val start: Long,
    val end: Long,
    val totalLength: Long?,
) {
    val length: Long?
        get() = if (end < start || end - start == Long.MAX_VALUE) null else end - start + 1L
}

internal fun parseWebDavContentRange(value: String?): WebDavContentRange? {
    val normalized = value?.trim() ?: return null
    if (!normalized.startsWith("bytes ", ignoreCase = true)) return null
    val dash = normalized.indexOf('-', 6)
    if (dash < 0) return null
    val slash = normalized.indexOf('/', dash + 1)
    if (slash < 0) return null
    val start = normalized.byteCount(6, dash) ?: return null
    val end = normalized.byteCount(dash + 1, slash) ?: return null
    if (end < start || end - start == Long.MAX_VALUE) return null
    val total = if (slash == normalized.length - 2 && normalized.last() == '*') null
        else normalized.byteCount(slash + 1) ?: return null
    if (total != null && end >= total) return null
    return WebDavContentRange(start, end, total)
}

private fun parseUnsatisfiedContentRange(value: String?): Long? {
    val raw = value?.trim() ?: return null
    return if (raw.startsWith("bytes */", ignoreCase = true)) raw.byteCount(8) else null
}

// Byte counts on the wire are unsigned ASCII decimals, including in 416 responses.
internal fun String.byteCount(start: Int = 0, end: Int = length): Long? {
    if (start >= end) return null
    var value = 0L
    for (index in start until end) {
        val digit = this[index] - '0'
        if (digit !in 0..9 || value > (Long.MAX_VALUE - digit) / 10L) return null
        value = value * 10 + digit
    }
    return value
}

private fun Long.checkedRangeEnd(length: Long): Long {
    if (length <= 0L || this > Long.MAX_VALUE - (length - 1L)) {
        throw IOException("WebDAV byte range is too large")
    }
    return this + length - 1L
}

private class LimitedInputStream(
    input: InputStream,
    private var remaining: Long,
    private val exact: Boolean = false,
) : FilterInputStream(input) {
    private var markedRemaining = remaining

    override fun available(): Int = minOf(super.available().toLong(), remaining).toInt()

    @Synchronized
    override fun mark(readlimit: Int) {
        super.mark(readlimit)
        markedRemaining = remaining
    }

    @Synchronized
    override fun reset() {
        super.reset()
        remaining = markedRemaining
    }

    override fun read(): Int {
        if (remaining == 0L) return -1
        val value = super.read()
        if (exact && value < 0) throw java.io.EOFException("Truncated WebDAV range")
        if (value >= 0) remaining -= 1L
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (offset < 0 || length < 0 || length > buffer.size - offset) {
            throw IndexOutOfBoundsException()
        }
        if (length == 0) return 0
        if (remaining == 0L) return -1
        val boundedLength = minOf(length.toLong(), remaining).toInt()
        val count = super.read(buffer, offset, boundedLength)
        if (exact && count < 0) throw java.io.EOFException("Truncated WebDAV range")
        if (count > 0) remaining -= count
        return count
    }

    override fun skip(length: Long): Long {
        val count = super.skip(minOf(length, remaining))
        remaining -= count
        return count
    }
}

internal fun limitWebDavRead(input: InputStream, length: Long, exact: Boolean = false): InputStream =
    if (length >= 0L) LimitedInputStream(input, length, exact) else input

internal fun isWebDavDirectChildOrSelf(requestedPath: String, entryPath: String): Boolean {
    val parent = NetworkPathPolicy.normalizeRelativePath(requestedPath)
    val entry = NetworkPathPolicy.normalizeRelativePath(entryPath)
    if (entry == parent) return true
    val relative = if (parent.isEmpty()) entry else entry.removePrefix("$parent/").takeIf { it != entry } ?: return false
    return relative.isNotEmpty() && '/' !in relative
}

/** Throws on excess data instead of accepting a truncated authoritative listing. */
private class WebDavBoundedInputStream(input: InputStream, private val maximum: Int) : FilterInputStream(input) {
    private var consumed = 0L
    override fun read(): Int {
        val value = super.read()
        if (value >= 0 && ++consumed > maximum) throw IOException("WebDAV response is too large")
        return value
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = `in`.read(b, off, len)
        if (count > 0) {
            consumed += count
            if (consumed > maximum) throw IOException("WebDAV response is too large")
        }
        return count
    }
}
