package elovaire.music.droidbeauty.app.ui.screens.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.ServerSettingsActions
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.serverSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.navigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.screens.ServerSettingsScreen
import elovaire.music.droidbeauty.app.ui.screens.SharedTopBarOverlay
import elovaire.music.droidbeauty.app.ui.screens.SharedTopBarSpec
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerSettingsScreenInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun cacheSliderUsesTheRequestedStepsAndRetainsLegacyValues() {
        val actions = FakeServerSettings().apply { cacheSizeMiB.value = 1_000 }
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ServerSettingsScreen(actions, 0.dp, {})
                }
            }
        }
        assertEquals(1_000, actions.cacheSizeMiB.value)
        val slider = rule.onNodeWithContentDescription("Cache size")
        listOf(Triple(0f, 64, "64 MiB"), Triple(1f, 128, "128 MiB"),
            Triple(2f, 256, "256 MiB"), Triple(32f, 4_096, "4 GiB")).forEach { (index, expected, label) ->
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(index) }
            assertEquals(expected, actions.cacheSizeMiB.value)
            rule.onNodeWithText(label).assertIsDisplayed()
        }
    }

    @Test
    fun cacheControlsUseTheSuppliedActionsAndConfirmClearing() {
        val actions = FakeServerSettings()
        var wentBack = false
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ServerSettingsScreen(actions, 0.dp, { wentBack = true })
                }
            }
        }
        rule.onNodeWithText("Server settings").assertIsDisplayed()
        saveScreenshot("server-settings-en.png")
        rule.onNodeWithContentDescription("Playback cache").performClick()
        assertEquals(false, actions.cacheEnabled.value)
        rule.onNodeWithContentDescription("Cache size").performSemanticsAction(SemanticsActions.SetProgress) { it(32f) }
        assertEquals(4096, actions.cacheSizeMiB.value)
        rule.onNode(hasText("Clear cache") and hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithTag("clear_server_cache_explanation").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(0, actions.clears)
        rule.onNode(hasText("Clear cache") and hasClickAction()).performClick()
        rule.onNodeWithTag("confirm_clear_server_cache").performClick()
        rule.waitUntil(5_000) { actions.clears == 1 }
        rule.onNodeWithContentDescription("Back").performClick()
        assertTrue(wentBack)
    }

    @Test
    fun polishLargeTextKeepsCacheControlsReachable() {
        val actions = FakeServerSettings()
        rule.setContent {
            val density = LocalDensity.current
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish,
                    LocalDensity provides Density(density.density, 1.5f)) {
                    ServerSettingsScreen(actions, 0.dp, {})
                }
            }
        }
        rule.onNodeWithText("Ustawienia serwera").assertIsDisplayed()
        val titleLayouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("Ustawienia serwera").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        assertTrue(titleLayouts.isNotEmpty())
        assertFalse("The title is vertically clipped", titleLayouts.last().didOverflowHeight)
        rule.onNode(hasText("Wyczyść pamięć podręczną") and hasClickAction()).performScrollTo().assertIsDisplayed()
        saveScreenshot("server-settings-pl-large.png")
    }

    @Test
    fun storageFailureIsVisibleAndCanBeRetried() {
        val actions = FakeServerSettings().apply { failUsage = true }
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ServerSettingsScreen(actions, 0.dp, {})
                }
            }
        }
        rule.onNodeWithText("Cache unavailable").assertIsDisplayed()
        rule.runOnIdle { actions.failUsage = false }
        rule.onNodeWithText("Refresh").performClick()
        rule.onNodeWithText("Cache unavailable").assertDoesNotExist()
    }

    @Test
    fun rightToLeftLayoutKeepsControlsReachable() {
        val actions = FakeServerSettings()
        val copy = serverSettingsCopy(AppLanguage.Urdu)
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Urdu,
                    LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ServerSettingsScreen(actions, 0.dp, {})
                }
            }
        }
        rule.onNodeWithText(copy.title).assertIsDisplayed()
        val titleLayouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(copy.title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        assertTrue(titleLayouts.isNotEmpty())
        assertFalse("The title is ellipsized", titleLayouts.last().isLineEllipsized(0))
        assertFalse("The title is vertically clipped", titleLayouts.last().didOverflowHeight)
        rule.onNodeWithContentDescription(copy.size).performTouchInput { click(Offset(1f, center.y)) }
        assertEquals(4096, actions.cacheSizeMiB.value)
        rule.onNodeWithContentDescription(copy.size).performTouchInput { click(Offset(center.x * 1.99f, center.y)) }
        assertEquals(64, actions.cacheSizeMiB.value)
        rule.onNode(hasText(copy.clear) and hasClickAction()).performScrollTo().assertIsDisplayed()
        saveScreenshot("server-settings-rtl.png")
    }

    @Test
    fun sharedRightToLeftHeaderKeepsTitleAndBackActionUsable() {
        val language = AppLanguage.Urdu
        val title = serverSettingsCopy(language).title
        var wentBack = false
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides language, LocalLayoutDirection provides LayoutDirection.Rtl) {
                    SharedTopBarOverlay(SharedTopBarSpec.Back(title, { wentBack = true },
                        mirrorBackInRtl = true, compactTitleLineHeight = true))
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty())
        assertFalse(layouts.last().isLineEllipsized(0))
        assertFalse(layouts.last().didOverflowHeight)
        saveScreenshot("server-settings-rtl-shared.png")
        rule.onNodeWithContentDescription(navigationAccessibilityCopy(language).back).performClick()
        assertTrue(wentBack)
    }

    @Test
    fun everySupportedLanguageHasServerSettingsCopy() {
        AppLanguage.entries.forEach { language ->
            val copy = serverSettingsCopy(language)
            assertTrue(listOf(copy.title, copy.cache, copy.cacheDescription, copy.size, copy.used,
                copy.clear, copy.clearDescription, copy.unavailable, copy.clearing).all(String::isNotBlank))
        }
    }

    private fun saveScreenshot(name: String) {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("screencap -p /sdcard/Download/$name")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    private class FakeServerSettings : ServerSettingsActions {
        override val cacheEnabled = MutableStateFlow(true)
        override val cacheSizeMiB = MutableStateFlow(512)
        @Volatile var clears = 0
        var failUsage = false
        override fun setCacheEnabled(enabled: Boolean) { cacheEnabled.value = enabled }
        override fun setCacheSizeMiB(sizeMiB: Int) { cacheSizeMiB.value = sizeMiB }
        override suspend fun cacheUsageBytes(): Long {
            if (failUsage) throw java.io.IOException("test failure")
            return if (clears == 0) 2048L else 0L
        }
        override suspend fun clearCache() { clears++ }
    }
}
