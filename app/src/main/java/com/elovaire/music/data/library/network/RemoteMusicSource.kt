package elovaire.music.droidbeauty.app.data.library.network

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
)

internal interface RemoteMusicSource {
    /** A successful walk supplies observations, not proof of deletion without a server snapshot. */
    suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit)
    fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision? = null): ServerOriginalRead
}

internal fun remoteMusicSource(source: NetworkLibrarySource, credentials: NetworkCredentials): RemoteMusicSource = when (source.protocol) {
    NetworkLibraryProtocol.OpenSubsonic -> OpenSubsonicMusicSource(
        OpenSubsonicClient(source.server, credentials.username, credentials.password),
    )
    NetworkLibraryProtocol.Jellyfin -> {
        val client = JellyfinClient(source.server, source.id)
        JellyfinMusicSource(client, client.authenticate(credentials.username, credentials.password))
    }
    else -> throw IOException("Structured music library is unavailable for this source")
}

internal class OpenSubsonicMusicSource(private val client: OpenSubsonicClient) : RemoteMusicSource {
    override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) {
        val albumIds = HashSet<String>()
        val trackIds = HashSet<String>()
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val albums = runInterruptibleNetworkWork(Dispatchers.IO) { client.albums(offset, PAGE_SIZE) }
            for (album in albums) {
                currentCoroutineContext().ensureActive()
                if (!albumIds.add(album.id) || albumIds.size > MAX_ALBUMS) throw IOException("OpenSubsonic album listing changed or exceeded its limit")
                val tracks = runInterruptibleNetworkWork(Dispatchers.IO) { client.tracks(album.id) }.map { track ->
                    if (!trackIds.add(track.id) || trackIds.size > MAX_TRACKS) throw IOException("OpenSubsonic track listing changed or exceeded its limit")
                    RemoteMusicTrack(track.id, album.id, track.title, track.artist.orEmpty(),
                        track.album ?: album.name, track.durationMs ?: 0L, track.trackNumber ?: 0, track.coverArtId)
                }
                if (tracks.isNotEmpty()) visit(tracks)
            }
            if (albums.size < PAGE_SIZE) return
            offset = Math.addExact(offset, albums.size)
        }
    }

    override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?) =
        client.openOriginal(itemId, position, length, expected)
}

internal class JellyfinMusicSource(
    private val client: JellyfinClient,
    private val session: JellyfinSession,
) : RemoteMusicSource {
    override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) {
        val ids = HashSet<String>()
        var offset = 0
        var total: Int? = null
        do {
            currentCoroutineContext().ensureActive()
            val page = runInterruptibleNetworkWork(Dispatchers.IO) { client.listTracks(session, offset, PAGE_SIZE) }
            if (page.totalCount > MAX_TRACKS || (total != null && page.totalCount != total)) {
                throw IOException("Jellyfin listing changed or exceeded its limit")
            }
            total = page.totalCount
            if (page.items.isEmpty() && offset < page.totalCount) throw IOException("Jellyfin listing ended early")
            val tracks = page.items.map { track ->
                if (!ids.add(track.id)) throw IOException("Jellyfin listing changed during pagination")
                RemoteMusicTrack(track.id, track.albumId, track.title, track.artists.joinToString(", "),
                    track.album.orEmpty(), track.durationMs ?: 0L, track.trackNumber ?: 0, track.albumId)
            }
            if (tracks.isNotEmpty()) visit(tracks)
            offset = Math.addExact(offset, page.items.size)
            if (offset > page.totalCount) throw IOException("Invalid Jellyfin listing count")
        } while (offset < page.totalCount)
    }

    override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?) =
        client.openOriginal(session, itemId, position, length, expected)
}

private const val PAGE_SIZE = 200
private const val MAX_ALBUMS = 100_000
private const val MAX_TRACKS = 100_000
