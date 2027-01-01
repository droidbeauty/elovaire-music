package elovaire.music.droidbeauty.app.ui.screens

import android.net.TestUri
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

class ScreenFormattersTest {
    @Test
    fun dateHeadersRespectLocalMonthEdgesAndInvalidDates() {
        val march = Instant.parse("2024-03-01T00:00:00Z").epochSecond
        val dates = listOf(172800L, 64800L, 64799L, 0L, -64800L, -64801L, -86400L, -172800L)
            .map { march + it } + listOf(0L, march, Long.MAX_VALUE, march)
        val entries = dates.mapIndexed { i, date -> AlbumCollectionSortEntry(album(i.toLong(), date)) }
        for (zone in listOf(ZoneOffset.MIN, ZoneOffset.MAX, ZoneId.of("Europe/Warsaw"))) {
            val months = dates.map { timestamp ->
                if (timestamp <= 0L || timestamp == Long.MAX_VALUE) null
                else YearMonth.from(Instant.ofEpochSecond(timestamp).atZone(zone))
            }
            val expected = months.filterIndexed { i, month -> month != months.getOrNull(i - 1) }.filterNotNull()
            val rows = albumCollectionDisplayItems(entries, AlbumSortMode.DateAdded, zone)
            assertEquals(expected, rows.filterIsInstance<AlbumCollectionDisplayItem.MonthHeader>().map { it.month })
        }
    }

    @Test
    fun hubCountsOnlyMusicAndAlbumSelectionPreservesFirstOccurrences() {
        val a = song(1, 1, 20L).copy(genre = "Jazz")
        val b = a.copy(id = 2L)
        val book = a.copy(mediaKind = AudioMediaKind.Audiobook, artist = "Author", genre = "Book")
        assertEquals(MusicCounts(2, 1, 1), musicCounts(listOf(a, book, b)))
        val albums = listOf(album(1, 0).copy(songs = listOf(b, a)), album(2, 0).copy(songs = listOf(b)))
        assertEquals(listOf(b, a), selectedAlbumTracks(albums))
    }

    @Test
    fun albumProjectionReadsSongsOnceAndKeepsFirstValidYearAndNewestDate() {
        val tracks = listOf(0, -1, 2020, 2021).mapIndexed { i, year ->
            song(i.toLong(), 1L, 10L).copy(releaseYear = year, dateAddedSeconds = i.toLong())
        }
        var reads = 0
        val counted = object : AbstractList<Song>() {
            override val size = tracks.size
            override fun get(index: Int): Song = tracks[index].also { reads++ }
        }
        val collection = album(1, 0).copy(songs = counted)
        val entry = albumCollectionSortEntries(listOf(collection)).single()
        assertEquals(tracks.size, reads)
        assertEquals(2020, entry.releaseYear)
        assertEquals(3L, entry.dateAddedSeconds)
        assertEquals(AlbumCollectionSortEntry(collection), entry)
    }

    @Test
    fun adjacentAndReturningArtistsKeepAllArtworkAndDistinctAlbums() {
        val first = song(1, 1, 1000).copy(genre = "Jazz")
        val cover = TestUri("content://covers/1")
        val other = TestUri("content://covers/2")
        val rows = listOf(first, first.copy(artUri = cover), first.copy(artUri = cover),
            first.copy(artist = "Guest", artUri = cover), first.copy(albumId = 2L, artUri = other), first)
        val artists = artistEntriesFor(rows)
        assertEquals(2, artists.size)
        assertEquals(5, artists.first().songCount)
        assertEquals(2, artists.first().albumCount)
        assertEquals(cover, artists.first().artUri)
        assertEquals(listOf(cover, other), artists.first().artworkCandidates)
        assertEquals(2, genreEntriesFor(rows).single().albumCount)
        assertEquals(1, artists.last().albumCount)
    }

