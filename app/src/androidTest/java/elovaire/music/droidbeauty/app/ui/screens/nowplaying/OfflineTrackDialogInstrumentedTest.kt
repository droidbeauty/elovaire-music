package elovaire.music.droidbeauty.app.ui.screens.nowplaying

import android.net.Uri
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.OfflineTrackActions
import elovaire.music.droidbeauty.app.data.library.network.OfflineSnapshotAvailability
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackStatus
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackTransferState
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.offlineTrackCopy
import elovaire.music.droidbeauty.app.ui.i18n.offlineSourceRemovalNotice
import elovaire.music.droidbeauty.app.ui.i18n.offlineFailureCopy
import elovaire.music.droidbeauty.app.ui.screens.OfflineTrackDialog
import elovaire.music.droidbeauty.app.ui.screens.LocalSongMenuActions
import elovaire.music.droidbeauty.app.ui.screens.SongMenuActions
import elovaire.music.droidbeauty.app.ui.screens.SongOverflowMenuButton
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTrackDialogInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun remoteTrackMenuOffersDownloadPauseRetryAndConfirmedRemoval() {
        val song = song(Uri.parse("elovaire-network://source?path=song.flac"))
        val actions = FakeOfflineActions()
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English,
                    LocalSongMenuActions provides SongMenuActions(offline = actions)) {
                    SongOverflowMenuButton(song, tint = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
        rule.onNodeWithContentDescription("Song options").performClick()
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Not started").assertIsDisplayed()
        saveScreenshot("offline-dialog-en.png")
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Waiting to download").assertIsDisplayed()
        rule.onNodeWithText("Done").assertIsDisplayed()
        rule.onNodeWithText("Pause").performClick()
        rule.onNodeWithText("Download paused").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText("Downloading...").assertIsDisplayed()
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Remove offline download?").assertIsDisplayed()
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Not started").assertIsDisplayed()
        assertEquals(listOf("download", "pause", "retry", "remove"), actions.calls)
    }

    @Test
    fun localTracksDoNotOfferOfflineControls() {
        val song = song(Uri.parse("content://test/song/1"))
        val actions = FakeOfflineActions()
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English,
                    LocalSongMenuActions provides SongMenuActions(offline = actions)) {
                    SongOverflowMenuButton(song, tint = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
        rule.onNodeWithContentDescription("Song options").performClick()
        rule.onNodeWithText("Download").assertDoesNotExist()
    }

    @Test
    fun dialogOffersPauseAndRetryForAnExplicitDownload() {
        val song = song(Uri.parse("elovaire-network://source?path=song.flac"))
        val actions = FakeOfflineActions()
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    OfflineTrackDialog(song, actions, onDismiss = {})
                }
            }
        }
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Pause").performClick()
        rule.onNodeWithText("Download paused").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText("Downloading...").assertIsDisplayed()
        assertEquals(listOf("download", "pause", "retry"), actions.calls)
    }

    @Test
    fun observationFailureShowsAnError() {
        val song = song(Uri.parse("elovaire-network://source?path=song.flac"))
        val actions = FakeOfflineActions().apply { failObserve = true }
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    OfflineTrackDialog(song, actions, onDismiss = {})
                }
            }
        }
        rule.onNodeWithText("Download unavailable").assertIsDisplayed()
    }

    @Test
    fun failedRequestIsShownAndOtherCollectionKeepsItsSnapshot() {
        val song = song(Uri.parse("elovaire-network://source?path=song.flac"))
        val actions = FakeOfflineActions()
        actions.failDownload = true
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    OfflineTrackDialog(song, actions, onDismiss = {})
                }
            }
        }
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Download unavailable").assertIsDisplayed()
        rule.runOnIdle {
            actions.failDownload = false
            actions.state.value = checkNotNull(actions.state.value).copy(
                explicitlyPinned = true, pinCount = 1, downloadState = OfflineTrackTransferState.Failed,
                failureKind = "RevisionUnavailable",
            )
        }
        rule.onNodeWithText("Server cannot verify this download").assertIsDisplayed()
        rule.runOnIdle {
            actions.state.value = checkNotNull(actions.state.value).copy(
                downloadState = OfflineTrackTransferState.Complete,
                snapshot = OfflineSnapshotAvailability.MissingOrCorrupt,
            )
        }
        rule.onNodeWithText("Offline copy is missing or damaged").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText("Downloading...").assertIsDisplayed()
        rule.runOnIdle { check("retry" in actions.calls) }
        rule.runOnIdle {
            actions.state.value = checkNotNull(actions.state.value).copy(
                explicitlyPinned = true, pinCount = 2, downloadState = OfflineTrackTransferState.Complete,
                snapshot = OfflineSnapshotAvailability.Verified,
            )
        }
        rule.onNodeWithText("Available offline").assertIsDisplayed()
        rule.onNodeWithText("Download unavailable").assertDoesNotExist()
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Remove offline download?").assertIsDisplayed()
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Available offline").assertIsDisplayed()
        rule.onNodeWithText("Download").assertIsDisplayed()
    }

    @Test
    fun largeTextMenuKeepsOfflineActionReachable() {
        val song = song(Uri.parse("elovaire-network://source?path=song.flac"))
        val actions = FakeOfflineActions()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish,
                LocalDensity provides Density(density.density, 1.5f),
                LocalSongMenuActions provides SongMenuActions(offline = actions)) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                    SongOverflowMenuButton(song, tint = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
        rule.onNodeWithContentDescription("Opcje utworu").performClick()
        rule.onNodeWithText("Pobierz").performScrollTo().assertIsDisplayed()
        saveScreenshot("offline-menu-pl-large.png")
    }

    @Test
    fun polishLargeTextDialogRemainsUsable() {
        val song = song(Uri.parse("elovaire-network://source?path=song.flac"))
        val actions = FakeOfflineActions()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish,
                LocalDensity provides Density(density.density, 1.5f)) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                    OfflineTrackDialog(song, actions, onDismiss = {})
                }
            }
        }
        rule.onNodeWithText("Muzyka offline").assertIsDisplayed()
        rule.onNodeWithText("Pobierz").performScrollTo().assertIsDisplayed()
        saveScreenshot("offline-dialog-pl-large.png")
    }

    private fun saveScreenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val descriptor = instrumentation.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/$name")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
    }

    @Test
    fun everySupportedLanguageHasOfflineCopy() {
        AppLanguage.entries.forEach { language ->
            val copy = offlineTrackCopy(language)
            val failure = offlineFailureCopy(language)
            assertTrue(listOf(failure.unverifiable, failure.storage, failure.corrupt).all(String::isNotBlank))
            assertTrue(listOf(copy.title, copy.queued, copy.available, copy.paused, copy.failed,
                copy.removing, copy.removeTitle, copy.removeMessage, offlineSourceRemovalNotice(language)).all(String::isNotBlank))
        }
    }

    private fun song(uri: Uri) = Song(
        id = 1, title = "Track", isExplicit = false, artist = "Artist", album = "Album", releaseYear = null,
        genre = "", audioFormat = "FLAC", audioQuality = null, fileName = "song.flac", albumId = 1,
        durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1, uri = uri, artUri = null,
    )

    private class FakeOfflineActions : OfflineTrackActions {
        val calls = mutableListOf<String>()
        var failDownload = false
        var failObserve = false
        val state = MutableStateFlow<OfflineTrackStatus?>(OfflineTrackStatus(
            "key", true, null, 0, null, null, OfflineSnapshotAvailability.None, false, 0,
        ))
        override fun supports(song: Song) = song.uri.scheme == "elovaire-network"
        override fun observe(song: Song): Flow<OfflineTrackStatus?> =
            if (failObserve) flow { throw java.io.IOException("test observation failure") } else state
        override suspend fun download(song: Song) {
            if (failDownload) throw java.io.IOException("test failure")
            calls += "download"
            state.value = checkNotNull(state.value).copy(explicitlyPinned = true, pinCount = 1,
                downloadState = OfflineTrackTransferState.Queued)
        }
        override suspend fun pause(itemKey: String): Boolean {
            calls += "pause"
            state.value = checkNotNull(state.value).copy(downloadState = OfflineTrackTransferState.Paused)
            return true
        }
        override suspend fun retry(itemKey: String): Boolean {
            calls += "retry"
            state.value = checkNotNull(state.value).copy(downloadState = OfflineTrackTransferState.Downloading)
            return true
        }
        override suspend fun removeExplicitPin(itemKey: String): Boolean {
            calls += "remove"
            val previous = checkNotNull(state.value)
            state.value = if (previous.pinCount > 1) previous.copy(explicitlyPinned = false, pinCount = previous.pinCount - 1)
                else previous.copy(explicitlyPinned = false, pinCount = 0, downloadState = null)
            return true
        }
    }
}
