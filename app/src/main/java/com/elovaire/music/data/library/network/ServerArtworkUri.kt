package elovaire.music.droidbeauty.app.data.library.network

import android.net.Uri

internal data class ServerArtworkReference(
    val sourceId: String,
    val sourceScope: String,
    val sourceGeneration: Long,
    val credentialGeneration: Long,
    val artworkId: String,
    val inventoryGeneration: Long,
)

/** Opaque account-scoped artwork identity; never contains a server URL or credentials. */
internal object ServerArtworkUri {
    private const val SCHEME = "elovaire-server-art"

    fun create(source: NetworkLibrarySource, sourceGeneration: Long, credentialGeneration: Long,
        artworkId: String, inventoryGeneration: Long): Uri = Uri.Builder().scheme(SCHEME).authority(source.id)
        .appendQueryParameter("scope", OfflineMediaIdentity.sourceScope(source))
        .appendQueryParameter("sourceGeneration", sourceGeneration.toString())
        .appendQueryParameter("credentialGeneration", credentialGeneration.toString())
        .appendQueryParameter("artwork", artworkId)
        .appendQueryParameter("inventoryGeneration", inventoryGeneration.toString()).build()

    fun isServerArtwork(uri: Uri): Boolean = uri.scheme.equals(SCHEME, ignoreCase = true)

    fun parse(uri: Uri): ServerArtworkReference? {
        if (!isServerArtwork(uri) || !uri.isHierarchical || !uri.path.isNullOrEmpty() || uri.fragment != null) return null
        val sourceId = uri.host?.takeIf { it.isNotBlank() && it.length <= 2048 } ?: return null
        if (uri.encodedAuthority != sourceId) return null
        val names = setOf("scope", "sourceGeneration", "credentialGeneration", "artwork", "inventoryGeneration")
        if (uri.queryParameterNames != names || names.any { uri.getQueryParameters(it).size != 1 }) return null
        val scope = uri.getQueryParameter("scope")?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            ?: return null
        fun generation(name: String): Long? = uri.getQueryParameter(name)?.toLongOrNull()?.takeIf { it >= 0 }
        val artwork = uri.getQueryParameter("artwork")?.takeIf { it.isNotBlank() && it.length <= 2048 && it.none(Char::isISOControl) }
            ?: return null
        return ServerArtworkReference(sourceId, scope, generation("sourceGeneration") ?: return null,
            generation("credentialGeneration") ?: return null, artwork, generation("inventoryGeneration") ?: return null)
    }
}
