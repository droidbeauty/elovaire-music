package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers

/** Server-native IDs are opaque and only meaningful within this source and account. */
internal data class RemoteMusicTrack(
    val id: String,
    val albumId: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val trackNumber: Int,
    val artworkId: String?,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val discNumber: Int? = null,
    val audioFormat: String? = null,
    val albumArtist: String? = null,
)

internal data class RemotePlaylistSummary(val id: String, val name: String, val songCount: Int)
internal data class RemotePlaylistEntry(val itemId: String, val isAudio: Boolean, val title: String? = null)
internal data class RemotePlaylist(val summary: RemotePlaylistSummary, val entries: List<RemotePlaylistEntry>)

internal interface RemoteMusicSource : java.io.Closeable {
    fun probe()
    /** A successful walk supplies observations, not proof of deletion without a server snapshot. */
    suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit)
    suspend fun playlists(): List<RemotePlaylistSummary> = throw IOException("Server playlists are unavailable")
    suspend fun playlist(id: String): RemotePlaylist = throw IOException("Server playlists are unavailable")
    fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision? = null,
        purpose: NetworkReadPurpose = NetworkReadPurpose.Playback): ServerOriginalRead
    fun artwork(itemId: String, size: Int): ByteArray = throw IOException("Server artwork is unavailable")
    override fun close() = Unit
}

internal fun remoteMusicSource(source: NetworkLibrarySource, credentials: NetworkCredentials): RemoteMusicSource = when (source.protocol) {
    NetworkLibraryProtocol.OpenSubsonic -> {
        val client = OpenSubsonicClient(source.server, credentials.username, credentials.password, apiKey = credentials.apiKey)
        var handedOff = false
        Closeable { if (!handedOff) client.close() }.use {
            if (credentials.apiKey != null && (source.username.isBlank() || client.apiKeyAccount() != source.username)) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "OpenSubsonic account does not match the configured source")
            }
            OpenSubsonicMusicSource(client).also { handedOff = true }
        }
    }
    NetworkLibraryProtocol.Jellyfin -> {
        val client = JellyfinClient(source.server, source.id)
        var handedOff = false
        Closeable { if (!handedOff) client.close() }.use {
            JellyfinMusicSource(client, client.authenticate(credentials.username, credentials.password), source.serverLibraryId)
                .also { handedOff = true }
        }
    }
    else -> throw IOException("Structured music library is unavailable for this source")
}

internal class OpenSubsonicMusicSource(private val client: OpenSubsonicClient) : RemoteMusicSource {
    override fun probe() = client.ping()
    override fun artwork(itemId: String, size: Int) = client.artwork(itemId, size)
    override fun close() = client.close()
    override suspend fun playlists(): List<RemotePlaylistSummary> =
        runInterruptibleNetworkWork(Dispatchers.IO) { client.playlists() }
    override suspend fun playlist(id: String): RemotePlaylist =
        runInterruptibleNetworkWork(Dispatchers.IO) { client.playlist(id) }
    suspend fun trackPage(offset: Int): List<OpenSubsonicTrack> =
        runInterruptibleNetworkWork(Dispatchers.IO) { client.allTracks(offset, PAGE_SIZE) }

    override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) {
        val trackIds = HashSet<String>()
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = trackPage(offset)
            val tracks = page.mapNotNull { track ->
                if (!trackIds.add(track.id) || trackIds.size > MAX_TRACKS) throw IOException("OpenSubsonic track listing changed or exceeded its limit")
                if (track.isVideo) return@mapNotNull null
                track.toRemoteMusicTrack()
            }
            if (tracks.isNotEmpty()) visit(tracks)
            if (page.isEmpty()) return
            offset = Math.addExact(offset, page.size)
        }
    }

    override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose) =
        client.openOriginal(itemId, position, length, expected, download = purpose == NetworkReadPurpose.Download)
}

internal fun OpenSubsonicTrack.toRemoteMusicTrack() = RemoteMusicTrack(
    id, albumId, title, artist.orEmpty(), album.orEmpty(), durationMs ?: 0L, trackNumber ?: 0, coverArtId,
    releaseYear, genre, discNumber, audioFormat, albumArtist,
)

internal class JellyfinMusicSource(
    private val client: JellyfinClient,
    private val session: JellyfinSession,
    private val selectedLibraryId: String? = null,
) : RemoteMusicSource {
    override fun probe() { selectedLibraries() }
    override fun artwork(itemId: String, size: Int) = client.artwork(session, itemId, size)
    override fun close() = client.close()
    suspend fun libraries(): List<JellyfinLibrary> =
        runInterruptibleNetworkWork(Dispatchers.IO) { selectedLibraries().sortedBy { it.id } }
    suspend fun trackPage(libraryId: String, offset: Int): JellyfinPage =
        runInterruptibleNetworkWork(Dispatchers.IO) { client.listTracks(session, offset, PAGE_SIZE, libraryId) }

    override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) {
        val selected = libraries()
        val allIds = HashSet<String>()
        for (library in selected) {
            val libraryIds = HashSet<String>()
            var offset = 0
            var total: Int? = null
            do {
                currentCoroutineContext().ensureActive()
                val page = trackPage(library.id, offset)
                if (page.totalCount > MAX_TRACKS || (total != null && page.totalCount != total)) {
                    throw IOException("Jellyfin listing changed or exceeded its limit")
                }
                total = page.totalCount
                if (page.items.isEmpty() && offset < page.totalCount) throw IOException("Jellyfin listing ended early")
                val tracks = page.items.mapNotNull { track ->
                    if (!libraryIds.add(track.id)) throw IOException("Jellyfin listing changed during pagination")
                    if (!allIds.add(track.id)) return@mapNotNull null
                    if (allIds.size > MAX_TRACKS) throw IOException("Jellyfin listing exceeded its limit")
                    track.toRemoteMusicTrack()
                }
                if (tracks.isNotEmpty()) visit(tracks)
                offset = Math.addExact(offset, page.items.size)
                if (offset > page.totalCount) throw IOException("Invalid Jellyfin listing count")
            } while (offset < page.totalCount)
        }
    }

    override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose) =
        client.openOriginal(session, itemId, position, length, expected, download = purpose == NetworkReadPurpose.Download)

    private fun selectedLibraries(): List<JellyfinLibrary> {
        val libraries = client.musicLibraries(session)
        if (selectedLibraryId == null) return libraries
        return libraries.filter { it.id == selectedLibraryId }.ifEmpty {
            throw IOException("Selected Jellyfin music library is unavailable")
        }
    }
}

internal fun JellyfinTrack.toRemoteMusicTrack() = RemoteMusicTrack(
    id, albumId, title, artists.joinToString(", "), album.orEmpty(), durationMs ?: 0L, trackNumber ?: 0, artworkId,
    releaseYear, genre, discNumber, audioFormat, albumArtist,
)

private const val PAGE_SIZE = 200
private const val MAX_TRACKS = 100_000
