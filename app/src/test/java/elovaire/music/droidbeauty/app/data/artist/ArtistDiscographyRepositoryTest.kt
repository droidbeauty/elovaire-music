package elovaire.music.droidbeauty.app.data.artist

import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ArtistDiscographyRepositoryTest {
    @Test
    fun impossibleReleaseDatesCannotSortAheadOfKnownDates() {
        val dates = listOf("2023-02-29", "2024-02-29", "2024-13", "2024-06", "0000", "2022")
        val albums = selectMusicBrainzArtistDiscography("Artist", dates.map {
            MusicBrainzReleaseGroup(it, "Album", it, listOf("Artist"))
        })
        assertEquals(listOf("2024-06", "2024-02-29", "2022", null, null, null), albums.map { it.firstReleaseDate })
    }

    @Test
    fun exactAndNormalizedCreditsKeepTheFirstEquivalentRelease() {
        val first = MusicBrainzReleaseGroup("One Album", "Album", "2020", listOf("Example Artist"))
        val duplicate = first.copy(title = "one  album", artistNames = listOf("example\tartist"))
        val second = first.copy(title = "Été", artistNames = listOf(" EXAMPLE   ARTIST "))
        assertEquals(
            listOf(ArtistDiscographyAlbum("One Album", "2020"), ArtistDiscographyAlbum("Été", "2020")),
            selectMusicBrainzArtistDiscography("Example Artist", listOf(first, duplicate, second)),
        )
    }

    @Test
    fun disabledOnlineServicesDoNotStartAnArtistMetadataRequest() = runBlocking {
        var connectionAttempts = 0
        val transport = BoundedHttpTransport(openConnection = { url ->
            connectionAttempts += 1
            throw java.io.IOException("Unexpected request to $url")
        })
        val reader = CachedArtistDiscographyReader(
            context = null,
            transport = transport,
            onlineServicesEnabled = { false },
        )

        val result = reader.discography("Artist")

        assertSame(ArtistDiscographyResult.Unavailable, result)
        assertEquals(0, connectionAttempts)
    }

    @Test
    fun selectionKeepsOnlyTheRequestedArtistsAlbumsAndOrdersNewestFirst() {
        assertEquals(
            listOf(
                ArtistDiscographyAlbum("Newest Album", "2024-03-12"),
                ArtistDiscographyAlbum("Older Album", "1998"),
            ),
            selectMusicBrainzArtistDiscography(
                artistName = "  example   artist ",
                groups = listOf(
                    MusicBrainzReleaseGroup(
                        title = "Older Album",
                        primaryType = "Album",
                        firstReleaseDate = "1998",
                        artistNames = listOf("Example Artist"),
                    ),
                    MusicBrainzReleaseGroup(
                        title = "Compilation",
                        primaryType = "Album",
                        firstReleaseDate = "2024-01-01",
                        artistNames = listOf("Various Artists"),
                    ),
                    MusicBrainzReleaseGroup(
                        title = "Not an Album",
                        primaryType = "Single",
                        firstReleaseDate = "2025",
                        artistNames = listOf("Example Artist"),
                    ),
                    MusicBrainzReleaseGroup(
                        title = "Newest Album",
                        primaryType = "Album",
                        firstReleaseDate = "2024-03-12",
                        artistNames = listOf("Example Artist"),
                    ),
                ),
            ),
        )
    }
}
