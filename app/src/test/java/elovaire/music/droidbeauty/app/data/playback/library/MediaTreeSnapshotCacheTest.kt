package elovaire.music.droidbeauty.app.data.playback.library

import android.net.TestUri
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.testing.testSong
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaTreePlaybackIndexTest {
    @Test
    fun recentlyAddedPreservesTitleTieBreakersAfterPlayback() {
        val songs = listOf(
            testSong(3).copy(title = "Zoo", dateAddedSeconds = 4L),
            testSong(2).copy(title = "A", dateAddedSeconds = 3L),
            testSong(4).copy(title = "alpha", dateAddedSeconds = 4L),
            testSong(1).copy(title = "Alpha", dateAddedSeconds = 4L),
        )
        val tree = MediaTreeSnapshotCache().snapshot(true, songs, emptyList(), emptyList(), emptyList(), emptyList(), null, null)
        assertEquals(listOf(2L, 1L, 4L, 3L), tree.songsByTitle().map(Song::id))
        assertEquals(listOf(1L, 4L, 3L, 2L), tree.recentlyAddedSongs().map(Song::id))
    }

    @Test
    fun songBucketsPreserveSymbolAndCaseOrderingAfterPlayback() {
        val songs = listOf(" apple", "Beta", "Apple", "1", "apple", "!", "Apple").mapIndexed { index, title ->
            testSong(10L - index).copy(title = title)
        }
        val tree = MediaTreeSnapshotCache().snapshot(true, songs, emptyList(), emptyList(), emptyList(), emptyList(), null, null)
        tree.songsByTitle()
        assertEquals(listOf("A", "B", "#"), tree.songBucketKeys())
        assertEquals(listOf(10L, 4L, 8L, 6L), tree.songsForBucket("A").map(Song::id))
        assertEquals(listOf(5L, 7L), tree.songsForBucket("#").map(Song::id))
    }

    @Test
    fun repeatedChapterIdsResolveLastSongAndFirstOwnerWithMusicTakingPriority() {
        val music = testSong(2L)
        val chapter = testSong(1L).copy(mediaKind = AudioMediaKind.Audiobook)
        val last = chapter.copy(title = "Last")
        val first = Audiobook("first", "First", "Author", null, 1L, listOf(AudiobookPart(chapter, 1)))
        val second = first.copy(stableKey = "second", parts = listOf(AudiobookPart(last, 1), AudiobookPart(chapter.copy(id = 2L), 2)))
        val tree = MediaTreeSnapshotCache().snapshot(
            true, listOf(music), emptyList(), emptyList(), emptyList(), emptyList(), null, null, audiobooks = listOf(first, second),
        )
        assertSame(first, tree.audiobookContainingSong(1L))
        assertSame(last, tree.playableSong(1L))
        assertSame(music, tree.playableSong(2L))
        assertSame(second, tree.audiobookContainingSong(2L))
    }
}

class MediaTreeSnapshotCacheTest {
    @Test
    fun displayOrderingMatchesRootCaseFoldingEvenWhenNamesExpand() {
        val titles = listOf("Title 1", "TITLE 1", "İ", "i\u0307", "I", "ì", "A", "A2", "A10", "[tag]")
        val tracks = titles.mapIndexed { i, title -> testSong(i + 1L).copy(title = title, dateAddedSeconds = 1L) }
        val ordered = tracks.sortedWith(compareBy<Song>({ it.title.lowercase() }, { it.title }, { it.id }))
        for (input in listOf(tracks, ordered, ordered.reversed())) {
            val tree = MediaTreeSnapshotCache().snapshot(true, input, emptyList(), emptyList(), emptyList(), emptyList(), null, null)
            assertEquals(ordered, tree.songsByTitle())
            assertEquals(ordered, tree.recentlyAddedSongs())
        }
    }

