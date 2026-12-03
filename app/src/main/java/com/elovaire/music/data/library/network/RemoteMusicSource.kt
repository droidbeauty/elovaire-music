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

internal interface RemoteMusicSource : java.io.Closeable {
    fun probe()
    /** A successful walk supplies observations, not proof of deletion without a server snapshot. */
    suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit)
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
    override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) {
        val trackIds = HashSet<String>()
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = runInterruptibleNetworkWork(Dispatchers.IO) { client.allTracks(offset, PAGE_SIZE) }
            val tracks = page.mapNotNull { track ->
                if (!trackIds.add(track.id) || trackIds.size > MAX_TRACKS) throw IOException("OpenSubsonic track listing changed or exceeded its limit")
                if (track.isVideo) return@mapNotNull null
                RemoteMusicTrack(track.id, track.albumId, track.title, track.artist.orEmpty(),
                    track.album.orEmpty(), track.durationMs ?: 0L, track.trackNumber ?: 0, track.coverArtId,
                    track.releaseYear, track.genre, track.discNumber, track.audioFormat, track.albumArtist)
            }
            if (tracks.isNotEmpty()) visit(tracks)
            if (page.size < PAGE_SIZE) return
            offset = Math.addExact(offset, page.size)
        }
    }

    override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose) =
        client.openOriginal(itemId, position, length, expected, download = purpose == NetworkReadPurpose.Download)
}

internal class JellyfinMusicSource(
    private val client: JellyfinClient,
    private val session: JellyfinSession,
    private val selectedLibraryId: String? = null,
) : RemoteMusicSource {
    override fun probe() { client.musicLibraries(session) }
    override fun artwork(itemId: String, size: Int) = client.artwork(session, itemId, size)
    override fun close() = client.close()
    override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) {
        val libraries = runInterruptibleNetworkWork(Dispatchers.IO) { client.musicLibraries(session) }
        val selected = if (selectedLibraryId == null) libraries else libraries.filter { it.id == selectedLibraryId }
        if (selectedLibraryId != null && selected.isEmpty()) throw IOException("Selected Jellyfin music library is unavailable")
        val allIds = HashSet<String>()
        for (library in selected) {
            val libraryIds = HashSet<String>()
            var offset = 0
            var total: Int? = null
            do {
                currentCoroutineContext().ensureActive()
                val page = runInterruptibleNetworkWork(Dispatchers.IO) { client.listTracks(session, offset, PAGE_SIZE, library.id) }
                if (page.totalCount > MAX_TRACKS || (total != null && page.totalCount != total)) {
                    throw IOException("Jellyfin listing changed or exceeded its limit")
                }
                total = page.totalCount
                if (page.items.isEmpty() && offset < page.totalCount) throw IOException("Jellyfin listing ended early")
                val tracks = page.items.mapNotNull { track ->
                    if (!libraryIds.add(track.id)) throw IOException("Jellyfin listing changed during pagination")
                    if (!allIds.add(track.id)) return@mapNotNull null
                    if (allIds.size > MAX_TRACKS) throw IOException("Jellyfin listing exceeded its limit")
                    RemoteMusicTrack(track.id, track.albumId, track.title, track.artists.joinToString(", "),
                        track.album.orEmpty(), track.durationMs ?: 0L, track.trackNumber ?: 0, track.artworkId,
                        track.releaseYear, track.genre, track.discNumber, track.audioFormat, track.albumArtist)
                }
                if (tracks.isNotEmpty()) visit(tracks)
                offset = Math.addExact(offset, page.items.size)
                if (offset > page.totalCount) throw IOException("Invalid Jellyfin listing count")
            } while (offset < page.totalCount)
        }
    }

    override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose) =
        client.openOriginal(session, itemId, position, length, expected, download = purpose == NetworkReadPurpose.Download)
}

private const val PAGE_SIZE = 200
private const val MAX_TRACKS = 100_000
