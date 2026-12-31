package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.update.AppUpdateUiState
import elovaire.music.droidbeauty.app.data.update.UpdateController
import elovaire.music.droidbeauty.app.domain.model.*
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.i18n.sleepTimerCopy
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.settingsAccessibilityCopy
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
        showSettings(enabled = { enabled }, onEnabled = { enabled = it })
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Always on"))
        val lyrics = rule.onNodeWithText(settingsCopy(AppLanguage.English).onlineLyricsTitle)
        val keepScreenOn = rule.onNodeWithText("Always on")
        lyrics.assertIsDisplayed()
        keepScreenOn.assertIsDisplayed()
        assertTrue(lyrics.getUnclippedBoundsInRoot().bottom < keepScreenOn.getUnclippedBoundsInRoot().top)
        rule.onNodeWithText("The app ignores system screen timeout when enabled").assertIsDisplayed()
        rule.onNodeWithContentDescription("Always on").performClick()
        rule.runOnIdle { assertTrue(enabled) }
    }

    @Test fun scanShowsUpdatedRoundedProgress() {
        var loading by mutableStateOf(false)
        var progress by mutableStateOf(0.274f)
        showSettings(loading = { loading }, progress = { progress }, scan = { loading = true })
        val scan = settingsCopy(AppLanguage.English).scan
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(scan))
        rule.onNodeWithText(scan).performClick()
        rule.onNodeWithText("27%").assertIsDisplayed()
        rule.runOnIdle { progress = 0.276f }
        rule.onNodeWithText("28%").assertIsDisplayed()
    }

    @Test fun languageSelectionCommitsOnlyOnConfirmation() {
        var selected = AppLanguage.English
        showSettings(languageSelected = { selected = it })
        openLanguageSheet()
        val albanian = awaitLanguageChoice()
        val english = rule.onNode(hasText("English") and isSelected()).assertIsDisplayed()
        assertTrue(english.getUnclippedBoundsInRoot().bottom <= albanian.getUnclippedBoundsInRoot().top)
        val confirm = rule.onNodeWithText("Confirm").assertIsDisplayed().getUnclippedBoundsInRoot()
        with(rule.density) { assertTrue((confirm.bottom - confirm.top).roundToPx() >= 52.dp.roundToPx()) }
        val device = androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        assertTrue(device.takeScreenshot(rule.activity.cacheDir.resolve("language-picker.png")))
        albanian.performClick()
        rule.runOnIdle { assertTrue(selected == AppLanguage.English) }
        rule.onNodeWithText(sleepTimerCopy(AppLanguage.English).confirm).performClick()
        rule.runOnIdle { assertTrue(selected == AppLanguage.Albanian) }
    }

    @Test fun dismissingLanguageSheetDiscardsUnconfirmedSelection() {
        var confirmed: AppLanguage? = null
        showSettings(languageSelected = { confirmed = it })
        val language = AppLanguage.English
        openLanguageSheet()
        awaitLanguageChoice().performClick().assertIsSelected()
        rule.onNodeWithContentDescription(settingsAccessibilityCopy(language).closeLanguage).performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(AppLanguage.Albanian.nativeName).fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithText(AppLanguage.Albanian.nativeName).assertDoesNotExist()
        openLanguageSheet()
        awaitLanguageChoice().assertIsNotSelected()
        rule.onNodeWithText(sleepTimerCopy(language).confirm).performClick()
        rule.runOnIdle { assertTrue(confirmed == language) }
    }

    private fun openLanguageSheet() {
        // Settings restores scroll across visits. Start above the row so the pinned bar cannot cover it.
        rule.onNode(hasScrollAction()).performScrollToIndex(0)
        rule.onNodeWithText(AppLanguage.English.nativeName).assertIsDisplayed().performClick()
    }

    private fun awaitLanguageChoice(): androidx.compose.ui.test.SemanticsNodeInteraction {
        // The separate dialog window measures its safe bounds before mounting the list.
        val name = AppLanguage.Albanian.nativeName
        rule.waitUntil(5_000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        return rule.onNodeWithText(name).assertIsDisplayed()
    }

    private fun showSettings(
        enabled: () -> Boolean = { false },
        onEnabled: (Boolean) -> Unit = {},
        loading: () -> Boolean = { false },
        progress: () -> Float = { 0f },
        scan: () -> Unit = {},
        languageSelected: (AppLanguage) -> Unit = {},
    ) {
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                SettingsScreen(
                    themeMode = ThemeMode.Dark,
                    appLanguage = AppLanguage.English, eqSettings = EqSettings(),
                    libraryScanIsLoading = loading(), libraryScanProgress = progress(), libraryScanError = null,
                    libraryScanPermissionGranted = true, libraryContentRevision = "", keepScreenAwake = enabled(),
                    volumeNormalizationEnabled = false, onlineLyricsEnabled = false,
                    crossfadeDurationMs = 0, crossfadeSilenceThresholdDb = -60f,
                    upscalerSettings = UpscalerSettings(), bottomPadding = 0.dp, onBack = {},
                    onThemeModeSelected = {}, onAppLanguageSelected = languageSelected,
                    onKeepScreenAwakeChanged = onEnabled, onVolumeNormalizationChanged = {}, onOnlineLyricsChanged = {},
                    onOpenEqualizer = {}, onOpenCrossfade = {}, onOpenUpscaler = {}, onOpenAudiobookSettings = {},
                    onOpenLibraryFolders = {}, onOpenServerSettings = {}, onOpenManagePlaylists = {},
                    onOpenSmartPlaylistSettings = {}, onOpenNowPlayingBarStyle = {}, onOpenHomeLayout = {},
                    onOpenPrivacyPolicy = {}, onOpenChangelog = {}, onScanLibrary = scan, updateController = FakeUpdateController(),
                )
            }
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