    @Test
    fun playlistTotalsPreserveMissingRowsDuplicatesAndOverflowRules() {
        val tracks = listOf(song(1, 1, 12), song(2, 1, -8), song(3, 1, Long.MAX_VALUE)).associateBy(Song::id)
        val list = elovaire.music.droidbeauty.app.domain.model.Playlist(1, "Mix", listOf(1, 7, 1, 2, 7))
        val detail = buildPlaylistDetailState(list, tracks)
        assertEquals(listOf(1L, 1L, 2L), detail.songs.map(Song::id))
        assertEquals(listOf(7L, 7L), detail.missingSongIds)
        assertEquals(24L, detail.durationMs)
        assertEquals(Long.MAX_VALUE, buildPlaylistDetailState(list.copy(songIds = list.songIds + 3L), tracks).durationMs)
    }

    @Test
    fun songSortKeysKeepWhitespaceAndFallBackFromBlankAlbumArtists() {
        val song = song(1L, 1L, 1000L).copy(artist = "Été", albumArtist = "  ", album = "A  B")
        val entries = songCollectionSortEntries(listOf(song, song.copy(id = 2L, albumArtist = "A  B")))
        assertEquals(listOf("été", "a  b"), entries.map { it.artistKey })
        assertEquals(listOf("a  b", "a  b"), entries.map { it.albumKey })
    }

