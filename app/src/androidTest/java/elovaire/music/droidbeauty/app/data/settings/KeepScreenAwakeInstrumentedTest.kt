package elovaire.music.droidbeauty.app.data.settings

import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import elovaire.music.droidbeauty.app.ui.screens.SettingToggleRow
import elovaire.music.droidbeauty.app.ui.screens.common.ModuleCard
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.KeepScreenAwake
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeepScreenAwakeInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun windowFlagFollowsPreferenceAndPlaybackAndClearsOnDispose() {
        var enabled by mutableStateOf(false)
        var playing by mutableStateOf(false)
        var present by mutableStateOf(true)
        rule.setContent { if (present) KeepScreenAwake(rule.activity.window, enabled, playing) }
        fun isSet() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        rule.runOnIdle { assertFalse(isSet()); playing = true }
        rule.runOnIdle { assertFalse(isSet()); enabled = true }
        rule.runOnIdle { assertTrue(isSet()); playing = false }
        rule.runOnIdle { assertFalse(isSet()); playing = true }
        rule.runOnIdle { assertTrue(isSet()); enabled = false }
        rule.runOnIdle { assertFalse(isSet()); enabled = true }
        rule.runOnIdle { assertTrue(isSet()); present = false }
        rule.runOnIdle { assertFalse(isSet()) }
    }

    @Test
    fun toggleUsesSettingsControlAndRespondsToInput() {
        var enabled by mutableStateOf(false)
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                ModuleCard {
                    SettingToggleRow("Keep screen on", "While music is playing", enabled, { enabled = it }, Modifier.fillMaxWidth())
                }
            }
        }
        rule.onNodeWithText("While music is playing").assertIsDisplayed()
        rule.onNodeWithContentDescription("Keep screen on").performClick()
        rule.runOnIdle { assertTrue(enabled) }
        val image = rule.onNodeWithText("While music is playing").captureToImage().asAndroidBitmap()
        assertTrue(image.width > 0)
    }

    @Test
    fun preferenceDefaultsOffAndPersistsChanges(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dataStore = context.elovaireSettingsDataStore()
        val original = SettingsSnapshot(dataStore.data.first())
        val key = "keep_screen_awake"
        try {
            val first = PreferenceStore(context, initialSettings = SettingsSnapshot(emptyMap()))
            assertFalse(first.keepScreenAwake.value)
            first.setKeepScreenAwake(true)
            assertEquals(SettingsDrainResult.Drained, first.release().await())
            val restored = PreferenceStore(context, initialSettings = SettingsSnapshot(dataStore.data.first()))
            assertTrue(restored.keepScreenAwake.value)
            restored.setKeepScreenAwake(false)
            assertEquals(SettingsDrainResult.Drained, restored.release().await())
            val disabled = PreferenceStore(context, initialSettings = SettingsSnapshot(dataStore.data.first()))
            assertFalse(disabled.keepScreenAwake.value)
            assertEquals(SettingsDrainResult.Drained, disabled.release().await())
        } finally {
            dataStore.editSettings {
                if (original.contains(key)) putBoolean(key, original.getBoolean(key, false)) else remove(key)
            }
        }
    }
}
