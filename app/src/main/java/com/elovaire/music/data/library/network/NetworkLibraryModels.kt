package elovaire.music.droidbeauty.app.data.library.network

import java.security.MessageDigest
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import elovaire.music.droidbeauty.app.core.backend.BackendFailureDisposition

internal enum class NetworkReadPurpose {
    Playback,
    Download,
    Metadata,
    Artwork,
    Listing,
}

internal enum class RemoteIoFailureKind {
    Authentication,
    Permission,
    HostUnreachable,
    Timeout,
    ConnectionReset,
    SourceRemoved,
    ShareMissing,
    PathMissing,
    RangeOutOfBounds,
    RangeUnsupported,
    SessionInvalid,
    Protocol,
    Interrupted,
    TransientServer,
    Unknown,
}

internal enum class NetworkLibraryProtocol {
    Smb,
    WebDav,
    OpenSubsonic,
    Jellyfin,
    Sftp,
}

internal data class NetworkLibrarySource(
    val id: String,
    val name: String,
    val protocol: NetworkLibraryProtocol,
    val server: String,
    val shareOrPath: String,
    val username: String,
    val credentialKey: String,
    val enabled: Boolean = true,
    val sftpHostKeyFingerprint: String? = null,
    val sftpTrustEndpoint: String? = null,
    val serverLibraryId: String? = null,
) {
    // Every copy owns a fresh scope, including account and endpoint changes.
    val offlineScope: String by lazy { OfflineMediaIdentity.computeSourceScope(this) }
}

internal data class NetworkCredentials(
    val username: String,
    val password: String,
    val domain: String? = null,
    val privateKey: String? = null,
    val privateKeyPassphrase: String? = null,
    val apiKey: String? = null,
) {
    override fun toString(): String = "NetworkCredentials(<redacted>)"
}

internal data class NetworkFileEntry(
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long? = null,
    val modifiedAtMs: Long? = null,
    val contentType: String? = null,
    val etag: String? = null,
    val sourceEntryId: String? = null,
)

internal sealed interface NetworkResourceRevision

internal data class NetworkWebDavRevision(
    val etag: String,
    val totalLength: Long,
    val resourceUrl: String? = null,
) : NetworkResourceRevision {
    override fun toString(): String = "NetworkWebDavRevision(<redacted>)"
}

internal data class NetworkSmbRevision(
    val fileId: Long,
    val creationTime: Long,
    val writeTime: Long,
    val changeTime: Long,
    val totalLength: Long,
) : NetworkResourceRevision

internal data class NetworkServerRevision(
    val itemId: String,
    val etag: String,
    val totalLength: Long,
    val representation: String = "stream",
) : NetworkResourceRevision {
    override fun toString(): String = "NetworkServerRevision(<redacted>)"
}

internal data class NetworkReadIdentity(
    val source: NetworkLibrarySource,
    val sourceGeneration: Long,
    val credentialGeneration: Long,
    val revision: NetworkResourceRevision,
    val networkGeneration: Long = 0L,
) {
    override fun toString(): String = "NetworkReadIdentity(<redacted>)"
}

internal class NetworkReadHandle(
    val input: java.io.InputStream,
    val length: Long?,
    val webDavRevision: NetworkWebDavRevision? = null,
    val smbRevision: NetworkSmbRevision? = null,
    val serverRevision: NetworkServerRevision? = null,
    val readIdentity: NetworkReadIdentity? = null,
    val closeHandle: () -> Unit,
) : java.io.Closeable {
    private val closed = AtomicBoolean(false)

    @Suppress("TooGenericExceptionCaught")
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        var failure: Throwable? = null
        try {
            input.close()
        } catch (closeFailure: Throwable) {
            failure = closeFailure
        }
        try {
            closeHandle()
        } catch (closeFailure: Throwable) {
            if (failure == null) failure = closeFailure
        }
        failure?.let { throw it }
    }

    companion object {
        fun empty() = NetworkReadHandle(
            input = java.io.ByteArrayInputStream(ByteArray(0)),
            length = 0L,
            closeHandle = {},
        )
    }
}

internal enum class NetworkAvailability {
    Checking,
    Available,
    LocalNetworkPermissionRequired,
    Offline,
    AuthenticationRequired,
    Misconfigured,
    Unavailable,
}

internal open class NetworkRemoteIoException(
    val kind: RemoteIoFailureKind,
    message: String,
    cause: Throwable? = null,
) : java.io.IOException(message, cause)

internal class NetworkLocalNetworkPermissionException : NetworkRemoteIoException(
    kind = RemoteIoFailureKind.Permission,
    message = "Local network permission is required for network library access",
)