    @Test
    fun durationFormattingMatchesLocalizedFormatterAcrossBoundaries() {
        val original = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT)
        val locales = java.util.Locale.getAvailableLocales().toList() +
            listOf("en-US", "pl-PL", "ar-EG", "fa-IR", "bn-BD", "ar-EG-u-nu-latn")
                .map(java.util.Locale::forLanguageTag)
        val durations = listOf(1L, 999L, 1_000L, 59_999L, 60_000L, 3_599_999L, 3_600_000L, Long.MAX_VALUE)
        try {
            locales.forEach { locale ->
                java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, locale)
                durations.forEach { duration ->
                    val seconds = duration / 1_000L
                    val expected = if (seconds >= 3_600L) {
                        "%d:%02d:%02d".format(seconds / 3_600L, seconds % 3_600L / 60L, seconds % 60L)
                    } else {
                        "%d:%02d".format(seconds / 60L, seconds % 60L)
                    }
                    assertEquals("$locale / $duration", expected, formatDuration(duration))
                    assertEquals(expected, formatPlaybackPosition(duration))
                }
            }
        } finally {
            java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, original)
        }
        assertEquals("--:--", formatDuration(0L))
        assertEquals("00:00", formatPlaybackPosition(0L))
    }

    @Test
    fun artistAlbumsMatchCaseInsensitivelyAndKeepEqualTitlesInOrder() {
        val albums = listOf(
            album(1L, 1L).copy(artist = "ARTIST", title = "Beta"),
            album(2L, 1L).copy(artist = "Artist", title = "alpha"),
            album(3L, 1L).copy(artist = "Other", title = "Alpha"),
            album(4L, 1L).copy(artist = "artist", title = "ALPHA"),
            album(5L, 1L).copy(artist = "Artist", title = "Éclair"),
        )

        assertEquals(listOf(2L, 4L, 1L, 5L), artistAlbumsFor(albums, "artist").map(Album::id))
        assertTrue(artistAlbumsFor(albums, "Missing").isEmpty())
    }

    @Test
    fun albumReleaseYearAndDeviceAdditionSortNewestFirstWithUndatedAlbumsLast() {
        val albums = listOf(
            album(1L, 1_760_000_000L).copy(songs = listOf(song(1L, 1L, 1_000L).copy(releaseYear = 1998, dateAddedSeconds = 1_760_000_000L))),
            album(2L, 1_770_000_000L).copy(songs = listOf(song(2L, 2L, 1_000L).copy(releaseYear = 2024, dateAddedSeconds = 1_770_000_000L))),
            album(3L, 0L).copy(songs = listOf(song(3L, 3L, 1_000L).copy(releaseYear = 2010))),
            album(4L, 1_780_000_000L),
        )

        assertEquals(
            listOf(2L, 3L, 1L, 4L),
            sortAlbumCollection(albumCollectionSortEntries(albums), AlbumSortMode.ReleaseYear).map(Album::id),
        )
        assertEquals(
            listOf(4L, 2L, 1L, 3L),
            sortAlbumCollection(albumCollectionSortEntries(albums), AlbumSortMode.DateAdded).map(Album::id),
        )
    }

    @Test
    fun deviceAdditionSectionsFollowNewestMonthAndLeaveUndatedAlbumsAtTheEnd() {
        val february = Instant.parse("2026-02-27T12:00:00Z").epochSecond
        val january = Instant.parse("2026-01-18T12:00:00Z").epochSecond
        val albums = listOf(
            album(1L, february),
            album(2L, january),
            album(3L, Instant.parse("2026-02-03T12:00:00Z").epochSecond),
            album(4L, 0L),
        )
        val sorted = sortedAlbumEntries(albumCollectionSortEntries(albums), AlbumSortMode.DateAdded)
        val rows = albumCollectionDisplayItems(sorted, AlbumSortMode.DateAdded, ZoneOffset.UTC)

        assertEquals(
            listOf(YearMonth.of(2026, 2), YearMonth.of(2026, 1)),
            rows.filterIsInstance<AlbumCollectionDisplayItem.MonthHeader>().map { it.month },
        )
        assertEquals(listOf(1L, 3L, 2L, 4L), rows.filterIsInstance<AlbumCollectionDisplayItem.AlbumItem>().map { it.album.id })
        assertEquals(
            emptyList<YearMonth>(),
            albumCollectionDisplayItems(sorted.reversed(), AlbumSortMode.Artist, ZoneOffset.UTC)
                .filterIsInstance<AlbumCollectionDisplayItem.MonthHeader>().map { it.month },
        )
    }

    @Test
    fun artistAndGenreSortsKeepInputOrderForEqualCaseFoldedNames() {
        val songs = listOf("zebra", "Artist", "artist", "Éclair", "ARTIST").mapIndexed { index, name ->
            song(index.toLong() + 1L, albumId = index.toLong() + 1L, durationMs = 1_000L)
                .copy(artist = name, genre = name)
        }
        val expected = songs.map(Song::artist).sortedBy { it.lowercase() }

        assertEquals(expected, artistEntriesFor(songs).map { it.name })
        assertEquals(expected, genreEntriesFor(songs).map { it.name })
    }

    @Test
    fun favoriteAlbumsWithoutHistoryUsesRecentSourcesWithoutScanningLibrary() {
        val albums = (1L..9L).map { id -> album(id, id) }
        val unvisitedLibrary = object : AbstractList<Album>() {
            override val size: Int get() = error("Library must not be scanned")
            override fun get(index: Int): Album = error("Library must not be scanned")
        }
        val result = favoriteAlbumsFor(
            ranked = rankedFavoriteAlbums(unvisitedLibrary, emptyMap()),
            recentAlbums = listOf(albums[1], albums[0], albums[1]),
            recentlyAddedAlbums = listOf(albums[0]) + albums.drop(2),
        )
        assertEquals(listOf(2L, 1L, 3L, 4L, 5L, 6L), result.map(Album::id))
    }
    @Test
    fun recentlyAddedAlbumsFor_sortsRecentAlbumsByLatestTimestamp() {
        val nowSeconds = System.currentTimeMillis() / 1_000L
        val albums = (1L..5L).map { id -> album(id, addedAtSeconds = nowSeconds - id) }

        val result = recentlyAddedAlbumsFor(LibraryUiState(albums = albums))

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), result.map(Album::id))
    }

    @Test
    fun recentlyAddedAlbumsFor_limitPreservesStableOrdering() {
        val nowSeconds = System.currentTimeMillis() / 1_000L
        val albums = listOf(
            album(1L, nowSeconds - 1L),
            album(2L, nowSeconds - 3L),
            album(3L, nowSeconds - 1L),
        )

        assertEquals(
            recentlyAddedAlbumsFor(LibraryUiState(albums = albums)).take(2).map(Album::id),
            recentlyAddedAlbumsFor(LibraryUiState(albums = albums), limit = 2).map(Album::id),
        )
        assertEquals(emptyList<Album>(), recentlyAddedAlbumsFor(LibraryUiState(albums = albums), limit = 0))
    }

    @Test
    fun expiryAndMonthHeadersReuseIndexedDatesWithoutReadingSongsAgain() {
        val timestamp = Instant.parse("2026-02-27T12:00:00Z").epochSecond
        val original = album(1L, timestamp)
        var reads = 0
        val counted = original.copy(songs = object : AbstractList<Song>() {
            override val size = original.songs.size
            override fun get(index: Int): Song {
                reads++
                return original.songs[index]
            }
        })
        val entries = albumCollectionSortEntries(listOf(counted))
        val recent = recentAlbumEntries(listOf(counted), timestamp).single()
        reads = 0
        val rows = albumCollectionDisplayItems(entries, AlbumSortMode.DateAdded, ZoneOffset.UTC)
        assertEquals(AlbumCollectionDisplayItem.MonthHeader(YearMonth.of(2026, 2)), rows.first())
        assertEquals((timestamp + 14 * 86400 + 1) * 1000, recent.expiryMs)
        assertEquals(0, reads)
    }

    @Test
    fun recentlyAddedAlbumsExpireAtTheSameSecondAsBefore() {
        val nowSeconds = 2_000_000L
        val cutoff = nowSeconds - 14L * 24L * 60L * 60L
        val albums = listOf(album(1L, cutoff), album(2L, cutoff + 1L))
        val library = LibraryUiState(albums = albums)

        assertEquals(listOf(2L, 1L), recentlyAddedAlbumsFor(library, nowSeconds = nowSeconds).map(Album::id))
        assertEquals(listOf(2L), recentlyAddedAlbumsFor(library, nowSeconds = nowSeconds + 1L).map(Album::id))
    }

    @Test
    fun buildPlaylistPreviewBoundsArtworkSongsButKeepsFullDuration() {
        val songs = (1L..6L).map { id ->
            song(
                id = id,
                albumId = if (id == 2L) 1L else id,
                durationMs = id * 1_000L,
            )
        }

        val result = buildPlaylistPreview(
            songIds = listOf(1L, 2L, 3L, 4L, 5L, 6L, 999L),
            songsById = songs.associateBy(Song::id),
        )

        assertEquals(listOf(1L, 3L, 4L, 5L), result.songs.map(Song::id))
        assertEquals(21_000L, result.durationMs)
    }

    @Test
    fun playlistArtworkPreviewStopsAfterFourDistinctAlbums() {
        val songs = (1L..8L).map { id -> song(id, albumId = id, durationMs = 1_000L) }
        val songsById = songs.associateBy(Song::id)

        val result = playlistArtworkPreviewSongs(
            songIds = listOf(999L, 1L, 2L, 2L, 3L, 4L, 5L, 6L),
            songsById = songsById,
        )

        assertEquals(listOf(1L, 2L, 3L, 4L), result.map(Song::id))
    }

    @Test
    fun recentSongsForSkipsMissingAndNonMusicIdsBeforeApplyingLimit() {
        val songs = (1L..7L).map { id ->
            song(id, albumId = id, durationMs = 1_000L).let {
                if (id == 2L || id == 4L) it.copy(mediaKind = AudioMediaKind.Audiobook) else it
            }
        }

        val result = recentSongsFor(
            recentSongIds = listOf(1L, 2L, 999L, 3L, 4L, 5L, 6L, 7L),
            songsById = songs.associateBy(Song::id),
        )

        assertEquals(listOf(1L, 3L, 5L, 6L, 7L), result.map(Song::id))
    }

}

