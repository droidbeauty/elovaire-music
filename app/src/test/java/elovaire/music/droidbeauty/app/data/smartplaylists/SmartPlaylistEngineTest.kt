package elovaire.music.droidbeauty.app.data.smartplaylists

import android.net.TestUri
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Test

class SmartPlaylistEngineTest {
    private val engine = SmartPlaylistEngine

    @Test
    fun previewsAndShorterLimitsKeepTheTotalAndInvalidateOnFavoriteChanges() {
        val songs = List(7) { song(it.toLong(), "Song $it") }
        val projection = SmartPlaylistEngine.Projection(songs)
        val definition = SmartPlaylist(2, "Mix", rules = listOf(SmartPlaylistRule.FavoriteIs(true)),
            createdAtMs = 0, updatedAtMs = 0, limit = 3)
        val ids = songs.map(Song::id).toSet()
        fun evaluate(limit: Int?, favorites: Set<Long> = ids, preview: Boolean = false) =
            projection.evaluate(listOf(definition.copy(limit = limit)), favorites, emptyMap(), 1, preview)
        assertEquals(3, evaluate(3).results.single().songs.size)
        assertEquals(6, evaluate(6, preview = true).previewCount)
        val reduced = evaluate(2).results.single()
        assertEquals(7, reduced.totalMatchedBeforeLimit)
        assertEquals(2, reduced.playlist.limit)
        assertEquals(songs.take(2), reduced.songs)
        assertEquals(1, evaluate(2, setOf(6L), true).previewCount)
        assertEquals(listOf(songs.last()), evaluate(1, setOf(6L)).results.single().songs)
        assertEquals(songs, evaluate(null).results.single().songs)
    }

    @Test
    fun addingFieldsKeepsEarlierNormalizationAndExcludesAudiobooks() {
        val first = song(1, "A   B", "Rock").copy(libraryPath = "Music/One/1.mp3")
        val audio = first.copy(mediaKind = elovaire.music.droidbeauty.app.domain.model.AudioMediaKind.Audiobook)
        val projection = SmartPlaylistEngine.Projection(listOf(audio, first, song(2, "No")))
        val base = SmartPlaylist(3, "Mix", createdAtMs = 1, updatedAtMs = 1)
        val rules = listOf(SmartPlaylistRule.TitleContains("a b"), SmartPlaylistRule.FileFormatIs(".mp3"),
            SmartPlaylistRule.FolderContains("one"), SmartPlaylistRule.ArtistContains("artist"),
            SmartPlaylistRule.AlbumContains("album"), SmartPlaylistRule.GenreMatches("Rock", TextRuleMode.Is))
        for (size in 0..rules.size) {
            val item = base.copy(rules = rules.take(size))
            val preview = projection.evaluate(listOf(item), emptySet(), emptyMap(), 0, true)
            assertEquals(if (size == 0) 2 else 1, preview.previewCount)
        }
        val full = projection.evaluate(listOf(base.copy(rules = rules)), emptySet(), emptyMap(), 0, false)
        assertEquals(listOf(first), full.results.single().songs)
    }

