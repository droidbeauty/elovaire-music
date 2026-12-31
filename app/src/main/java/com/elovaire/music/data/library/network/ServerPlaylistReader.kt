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
        val items = resolveServerPlaylistItems(listing.source, playlist.entries, songs)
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

internal suspend fun resolveServerPlaylistItems(
    source: NetworkLibrarySource,
    entries: List<RemotePlaylistEntry>,
    songs: List<Song>,
): List<ServerPlaylistItem> {
    val scope = serverSongIdentityScope(source)
    val context = currentCoroutineContext()
    val requested = HashMap<String, Long>()
    val candidateIds = HashSet<Long>()
    for ((index, entry) in entries.withIndex()) {
        if (index % 256 == 0) context.ensureActive()
        if (!entry.isAudio || entry.itemId in requested) continue
        val id = NetworkSourceIdentity.songId(scope, "", "server-track:${entry.itemId}")
        requested[entry.itemId] = id
        candidateIds.add(id)
    }
    val resolved = HashMap<String, ServerPlaylistItem.Resolved>()
    for ((index, song) in songs.withIndex()) {
        if (requested.isEmpty()) break
        if (index % 256 == 0) context.ensureActive()
        // Numeric IDs only narrow the search. Check the source and opaque item ID even on a hit.
        if (song.id !in candidateIds || NetworkResourceUri.sourceId(song.uri) != source.id) continue
        val itemId = NetworkResourceUri.itemId(song.uri) ?: continue
        if (requested[itemId] != song.id) continue
        requested.remove(itemId)
        resolved[itemId] = ServerPlaylistItem.Resolved(song.id)
    }
    return entries.mapIndexed { index, entry ->
        if (index % 256 == 0) context.ensureActive()
        if (!entry.isAudio) ServerPlaylistItem.Unsupported(entry.itemId, entry.title)
        else resolved[entry.itemId] ?: ServerPlaylistItem.Unresolved(entry.itemId, entry.title)
    }
}
