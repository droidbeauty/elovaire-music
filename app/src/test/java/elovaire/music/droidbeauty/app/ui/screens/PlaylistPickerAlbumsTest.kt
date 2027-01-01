package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.testing.testSong
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistPickerAlbumsTest {
    @Test
    fun pickerKeepsFirstMetadataAndSortsTracksWithoutMutatingCandidates() {
        val first = testSong(8L, artist = "Zed", album = "First").copy(trackNumber = 0, durationMs = Long.MAX_VALUE)
        val earlier = testSong(3L).copy(trackNumber = 2, dateAddedSeconds = 5)
        val later = earlier.copy(id = 1L, dateAddedSeconds = 6)
        val tie = earlier.copy(id = 4L)
        val unknownDisc = earlier.copy(id = 7L, discNumber = 0)
        val other = testSong(5L, artist = "Alice", albumId = 2L)
        val input = listOf(first, other, later, tie, unknownDisc, earlier)
        val albums = playlistPickerAlbums(input)
        assertEquals(listOf(2L, 1L), albums.map { it.id })
        val album = albums.last()
        assertEquals("Zed", album.artist)
        assertEquals("First", album.title)
        assertEquals(listOf(earlier, tie, later, first, unknownDisc), album.songs)
        assertEquals(Long.MAX_VALUE, album.durationMs)
        assertEquals(first, input.first())
    }
}