    @Test
    fun byteOrderMarkPreservesEveryDefinitionAndDoesNotBypassTheSchema() {
        val playlists = listOf(1L, 2L).map { SmartPlaylistDefaults.newUserPlaylist(it, 1) }
        val encoded = serializeSmartPlaylists(playlists)
        assertEquals(playlists, deserializeSmartPlaylists("\uFEFF$encoded"))
        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists("\uFEFFv9:" + encoded.removePrefix("v1:")))
    }

    @Test
    fun normalizedRuleWhitespaceIsConsistentAcrossPlatforms() {
        assertEquals("new wave", "\u0085New\u00a0\u2003Wave\u0085".normalizeSmartText())
        assertEquals("音 楽", "音\t  楽".normalizeSmartText())
        assertEquals("", "\u0085 \t".normalizeSmartText())
    }

    @Test
    fun builtInsDoNotCountAgainstTheRecoveryLimit() {
        val lists = List(MAX_SMART_PLAYLIST_COUNT) { SmartPlaylistDefaults.newUserPlaylist(it + 1L, 1L) }
        assertEquals(null, createSmartPlaylistEntry(lists, "Overflow", 1, 1))
        val builtIn = lists.first().copy(builtInType = BuiltInSmartPlaylistType.Favorites)
        val result = createSmartPlaylistEntry(lists.dropLast(1) + builtIn, "Last", 1, 1)
        assertEquals(MAX_SMART_PLAYLIST_COUNT, result?.playlists?.size)
    }

    @Test
    fun unfilteredShuffleMatchesEquivalentRuleWithRepeatedTracksAndAudiobooks() {
        val music = List(48) { song(it % 12 + 1L, "Track $it", "Rock") }
        val songs = music + music.first().copy(mediaKind = elovaire.music.droidbeauty.app.domain.model.AudioMediaKind.Audiobook)
        val shuffle = SmartPlaylist(42, "Mix", createdAtMs = 1, updatedAtMs = 1, limit = 17,
            sort = SmartPlaylistSort(SmartPlaylistSortField.Random, SortDirection.Descending))
        val filtered = shuffle.copy(rules = listOf(SmartPlaylistRule.TitleContains("track")))
        val result = engine.resolve(shuffle, songs, emptySet(), emptyMap())
        assertEquals(music.size, result.totalMatchedBeforeLimit)
        assertEquals(engine.resolve(filtered, songs, emptySet(), emptyMap()).songs, result.songs)
    }

    @Test
    fun repeatedMetadataKeepsTheSameMatchingRulesAcrossFields() {
        val first = song(1L, "B", "Jazz").copy(artist = "Band", album = "Live  Set")
        val second = first.copy(id = 2L, title = "A", artist = "Guest", albumArtist = "Band")
        val definition = SmartPlaylist(
            id = 1L, name = "Live", createdAtMs = 0L, updatedAtMs = 0L,
            rules = listOf(
                SmartPlaylistRule.ArtistContains("band"),
                SmartPlaylistRule.AlbumContains("live set"),
                SmartPlaylistRule.GenreMatches("JAZZ", TextRuleMode.Is),
            ),
        )
        val songs = listOf(first, second, first.copy(id = 3L, genre = "Other"))
        assertEquals(listOf(second, first), engine.resolve(definition, songs, emptySet(), emptyMap()).songs)
    }

    @Test
    fun limitedResultsMatchFullStableSortForEveryFieldAndDirection() {
        val songs = List(120) { index ->
            song((index % 17 + 1).toLong(), "Title ${index % 5}", "Genre ${index % 3}").copy(
                artist = "Artist ${index % 4}",
                album = "Album ${index % 7}",
                durationMs = (index % 6).toLong(),
                dateAddedSeconds = (index % 8).toLong(),
                fileName = "source-$index.mp3",
            )
        }
        for (field in SmartPlaylistSortField.entries) {
            for (direction in SortDirection.entries) {
                val definition = SmartPlaylist(
                    id = 42L,
                    name = "Stable limit",
                    sort = SmartPlaylistSort(field, direction),
                    createdAtMs = 1L,
                    updatedAtMs = 1L,
                )
                for (source in listOf(songs, songs.reversed())) {
                    val full = engine.resolve(definition, source, emptySet(), emptyMap())
                    for (limit in listOf(-1, 0, 1, 7, 119, 120, Int.MAX_VALUE)) {
                        val limited = definition.copy(limit = limit)
                        val expected = if (limit > 0) full.songs.take(limit) else full.songs
                        val actual = engine.resolve(limited, source, emptySet(), emptyMap())
                        assertEquals("$field $direction $limit", expected, actual.songs)
                        assertEquals(source.size, actual.totalMatchedBeforeLimit)
                        assertEquals(actual, engine.resolveAll(listOf(limited), source, emptySet(), emptyMap()).single())
                    }
                }
            }
        }
    }

    @Test
    fun resolve_matchesAllRulesAndSortsBeforeLimit() {
        val playlist = SmartPlaylist(
            id = 1L,
            name = "Rock favorites",
            matchMode = SmartPlaylistMatchMode.All,
            rules = listOf(
                SmartPlaylistRule.GenreMatches("rock", TextRuleMode.Contains),
                SmartPlaylistRule.FavoriteIs(true),
            ),
            sort = SmartPlaylistSort(SmartPlaylistSortField.PlayCount, SortDirection.Descending),
            limit = 1,
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )

        val result = engine.resolve(
            definition = playlist,
            songs = listOf(
                song(1L, title = "B", genre = "Rock"),
                song(2L, title = "A", genre = "Rock"),
                song(3L, title = "C", genre = "Jazz"),
            ),
            favoriteSongIds = setOf(1L, 2L),
            playCounts = mapOf(1L to 2, 2L to 7),
        )

        assertEquals(2, result.totalMatchedBeforeLimit)
        assertEquals(listOf(2L), result.songs.map(Song::id))
    }

    @Test
    fun resolve_emptyRulesMeansAllSongs() {
        val playlist = SmartPlaylist(
            id = 1L,
            name = "All",
            sort = SmartPlaylistSort(SmartPlaylistSortField.Title, SortDirection.Ascending),
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )

        val result = engine.resolve(
            definition = playlist,
            songs = listOf(song(2L, "Bravo"), song(1L, "Alpha")),
            favoriteSongIds = emptySet(),
            playCounts = emptyMap(),
        )

        assertEquals(listOf(1L, 2L), result.songs.map(Song::id))
    }

    @Test
    fun artistSortFallsBackToTrackArtistWhenAlbumArtistIsBlank() {
        val playlist = SmartPlaylist(
            id = 2L,
            name = "By artist",
            sort = SmartPlaylistSort(SmartPlaylistSortField.Artist, SortDirection.Ascending),
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )

        val result = engine.resolve(
            definition = playlist,
            songs = listOf(
                song(1L, "B track").copy(artist = "B Artist", albumArtist = ""),
                song(2L, "A track").copy(artist = "A Artist"),
            ),
            favoriteSongIds = emptySet(),
            playCounts = emptyMap(),
        )

        assertEquals(listOf(2L, 1L), result.songs.map(Song::id))
    }

    @Test
    fun resolveAllMatchesIndependentResolution() {
        val playlists = listOf(
            SmartPlaylist(
                id = 1L,
                name = "Titles",
                rules = listOf(SmartPlaylistRule.TitleContains("a")),
                sort = SmartPlaylistSort(SmartPlaylistSortField.Title, SortDirection.Ascending),
                limit = 1,
                createdAtMs = 1L,
                updatedAtMs = 1L,
            ),
            SmartPlaylist(
                id = 2L,
                name = "Formats",
                rules = listOf(SmartPlaylistRule.FileFormatIs("mp3")),
                sort = SmartPlaylistSort(SmartPlaylistSortField.Duration, SortDirection.Descending),
                createdAtMs = 1L,
                updatedAtMs = 1L,
            ),
        )
        val songs = listOf(
            song(1L, "Bravo").copy(durationMs = 100L),
            song(2L, "Alpha").copy(durationMs = 200L, fileName = "2.flac", audioFormat = "FLAC"),
            song(3L, "Gamma").copy(durationMs = 300L),
        )

        val batch = engine.resolveAll(playlists, songs, emptySet(), emptyMap(), nowMs = 10_000L)
        val independent = playlists.map {
            engine.resolve(it, songs, emptySet(), emptyMap(), nowMs = 10_000L)
        }

        assertEquals(independent, batch)
    }

    @Test
    fun recentlyAddedRejectsOverflowingOrWildlyFutureTimestamps() {
        val playlist = SmartPlaylistDefaults.builtIns()
            .first { it.builtInType == BuiltInSmartPlaylistType.RecentlyAdded }
        val nowMs = 1_000_000L
        val result = engine.resolve(
            definition = playlist,
            songs = listOf(
                song(1L, "Valid").copy(dateAddedSeconds = (nowMs / 1_000L) - 1L),
                song(2L, "Future").copy(dateAddedSeconds = Long.MAX_VALUE),
                song(3L, "Unknown date").copy(dateAddedSeconds = 0L),
            ),
            favoriteSongIds = emptySet(),
            playCounts = emptyMap(),
            nowMs = nowMs,
        )

        assertEquals(listOf(1L), result.songs.map(Song::id))
    }

    @Test
    fun folderAndFormatRulesUseTheSameNormalizedValuesAsTheirDirectFields() {
        val playlist = SmartPlaylist(
            id = 5L,
            name = "Scoped",
            rules = listOf(
                SmartPlaylistRule.FolderContains("music/live"),
                SmartPlaylistRule.FileFormatIs(".MP3"),
            ),
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )

        val result = engine.resolve(
            definition = playlist,
            songs = listOf(
                song(1L, "Match").copy(
                    audioFormat = "MP3",
                    fileName = "recording.flac",
                    libraryPath = "/storage/emulated/0/Music/Live/recording.flac",
                ),
                song(2L, "Wrong format").copy(
                    audioFormat = "OGG",
                    fileName = "recording.ogg",
                    libraryPath = "/storage/emulated/0/Music/Live/recording.ogg",
                ),
            ),
            favoriteSongIds = emptySet(),
            playCounts = emptyMap(),
        )

        assertEquals(listOf(1L), result.songs.map(Song::id))
    }

    @Test
    fun playCountsUseTitleThenIdAndKeepExactTiesStableAcrossLimits() {
        val songs = listOf(song(1, "b"), song(2, "A"), song(3, "a"), song(3, "A"), song(4, "z"))
        val playlist = SmartPlaylist(
            id = 1L, name = "Counts", createdAtMs = 0L, updatedAtMs = 0L,
            sort = SmartPlaylistSort(SmartPlaylistSortField.PlayCount, SortDirection.Descending),
        )
        val counts = mapOf(1L to 1, 2L to 1, 3L to 1)
        val expected = listOf(songs[0], songs[2], songs[3], songs[1], songs[4])
        assertEquals(expected, engine.resolve(playlist, songs, emptySet(), counts).songs)
        assertEquals(expected.take(2), engine.resolve(playlist.copy(limit = 2), songs, emptySet(), counts).songs)
    }

    private fun song(
        id: Long,
        title: String,
        genre: String = "",
    ): Song {
        return Song(
            id = id,
            title = title,
            isExplicit = false,
            artist = "Artist",
            album = "Album",
            releaseYear = null,
            genre = genre,
            audioFormat = "MP3",
            audioQuality = null,
            fileName = "$id.mp3",
            albumId = 1L,
            durationMs = 180_000L,
            trackNumber = 1,
            discNumber = 1,
            dateAddedSeconds = id,
            uri = TestUri(),
            artUri = null,
        )
    }
}

