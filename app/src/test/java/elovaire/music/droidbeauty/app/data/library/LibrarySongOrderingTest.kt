package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.testing.testSong
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySongOrderingTest {
    @Test
    fun mixedImportDatesRetainInputOrderForEqualSourceKeys() {
        val songs = listOf(2L, 4L, 1L, 3L, 1L, 5L, 6L, 7L).mapIndexed { index, id ->
            testSong(id).copy(title = "Row $index", dateAddedSeconds = id / 3)
        }.toMutableList()
        val expected = songs.sortedWith(compareByDescending<Song> { it.dateAddedSeconds }
            .thenBy { MediaIdentityResolver.stableKey(it) })
        sortLibrarySongsInPlace(songs)
        assertEquals(expected, songs)
    }

    @Test
    fun equalDateAddedSongsUseStableIdentityAsTieBreaker() {
        val first = testSong(id = 1L)
        val second = testSong(id = 2L)
        val songs = mutableListOf(second, first)

        sortLibrarySongsInPlace(songs)

        assertEquals(listOf(first, second), songs)
    }
}
