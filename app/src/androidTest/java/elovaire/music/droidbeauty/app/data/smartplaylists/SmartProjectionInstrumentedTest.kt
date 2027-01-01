package elovaire.music.droidbeauty.app.data.smartplaylists

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartProjectionInstrumentedTest {
    private val track = Song(
        id = 1, title = " Track  One ", isExplicit = false, artist = "artist", album = "album",
        releaseYear = null, genre = "pop", audioFormat = "MP3", audioQuality = null, fileName = "1.mp3",
        albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
        uri = Uri.parse("content://fixture/1"), artUri = null, libraryPath = "Music/Pop",
    )

    @Test
    fun folderFormatWhitespaceAndShuffleDirectionChangeMembership() {
        val list = SmartPlaylistDefaults.newUserPlaylist(42, 1)
        val song = track.copy(title = "\u0085New\u00a0 Wave", libraryPath = "Music\\Pop\\live.wav",
            audioFormat = " .MP3 ", fileName = "live.wav")
        fun matches(rule: SmartPlaylistRule) =
            SmartPlaylistEngine.resolve(list.copy(rules = listOf(rule)), listOf(song), emptySet(), emptyMap()).songs
        assertEquals(emptyList<Song>(), matches(SmartPlaylistRule.FolderContains("live")))
        assertEquals(listOf(song), matches(SmartPlaylistRule.FolderContains("Music/Pop")))
        assertEquals(listOf(song), matches(SmartPlaylistRule.FileFormatIs("MP3")))
        assertEquals("new wave", song.title.normalizeSmartText())
        val songs = List(12) { song.copy(id = it + 1L) }
        for (rules in listOf(emptyList(), listOf(SmartPlaylistRule.TitleContains("new wave")))) {
            fun order(direction: SortDirection) = SmartPlaylistEngine.resolve(
                list.copy(sort = SmartPlaylistSort(SmartPlaylistSortField.Random, direction), rules = rules, limit = null),
                songs, emptySet(), emptyMap(),
            ).songs
            val ascending = order(SortDirection.Ascending)
            assertEquals(songs.size, ascending.size)
            assertEquals(ascending.reversed(), order(SortDirection.Descending))
        }
    }

    @Test
    fun previewAndOrderingRespectRulesDuplicatesAndTime() {
        val songs = listOf(track, track.copy(mediaKind = AudioMediaKind.Audiobook), track, track.copy(id = 2))
        val rules = listOf(
            SmartPlaylistRule.TitleContains("track\tone"), SmartPlaylistRule.ArtistContains("Artist"),
            SmartPlaylistRule.AlbumContains("Album"), SmartPlaylistRule.GenreMatches("Pop", TextRuleMode.Is),
            SmartPlaylistRule.FavoriteIs(true), SmartPlaylistRule.DurationBetween(999, 1001),
            SmartPlaylistRule.PlayCount(NumericOperator.GreaterThan, 1), SmartPlaylistRule.FileFormatIs(".mp3"),
            SmartPlaylistRule.FolderContains("music"),
        )
        val projection = SmartPlaylistEngine.Projection(songs)
        val counts = mapOf(1L to 2)
        val favorites = setOf(1L)
        val definitions = SmartPlaylistSortField.entries.flatMap { field ->
            SortDirection.entries.map { direction ->
                SmartPlaylistDefaults.newUserPlaylist(field.ordinal * 2L + direction.ordinal, 1).copy(
                    rules = rules, sort = SmartPlaylistSort(field, direction), limit = 1,
                )
            }
        }
        val ordered = projection.evaluate(definitions, favorites, counts, 1000, false).results
        ordered.forEach { result ->
            assertEquals(2, result.totalMatchedBeforeLimit)
            assertEquals(listOf(track), result.songs)
            val preview = projection.evaluate(listOf(result.playlist), favorites, counts, 1000, true)
            assertEquals(1, preview.previewCount)
            assertEquals(0, preview.results.size)
        }
        val recent = SmartPlaylistDefaults.builtIns(1000).filter { it.builtInType == BuiltInSmartPlaylistType.RecentlyAdded }
        val last = 1000 + RecentlyAddedWindowMs
        fun at(time: Long) = projection.evaluate(recent, favorites, counts, time, false)
        assertEquals(last + 1, at(last).nextChangeMs)
        assertEquals(0, at(last + 1).results.single().totalMatchedBeforeLimit)
        assertEquals(3, at(last).results.single().totalMatchedBeforeLimit)
    }

    @Test
    fun largeRuleBlocksRoundTripAndMalformedNamesAreRejected() {
        val playlist = SmartPlaylistDefaults.newUserPlaylist(7L, 10L).copy(
            rules = List(12) { SmartPlaylistRule.TitleContains("音".repeat(400) + it) } +
                SmartPlaylistRule.FolderContains(" Music "),
        )
        val encoded = serializeSmartPlaylists(listOf(playlist))
        assertEquals(listOf(playlist), deserializeSmartPlaylists(encoded))
        val fields = encoded.split('\u001f').toMutableList()
        val malformed = fields.toMutableList().apply { set(3, "IA") }
        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists(malformed.joinToString("\u001f")))
        fields[1] = "_w"
        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists(fields.joinToString("\u001f")))
        assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists(encoded + "\u001f".repeat(100_000)))
    }

    @Test
    fun editorAndList() {
        val now = 1_800_000_000_000L
        val definitions = SmartPlaylistDefaults.builtIns(now) + List(10) { index ->
            SmartPlaylistDefaults.newUserPlaylist(index.toLong(), now).copy(
                rules = listOf(SmartPlaylistRule.TitleContains("track"), SmartPlaylistRule.ArtistContains("$index")),
                sort = SmartPlaylistSort(SmartPlaylistSortField.entries[index % 8], SortDirection.Descending),
                limit = if (index % 2 == 0) 100 else null,
            )
        }
        for (size in listOf(1000, 10000, 50000)) {
            val songs = List(size) { i ->
                Song(
                    id = i.toLong(), title = "Track ${i * 131 % size}", isExplicit = false,
                    artist = "Artist ${i % 100}", album = "Album ${i % 500}", genre = "Genre ${i % 12}",
                    releaseYear = null, audioFormat = "MP3", audioQuality = null, fileName = "$i.mp3",
                    albumId = i % 500L, durationMs = 180000L, trackNumber = 1, discNumber = 1,
                    dateAddedSeconds = now / 1000 - i, uri = Uri.parse("content://fixture/$i"), artUri = null,
                )
            }
            val favorites = (0L until size.toLong() step 5).toSet()
            val counts = favorites.associateWith { 3 }
            val editor = definitions.last().copy(rules = listOf(SmartPlaylistRule.TitleContains("track")))
            val projection = SmartPlaylistEngine.Projection(songs)
            val all = editor.copy(rules = emptyList())
            assertEquals(size, projection.evaluate(listOf(all), favorites, counts, now, true).previewCount)
            val count = projection.evaluate(listOf(editor), favorites, counts, now, true).previewCount
            assertEquals(size, count)
            val results = projection.evaluate(definitions, favorites, counts, now, false).results
            assertEquals(definitions.size, results.size)
        }
    }
}