class SmartPlaylistCodecTest {
    @Test
    fun serialize_roundTripsUserDefinitionsAndIgnoresBuiltIns() {
        val playlist = SmartPlaylist(
            id = 12L,
            name = "Late Night",
            matchMode = SmartPlaylistMatchMode.Any,
            rules = listOf(
                SmartPlaylistRule.TitleContains("moon"),
                SmartPlaylistRule.PlayCount(NumericOperator.GreaterThan, 3),
            ),
            sort = SmartPlaylistSort(SmartPlaylistSortField.Random, SortDirection.Ascending),
            limit = 25,
            createdAtMs = 10L,
            updatedAtMs = 20L,
        )
        val serialized = serializeSmartPlaylists(
            listOf(
                SmartPlaylistDefaults.builtIns().first(),
                playlist,
            ),
        )

        assertEquals(listOf(playlist), deserializeSmartPlaylists(serialized))
    }

    @Test
    fun serialize_roundTripsAnEmptyTitleRuleAddedByTheEditor() {
        val playlist = SmartPlaylist(
            id = 13L,
            name = "Draft",
            rules = listOf(SmartPlaylistRule.TitleContains("")),
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )

        assertEquals(
            listOf(playlist),
            deserializeSmartPlaylists(serializeSmartPlaylists(listOf(playlist))),
        )
    }