internal class NetworkRangeException(message: String) : NetworkRemoteIoException(
    kind = RemoteIoFailureKind.RangeOutOfBounds,
    message = message,
)

internal class NetworkRangeUnsupportedException(message: String) : NetworkRemoteIoException(
    kind = RemoteIoFailureKind.RangeUnsupported,
    message = message,
)

internal class WebDavHttpException(
    val statusCode: Int,
    val retryAfter: String? = null,
) : NetworkRemoteIoException(
    kind = when (statusCode) {
        401 -> RemoteIoFailureKind.Authentication
        403 -> RemoteIoFailureKind.Permission
        404 -> RemoteIoFailureKind.PathMissing
        408 -> RemoteIoFailureKind.Timeout
        429, in 500..599 -> RemoteIoFailureKind.TransientServer
        else -> RemoteIoFailureKind.Protocol
    },
    message = "WebDAV request failed with HTTP $statusCode",
)

internal class NetworkRedirectException(message: String) : NetworkRemoteIoException(
    kind = RemoteIoFailureKind.Protocol,
    message = message,
)

internal fun serverHttpFailure(status: Int): NetworkRemoteIoException = NetworkRemoteIoException(
    kind = when (status) {
        401 -> RemoteIoFailureKind.Authentication
        403 -> RemoteIoFailureKind.Permission
        404 -> RemoteIoFailureKind.PathMissing
        408 -> RemoteIoFailureKind.Timeout
        429, in 500..599 -> RemoteIoFailureKind.TransientServer
        else -> RemoteIoFailureKind.Protocol
    },
    message = "Server request failed with HTTP $status",
)

internal fun Throwable.remoteIoFailureKind(): RemoteIoFailureKind = when (this) {
    is NetworkRemoteIoException -> kind
    is java.net.SocketTimeoutException -> RemoteIoFailureKind.Timeout
    is java.net.UnknownHostException,
    is java.net.ConnectException,
    -> RemoteIoFailureKind.HostUnreachable
    is java.io.InterruptedIOException -> RemoteIoFailureKind.Interrupted
    is java.net.SocketException -> RemoteIoFailureKind.ConnectionReset
    else -> RemoteIoFailureKind.Unknown
}

internal fun RemoteIoFailureKind.toNetworkAvailability(): NetworkAvailability = when (this) {
    RemoteIoFailureKind.Authentication -> NetworkAvailability.AuthenticationRequired
    RemoteIoFailureKind.HostUnreachable,
    RemoteIoFailureKind.Timeout,
    RemoteIoFailureKind.ConnectionReset,
    RemoteIoFailureKind.TransientServer,
    -> NetworkAvailability.Offline
    RemoteIoFailureKind.Permission -> NetworkAvailability.Unavailable
    RemoteIoFailureKind.SourceRemoved -> NetworkAvailability.Unavailable
    RemoteIoFailureKind.ShareMissing,
    RemoteIoFailureKind.PathMissing,
    RemoteIoFailureKind.RangeOutOfBounds,
    RemoteIoFailureKind.RangeUnsupported,
    RemoteIoFailureKind.SessionInvalid,
    RemoteIoFailureKind.Protocol,
    RemoteIoFailureKind.Interrupted,
    RemoteIoFailureKind.Unknown,
    -> NetworkAvailability.Unavailable
}

internal fun RemoteIoFailureKind.toBackendFailureDisposition(): BackendFailureDisposition = when (this) {
    RemoteIoFailureKind.Authentication,
    RemoteIoFailureKind.Permission,
    -> BackendFailureDisposition.PermissionRequired
    RemoteIoFailureKind.HostUnreachable,
    RemoteIoFailureKind.Timeout,
    RemoteIoFailureKind.ConnectionReset,
    RemoteIoFailureKind.SessionInvalid,
    RemoteIoFailureKind.TransientServer,
    RemoteIoFailureKind.Interrupted,
    -> BackendFailureDisposition.RetryableTransient
    RemoteIoFailureKind.SourceRemoved,
    RemoteIoFailureKind.ShareMissing,
    RemoteIoFailureKind.PathMissing,
    -> BackendFailureDisposition.SourceUnavailable
    RemoteIoFailureKind.RangeOutOfBounds,
    RemoteIoFailureKind.RangeUnsupported,
    RemoteIoFailureKind.Protocol,
    -> BackendFailureDisposition.MalformedInput
    RemoteIoFailureKind.Unknown -> BackendFailureDisposition.InvariantViolation
}

internal data class NetworkProbeResult(
    val availability: NetworkAvailability,
    val message: String? = null,
)

internal fun networkFingerprint(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    val digits = "0123456789abcdef"
    return buildString(digest.size * 2) {
        digest.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }
}

