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
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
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
        val recent = ArrayList<RecentAlbum>()
        var ordered = true
        for (album in albums) {
            val timestamp = album.recentTimestampSeconds()
            if (timestamp <= 0L || timestamp < cutoffSeconds) continue
            if (ordered && recent.isNotEmpty() && recent.last().timestampSeconds < timestamp) ordered = false
            recent.add(RecentAlbum(album, timestamp))
        }
        if (!ordered) recent.sortWith { a, b -> b.timestampSeconds.compareTo(a.timestampSeconds) }
        return recent
    }
    if (limit <= 0) return emptyList()

    val bestAlbums = ArrayList<RecentAlbum>(limit)
    for (album in albums) {
        val timestamp = album.recentTimestampSeconds()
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

private fun Album.recentTimestampSeconds(): Long {
    var latest = 0L
    for (song in songs) {
        val added = song.dateAddedSeconds
        latest = maxOf(latest, if (added > 0L) added else song.dateModifiedSeconds ?: 0L)
    }
    return latest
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

internal data class MusicCounts(val songs: Int, val artists: Int, val genres: Int)

internal fun musicCounts(songs: List<Song>): MusicCounts {
    val artists = HashSet<String>()
    val genres = HashSet<String>()
    var total = 0
    var lastArtist: String? = null
    var lastGenre: String? = null
    for (song in songs) {
        if (song.mediaKind != AudioMediaKind.Music) continue
        total++
        val artist = song.albumArtist?.takeIf(String::isNotBlank) ?: song.artist.ifBlank { "Unknown Artist" }
        val genre = song.genre.ifBlank { "Unknown Genre" }
        if (artist != lastArtist) artists.add(artist)
        if (genre != lastGenre) genres.add(genre)
        lastArtist = artist
        lastGenre = genre
    }
    return MusicCounts(total, artists.size, genres.size)
}

internal fun selectedAlbumTracks(albums: List<Album>): List<Song> {
    if (albums.isEmpty()) return emptyList()
    val count = albums.sumOf { it.songs.size }
    val tracks = ArrayList<Song>(count)
    var ids: HashSet<Long>? = null
    for (album in albums) {
        for (song in album.songs) {
            // Increasing IDs are already unique. Materialize membership only at the first inversion.
            if (ids == null && tracks.isNotEmpty() && song.id <= tracks.last().id) {
                ids = tracks.mapTo(HashSet(count + count / 3 + 1), Song::id)
            }
            if (ids == null || ids.add(song.id)) tracks.add(song)
        }
    }
    return tracks
}

private fun <T> List<T>.sortedIfNeeded(order: Comparator<T>): List<T> {
    if (size < 2) return this
    val iterator = iterator()
    var previous = iterator.next()
    while (iterator.hasNext()) {
        val next = iterator.next()
        if (order.compare(previous, next) > 0) return sortedWith(order)
        previous = next
    }
    return this
}

internal data class AlbumCollectionSortEntry(
    val album: Album,
    val artistKey: String = album.artist.lowercase(),
    val titleKey: String = album.title.lowercase(),
    val releaseYear: Int? = album.songs.firstNotNullOfOrNull { it.releaseYear?.takeIf { year -> year > 0 } },
    val dateAddedSeconds: Long = album.songs.maxOfOrNull { it.dateAddedSeconds.coerceAtLeast(0L) } ?: 0L,
)

internal fun albumCollectionSortEntries(albums: List<Album>): List<AlbumCollectionSortEntry> {
    val artists = HashMap<String, String>()
    return albums.map { album ->
        var year: Int? = null
        var latest = 0L
        for (song in album.songs) {
            if (year == null) year = song.releaseYear?.takeIf { it > 0 }
            latest = maxOf(latest, song.dateAddedSeconds)
        }
        AlbumCollectionSortEntry(
            album = album,
            artistKey = artists.getOrPut(album.artist) { album.artist.lowercase() },
            releaseYear = year,
            dateAddedSeconds = latest,
        )
    }
}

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
    AlbumSortMode.Artist -> entries.sortedIfNeeded(
        compareBy<AlbumCollectionSortEntry> { it.artistKey }.thenBy { it.titleKey },
    )
    AlbumSortMode.Album -> entries.sortedIfNeeded(
        compareBy<AlbumCollectionSortEntry> { it.titleKey }.thenBy { it.artistKey },
    )
    AlbumSortMode.ReleaseYear -> entries.sortedIfNeeded(
        compareBy<AlbumCollectionSortEntry> { it.releaseYear == null }
            .thenByDescending { it.releaseYear }
            .thenBy { it.titleKey }
            .thenBy { it.artistKey }
            .thenBy { it.album.id },
    )
    AlbumSortMode.DateAdded -> entries.sortedIfNeeded { a, b ->
        var order = b.dateAddedSeconds.compareTo(a.dateAddedSeconds)
        if (order == 0) order = a.titleKey.compareTo(b.titleKey)
        if (order == 0) order = a.artistKey.compareTo(b.artistKey)
        if (order == 0) order = a.album.id.compareTo(b.album.id)
        order
    }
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
    var previousTimestamp = 0L
    var monthInterior = LongRange.EMPTY
    entries.forEachIndexed { index, entry ->
        val album = entry.album
        val timestamp = entry.dateAddedSeconds
        val month = when {
            sortMode != AlbumSortMode.DateAdded || timestamp <= 0L -> null
            timestamp == previousTimestamp || timestamp in monthInterior -> previousMonth
            else -> try {
                YearMonth.from(Instant.ofEpochSecond(entry.dateAddedSeconds).atZone(zoneId))
            } catch (_: DateTimeException) {
                null
            }
        }
        previousTimestamp = timestamp
        if (month != previousMonth) {
            monthInterior = month?.interiorEpochSeconds() ?: LongRange.EMPTY
            if (month != null) add(AlbumCollectionDisplayItem.MonthHeader(month))
        }
        add(AlbumCollectionDisplayItem.AlbumItem(album, index))
        previousMonth = month
    }
}

private fun YearMonth.interiorEpochSeconds(): LongRange {
    val latestStart = atDay(1).atStartOfDay().toEpochSecond(ZoneOffset.MIN)
    val earliestEnd = atEndOfMonth().atTime(LocalTime.MAX).toEpochSecond(ZoneOffset.MAX)
    return latestStart..earliestEnd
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
    var lastArtist: String? = null
    var lastAlbum: String? = null
    var artistKey = ""
    var albumKey = ""
    return songs.map { song ->
        val artist = song.albumArtist?.takeIf(String::isNotBlank) ?: song.artist
        if (artist != lastArtist) {
            lastArtist = artist
            artistKey = key(artist)
        }
        if (song.album != lastAlbum) {
            lastAlbum = song.album
            albumKey = key(song.album)
        }
        SongCollectionSortEntry(song = song, artistKey = artistKey, albumKey = albumKey)
    }
}

internal fun sortSongCollection(
    entries: List<SongCollectionSortEntry>,
    sortMode: SongSortMode,
): List<Song> {
    val order = when (sortMode) {
        SongSortMode.Title -> Comparator<SongCollectionSortEntry> { a, b ->
            var result = a.titleKey.compareTo(b.titleKey)
            if (result == 0) result = a.artistKey.compareTo(b.artistKey)
            if (result == 0) result = a.albumKey.compareTo(b.albumKey)
            result
        }
        SongSortMode.Artist -> compareBy<SongCollectionSortEntry> { it.artistKey }.thenBy { it.titleKey }.thenBy { it.albumKey }
        SongSortMode.Album -> compareBy<SongCollectionSortEntry> { it.albumKey }.thenBy { it.titleKey }.thenBy { it.artistKey }
    }
    return entries.sortedIfNeeded(order).map(SongCollectionSortEntry::song)
}

internal fun artistEntriesFor(songs: List<Song>): List<ArtistEntry> {
    data class ArtistCounts(
        val albumIds: MutableSet<Long> = HashSet(),
        val artworkCandidates: MutableSet<android.net.Uri> = linkedSetOf(),
        var songCount: Int = 0,
    )

    val countsByArtist = linkedMapOf<String, ArtistCounts>()
    var previous: Song? = null
    var previousArtist: String? = null
    var previousCounts: ArtistCounts? = null
    for (song in songs) {
        val name = song.libraryArtistName()
        val sameArtist = previousArtist == name
        val counts = if (sameArtist) checkNotNull(previousCounts) else countsByArtist.getOrPut(name, ::ArtistCounts)
        if (!sameArtist || previous?.artUri != song.artUri) song.artUri?.let(counts.artworkCandidates::add)
        if (!sameArtist || previous?.albumId != song.albumId) counts.albumIds += song.albumId
        counts.songCount++
        previous = song
        previousArtist = name
        previousCounts = counts
    }
    return countsByArtist.map { (name, counts) ->
        ArtistEntry(
            name = name,
            artUri = counts.artworkCandidates.firstOrNull(),
            albumCount = counts.albumIds.size,
            songCount = counts.songCount,
            artworkCandidates = counts.artworkCandidates.toList(),
        ) to name.lowercase()
    }.sortedBy { it.second }.map { it.first }
}

internal fun genreEntriesFor(songs: List<Song>): List<GenreEntry> {
    val albumIdsByGenre = linkedMapOf<String, MutableSet<Long>>()
    var previousGenre: String? = null
    var previousAlbumId = 0L
    for (song in songs) {
        val genre = song.genre.ifBlank { "Unknown Genre" }
        if (genre == previousGenre && song.albumId == previousAlbumId) continue
        albumIdsByGenre.getOrPut(genre, ::HashSet).add(song.albumId)
        previousGenre = genre
        previousAlbumId = song.albumId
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
    val leading = if (hours > 0) hours else minutes
    val prefix = if (leading >= 100) leading.toString() else null
    val digits = prefix?.length ?: if (leading >= 10) 2 else 1
    val text = CharArray(digits + if (hours > 0L) 6 else 3)
    if (prefix != null) {
        for (index in prefix.indices) text[index] = zero + (prefix[index] - '0')
    } else {
        if (digits == 2) text[0] = zero + (leading / 10).toInt()
        text[digits - 1] = zero + (leading % 10).toInt()
    }
    if (hours > 0L) {
        val minute = (minutes % 60).toInt()
        text[digits] = ':'
        text[digits + 1] = zero + minute / 10
        text[digits + 2] = zero + minute % 10
    }
    text[text.size - 3] = ':'
    text[text.size - 2] = zero + seconds.toInt() / 10
    text[text.size - 1] = zero + seconds.toInt() % 10
    return text.concatToString()
}

@Volatile
private var timestampDigits: Pair<Locale, Char>? = null
