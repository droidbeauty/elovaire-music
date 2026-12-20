package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playback.CrossfadeSilencePolicy
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.crossfadeCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsSliderLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun crossfadeSlidersRemainAlignedAndAdjustable() {
        var duration by mutableLongStateOf(3_000L)
        var threshold by mutableFloatStateOf(-80f)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    CrossfadeScreen(duration, threshold, 0.dp, {}, { duration = it }, { threshold = it })
                }
            }
        }
        val durationSlider = rule.onNodeWithTag("crossfade_duration_slider")
        val silenceSlider = rule.onNodeWithTag("crossfade_silence_slider")
        durationSlider.assertIsDisplayed()
        silenceSlider.assertIsDisplayed()
        assertEquals(20f, durationSlider.getUnclippedBoundsInRoot().left.value, 0.5f)
        assertEquals(durationSlider.getUnclippedBoundsInRoot().left.value, silenceSlider.getUnclippedBoundsInRoot().left.value, 0.5f)
        durationSlider.performTouchInput { click(Offset(center.x * 1.9f, center.y)) }
        silenceSlider.performTouchInput { click(Offset(center.x * 0.1f, center.y)) }
        rule.runOnIdle {
            assertEquals(5_000L, duration)
            assertEquals(CrossfadeSilencePolicy.MIN_LEVEL_DB, threshold, 0.01f)
        }
    }

    @Test
    fun crossfadeThresholdAndSliderAreReachableInEveryLanguage() {
        var language by mutableStateOf(AppLanguage.English)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides language) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                    CrossfadeScreen(2_500L, -80f, 0.dp, {}, {}, {})
                }
            }
        }
        AppLanguage.entries.forEach { selected ->
            rule.runOnIdle { language = selected }
            val copy = crossfadeCopy(selected)
            rule.onNodeWithText(copy.silenceDetection).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(copy.silenceDetectionExplanation).performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("crossfade_silence_slider").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun crossfadeDurationUsesSelectedLanguageDecimalSeparator() {
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    CrossfadeScreen(2_500L, -80f, 0.dp, {}, {}, {})
                }
            }
        }
        rule.onNodeWithText("2,5s").assertIsDisplayed()
    }

    @Test
    fun audiobookSpeedUsesSelectedLanguageDecimalSeparator() {
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    AudiobookSettingsScreen(
                        settings = AudiobookSettings(), playbackSpeed = 0.75f, bottomPadding = 0.dp,
                        onBack = {}, onRewindChanged = {}, onForwardChanged = {},
                        onResumePlaybackChanged = {}, onPlaybackSpeedChanged = {}, onRewindOnResumeChanged = {},
                    )
                }
            }
        }
        rule.onNodeWithText("0,75").assertIsDisplayed()
        rule.onNodeWithText("0,5×").assertIsDisplayed()
    }

    @Test
    fun upscalerSliderRemainsAdjustable() {
        var settings by mutableStateOf(UpscalerSettings(enabled = true))
        val copy = upscalerCopy(AppLanguage.English)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    UpscalerScreen(settings, 0.dp, {}, { settings = it })
                }
            }
        }
        rule.onNodeWithContentDescription(copy.multiplier)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
        rule.runOnIdle { assertEquals(8, settings.multiplier) }
    }

    @Test
    fun upscalerControlsAreDisabledUntilEnabled() {
        var settings by mutableStateOf(UpscalerSettings())
        val copy = upscalerCopy(AppLanguage.English)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    UpscalerScreen(settings, 0.dp, {}, { settings = it })
                }
            }
        }
        val toggle = rule.onNodeWithContentDescription(copy.enabled, substring = true)
        val slider = rule.onNodeWithContentDescription(copy.multiplier)
        val precision = rule.onNodeWithContentDescription(copy.precision, substring = true)
        val headroom = rule.onNodeWithContentDescription(copy.headroom)
        fun labelBrightness(): Long {
            val bitmap = rule.onNodeWithText(copy.multiplier).captureToImage().asAndroidBitmap()
            var total = 0L
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                total += android.graphics.Color.red(bitmap.getPixel(x, y))
            }
            return total
        }
        val disabledBrightness = labelBrightness()
        toggle.assertIsEnabled()
        slider.assertIsNotEnabled().performTouchInput { click(Offset(center.x * 1.8f, center.y)) }
        precision.assertIsNotEnabled().performTouchInput { click(center) }
        headroom.assertIsNotEnabled()
        rule.runOnIdle { assertEquals(UpscalerSettings(), settings) }
        toggle.performClick()
        assertTrue("Disabled controls should be visibly dimmer", labelBrightness() > disabledBrightness)
        slider.assertIsEnabled().performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
        precision.assertIsEnabled().performClick()
        headroom.assertIsEnabled()
        rule.runOnIdle { assertEquals(UpscalerSettings(enabled = true, multiplier = 8, highPrecision = true), settings) }
    }
    @Test
    fun upscalerDefaultButtonRestoresEverySetting() {
        var settings by mutableStateOf(UpscalerSettings(enabled = true, multiplier = 8, highPrecision = true, headroomDb = 6))
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    UpscalerScreen(settings, 0.dp, {}, { settings = it })
                }
            }
        }
        rule.onNodeWithText("Set to default").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(UpscalerSettings(), settings) }
    }

    @Test
    fun upscalerShowsOutputErrorOnlyWhileRequestedAndUnavailable() {
        var settings by mutableStateOf(UpscalerSettings(enabled = true))
        var unavailable by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    UpscalerScreen(settings, 0.dp, {}, { settings = it }, unavailableAfterSinkError = unavailable)
                }
            }
        }
        val message = "Upsampling is unavailable after an audio output error"
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.runOnIdle { unavailable = false }
        rule.onNodeWithText(message).assertDoesNotExist()
        rule.runOnIdle { unavailable = true; settings = settings.copy(enabled = false) }
        rule.onNodeWithText(message).assertDoesNotExist()
    }

    @Test
    fun upscalerOutputErrorIsVisibleInPolishWithLargeText() {
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish) {
                ElovaireTheme(ThemeMode.Light, TextSizePreset.ExtraLarge) {
                    UpscalerScreen(UpscalerSettings(enabled = true), 0.dp, {}, {}, unavailableAfterSinkError = true)
                }
            }
        }
        rule.onNodeWithText("Upsampling jest niedostępny po błędzie wyjścia audio").assertIsDisplayed()
    }

    @Test
    fun upscalerDistinguishesRequestedAndAppliedFactors() {
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    UpscalerScreen(UpscalerSettings(enabled = true, multiplier = 4), 0.dp, {}, {}, appliedFactor = 2)
                }
            }
        }
        rule.onNodeWithText("Applied factor · 2×").assertIsDisplayed()
        rule.onNodeWithText("4×").assertIsDisplayed()
    }

}
