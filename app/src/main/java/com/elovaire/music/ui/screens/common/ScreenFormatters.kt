package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.data.lyrics.LyricsLine
import elovaire.music.droidbeauty.app.data.playback.PlaybackUiState
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import java.text.DecimalFormatSymbols
import java.time.DateTimeException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.roundToLong

internal fun recentlyAddedAlbumsFor(
    libraryState: LibraryUiState,
    limit: Int? = null,
    nowSeconds: Long = System.currentTimeMillis() / 1_000L,
): List<Album> {
    return recentAlbumEntries(libraryState.albums, nowSeconds, limit).map(RecentAlbum::album)
}

internal fun recentAlbumEntries(
    albums: List<Album>,
    nowSeconds: Long,
    limit: Int? = null,
): List<RecentAlbum> {
    val cutoffSeconds = nowSeconds - RECENTLY_ADDED_WINDOW_SECONDS
    if (limit == null || limit >= albums.size) {
        return albums.mapNotNull { album ->
            val timestamp = album.songs.maxOfOrNull(Song::recentLibraryTimestampSeconds)
                ?: return@mapNotNull null
            if (timestamp > 0L && timestamp >= cutoffSeconds) RecentAlbum(album, timestamp) else null
        }.sortedByDescending(RecentAlbum::timestampSeconds)
    }
    if (limit <= 0) return emptyList()

    val bestAlbums = ArrayList<RecentAlbum>(limit)
    for (album in albums) {
        val timestamp = album.songs.maxOfOrNull(Song::recentLibraryTimestampSeconds) ?: continue
        if (timestamp <= 0L || timestamp < cutoffSeconds) continue
        var index = 0
        while (index < bestAlbums.size && timestamp <= bestAlbums[index].timestampSeconds) index++
        if (index < limit) {
            bestAlbums.add(index, RecentAlbum(album, timestamp))
            if (bestAlbums.size > limit) bestAlbums.removeAt(limit)
        }
    }
    return bestAlbums
}

internal data class RecentAlbum(val album: Album, val timestampSeconds: Long) {
    val expiryMs: Long
        get() = (timestampSeconds.coerceAtMost(Long.MAX_VALUE / 1_000L - RECENTLY_ADDED_WINDOW_SECONDS - 1L) +
            RECENTLY_ADDED_WINDOW_SECONDS + 1L) * 1_000L
}

private fun Song.recentLibraryTimestampSeconds(): Long {
    return dateAddedSeconds.takeIf { it > 0L } ?: dateModifiedSeconds ?: 0L
}

private const val RECENTLY_ADDED_WINDOW_SECONDS = 14L * 24L * 60L * 60L

internal fun recentAlbumsFor(
    albumsById: Map<Long, Album>,
    playbackState: PlaybackUiState,
): List<Album> {
    return playbackState.recentAlbumIds.asSequence()
        .mapNotNull(albumsById::get)
        .take(HOME_RECENT_ALBUM_LIMIT)
        .toList()
}

internal fun recentSongsFor(
    recentSongIds: List<Long>,
    songsById: Map<Long, Song>,
): List<Song> = recentSongIds.asSequence()
    .mapNotNull(songsById::get)
    .filter { it.mediaKind == AudioMediaKind.Music }
    .take(HOME_RECENT_SONG_LIMIT)
    .toList()

internal fun rankedFavoriteAlbums(
    albums: List<Album>,
    songPlayCounts: Map<Long, Int>,
): List<Album> {
    if (songPlayCounts.isEmpty()) return emptyList()
    val comparator = compareByDescending<RankedFavoriteAlbum> { it.playCount }
        .thenBy { it.artistKey }
        .thenBy { it.titleKey }
        .thenBy { it.index }
    val bestAlbums = PriorityQueue(HOME_FAVORITE_ALBUM_LIMIT, comparator.reversed())
    val bestAlbumsById = HashMap<Long, RankedFavoriteAlbum>(HOME_FAVORITE_ALBUM_LIMIT)
    albums.forEachIndexed { index, album ->
        val playCount = album.songs.sumOf { (songPlayCounts[it.id] ?: 0).toLong() }
        if (playCount <= 0) return@forEachIndexed
        val existing = bestAlbumsById[album.id]
        val worst = if (existing == null && bestAlbums.size == HOME_FAVORITE_ALBUM_LIMIT) {
            requireNotNull(bestAlbums.peek())
        } else {
            null
        }
        if (existing != null && playCount < existing.playCount) return@forEachIndexed
        if (worst != null && playCount < worst.playCount) return@forEachIndexed
        val candidate = RankedFavoriteAlbum(
            album = album,
            playCount = playCount,
            artistKey = album.artist.lowercase(),
            titleKey = album.title.lowercase(),
            index = index,
        )
        if (existing != null) {
            if (comparator.compare(candidate, existing) >= 0) return@forEachIndexed
            bestAlbums.remove(existing)
        } else if (bestAlbums.size == HOME_FAVORITE_ALBUM_LIMIT) {
            val currentWorst = requireNotNull(bestAlbums.peek())
            if (comparator.compare(candidate, currentWorst) >= 0) return@forEachIndexed
            bestAlbums.poll()
            bestAlbumsById.remove(currentWorst.album.id)
        }
        bestAlbumsById[album.id] = candidate
        bestAlbums += candidate
    }

    return bestAlbums.sortedWith(comparator).map { it.album }
}

