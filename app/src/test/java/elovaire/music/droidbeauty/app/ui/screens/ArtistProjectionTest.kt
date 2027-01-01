package elovaire.music.droidbeauty.app.ui.screens

import android.net.TestUri
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyAlbum
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistProjectionTest {
    @Test
    fun genreNamesPreserveMusicInitials() {
        assertEquals("Alternative R&B", displayGenre(" alternative r&b "))
        assertEquals("Hip-Hop", displayGenre("HIP-HOP"))
        assertEquals("EDM", displayGenre("edm"))
    }

    @Test
    fun duplicateReleaseTitlesStillRequireAYearMatchAndLocalRemainderIsSorted() {
        fun local(id: Long, name: String, year: Int) = Album(id, name, "Artist", null, 1, 1000L,
            listOf(song(id, "Track").copy(releaseYear = year)))
        val rows = listOf(local(1, "Same", 2001), local(2, "Beta", 2010), local(3, "SAME", 2002), local(4, "Alpha", 2010))
        val remote = listOf(ArtistDiscographyAlbum("same", "2002"), ArtistDiscographyAlbum("SAME", "2004"))
        assertEquals(listOf(3L, null, 4L, 2L, 1L), artistReleases("artist", rows, remote).map { it.local?.id })
    }

    @Test
    fun releasesUseTheRightArtistAndPreserveDatePrecision() {
        val album = Album(1L, "Album", "Artist", null, 1, 1000L, listOf(song(1, "Track")))
        val other = album.copy(id = 2L, artist = "Another artist")
        val offline = album.copy(id = 3L, title = "Local only")
        val remote = ArtistDiscographyAlbum("ALBUM", "2005-04-03", "group")
        val releases = artistReleases("Artist", listOf(other, album, offline), listOf(remote))
        assertEquals(listOf(album, offline), releases.map { it.local })
        assertEquals("April 3, 2005", artistReleaseDate(remote.firstReleaseDate!!, AppLanguage.English))
        assertEquals("2005", artistReleaseDate("2005", AppLanguage.English))
        assertEquals("April 2005", artistReleaseDate("2005-04", AppLanguage.English))
    }

    @Test
    fun topArtistSongs_matchesStableFullSortForLargeArtist() {
        val songs = listOf(
            song(1L, "zeta"),
            song(2L, "Alpha"),
            song(3L, "alpha"),
            song(4L, "Beta"),
            song(5L, "gamma"),
            song(6L, "delta"),
            song(7L, "epsilon"),
            song(8L, "eta"),
        )
        val playCounts = mapOf(
            1L to 4,
            2L to 7,
            3L to 7,
            4L to 7,
            5L to 6,
            6L to 5,
            7L to 3,
            8L to 2,
        )
        val reference = songs
            .sortedWith(
                compareByDescending<Song> { playCounts[it.id] ?: 0 }
                    .thenBy { it.title.lowercase() },
            )
            .take(5)

        assertEquals(reference, topArtistSongs(songs, playCounts))
    }

    private fun song(id: Long, title: String) = Song(
        id = id,
        title = title,
        isExplicit = false,
        artist = "Artist",
        album = "Album",
        releaseYear = null,
        genre = "Genre",
        audioFormat = "MP3",
        audioQuality = null,
        fileName = "$id.mp3",
        albumId = 1L,
        durationMs = 1_000L,
        trackNumber = id.toInt(),
        discNumber = 1,
        dateAddedSeconds = id,
        uri = TestUri("content://artist/$id"),
        artUri = null,
    )
}
