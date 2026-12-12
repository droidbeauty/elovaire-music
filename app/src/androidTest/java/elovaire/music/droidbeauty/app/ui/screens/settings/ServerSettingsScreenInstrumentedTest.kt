package elovaire.music.droidbeauty.app.ui.screens.settings

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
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
import elovaire.music.droidbeauty.app.ui.screens.formatNetworkPlaybackCacheSize
import elovaire.music.droidbeauty.app.ui.screens.SharedTopBarOverlay
import elovaire.music.droidbeauty.app.ui.screens.SharedTopBarSpec
import elovaire.music.droidbeauty.app.ui.screens.SharedTopBarController
import elovaire.music.droidbeauty.app.ui.screens.LocalSharedTopBarController
import elovaire.music.droidbeauty.app.ui.screens.LocalUseSharedTopBarBackdrop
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
    fun cacheSliderUsesTheRequestedSteps() {
        val actions = FakeServerSettings().apply { cacheSizeMiB.value = 1_024 }
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ServerSettingsScreen(actions, 0.dp, {})
                }
            }
        }
        assertEquals(1_024, actions.cacheSizeMiB.value)
        val slider = rule.onNodeWithContentDescription("Cache size")
        val range = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(256f..4_096f, range.range)
        assertEquals(14, range.steps)
        assertEquals(1_024f, range.current, 0f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(383f) }
        assertEquals(256, actions.cacheSizeMiB.value)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(384f) }
        assertEquals(512, actions.cacheSizeMiB.value)
        (256..4_096 step 256).forEach { value ->
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
            assertEquals(value, actions.cacheSizeMiB.value)
            rule.onNodeWithText(formatNetworkPlaybackCacheSize(value, AppLanguage.English)).assertIsDisplayed()
        }
    }

    @Test
    fun tappingEverySliderMarkSelectsIts256MiBStep() {
        val actions = FakeServerSettings()
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ServerSettingsScreen(actions, 0.dp, {})
                }
            }
        }
        val slider = rule.onNodeWithContentDescription("Cache size")
        (256..4_096 step 256).forEachIndexed { index, value ->
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(if (value == 4_096) 256f else 4_096f) }
            slider.performTouchInput {
                val x = (center.x * 2f * index / 15f).coerceIn(1f, center.x * 2f - 1f)
                click(Offset(x, center.y))
            }
            assertEquals(value, actions.cacheSizeMiB.value)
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
        rule.onNodeWithContentDescription("Cache size").performSemanticsAction(SemanticsActions.SetProgress) { it(4_096f) }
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
    fun compactLargestFontKeepsLongTitleAndControlsUsable() {
        val actions = FakeServerSettings()
        val copy = serverSettingsCopy(AppLanguage.Catalan)
        rule.setContent {
            val density = LocalDensity.current
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Catalan,
                    LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.width(320.dp)) { ServerSettingsScreen(actions, 0.dp, {}) }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(copy.title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty())
        assertFalse("The title is clipped", layouts.last().didOverflowHeight)
        rule.onNodeWithText(copy.cache).performScrollTo()
        val titleBounds = rule.onNodeWithText(copy.title).getUnclippedBoundsInRoot()
        val cacheBounds = rule.onNodeWithText(copy.cache).getUnclippedBoundsInRoot()
        assertTrue("The title overlaps the first setting", cacheBounds.top >= titleBounds.bottom)
        rule.onNode(hasText(copy.clear) and hasClickAction()).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun compactSharedTitleLeavesSettingsContentUncovered() {
        val actions = FakeServerSettings()
        val copy = serverSettingsCopy(AppLanguage.Catalan)
        rule.setContent {
            val density = LocalDensity.current
            val controller = remember { SharedTopBarController() }
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Catalan,
                    LocalDensity provides Density(density.density, 2f),
                    LocalUseSharedTopBarBackdrop provides true,
                    LocalSharedTopBarController provides controller) {
                    Box(Modifier.width(320.dp)) {
                        ServerSettingsScreen(actions, 0.dp, {})
                        controller.registration?.spec?.let { SharedTopBarOverlay(it) }
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(copy.title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty())
        assertFalse("The shared title is clipped", layouts.last().didOverflowHeight)
        rule.onNodeWithText(copy.cache).performScrollTo()
        val titleBounds = rule.onNodeWithText(copy.title).getUnclippedBoundsInRoot()
        val cacheBounds = rule.onNodeWithText(copy.cache).getUnclippedBoundsInRoot()
        assertTrue("The shared title overlaps the first setting", cacheBounds.top >= titleBounds.bottom)
        rule.onNode(hasText(copy.clear) and hasClickAction()).performScrollTo().assertIsDisplayed()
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
        assertEquals(256, actions.cacheSizeMiB.value)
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
                    SharedTopBarOverlay(
                        SharedTopBarSpec.Back(title, { wentBack = true },
                            mirrorBackInRtl = true, compactTitleLineHeight = true),
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                    )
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
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        directory.resolve(name).outputStream().use { output ->
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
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