internal fun favoriteAlbumsFor(
    ranked: List<Album>,
    recentAlbums: List<Album>,
    recentlyAddedAlbums: List<Album>,
): List<Album> {
    if (ranked.size == HOME_FAVORITE_ALBUM_LIMIT) return ranked
    return (ranked.asSequence() + recentAlbums.asSequence() + recentlyAddedAlbums.asSequence())
        .distinctBy(Album::id)
        .take(HOME_FAVORITE_ALBUM_LIMIT)
        .toList()
}

private data class RankedFavoriteAlbum(
    val album: Album,
    val playCount: Long,
    val artistKey: String,
    val titleKey: String,
    val index: Int,
)

private const val HOME_FAVORITE_ALBUM_LIMIT = 6
private const val HOME_RECENT_ALBUM_LIMIT = 6
private const val HOME_RECENT_SONG_LIMIT = 5

internal fun distinctMusicArtistCount(songs: List<Song>): Int {
    val artists = HashSet<String>()
    songs.forEach { song ->
        artists += song.albumArtist?.takeIf { it.isNotBlank() }
            ?: song.artist.ifBlank { "Unknown Artist" }
    }
    return artists.size
}

internal fun distinctMusicGenreCount(songs: List<Song>): Int {
    val genres = HashSet<String>()
    songs.forEach { song -> genres += song.genre.ifBlank { "Unknown Genre" } }
    return genres.size
}

internal data class AlbumCollectionSortEntry(
    val album: Album,
    val artistKey: String = album.artist.lowercase(),
    val titleKey: String = album.title.lowercase(),
    val releaseYear: Int? = album.songs.firstNotNullOfOrNull { it.releaseYear?.takeIf { year -> year > 0 } },
    val dateAddedSeconds: Long = album.songs.maxOfOrNull { it.dateAddedSeconds.coerceAtLeast(0L) } ?: 0L,
)

internal fun albumCollectionSortEntries(albums: List<Album>): List<AlbumCollectionSortEntry> =
    albums.map(::AlbumCollectionSortEntry)

internal fun artistAlbumsFor(albums: List<Album>, artist: String): List<Album> =
    albums.mapNotNull { album ->
        if (album.artist.equals(artist, ignoreCase = true)) album to album.title.lowercase() else null
    }.sortedBy { it.second }.map { it.first }

internal fun sortAlbumCollection(
    entries: List<AlbumCollectionSortEntry>,
    sortMode: AlbumSortMode,
): List<Album> = sortedAlbumEntries(entries, sortMode).map(AlbumCollectionSortEntry::album)

internal fun sortedAlbumEntries(
    entries: List<AlbumCollectionSortEntry>,
    sortMode: AlbumSortMode,
): List<AlbumCollectionSortEntry> = when (sortMode) {
    AlbumSortMode.Artist -> entries.sortedWith(
        compareBy<AlbumCollectionSortEntry> { it.artistKey }.thenBy { it.titleKey },
    )
    AlbumSortMode.Album -> entries.sortedWith(
        compareBy<AlbumCollectionSortEntry> { it.titleKey }.thenBy { it.artistKey },
    )
    AlbumSortMode.ReleaseYear -> entries.sortedWith(
        compareBy<AlbumCollectionSortEntry> { it.releaseYear == null }
            .thenByDescending { it.releaseYear }
            .thenBy { it.titleKey }
            .thenBy { it.artistKey }
            .thenBy { it.album.id },
    )
    AlbumSortMode.DateAdded -> entries.sortedWith(
        compareBy<AlbumCollectionSortEntry> { it.dateAddedSeconds <= 0L }
            .thenByDescending { it.dateAddedSeconds }
            .thenBy { it.titleKey }
            .thenBy { it.artistKey }
            .thenBy { it.album.id },
    )
}

internal sealed interface AlbumCollectionDisplayItem {
    data class MonthHeader(val month: YearMonth) : AlbumCollectionDisplayItem
    data class AlbumItem(val album: Album, val revealIndex: Int) : AlbumCollectionDisplayItem
}

