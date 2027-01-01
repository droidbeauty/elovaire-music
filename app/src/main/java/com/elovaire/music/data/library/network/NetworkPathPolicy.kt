package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.net.URI
import java.net.URL
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets

internal object NetworkPathPolicy {
    fun normalizeRelativePath(path: String): String {
        // Scanner paths are normally already relative and contain no dot segments.
        val relative = !path.startsWith('/') && !path.endsWith('/')
        if (relative && !path.startsWith('.') &&
            '\\' !in path && "//" !in path && "/." !in path
        ) return path
        return buildString(path.length) {
            var start = 0
            for (end in 0..path.length) {
                if (end < path.length && path[end] != '/' && path[end] != '\\') continue
                val size = end - start
                when {
                    size == 0 || size == 1 && path[start] == '.' -> Unit
                    size == 2 && path[start] == '.' && path[start + 1] == '.' ->
                        setLength(lastIndexOf('/').coerceAtLeast(0))
                    else -> {
                        if (isNotEmpty()) append('/')
                        append(path, start, end)
                    }
                }
                start = end + 1
            }
        }
    }

    fun join(base: String, child: String): String {
        return when {
            base.isEmpty() -> normalizeRelativePath(child)
            child.isEmpty() -> normalizeRelativePath(base)
            else -> normalizeRelativePath("$base/$child")
        }
    }

    /** Returns a root-relative path only when it cannot escape or change path segmentation. */
    fun validateRelativePath(path: String): String? {
        var start = 0
        var repeatedSlash = false
        for (end in 0..path.length) {
            if (end < path.length) {
                when (path[end]) {
                    '\\', '\u0000' -> return null
                    '/' -> if (end == start && start > 0) repeatedSlash = true
                    else -> continue
                }
            }
            val size = end - start
            if (size in 1..2 && path[start] == '.' && (size == 1 || path[start + 1] == '.')) return null
            start = end + 1
        }
        return if (repeatedSlash) normalizeRelativePath(path) else path.trim { it == '/' }
    }

    fun encodePath(path: String): String = validateRelativePath(path)?.let(::encodeValidatedPath).orEmpty()

    private fun encodeValidatedPath(path: String): String {
        if (path.all { it == '/' || isUnreserved(it.code) }) return path
        return buildString(path.length) {
            path.toByteArray(StandardCharsets.UTF_8).forEach { byte ->
                val value = byte.toInt() and 0xff
                if (value == '/'.code || isUnreserved(value)) {
                    append(value.toChar())
                } else {
                    append('%')
                    append(HEX[value ushr 4])
                    append(HEX[value and 0x0f])
                }
            }
        }
    }

    private fun isUnreserved(value: Int): Boolean = when {
        value in 'A'.code..'Z'.code -> true
        value in 'a'.code..'z'.code -> true
        value in '0'.code..'9'.code -> true
        else -> value == '-'.code || value == '.'.code || value == '_'.code || value == '~'.code
    }

    fun decodeUriPath(rawPath: String): String? {
        if ('%' !in rawPath) return validateRelativePath(rawPath)
        // URLDecoder silently replaces malformed UTF-8, potentially aliasing another file.
        val bytes = rawPath.toByteArray(StandardCharsets.UTF_8)
        var read = 0
        var write = 0
        while (read < bytes.size) {
            var value = bytes[read++]
            if (value == '%'.code.toByte()) {
                if (bytes.size - read < 2) return null
                val high = bytes[read++].toInt().toChar().digitToIntOrNull(16) ?: return null
                val low = bytes[read++].toInt().toChar().digitToIntOrNull(16) ?: return null
                value = (high * 16 + low).toByte()
                if (value == '/'.code.toByte()) return null
            }
            bytes[write++] = value
        }
        return try {
            validateRelativePath(bytes.decodeToString(endIndex = write, throwOnInvalidSequence = true))
        } catch (_: CharacterCodingException) {
            null
        }
    }

    fun requireWebDavFile(source: NetworkLibrarySource, path: String): String {
        val relative = validateRelativePath(path)?.takeIf(String::isNotBlank)
            ?: throw IOException("Invalid WebDAV file path")
        val root = validateRelativePath(source.shareOrPath) ?: throw IOException("Invalid WebDAV root path")
        if (root.isNotEmpty() && !relative.startsWith("$root/")) throw IOException("WebDAV file is outside the source")
        return relative
    }

    fun webDavResourceUrl(server: String, path: String): URL? {
        val base = runCatching { URI(server.trim()) }.getOrNull() ?: return null
        if (
            !base.scheme.equals("https", ignoreCase = true) ||
            base.host.isNullOrBlank() ||
            base.userInfo != null ||
            base.query != null ||
            base.fragment != null
        ) return null
        val basePath = decodeUriPath(base.rawPath.orEmpty()) ?: return null
        val relativePath = validateRelativePath(path) ?: return null
        val resourcePath = joinValidated(basePath, relativePath)
        val encodedPath = "/" + encodeValidatedPath(resourcePath)
        return runCatching { URL("https://${base.rawAuthority}$encodedPath") }.getOrNull()
    }

    fun webDavConfiguredRoot(source: NetworkLibrarySource): String? {
        val base = runCatching { URI(source.server.trim()) }.getOrNull() ?: return null
        if (
            !base.scheme.equals("https", ignoreCase = true) ||
            base.host.isNullOrBlank() ||
            base.userInfo != null ||
            base.query != null ||
            base.fragment != null
        ) return null
        val basePath = decodeUriPath(base.rawPath.orEmpty()) ?: return null
        val sharePath = validateRelativePath(source.shareOrPath) ?: return null
        return joinValidated(basePath, sharePath)
    }

    private fun joinValidated(base: String, path: String): String = when {
        base.isEmpty() -> path
        path.isEmpty() -> base
        else -> "$base/$path"
    }

    fun smbServer(server: String): String? {
        return smbEndpoint(server)?.first
    }

    fun smbPort(server: String): Int = smbEndpoint(server)?.second ?: 445

    private fun smbEndpoint(server: String): Pair<String, Int>? {
        val normalizedServer = server.trim()
        val endpoint = if (normalizedServer.startsWith("smb://", ignoreCase = true)) {
            normalizedServer.substring("smb://".length)
        } else {
            normalizedServer
        }
        val raw = endpoint.substringBefore('/')
        if (raw.startsWith('[')) {
            val end = raw.indexOf(']')
            if (end <= 1) return null
            val host = raw.substring(1, end)
            val suffix = raw.substring(end + 1)
            val port = when {
                suffix.isEmpty() -> 445
                !suffix.startsWith(':') -> return null
                else -> suffix.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            }
            return host.takeIf(String::isNotBlank)?.let { it to port }
        }
        val separator = raw.lastIndexOf(':')
        if (separator > 0 && raw.indexOf(':') != separator) return null
        val host = if (separator > 0 && raw.indexOf(':') == separator) raw.substring(0, separator) else raw
        val port = if (host == raw) {
            445
        } else {
            raw.substring(separator + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        }
        return host.takeIf(String::isNotBlank)?.let { it to port }
    }

    private const val HEX = "0123456789ABCDEF"

    fun smbShareAndPath(value: String): Pair<String, String>? {
        val parts = normalizeRelativePath(value).split('/', limit = 2)
        val share = parts.firstOrNull()?.takeIf(String::isNotBlank) ?: return null
        return share to parts.getOrNull(1).orEmpty()
    }
}