class ScreenCollectionFormattersTest {
    @Test
    fun songAndAlbumCollectionSortsMatchTheirSortModes() {
        val songs = listOf(
            song(1L, albumId = 1L, durationMs = 1_000L).copy(title = "b", artist = "A", album = "z"),
            song(2L, albumId = 2L, durationMs = 1_000L).copy(title = "A", artist = "b", album = "a"),
            song(3L, albumId = 3L, durationMs = 1_000L).copy(title = "A", artist = "A", album = "a"),
        )
        val albums = listOf(
            album(1L, 1L).copy(title = "b", artist = "A"),
            album(2L, 1L).copy(title = "A", artist = "b"),
            album(3L, 1L).copy(title = "A", artist = "A"),
        )

        val sortedSongs = songSortModeResults(songs)
        SongSortMode.entries.forEach { mode ->
            assertEquals(sortedSongs.getValue(mode), sortSongCollection(songCollectionSortEntries(songs), mode).map(Song::id))
        }
        val sortedAlbums = albumSortModeResults(albums)
        AlbumSortMode.entries.forEach { mode ->
            assertEquals(sortedAlbums.getValue(mode), sortAlbumCollection(albumCollectionSortEntries(albums), mode).map(Album::id))
        }
    }

    @Test
    fun artistAndGenreEntriesCountUniqueAlbumsAndKeepUnknownGenre() {
        val songs = listOf(
            song(1L, albumId = 1L, durationMs = 1_000L).copy(artist = "Artist", albumArtist = "Library Artist", genre = "Jazz"),
            song(2L, albumId = 1L, durationMs = 1_000L).copy(artist = "Artist", albumArtist = "Library Artist", genre = "Jazz"),
            song(3L, albumId = 2L, durationMs = 1_000L).copy(artist = "Other", genre = ""),
        )

        assertEquals(listOf("Library Artist" to 2, "Other" to 1), artistEntriesFor(songs).map { it.name to it.songCount })
        assertEquals(2, musicCounts(songs).artists)
        assertEquals(listOf("Jazz" to 1, "Unknown Genre" to 1), genreEntriesFor(songs).map { it.name to it.albumCount })
    }