internal object NetworkSourceIdentity {
    private val songIdDigest = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }

    fun stableKey(source: NetworkLibrarySource): String {
        return "network:${source.id.trim()}"
    }

    fun songId(sourceId: String, path: String, sourceEntryId: String? = null): Long {
        val digest = checkNotNull(songIdDigest.get()).digest(
            (sourceEntryId?.takeIf(String::isNotBlank)?.let { "$sourceId|entry:$it" }
                ?: "$sourceId|${NetworkPathPolicy.normalizeRelativePath(path)}").toByteArray(),
        )
        var value = 0L
        repeat(8) { index ->
            value = (value shl 8) or (digest[index].toLong() and 0xffL)
        }
        return -(value and Long.MAX_VALUE).coerceAtLeast(1L)
    }

    fun locationFingerprint(source: NetworkLibrarySource): String {
        val server = when (source.protocol) {
            NetworkLibraryProtocol.Smb ->
                "${NetworkPathPolicy.smbServer(source.server)?.lowercase(Locale.ROOT)}:${NetworkPathPolicy.smbPort(source.server)}"
            NetworkLibraryProtocol.Sftp -> runCatching { SftpEndpoint.parse(source.server).identity }.getOrDefault("")
            NetworkLibraryProtocol.WebDav,
            NetworkLibraryProtocol.OpenSubsonic,
            NetworkLibraryProtocol.Jellyfin,
            -> runCatching { URI(source.server.trim()) }
                .getOrNull()
                ?.let { uri ->
                    val port = uri.port.takeIf { it >= 0 } ?: 443
                    "${uri.host.orEmpty().lowercase(Locale.ROOT)}:$port${uri.rawPath.orEmpty()}"
                }
                .orEmpty()
        }
        val canonical = "${source.protocol.name}|$server|${NetworkPathPolicy.normalizeRelativePath(source.shareOrPath)}"
        return networkFingerprint(canonical)
    }

    fun configurationFingerprint(source: NetworkLibrarySource): String {
        val fields = listOf(
            source.id,
            source.name,
            source.protocol.name,
            source.server,
            source.shareOrPath,
            source.username,
            source.credentialKey,
            source.enabled.toString(),
        ) + if (source.protocol == NetworkLibraryProtocol.Sftp) {
            listOf(source.sftpHostKeyFingerprint.orEmpty(), source.sftpTrustEndpoint.orEmpty())
        } else if (source.protocol == NetworkLibraryProtocol.Jellyfin) {
            listOf(source.serverLibraryId.orEmpty())
        } else emptyList()
        val canonical = fields.joinToString(separator = "") { "${it.length}:$it" }
        return networkFingerprint(canonical)
    }
}

internal sealed interface NetworkResourceReference {
    data class FilePath(val path: String) : NetworkResourceReference
    data class ServerItem(val itemId: String) : NetworkResourceReference
}

internal object NetworkResourceUri {
    private const val SCHEME = "elovaire-network"

    fun create(sourceId: String, path: String): android.net.Uri = android.net.Uri.Builder()
        .scheme(SCHEME)
        .authority(sourceId)
        .appendQueryParameter("path", NetworkPathPolicy.normalizeRelativePath(path))
        .build()

    fun createItem(sourceId: String, itemId: String): android.net.Uri {
        require(itemId.isNotBlank() && itemId.length <= 2048 && itemId.none(Char::isISOControl))
        return android.net.Uri.Builder().scheme(SCHEME).authority(sourceId)
            .appendQueryParameter("item", itemId).build()
    }

    fun isNetworkUri(uri: android.net.Uri): Boolean = uri.scheme.equals(SCHEME, ignoreCase = true)

    fun sourceId(uri: android.net.Uri): String? = uri.host?.takeIf(String::isNotBlank)

    fun path(uri: android.net.Uri): String? {
        if (!isNetworkUri(uri) || !uri.isHierarchical || uri.getQueryParameters("path").size != 1 ||
            uri.getQueryParameters("item").isNotEmpty()
        ) return null
        return uri.getQueryParameter("path")?.let(NetworkPathPolicy::validateRelativePath)
            ?.takeIf(String::isNotBlank)
    }

    fun itemId(uri: android.net.Uri): String? {
        if (!isNetworkUri(uri) || !uri.isHierarchical || uri.getQueryParameters("item").size != 1 ||
            uri.getQueryParameters("path").isNotEmpty()
        ) return null
        return uri.getQueryParameter("item")?.takeIf {
            it.isNotBlank() && it.length <= 2048 && it.none(Char::isISOControl)
        }
    }

    fun resource(uri: android.net.Uri): NetworkResourceReference? = itemId(uri)?.let(NetworkResourceReference::ServerItem)
        ?: path(uri)?.let(NetworkResourceReference::FilePath)
}
