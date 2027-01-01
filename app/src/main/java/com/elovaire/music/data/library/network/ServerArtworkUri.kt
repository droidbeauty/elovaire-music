package elovaire.music.droidbeauty.app.data.library.network

import android.net.Uri

internal data class ServerArtworkReference(
    val sourceId: String,
    val sourceScope: String,
    val sourceGeneration: Long,
    val credentialGeneration: Long,
    val artworkId: String,
    val inventoryGeneration: Long,
    val embeddedSize: Long? = null,
    val embedded: Boolean = false,
)

/** Opaque account-scoped artwork identity; never contains a server URL or credentials. */
internal object ServerArtworkUri {
    private const val SCHEME = "elovaire-server-art"
    private const val EMBEDDED_SCHEME = "elovaire-network-art"

    private val serverFields = setOf("scope", "sourceGeneration", "credentialGeneration", "artwork", "inventoryGeneration")
    private val embeddedFields = serverFields + "size"

    fun create(source: NetworkLibrarySource, sourceGeneration: Long, credentialGeneration: Long,
        artworkId: String, inventoryGeneration: Long, sourceScope: String = serverInventoryScope(source)): Uri =
        artworkUri(SCHEME, source.id, sourceScope, sourceGeneration, credentialGeneration, artworkId, inventoryGeneration)

    fun createEmbedded(source: NetworkLibrarySource, sourceGeneration: Long, credentialGeneration: Long,
        path: String, size: Long?, revision: Long): Uri = artworkUri(
            EMBEDDED_SCHEME, source.id, serverInventoryScope(source), sourceGeneration, credentialGeneration,
            path, revision, size,
        )

    private fun artworkUri(
        scheme: String, sourceId: String, scope: String, sourceGeneration: Long, credentialGeneration: Long,
        artwork: String, inventoryGeneration: Long, size: Long? = null,
    ): Uri {
        // Appending each parameter independently copies the entire preceding encoded query.
        val query = buildString(scope.length + artwork.length + 112) {
            append("scope=").append(Uri.encode(scope))
            append("&sourceGeneration=").append(sourceGeneration)
            append("&credentialGeneration=").append(credentialGeneration)
            append("&artwork=").append(Uri.encode(artwork))
            append("&inventoryGeneration=").append(inventoryGeneration)
            if (scheme == EMBEDDED_SCHEME) {
                append("&size=")
                if (size != null && size > 0) append(size)
            }
        }
        return Uri.Builder().scheme(scheme).authority(sourceId).encodedQuery(query).build()
    }

    fun isServerArtwork(uri: Uri): Boolean = uri.scheme.equals(SCHEME, ignoreCase = true) ||
        uri.scheme.equals(EMBEDDED_SCHEME, ignoreCase = true)

    fun parse(uri: Uri): ServerArtworkReference? {
        if (!isServerArtwork(uri) || !uri.isHierarchical || !uri.path.isNullOrEmpty() || uri.fragment != null) return null
        val sourceId = uri.host?.takeIf { it.isNotBlank() && it.length <= 2048 } ?: return null
        if (uri.encodedAuthority != sourceId) return null
        val embedded = uri.scheme.equals(EMBEDDED_SCHEME, ignoreCase = true)
        val names = if (embedded) embeddedFields else serverFields
        // Every required field is read below. With exactly that many slots there is no
        // room for duplicate or unknown keys. Keep platform handling for extra separators.
        val query = uri.encodedQuery ?: return null
        if (query.count { it == '&' } != names.size - 1 &&
            (uri.queryParameterNames != names || names.any { uri.getQueryParameters(it).size != 1 })
        ) return null
        val scope = uri.getQueryParameter("scope")?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            ?: return null
        fun generation(name: String): Long? = uri.getQueryParameter(name)?.toLongOrNull()?.takeIf { it >= 0 }
        val artwork = validArtworkId(uri.getQueryParameter("artwork"), embedded) ?: return null
        val sizeText = if (embedded) uri.getQueryParameter("size") ?: return null else ""
        val size = sizeText.takeIf(String::isNotEmpty)?.toLongOrNull()?.takeIf { it > 0 }
        if (sizeText.isNotEmpty() && size == null) return null
        return ServerArtworkReference(sourceId, scope, generation("sourceGeneration") ?: return null,
            generation("credentialGeneration") ?: return null, artwork, generation("inventoryGeneration") ?: return null,
            size, embedded)
    }

    private fun validArtworkId(value: String?, embedded: Boolean): String? {
        if (value.isNullOrBlank() || value.length > (if (embedded) 16_384 else 2_048) || value.any(Char::isISOControl)) return null
        if (embedded && NetworkPathPolicy.validateRelativePath(value) != value) return null
        return value
    }
}