    @Test
    fun deserializationKeepsOnlyTheFirstDefinitionForDuplicateIds() {
        val first = SmartPlaylist(
            id = 12L,
            name = "First",
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )
        val duplicate = first.copy(name = "Duplicate")

        assertEquals(listOf(first), deserializeSmartPlaylists(serializeSmartPlaylists(listOf(first, duplicate))))
    }

    @Test
    fun malformedMatchModeIsRejectedInsteadOfBecomingMatchAll() {
        val playlist = SmartPlaylist(
            id = 12L,
            name = "Corrupt",
            matchMode = SmartPlaylistMatchMode.Any,
            createdAtMs = 10L,
            updatedAtMs = 20L,
        )
        val serialized = serializeSmartPlaylists(listOf(playlist)).replace("Any", "UnknownMode")

        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists(serialized))
    }

    @Test
    fun unknownVersionAndVersionedUnknownSortAreRejected() {
        val playlist = SmartPlaylist(
            id = 12L,
            name = "Corrupt",
            createdAtMs = 10L,
            updatedAtMs = 20L,
        )
        val serialized = serializeSmartPlaylists(listOf(playlist))

        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists("v99:${serialized.removePrefix("v1:")}"))
        assertEquals(
            emptyList<SmartPlaylist>(),
            deserializeSmartPlaylists(serialized.replace("Title", "FutureSort")),
        )
    }

    @Test
    fun extraFieldsDoNotChangeCurrentRuleSemantics() {
        val playlist = SmartPlaylist(
            id = 12L,
            name = "Strict",
            rules = listOf(SmartPlaylistRule.FavoriteIs(true)),
            createdAtMs = 10L,
            updatedAtMs = 20L,
        )
        val serialized = serializeSmartPlaylists(listOf(playlist))
            .replace(
                Base64.getUrlEncoder().withoutPadding().encodeToString("favorite:true".toByteArray()),
                Base64.getUrlEncoder().withoutPadding().encodeToString("favorite:true:future".toByteArray()),
            )

        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists(serialized))
    }
}
