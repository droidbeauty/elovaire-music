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
    fun clearingIndexedQueryRestoresOriginalOrderAndDuplicates() {
        val songs = listOf(track, track.copy(id = 2L, title = "A"), track)
        val index = buildPickerSongSearchIndex(songs)
        assertEquals(songs, searchIndexedSongsForPicker(index, NormalizedSearchQuery.from("  ")))
    }
}