internal fun albumCollectionDisplayItems(
    entries: List<AlbumCollectionSortEntry>,
    sortMode: AlbumSortMode,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<AlbumCollectionDisplayItem> = buildList(entries.size + 12) {
    var previousMonth: YearMonth? = null
    entries.forEachIndexed { index, entry ->
        val album = entry.album
        val month = if (sortMode == AlbumSortMode.DateAdded && entry.dateAddedSeconds > 0L) {
            try {
                YearMonth.from(Instant.ofEpochSecond(entry.dateAddedSeconds).atZone(zoneId))
            } catch (_: DateTimeException) {
                null
            }
        } else null
        if (month != null && month != previousMonth) add(AlbumCollectionDisplayItem.MonthHeader(month))
        add(AlbumCollectionDisplayItem.AlbumItem(album, index))
        previousMonth = month
    }
}

internal data class SongCollectionSortEntry(
    val song: Song,
    val titleKey: String = song.title.lowercase(),
    val artistKey: String,
    val albumKey: String,
)

internal fun songCollectionSortEntries(songs: List<Song>): List<SongCollectionSortEntry> {
    val keys = HashMap<String, String>()
    fun key(value: String) = keys.getOrPut(value) { value.lowercase() }
    return songs.map { song ->
        SongCollectionSortEntry(
            song = song,
            artistKey = key(song.albumArtist?.takeIf(String::isNotBlank) ?: song.artist),
            albumKey = key(song.album),
        )
    }
}

internal fun sortSongCollection(
    entries: List<SongCollectionSortEntry>,
    sortMode: SongSortMode,
): List<Song> = when (sortMode) {
    SongSortMode.Title -> entries.sortedWith(
        compareBy<SongCollectionSortEntry> { it.titleKey }.thenBy { it.artistKey }.thenBy { it.albumKey },
    )
    SongSortMode.Artist -> entries.sortedWith(
        compareBy<SongCollectionSortEntry> { it.artistKey }.thenBy { it.titleKey }.thenBy { it.albumKey },
    )
    SongSortMode.Album -> entries.sortedWith(
        compareBy<SongCollectionSortEntry> { it.albumKey }.thenBy { it.titleKey }.thenBy { it.artistKey },
    )
}.map(SongCollectionSortEntry::song)

internal fun artistEntriesFor(songs: List<Song>): List<ArtistEntry> {
    data class ArtistCounts(
        val albumIds: MutableSet<Long> = HashSet(),
        var artUri: android.net.Uri? = null,
        val artworkCandidates: MutableSet<android.net.Uri> = linkedSetOf(),
        var songCount: Int = 0,
    )

    val countsByArtist = linkedMapOf<String, ArtistCounts>()
    songs.forEach { song ->
        val counts = countsByArtist.getOrPut(song.libraryArtistName(), ::ArtistCounts)
        if (counts.artUri == null) counts.artUri = song.artUri
        song.artUri?.let(counts.artworkCandidates::add)
        counts.albumIds += song.albumId
        counts.songCount++
    }
    return countsByArtist.map { (name, counts) ->
        ArtistEntry(
            name = name,
            artUri = counts.artUri,
            albumCount = counts.albumIds.size,
            songCount = counts.songCount,
            artworkCandidates = counts.artworkCandidates.toList(),
        ) to name.lowercase()
    }.sortedBy { it.second }.map { it.first }
}

internal fun genreEntriesFor(songs: List<Song>): List<GenreEntry> {
    val albumIdsByGenre = linkedMapOf<String, MutableSet<Long>>()
    songs.forEach { song ->
        val genre = song.genre.ifBlank { "Unknown Genre" }
        albumIdsByGenre.getOrPut(genre, ::HashSet).add(song.albumId)
    }
    return albumIdsByGenre.map { (name, albumIds) ->
        GenreEntry(name = name, albumCount = albumIds.size) to name.lowercase()
    }.sortedBy { it.second }.map { it.first }
}

internal fun lyricsSeekPositionMs(
    lines: List<LyricsLine>,
    index: Int,
    isSynced: Boolean,
): Long? {
    if (lines.isEmpty() || index !in lines.indices) return null

    if (isSynced) {
        return lines[index].startTimeMs
            ?.coerceAtLeast(0L)
    }

    return null
}

internal fun shouldPageLyricsToActiveLine(
    activePosition: Int,
    visibleCount: Int,
): Boolean = activePosition > 0 && visibleCount - 1 - activePosition <= 4

internal fun fractionToDurationPosition(
    fraction: Float,
    durationMs: Long,
): Long {
    if (durationMs <= 0L) return 0L
    val normalizedFraction = fraction.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    return (durationMs.toDouble() * normalizedFraction.toDouble())
        .roundToLong()
        .coerceIn(0L, durationMs)
}

internal fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "--:--"
    return formatTimestamp(durationMs)
}

internal fun formatPlaybackPosition(positionMs: Long): String {
    if (positionMs <= 0L) return "00:00"
    return formatTimestamp(positionMs)
}

private fun formatTimestamp(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val locale = Locale.getDefault(Locale.Category.FORMAT)
    val cached = timestampDigits
    val zero = if (cached != null && cached.first == locale) cached.second else {
        DecimalFormatSymbols.getInstance(locale).zeroDigit.also { timestampDigits = locale to it }
    }
    return buildString(16) {
        fun appendNumber(value: Long, padded: Boolean = false) {
            if (padded && value < 10L) append(zero)
            value.toString().forEach { digit -> append((zero.code + digit.code - '0'.code).toChar()) }
        }
        if (hours > 0L) {
            appendNumber(hours)
            append(':')
            appendNumber((totalSeconds % 3600) / 60, padded = true)
        } else {
            appendNumber(minutes)
        }
        append(':')
        appendNumber(seconds, padded = true)
    }
}

@Volatile
private var timestampDigits: Pair<Locale, Char>? = null
