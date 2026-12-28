package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.audiobookSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.Cloud
import elovaire.music.droidbeauty.app.ui.theme.Night
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdaptiveSettingsTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun settingsRowsShareThePageBackgroundAndUseTheFullContentWidth() {
        val theme = mutableStateOf(ThemeMode.Light)
        rule.setContent {
            ElovaireTheme(theme.value, TextSizePreset.Default) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.width(260.dp)) {
                    SettingsGroup(Modifier.testTag("group"), rowGap = 0.dp) {
                        SettingNavigationRow("Audio", "", onClick = {}, modifier = Modifier.fillMaxWidth(), testTag = "entry")
                    }
                }
            }
        }
        for (mode in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            rule.runOnIdle { theme.value = mode }
            val group = rule.onNodeWithTag("group")
            val bounds = group.getUnclippedBoundsInRoot()
            val entry = rule.onNodeWithTag("entry").getUnclippedBoundsInRoot()
            assertTrue(entry.left == bounds.left && entry.right == bounds.right)
            val pixels = group.captureToImage().toPixelMap()
            val expected = if (mode == ThemeMode.Light) Cloud else Night
            assertTrue(pixels[pixels.width / 2, 2] == expected)
        }
    }

    @Test
    fun narrowThemePickerStacksLargeLabelsAndKeepsSelection() {
        val mode = mutableStateOf(ThemeMode.System)
        rule.setContent {
            val density = androidx.compose.ui.unit.Density(LocalDensity.current.density, fontScale = 2f)
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English, LocalDensity provides density) {
                ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                    ThemeModeSegmentedPicker(mode.value, { mode.value = it }, Modifier.width(224.dp))
                }
            }
        }
        val system = rule.onNodeWithText("System").assertIsSelected().getUnclippedBoundsInRoot()
        val light = rule.onNodeWithText("Light").assertIsDisplayed().getUnclippedBoundsInRoot()
        val dark = rule.onNodeWithText("Dark").assertIsDisplayed()
        assertTrue(light.top >= system.bottom && dark.getUnclippedBoundsInRoot().top >= light.bottom)
        dark.performClick()
        dark.assertIsSelected()
    }

    @Test
    fun narrowActionKeepsBothLabelsVisibleAndRespectsDisabledState() {
        val enabled = mutableStateOf(false)
        var calls = 0
        rule.setContent {
            val density = androidx.compose.ui.unit.Density(LocalDensity.current.density, fontScale = 2f)
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Rtl) {
                ElovaireTheme(ThemeMode.Light, TextSizePreset.ExtraLarge) {
                    SettingActionRow("Updates", "Latest version", "Check for updates", filled = true,
                        actionIconResId = elovaire.music.droidbeauty.app.R.drawable.ic_lucide_refresh_cw,
                        onAction = { calls++ }, modifier = Modifier.width(260.dp), enabled = enabled.value)
                }
            }
        }
        rule.onNodeWithText("Updates").assertIsDisplayed()
        val subtitle = rule.onNodeWithText("Latest version").assertIsDisplayed().getUnclippedBoundsInRoot()
        val button = rule.onNodeWithText("Check for updates").assertIsDisplayed().assertIsNotEnabled()
        assertTrue(button.getUnclippedBoundsInRoot().top >= subtitle.bottom)
        rule.runOnIdle { enabled.value = true }
        button.performClick()
        rule.runOnIdle { assertTrue(calls == 1) }
    }

    @Test
    fun switchingSoundPreferencesReplacesOnlyTheDetail() {
        verifySettings(largeRtl = false)
    }

    @Test
    fun largeUrduSettingsKeepSelectionAcrossResize() {
        verifySettings(largeRtl = true)
    }

    private fun verifySettings(largeRtl: Boolean) {
        val width = mutableStateOf(900.dp)
        val language = if (largeRtl) AppLanguage.Urdu else AppLanguage.English
        lateinit var navigation: RootNavigationState
        val density = rule.activity.adaptiveFixtureDensity(widthDp = 900, fontScale = if (largeRtl) 1.6f else 1f)
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalAppLanguage provides language,
                LocalLayoutDirection provides if (largeRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ElovaireTheme(if (largeRtl) ThemeMode.Light else ThemeMode.Dark, TextSizePreset.Default) {
                    val controller = rememberNavController()
                    val nav = rememberRootNavigationState(controller)
                    androidx.compose.runtime.SideEffect { navigation = nav }
                    Surface(Modifier.width(width.value).height(800.dp)) {
                        NavHost(controller, SETTINGS_ROUTE) {
                            composable(SETTINGS_ROUTE) { Text("Settings index") }
                            settingsPage(CROSSFADE_ROUTE, nav, 0.dp) {
                                CrossfadeScreen(3000L, -80f, 0.dp, nav::navigateUp, {}, {})
                            }
                            settingsPage(AUDIOBOOK_SETTINGS_ROUTE, nav, 0.dp) {
                                AudiobookSettingsScreen(AudiobookSettings(), 1f, 0.dp, nav::navigateUp, {}, {}, {}, {}, {})
                            }
                        }
                    }
                }
            }
        }
        fun row(label: String) = rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("browse_pane")))
        val book = audiobookSettingsCopy(language).title
        rule.runOnIdle { navigation.navigateTo(CROSSFADE_ROUTE) }
        row(settingsCopy(language).sound).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        row(settingsCopy(language).crossfadeTitle).assertIsSelected()
        row(book).performClick()
        row(book).assertIsSelected()
        val capture = if (largeRtl) "settings-rtl-large.png" else "settings-browser.png"
        rule.activity.cacheDir.resolve(capture).outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { width.value = 390.dp }
        rule.onNodeWithTag("browse_pane").assertDoesNotExist()
        rule.onNodeWithText(book).assertExists()
        rule.runOnIdle { width.value = 900.dp }
        row(book).assertIsSelected()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Settings index").assertExists()
    }
}
