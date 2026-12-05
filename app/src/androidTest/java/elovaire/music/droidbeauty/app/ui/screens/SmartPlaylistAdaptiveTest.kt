package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistActionCopy
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistDeleteCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartPlaylistAdaptiveTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun deleteConfirmationStaysOnOneSideOfBookHinge() {
        val playlist = SmartPlaylist(id = 1, name = "Smart mix", createdAtMs = 0, updatedAtMs = 0)
        rule.setContent {
            val density = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val hinge = with(density) { Rect((maxWidth / 2 - 5.dp).toPx(), 0f, (maxWidth / 2 + 5.dp).toPx(), maxHeight.toPx()) }
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English,
                    LocalRootWindowHinges provides RootWindowHinges(book = hinge, bookSeparating = true)) {
                    MaterialTheme {
                        SmartPlaylistDetailScreen(
                            playlist = playlist, songs = emptyList(), favoriteSongIds = emptySet(),
                            songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                            bottomPadding = 0.dp, onBack = {}, onEdit = {}, onDelete = {},
                            onPlay = { _, _, _ -> }, onSongSelected = { _, _, _ -> }, onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithContentDescription(smartPlaylistActionCopy(AppLanguage.English).delete).performClick()
        rule.onNodeWithText(smartPlaylistDeleteCopy(AppLanguage.English).title).assertIsDisplayed()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val title = requireNotNull(device.findObject(By.text(smartPlaylistDeleteCopy(AppLanguage.English).title))).visibleBounds
        val confirm = requireNotNull(device.findObject(By.text(uiPhrase(AppLanguage.English, UiPhrase.Delete)))).visibleBounds
        val hingeX = device.displayWidth / 2
        assertTrue("Confirmation crosses the fold: title=$title, confirm=$confirm", title.right < hingeX && confirm.right < hingeX)
    }

    @Test
    fun confirmingDeleteDoesNotNavigateBeforeTheOwnerReportsSuccess() {
        val playlist = SmartPlaylist(id = 1, name = "Smart mix", createdAtMs = 0, updatedAtMs = 0)
        var deleted: Long? = null
        var backCount = 0
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                MaterialTheme {
                    SmartPlaylistDetailScreen(
                        playlist = playlist, songs = emptyList(), favoriteSongIds = emptySet(),
                        songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                        bottomPadding = 0.dp, onBack = { backCount++ }, onEdit = {}, onDelete = { deleted = it },
                        onPlay = { _, _, _ -> }, onSongSelected = { _, _, _ -> }, onToggleFavorite = {},
                    )
                }
            }
        }
        rule.onNodeWithContentDescription(smartPlaylistActionCopy(AppLanguage.English).delete).performClick()
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Delete)).performClick()
        rule.runOnIdle {
            assertEquals(playlist.id, deleted)
            assertEquals(0, backCount)
        }
    }

    @Test
    fun smartPlaylistKeepsActionsAndSongsClearOfBookHinge() {
        val display = rule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = rule.activity.resources.configuration.fontScale,
        )
        val rtl = mutableStateOf(false)
        val folded = mutableStateOf(false)
        val playlist = SmartPlaylist(id = 1, name = "Smart mix", createdAtMs = 0, updatedAtMs = 0)
        val song = Song(id = 2, title = "Example song", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = "song.mp3",
            albumId = 1, durationMs = 120_000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.EMPTY, artUri = null)
        var selected: Long? = null
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (folded.value) RootWindowHinges() else RootWindowHinges(book = hinge, bookSeparating = true),
            ) {
                MaterialTheme {
                    Box(Modifier.width(if (folded.value) 600.dp else 840.dp).height(800.dp)) {
                        SmartPlaylistDetailScreen(
                            playlist = playlist, songs = listOf(song), favoriteSongIds = emptySet(),
                            songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                            bottomPadding = 0.dp, onBack = {}, onEdit = {}, onDelete = {}, onPlay = { _, _, _ -> },
                            onSongSelected = { chosen, _, _ -> selected = chosen.id }, onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        val summary = rule.onNodeWithTag("smart_playlist_summary").getUnclippedBoundsInRoot()
        val songs = rule.onNodeWithTag("smart_playlist_songs").getUnclippedBoundsInRoot()
        assertTrue("Summary overlaps hinge: $summary", summary.right.value <= 420f)
        assertTrue("Songs overlap hinge: $songs", songs.left.value >= 430f)
        rule.onNodeWithText("Example song").performClick()
        rule.runOnIdle { assertEquals(2L, selected) }
        rule.activity.cacheDir.resolve("smart-playlist-book-layout.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { folded.value = true }
        rule.onNodeWithText("Example song").assertIsDisplayed()
        rule.runOnIdle { folded.value = false; rtl.value = true }
        val rtlSummary = rule.onNodeWithTag("smart_playlist_summary").getUnclippedBoundsInRoot()
        val rtlSongs = rule.onNodeWithTag("smart_playlist_songs").getUnclippedBoundsInRoot()
        assertTrue("RTL summary overlaps hinge: $rtlSummary", rtlSummary.left.value >= 430f)
        assertTrue("RTL songs overlap hinge: $rtlSongs", rtlSongs.right.value <= 420f)
        rule.onNodeWithText("Example song").assertIsDisplayed()
    }
}
