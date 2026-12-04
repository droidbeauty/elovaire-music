package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Queries accessible music libraries without saving provisional credentials or tokens. */
internal class JellyfinLibrarySelector(
    private val registry: NetworkFileSystemRegistry,
    private val clientFactory: (String, String) -> JellyfinClient = { server, id -> JellyfinClient(server, id) },
) {
    suspend fun libraries(sourceId: String, server: String, username: String, password: String): List<JellyfinLibrary> =
        withContext(Dispatchers.IO) {
            if (sourceId.isBlank() || username.isBlank()) throw IOException("Jellyfin account is unavailable")
            val existing = registry.source(sourceId)
            val sourceGeneration = registry.sourceGeneration(sourceId)
            val credentialGeneration = existing?.let(registry::credentialGeneration)
            val networkGeneration = registry.networkGeneration()
            val effectivePassword = if (password.isNotEmpty()) password else {
                val saved = existing?.takeIf { it.protocol == NetworkLibraryProtocol.Jellyfin &&
                    it.server == server && it.username == username } ?: throw IOException("Jellyfin credentials are unavailable")
                registry.credentials(saved)?.password?.takeIf(String::isNotEmpty)
                    ?: throw IOException("Jellyfin credentials are unavailable")
            }
            fun requireCurrent() {
                if (registry.source(sourceId) != existing || registry.sourceGeneration(sourceId) != sourceGeneration ||
                    (existing != null && registry.credentialGeneration(existing) != credentialGeneration) ||
                    registry.networkGeneration() != networkGeneration) throw NetworkScanSupersededException()
            }
            registry.requireListingAccess()
            registry.withServerListingPermit {
                requireCurrent()
                val libraries = clientFactory(server, sourceId).use { client ->
                    runInterruptibleNetworkWork(Dispatchers.IO) {
                        client.musicLibraries(client.authenticate(username, effectivePassword))
                    }
                }
                registry.requireListingAccess()
                requireCurrent()
                libraries
            }
        }
}
