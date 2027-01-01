package elovaire.music.droidbeauty.app.domain.search

import android.net.Uri
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchBoundaryInstrumentedTest {
    private val track = Song(
        id = 1L, title = "Clean", isExplicit = false, artist = "Clean Bandit", album = "Studio",
        releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = "song.mp3",
        albumId = 1L, durationMs = 1000L, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1L,
        uri = Uri.parse("content://fixture/1"), artUri = null,
    )

    @Test
    fun unicodeBoundariesAndLiteralTitleWordsSurviveIndexing() {
        val longQuery = "🎸".repeat(MAX_SEARCH_QUERY_CODE_POINTS)
        assertEquals(longQuery, limitSearchQueryInput(longQuery + "a".repeat(8192)))
        assertEquals("कु", normalizeSearchQueryText("कु"))
        assertEquals("rock roll live", normalizeSearchQueryText("Rock—Roll\u00a0Live"))
        val song = track.copy(title = "Clean Slate", artist = "Studio", albumArtist = "---")
        assertEquals(listOf(song), searchSongsForPicker(listOf(song), "clean slate"))
        val entry = artistSearchHistoryEntry(song)
        assertEquals("Studio", entry.title)
        assertEquals(listOf(entry), sanitizeSearchHistory(listOf(entry), buildSearchIndex(listOf(song), emptyList())))
        val band = track.copy(artist = "🎸uitar Night")
        assertEquals(listOf(band), searchSongsForPicker(listOf(band), "🎸n"))
    }

    @Test
    fun metadataKeywordsCannotCollapseUnrelatedArtistHistoryOrEraseATitle() {
        val songs = listOf(track, track.copy(id = 2L, artist = "Bandit", title = "Explicit"))
        val index = buildSearchIndex(songs, emptyList())
        val history = songs.map(::artistSearchHistoryEntry)
        assertEquals(2, index.artists.size)
        assertEquals(history, sanitizeSearchHistory(history, index))
        assertEquals("clean", index.songs.first().normalizedTitle)
        assertEquals(listOf(2L), searchSongsForPicker(songs, "explicit").map(Song::id))
    }

    @Test
    fun previewsPreserveLateMatchesAndReturnEmptyCategoriesForMisses() {
        val songs = listOf(track, track.copy(id = 2L, title = "Northern Signal"))
        val index = buildSearchIndex(songs, emptyList())
        fun preview(raw: String) = buildSearchResults(
            query = NormalizedSearchQuery.from(raw),
            sortMode = SearchSortMode.Title,
            index = index,
            includeAllSongs = false,
        )

        assertEquals(SearchResults(), preview("zzzzzz"))
        assertEquals(SearchResults(matchingSongs = listOf(songs.last()), totalSongMatchCount = 1), preview("signal"))
        assertEquals(listOf("Clean Bandit"), preview("bandit").matchingArtists.map { it.name })
    }

    @Test
    fun clearingIndexedQueryRestoresOriginalOrderAndDuplicates() {
        val songs = listOf(track, track.copy(id = 2L, title = "A"), track)
        val index = buildPickerSongSearchIndex(songs)
        assertEquals(songs, searchIndexedSongsForPicker(index, NormalizedSearchQuery.from("  ")))
    }
}
