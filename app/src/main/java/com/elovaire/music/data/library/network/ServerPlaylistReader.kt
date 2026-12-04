package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.settings.PlaylistStore
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ServerPlaylistListing(
    val source: NetworkLibrarySource,
    val sourceGeneration: Long,
    val credentialGeneration: Long,
    val networkGeneration: Long,
    val playlists: List<RemotePlaylistSummary>,
)

internal sealed interface ServerPlaylistItem {
    data class Resolved(val songId: Long) : ServerPlaylistItem
    data class Unresolved(val itemId: String, val title: String? = null) : ServerPlaylistItem
    data class Unsupported(val itemId: String, val title: String? = null) : ServerPlaylistItem
}

internal data class ServerPlaylistPreview(
    val listing: ServerPlaylistListing,
    val playlist: RemotePlaylistSummary,
    val items: List<ServerPlaylistItem>,
)

/** Reads native playlists without writing to the server or silently discarding entries. */
internal class ServerPlaylistReader(private val registry: NetworkFileSystemRegistry) {
    suspend fun list(sourceId: String): ServerPlaylistListing = withContext(Dispatchers.IO) {
        val source = registry.source(sourceId)?.takeIf { it.enabled && it.protocol == NetworkLibraryProtocol.OpenSubsonic }
            ?: throw IOException("Server playlists are unavailable")
        val sourceGeneration = registry.sourceGeneration(sourceId)
        val credentialGeneration = registry.credentialGeneration(source)
        val networkGeneration = registry.networkGeneration()
        val credentials = registry.credentials(source) ?: throw IOException("Network library credentials are unavailable")
        registry.requireListingAccess()
        registry.withServerListingPermit {
            val backend = registry.serverSourceBlocking(source, credentials)
            val playlists = backend.playlists()
            val listing = ServerPlaylistListing(source, sourceGeneration, credentialGeneration, networkGeneration, playlists)
            registry.requireListingAccess()
            requireCurrent(listing)
            listing
        }
    }

    suspend fun preview(listing: ServerPlaylistListing, playlistId: String, songs: List<Song>): ServerPlaylistPreview = withContext(Dispatchers.IO) {
        val summary = listing.playlists.singleOrNull { it.id == playlistId }
            ?: throw IOException("Server playlist is unavailable")
        requireCurrent(listing)
        val credentials = registry.credentials(listing.source) ?: throw IOException("Network library credentials are unavailable")
        registry.requireListingAccess()
        val playlist = registry.withServerListingPermit {
            val backend = registry.serverSourceBlocking(listing.source, credentials)
            backend.playlist(playlistId).also {
                registry.requireListingAccess()
                requireCurrent(listing)
            }
        }
        if (playlist.summary != summary) throw IOException("Server playlist changed")
        val source = listing.source
        val scope = serverSongIdentityScope(source)
        val context = currentCoroutineContext()
        val indexed = songs.asSequence().mapIndexedNotNull { index, song ->
                if (index % 256 == 0) context.ensureActive()
                if (NetworkResourceUri.sourceId(song.uri) != source.id) return@mapIndexedNotNull null
                val itemId = NetworkResourceUri.itemId(song.uri) ?: return@mapIndexedNotNull null
                if (song.id != NetworkSourceIdentity.songId(scope, "", "server-track:$itemId")) return@mapIndexedNotNull null
                itemId to song.id
            }.toMap()
        val items = playlist.entries.mapIndexed { index, entry ->
            if (index % 256 == 0) context.ensureActive()
            when {
                !entry.isAudio -> ServerPlaylistItem.Unsupported(entry.itemId, entry.title)
                indexed[entry.itemId] != null -> ServerPlaylistItem.Resolved(indexed.getValue(entry.itemId))
                else -> ServerPlaylistItem.Unresolved(entry.itemId, entry.title)
            }
        }
        requireCurrent(listing)
        ServerPlaylistPreview(listing, summary, items)
    }

    suspend fun import(preview: ServerPlaylistPreview, store: PlaylistStore): PlaylistMutationResult =
        OfflineItemCoordination.withSource(preview.listing.source.id) {
            requireCurrent(preview.listing)
            val songIds = preview.items.map { item ->
                (item as? ServerPlaylistItem.Resolved)?.songId
                    ?: throw IOException("Server playlist has unresolved or unsupported entries")
            }
            currentCoroutineContext().ensureActive()
            val write = store.importPlaylists(listOf(Playlist(id = 0L, name = preview.playlist.name, songIds = songIds)))
            withContext(NonCancellable) { write.await() }
        }

    private fun requireCurrent(listing: ServerPlaylistListing) {
        val source = listing.source
        if (!registry.isCurrent(source, listing.sourceGeneration) ||
            registry.credentialGeneration(source) != listing.credentialGeneration ||
            registry.networkGeneration() != listing.networkGeneration) throw NetworkScanSupersededException()
    }
}
