package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveSettingsRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun barStyleListRetainsScrollPositionAfterRestorationInShortWindow() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(Modifier.width(320.dp).height(240.dp)) {
                    NowPlayingBarStyleScreen(NowPlayingBarStyle.Floating, 0.dp, {}, {})
                }
            }
        }

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        val compact = rule.onNodeWithText("Compact", useUnmergedTree = true)
        compact.assertIsDisplayed()
        val before = compact.getUnclippedBoundsInRoot().top.value
        restoration.emulateSavedInstanceStateRestore()
        compact.assertIsDisplayed()
        assertEquals(before, compact.getUnclippedBoundsInRoot().top.value, 1f)
    }
}