    @Test
    fun titleIndexDoesNotReorderTheOriginalFavoriteQueue() {
        val tracks = listOf(testSong(1).copy(title = "Zoo"), testSong(2).copy(title = "A"),
            testSong(3).copy(title = "Beat"))
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, tracks, emptyList(), emptyList(), listOf(1, 3), emptyList(), null, null,
        )
        assertEquals(listOf(2L, 3L, 1L), snapshot.songsByTitle().map(Song::id))
        assertEquals(listOf(3L, 1L), snapshot.favoriteSongsByTitle().map(Song::id))
        assertEquals(listOf(1L, 3L), snapshot.favoriteSongs().map(Song::id))
        snapshot.updatePlaybackContext(listOf(2), emptyList(), null, null)
        assertEquals(listOf(2L), snapshot.favoriteSongsByTitle().map(Song::id))
    }

    @Test
    fun playlistPagesKeepOccurrencesAndRefreshWhenPlaylistChanges() {
        val cache = MediaTreeSnapshotCache()
        val songs = listOf(testSong(1), testSong(2), testSong(3))
        fun snapshot(ids: List<Long>) = cache.snapshot(
            true, songs, emptyList(), listOf(Playlist(5, "P", ids)), emptyList(), emptyList(), null, null,
        )
        val original = snapshot(listOf(2, 1, 44, 2))
        assertSame(songs, original.songs)
        assertEquals(listOf(2L, 1L, 2L), original.playlistSongs(5).map(Song::id))
        assertSame(original.playlistSongs(5), original.playlistSongs(5))
        assertEquals(listOf(3L), snapshot(listOf(3)).playlistSongs(5).map(Song::id))
    }

    @Test
    fun mixedMediaAndAlbumCaseTiesRetainContextOrdering() {
        val first = testSong(1).copy(album = "ALBUM", trackNumber = 2, genre = "Jazz")
        val second = first.copy(id = 2, album = "Album", trackNumber = 1)
        val book = first.copy(id = 3, mediaKind = AudioMediaKind.Audiobook)
        val tree = MediaTreeSnapshotCache().snapshot(
            true, listOf(first, book, second, book), emptyList(), emptyList(), emptyList(), emptyList(), null, null,
        )
        assertEquals(listOf(first, second), tree.songs)
        assertEquals(listOf(second, first), tree.songsForGenreInContext("Jazz"))
    }

    @Test
    fun recentAndContextQueuesKeepDifferentTieBreakersAndOriginalGroupOrder() {
        val base = testSong(1L).copy(album = "Album", albumArtist = "Band", genre = "Rock",
            trackNumber = 1, discNumber = 1, dateAddedSeconds = Long.MAX_VALUE)
        val songs = listOf(
            base.copy(id = 3, title = "Alpha"),
            base.copy(id = 1, title = "alpha", album = "ALBUM", albumArtist = "BAND", genre = "rock"),
            base.copy(id = 2, title = "Alpha"),
            base.copy(id = 4, title = "A", dateAddedSeconds = Long.MIN_VALUE),
        )
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, songs, emptyList(), emptyList(), emptyList(), emptyList(), null, null,
        )
        assertEquals(songs, snapshot.songsForArtist("band"))
        assertEquals(songs, snapshot.songsForGenre("ROCK"))
        assertEquals(listOf(2L, 3L, 1L, 4L), snapshot.recentlyAddedSongs().map(Song::id))
        assertEquals(listOf(4L, 1L, 2L, 3L), snapshot.songsForGenreInContext("Rock").map(Song::id))
    }

    @Test
    fun songAndAlbumBucketsRetainFullListOrderingForTiedTitles() {
        val songs = listOf("another", "Alpha", "alpha", "Alpha", "Beta").mapIndexed { index, title ->
            testSong(10L - index).copy(title = title)
        }
        val albums = songs.map { Album(it.id, it.title, it.artist, null, 1, 1L, listOf(it)) }
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, songs, albums, emptyList(), emptyList(), emptyList(), null, null,
        )
        val expected = listOf(7L, 9L, 8L, 10L)
        assertEquals(expected, snapshot.songsForBucket("A").map(Song::id))
        assertEquals(expected, snapshot.albumsForBucket("A").map(Album::id))
        assertEquals(expected + 6L, snapshot.songsByTitle().map(Song::id))
        assertSame(snapshot.albumsForBucket("A"), snapshot.albumsForBucket("A"))
    }

    @Test
    fun contextGroupsKeepAlbumOrderAndReuseOnlyRequestedRows() {
        val songs = listOf(
            testSong(1L).copy(albumArtist = "Artist", album = "Z", genre = "Rock", trackNumber = 1),
            testSong(2L).copy(albumArtist = "ARTIST", album = "A", genre = "rock", trackNumber = 2),
            testSong(3L).copy(albumArtist = "Artist", album = "A", genre = "Rock", trackNumber = 1),
            testSong(4L).copy(albumArtist = "Other", album = "A", genre = "Jazz"),
        )
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, songs, emptyList(), emptyList(), emptyList(), emptyList(), null, null,
        )
        val artist = snapshot.songsForArtistInContext("artist")
        val genre = snapshot.songsForGenreInContext("rock")

        assertEquals(listOf(3L, 2L, 1L), artist.map(Song::id))
        assertEquals(artist, genre)
        assertSame(artist, snapshot.songsForArtistInContext("ARTIST"))
        assertSame(genre, snapshot.songsForGenreInContext("Rock"))
        assertEquals(emptyList<Song>(), snapshot.songsForArtistInContext("missing"))
        assertEquals(listOf(4L), snapshot.songsForGenreInContext("Jazz").map(Song::id))
    }
    @Test
    fun playbackContextChangesReuseLibraryIndexesAndRefreshDynamicRows() {
        val song = testSong(id = 1L)
        val songs = listOf(song)
        val albums = emptyList<Album>()
        val playlists = emptyList<Playlist>()
        val favorites = emptyList<Long>()
        val recent = emptyList<Long>()
        val cache = MediaTreeSnapshotCache()
        val first = cache.snapshot(
            permissionGranted = true,
            songs = songs,
            albums = albums,
            playlists = playlists,
            favoriteSongIds = favorites,
            recentSongIds = recent,
            lastPlayedCollectionKind = null,
            lastPlayedCollectionId = null,
        )
        val sortedSongs = first.songsByTitle()
        val searchableSongs = first.searchableSongs()
        assertEquals(emptyList<Song>(), first.favoriteSongs())
        val changed = cache.snapshot(
            true,
            songs = songs,
            albums = albums,
            playlists = playlists,
            favoriteSongIds = listOf(1L),
            recentSongIds = listOf(1L),
            lastPlayedCollectionKind = PlaybackCollectionKind.Album,
            lastPlayedCollectionId = 1L,
        )

        assertSame(first, changed)
        assertSame(sortedSongs, changed.songsByTitle())
        assertSame(searchableSongs, changed.searchableSongs())
        assertEquals(setOf(1L), changed.favoriteSongIds)
        assertEquals(listOf(song), changed.favoriteSongs())
        assertEquals(listOf(1L), changed.recentSongIds)
        assertEquals(PlaybackCollectionKind.Album, changed.lastPlayedCollectionKind)
        assertEquals(1L, changed.lastPlayedCollectionId)
        val cleared = cache.snapshot(true, songs, albums, playlists, emptyList(), recent, null, null)
        assertEquals(emptyList<Song>(), cleared.favoriteSongs())
    }

    @Test
    fun unchangedLibraryAndPlaybackValuesReuseDerivedSnapshot() {
        val songs = emptyList<Song>()
        val albums = emptyList<Album>()
        val playlists = emptyList<Playlist>()
        val favorites = emptyList<Long>()
        val recent = emptyList<Long>()
        val cache = MediaTreeSnapshotCache()
        val first = cache.snapshot(true, songs, albums, playlists, favorites, recent, null, null)
        val second = cache.snapshot(true, songs, albums, playlists, favorites, recent, null, null)

        assertSame(first, second)
    }

    @Test
    fun semanticLibraryRevisionReusesSnapshotAcrossEquivalentListInstances() {
        val songs = listOf(testSong(id = 1L))
        val albums = emptyList<Album>()
        val playlists = emptyList<Playlist>()
        val favorites = emptyList<Long>()
        val recent = emptyList<Long>()
        val cache = MediaTreeSnapshotCache()
        val first = cache.snapshot(
            true, songs, albums, playlists, favorites, recent, null, null, "library-1",
        )
        val second = cache.snapshot(
            true, songs.toList(), albums.toList(), playlists, favorites, recent, null, null, "library-1",
        )

        assertSame(first, second)
    }

    @Test
    fun libraryRevisionReusesMusicProjectionAcrossEquivalentSourceLists() {
        val music = testSong(id = 1L)
        val audiobook = testSong(id = 2L).copy(mediaKind = AudioMediaKind.Audiobook)
        val cache = MediaTreeSnapshotCache()
        val first = cache.snapshot(
            true,
            listOf(music, audiobook),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            null,
            null,
            "library-2",
        )
        val second = cache.snapshot(
            true,
            listOf(music, audiobook),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            null,
            null,
            "library-2",
        )

        assertEquals(listOf(music), first.songs)
        assertSame(first, second)
    }

    @Test
    fun clearDropsDerivedSnapshot() {
        val cache = MediaTreeSnapshotCache()
        val first = cache.snapshot(true, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, null)

        cache.clear()

        val second = cache.snapshot(true, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, null)
        assertNotSame(first, second)
    }

    @Test
    fun blankGenreUsesSameUnknownGenreIdentityForGroupingAndLookup() {
        val song = testSong(id = 1L, genre = "")
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, listOf(song), emptyList(), emptyList(), emptyList(), emptyList(), null, null,
        )

        assertEquals(listOf("Unknown Genre"), snapshot.genreNames())
        assertEquals(listOf(song), snapshot.songsForGenre("Unknown Genre"))
    }

    @Test
    fun artistAndGenreNamesKeepDisplayCaseAndStableCaseInsensitiveOrder() {
        val songs = listOf(
            testSong(id = 1L).copy(albumArtist = "b", genre = "jazz"),
            testSong(id = 2L).copy(albumArtist = "A", genre = "Ambient"),
            testSong(id = 3L).copy(albumArtist = "a", genre = "ambient"),
        )
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, songs, emptyList(), emptyList(), emptyList(), emptyList(), null, null,
        )

        assertEquals(listOf("A", "a", "b"), snapshot.artistNames())
        assertEquals(listOf("Ambient", "ambient", "jazz"), snapshot.genreNames())
    }

    @Test
    fun equalTitlesUseStableSongIdTieBreakers() {
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true,
            listOf(testSong(id = 2L), testSong(id = 1L)),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            null,
            null,
        )

        assertEquals(listOf(1L, 2L), snapshot.songsByTitle().map(Song::id))
    }

    @Test
    fun caseInsensitiveTitleSortRetainsOriginalCaseOrdering() {
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true,
            listOf(
                testSong(id = 1L).copy(title = "track"),
                testSong(id = 2L).copy(title = "Track"),
                testSong(id = 3L).copy(title = "TRACK"),
            ),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            null,
            null,
        )

        assertEquals(listOf(3L, 2L, 1L), snapshot.songsByTitle().map(Song::id))
    }

    @Test
    fun titlePrefixMatchesAreOrderedAndCappedWithoutChangingResults() {
        val songs = listOf(
            testSong(id = 3L).copy(title = "Other"),
            testSong(id = 2L).copy(title = "Track 2"),
            testSong(id = 1L).copy(title = "Track 1"),
        )
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true,
            songs,
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            null,
            null,
            "title-index",
        )

        assertEquals(
            listOf(1L, 2L),
            snapshot.searchableSongTitleMatches("track", limit = 2).map(Song::id),
        )
    }

    @Test
    fun contextSongsAreSortedOnceAndReusedForArtistAndGenreBrowses() {
        val songs = listOf(
            testSong(id = 3L).copy(album = "B", trackNumber = 1),
            testSong(id = 1L).copy(album = "A", trackNumber = 2),
            testSong(id = 2L).copy(album = "A", trackNumber = 1),
        )
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true,
            songs,
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            null,
            null,
        )

        val artistSongs = snapshot.songsForArtistInContext("Artist")
        val genreSongs = snapshot.songsForGenreInContext("Genre")

        assertEquals(listOf(2L, 1L, 3L), artistSongs.map(Song::id))
        assertEquals(listOf(2L, 1L, 3L), genreSongs.map(Song::id))
        assertSame(artistSongs, snapshot.songsForArtistInContext("Artist"))
        assertSame(genreSongs, snapshot.songsForGenreInContext("Genre"))
    }

    @Test
    fun mediaBrowserBucketsAreSortedAndReusedForPagedChildren() {
        val songs = listOf(
            testSong(id = 1L).copy(title = "Beta"),
            testSong(id = 2L).copy(title = "alpha"),
            testSong(id = 3L).copy(title = "1 instrumental"),
            testSong(id = 4L).copy(title = "zeta"),
        )
        val snapshot = MediaTreeSnapshotCache().snapshot(
            true, songs, emptyList(), emptyList(), emptyList(), emptyList(), null, null,
        )

        assertEquals(listOf("A", "B", "Z", "#"), snapshot.songBucketKeys())
        assertEquals(listOf(2L), snapshot.songsForBucket("A").map(Song::id))
        assertEquals(listOf(3L), snapshot.songsForBucket("#").map(Song::id))
        assertSame(snapshot.songsForBucket("A"), snapshot.songsForBucket("A"))
    }

    private fun testSong(
        id: Long,
        genre: String = "Genre",
    ) = Song(
        id = id,
        title = "Song",
        isExplicit = false,
        artist = "Artist",
        album = "Album",
        releaseYear = null,
        genre = genre,
        audioFormat = "MP3",
        audioQuality = null,
        fileName = "song.mp3",
        albumId = 2L,
        durationMs = 1L,
        trackNumber = 1,
        discNumber = 1,
        dateAddedSeconds = 1L,
        uri = TestUri("content://song/$id"),
        artUri = null,
    )
}
