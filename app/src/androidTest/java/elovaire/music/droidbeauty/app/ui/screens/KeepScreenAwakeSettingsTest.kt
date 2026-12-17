package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.update.AppUpdateUiState
import elovaire.music.droidbeauty.app.data.update.UpdateController
import elovaire.music.droidbeauty.app.domain.model.*
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeepScreenAwakeSettingsTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test fun toggleIsVisibleAndOperableOnSettingsPage() {
        var enabled by mutableStateOf(false)
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                SettingsScreen(
                    themeMode = ThemeMode.Dark,
                    appLanguage = AppLanguage.English, eqSettings = EqSettings(),
                    libraryScanIsLoading = false, libraryScanProgress = 0f, libraryScanError = null,
                    libraryScanPermissionGranted = true, libraryContentRevision = "", keepScreenAwake = enabled,
                    volumeNormalizationEnabled = false, onlineLyricsEnabled = false,
                    crossfadeDurationMs = 0, crossfadeSilenceThresholdDb = -60f,
                    upscalerSettings = UpscalerSettings(), bottomPadding = 0.dp, onBack = {},
                    onThemeModeSelected = {}, onAppLanguageSelected = {},
                    onKeepScreenAwakeChanged = { enabled = it }, onVolumeNormalizationChanged = {}, onOnlineLyricsChanged = {},
                    onOpenEqualizer = {}, onOpenCrossfade = {}, onOpenUpscaler = {}, onOpenAudiobookSettings = {},
                    onOpenLibraryFolders = {}, onOpenServerSettings = {}, onOpenManagePlaylists = {},
                    onOpenSmartPlaylistSettings = {}, onOpenNowPlayingBarStyle = {}, onOpenHomeLayout = {},
                    onOpenPrivacyPolicy = {}, onOpenChangelog = {}, onScanLibrary = {}, updateController = FakeUpdateController(),
                )
            }
        }
        rule.onNodeWithText(settingsCopy(AppLanguage.English).textSize).assertDoesNotExist()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Always on"))
        val lyrics = rule.onNodeWithText(settingsCopy(AppLanguage.English).onlineLyricsTitle)
        val keepScreenOn = rule.onNodeWithText("Always on")
        lyrics.assertIsDisplayed()
        keepScreenOn.assertIsDisplayed()
        assertTrue(lyrics.getUnclippedBoundsInRoot().bottom < keepScreenOn.getUnclippedBoundsInRoot().top)
        rule.onNodeWithText("The app ignores system screen timeout when enabled").assertIsDisplayed()
        rule.onNodeWithContentDescription("Always on").performClick()
        rule.runOnIdle { assertTrue(enabled) }
        val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try {
            rule.activity.cacheDir.resolve("keep-screen-awake-settings.png").outputStream().use {
                assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            screenshot.recycle()
        }
    }

    private class FakeUpdateController : UpdateController {
        override val isSupported = false
        override val uiState = MutableStateFlow(AppUpdateUiState())
        override fun start() = Unit
        override fun checkForUpdates(force: Boolean) = Unit
        override fun dismissAvailableUpdate() = Unit
        override fun startUpdate() = Unit
        override fun clearInstallState() = Unit
        override fun clearTransientStatus() = Unit
        override fun scheduleStartupMaintenance() = Unit
        override fun release() = Unit
    }
}