    @Test
    fun songCollectionArtistSortUsesAlbumArtistWhileSongsKeepTheirTrackArtist() {
        val songs = listOf(
            song(1L, albumId = 1L, durationMs = 1_000L).copy(
                title = "Track",
                artist = "Track Artist Z",
                albumArtist = "Album Artist A",
            ),
            song(2L, albumId = 2L, durationMs = 1_000L).copy(
                title = "Track",
                artist = "Track Artist A",
                albumArtist = "Album Artist Z",
            ),
        )

        val sorted = sortSongCollection(songCollectionSortEntries(songs), SongSortMode.Artist)

        assertEquals(listOf(1L, 2L), sorted.map(Song::id))
        assertEquals(listOf("Track Artist Z", "Track Artist A"), sorted.map(Song::artist))
    }

    @Test
    fun libraryHubCountsUseTheSameUnknownLabels() {
        val songs = listOf(
            song(1L, albumId = 1L, durationMs = 1_000L).copy(artist = "", genre = ""),
            song(2L, albumId = 2L, durationMs = 1_000L).copy(artist = "Unknown Artist", genre = "Unknown Genre"),
            song(3L, albumId = 3L, durationMs = 1_000L).copy(artist = "Second", genre = "Jazz"),
        )

        assertEquals(songs.map { it.artist.ifBlank { "Unknown Artist" } }.distinct().size, musicCounts(songs).artists)
        assertEquals(songs.map { it.genre.ifBlank { "Unknown Genre" } }.distinct().size, musicCounts(songs).genres)
    }

    @Test
    fun favoriteAlbumsRanksOnceAndFillsRemainingSlotsFromRecentAlbums() {
        val albums = (1L..7L).map { id -> album(id, addedAtSeconds = id).copy(artist = "Artist $id") }
        val playCounts = mapOf(1L to 10, 2L to 10, 3L to 5, 4L to 1)

        val result = favoriteAlbumsFor(
            ranked = rankedFavoriteAlbums(albums, playCounts),
            recentAlbums = listOf(albums[3], albums[4], albums[5]),
            recentlyAddedAlbums = listOf(albums[6]),
        )

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), result.map(Album::id))
    }

    @Test
    fun favoriteAlbumPlayCountsDoNotOverflowWhenSummed() {
        val firstSong = song(1L, albumId = 1L, durationMs = 1_000L)
        val secondSong = song(2L, albumId = 1L, durationMs = 1_000L)
        val album = album(1L, addedAtSeconds = 1L).copy(
            songCount = 2,
            songs = listOf(firstSong, secondSong),
        )

        val result = favoriteAlbumsFor(
            ranked = rankedFavoriteAlbums(listOf(album), mapOf(1L to Int.MAX_VALUE, 2L to Int.MAX_VALUE)),
            recentAlbums = emptyList(),
            recentlyAddedAlbums = emptyList(),
        )

        assertEquals(listOf(1L), result.map(Album::id))
    }

    @Test
    fun durationFractionSupportsLongAudiobooksAndNonFiniteInput() {
        assertEquals(3_600_000L, fractionToDurationPosition(0.5f, 7_200_000L))
        assertEquals(0L, fractionToDurationPosition(Float.NaN, 7_200_000L))
    }

    @Test
    fun syncedLyricsPageWhenActiveLineReachesFifthVisibleLineFromBottom() {
        assertFalse(shouldPageLyricsToActiveLine(activePosition = 6, visibleCount = 12))
        assertTrue(shouldPageLyricsToActiveLine(activePosition = 7, visibleCount = 12))
        assertTrue(shouldPageLyricsToActiveLine(activePosition = 9, visibleCount = 12))
        assertFalse(shouldPageLyricsToActiveLine(activePosition = 0, visibleCount = 12))
        assertFalse(shouldPageLyricsToActiveLine(activePosition = -1, visibleCount = 12))
    }

}

