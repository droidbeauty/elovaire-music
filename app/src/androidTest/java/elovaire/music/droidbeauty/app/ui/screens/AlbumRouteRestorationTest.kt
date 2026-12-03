package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumRouteRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun refreshedAlbumIdentitySurvivesRestoration() {
        val song = Song(
            id = 1L, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "track.mp3", albumId = 10L, durationMs = 1_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://test/track"), artUri = null,
        )
        val original = Album(10L, "Original", "Artist", null, 1, 1_000L, listOf(song))
        val replacement = original.copy(id = 20L, title = "Refreshed")
        var albums by mutableStateOf(listOf(original))
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            val album = rememberRoutedAlbum(10L, albums, albums.associateBy(Album::id))
            Text(album?.title ?: "Missing")
        }
        rule.onNodeWithText("Original").assertIsDisplayed()
        rule.runOnIdle { albums = listOf(replacement) }
        rule.onNodeWithText("Refreshed").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Refreshed").assertIsDisplayed()
    }
}
