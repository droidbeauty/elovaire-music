package elovaire.music.droidbeauty.app.ui.screens.nowplaying

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.uiautomator.UiDevice
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.OfflineCollectionActions
import elovaire.music.droidbeauty.app.core.OfflineCollectionStatus
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.incompleteOfflineCollectionCopy
import elovaire.music.droidbeauty.app.ui.i18n.offlineCollectionCopy
import elovaire.music.droidbeauty.app.ui.screens.LocalSongMenuActions
import elovaire.music.droidbeauty.app.ui.screens.OfflineCollectionControl
import elovaire.music.droidbeauty.app.ui.screens.SongMenuActions
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineCollectionControlInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test fun everyLanguageHasCollectionCopy() {
        AppLanguage.entries.forEach { language ->
            assertTrue(offlineCollectionCopy(language).networkPolicy.isNotBlank())
            assertTrue(offlineCollectionCopy(language).transferred.isNotBlank())
            assertTrue(incompleteOfflineCollectionCopy(language).isNotBlank())
        }
        assertTrue(!incompleteOfflineCollectionCopy(AppLanguage.English).endsWith('.'))
        assertTrue(!offlineCollectionCopy(AppLanguage.English).networkPolicy.endsWith('.'))
    }

    @Test fun downloadRetryAndConfirmedRemoval() {
        val actions = FakeActions()
        show(actions, true)
        rule.onNodeWithContentDescription("Offline music").performClick()
        rule.onNodeWithText("Downloads use an unmetered connection").assertIsDisplayed()
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Transferred: 0 / 1").assertIsDisplayed()
        rule.runOnIdle { actions.state.value = OfflineCollectionStatus(1, 0, 0, 1) }
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Remove offline download?").assertIsDisplayed()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        rule.onNodeWithText("Transferred: 0 / 1").assertIsDisplayed()
        rule.runOnIdle { assertEquals(listOf("download", "retry"), actions.calls) }
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Remove offline download?").assertIsDisplayed()
        rule.onNodeWithText("Remove").performClick()
        rule.runOnIdle { assertEquals(listOf("download", "retry", "remove"), actions.calls) }
    }

    @Test fun incompleteMembershipCannotBeDownloaded() {
        show(FakeActions(), false)
        rule.onNodeWithContentDescription("Offline music").performClick()
        rule.onNodeWithText("The library is not ready or some tracks are unavailable").assertIsDisplayed()
        rule.onNodeWithText("Download").assertIsNotEnabled()
    }

    @Test fun polishLargeTextKeepsActionsReachable() {
        show(FakeActions(), true, AppLanguage.Polish, true)
        rule.onNodeWithContentDescription("Muzyka offline").performClick()
        rule.onNodeWithText("Pobieranie korzysta z połączenia bez limitu danych").assertIsDisplayed()
        rule.onNodeWithText("Pobierz").performScrollTo().assertIsDisplayed()
    }

    private fun show(actions: FakeActions, complete: Boolean, language: AppLanguage = AppLanguage.English, large: Boolean = false) {
        val song = Song(id = 1, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "FLAC", audioQuality = null, fileName = "song.flac",
            albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.parse("elovaire-network://source?path=song.flac"), artUri = null)
        rule.setContent {
            ElovaireTheme(if (large) ThemeMode.Dark else ThemeMode.Light, TextSizePreset.Default) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalAppLanguage provides language,
                    LocalDensity provides Density(density.density, if (large) 1.5f else density.fontScale),
                    LocalSongMenuActions provides SongMenuActions(offlineCollections = actions)) {
                    OfflineCollectionControl("album", 1, "Album", listOf(song), complete)
                }
            }
        }
    }

    private class FakeActions : OfflineCollectionActions {
        val calls = mutableListOf<String>()
        val state = MutableStateFlow(OfflineCollectionStatus(0, 0, 0, 0))
        override fun supports(song: Song) = true
        override fun observe(kind: String, id: Long) = state
        override suspend fun download(kind: String, id: Long, songs: List<Song>): Int {
            calls += "download"; state.value = OfflineCollectionStatus(1, 0, 1, 0); return 1
        }
        override suspend fun retry(kind: String, id: Long): Int {
            calls += "retry"; state.value = OfflineCollectionStatus(1, 0, 1, 0); return 1
        }
        override suspend fun remove(kind: String, id: Long): Int {
            calls += "remove"; state.value = OfflineCollectionStatus(0, 0, 0, 0); return 1
        }
    }
}