private fun album(id: Long, addedAtSeconds: Long): Album {
    val song = song(id, id, 1_000L).copy(dateAddedSeconds = addedAtSeconds)
    return Album(
        id = id,
        title = "Album $id",
        artist = "Artist",
        artUri = null,
        songCount = 1,
        durationMs = 1_000L,
        songs = listOf(song),
    )
}

private fun song(id: Long, albumId: Long, durationMs: Long): Song {
    return Song(
        id = id,
        title = "Song $id",
        isExplicit = false,
        artist = "Artist",
        album = "Album $id",
        releaseYear = null,
        genre = "",
        audioFormat = "MP3",
        audioQuality = null,
        fileName = "$id.mp3",
        albumId = albumId,
        durationMs = durationMs,
        trackNumber = 1,
        discNumber = 1,
        dateAddedSeconds = 0L,
        uri = TestUri("content://media/$id"),
        artUri = null,
    )
}

private fun songSortModeResults(songs: List<Song>): Map<SongSortMode, List<Long>> = mapOf(
    SongSortMode.Title to songs.sortedWith(compareBy<Song> { it.title.lowercase() }.thenBy { it.artist.lowercase() }.thenBy { it.album.lowercase() }).map(Song::id),
    SongSortMode.Artist to songs.sortedWith(compareBy<Song> { it.artist.lowercase() }.thenBy { it.title.lowercase() }.thenBy { it.album.lowercase() }).map(Song::id),
    SongSortMode.Album to songs.sortedWith(compareBy<Song> { it.album.lowercase() }.thenBy { it.title.lowercase() }.thenBy { it.artist.lowercase() }).map(Song::id),
)

private fun albumSortModeResults(albums: List<Album>): Map<AlbumSortMode, List<Long>> = mapOf(
    AlbumSortMode.Artist to albums.sortedWith(compareBy<Album> { it.artist.lowercase() }.thenBy { it.title.lowercase() }).map(Album::id),
    AlbumSortMode.Album to albums.sortedWith(compareBy<Album> { it.title.lowercase() }.thenBy { it.artist.lowercase() }).map(Album::id),
    AlbumSortMode.ReleaseYear to albums.sortedWith(
        compareBy<Album> { albumReleaseYear(it) == null }
            .thenByDescending(::albumReleaseYear)
            .thenBy { it.title.lowercase() }
            .thenBy { it.artist.lowercase() }
            .thenBy { it.id },
    ).map(Album::id),
    AlbumSortMode.DateAdded to albums.sortedWith(
        compareBy<Album> { albumDateAddedSeconds(it) <= 0L }
            .thenByDescending(::albumDateAddedSeconds)
            .thenBy { it.title.lowercase() }
            .thenBy { it.artist.lowercase() }
            .thenBy { it.id },
    ).map(Album::id),
)

private fun albumReleaseYear(album: Album): Int? = album.songs
    .firstNotNullOfOrNull { it.releaseYear?.takeIf { year -> year > 0 } }

private fun albumDateAddedSeconds(album: Album): Long = album.songs
    .maxOfOrNull(Song::dateAddedSeconds)
    ?.coerceAtLeast(0L)
    ?: 0L

