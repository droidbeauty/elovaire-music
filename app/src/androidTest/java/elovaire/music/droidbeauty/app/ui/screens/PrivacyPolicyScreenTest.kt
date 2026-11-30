package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.privacyPolicyCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyPolicyScreenTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun translatedOnlineDisclosureRendersAndScrollsOnThePrivacyScreen() {
        val copy = privacyPolicyCopy(AppLanguage.Spanish)
        val onlineSection = copy.sections[2]
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Spanish) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    PrivacyPolicyScreen(
                        appLanguage = AppLanguage.Spanish,
                        bottomPadding = 0.dp,
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(copy.title).assertIsDisplayed()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(onlineSection.title))
        rule.onNodeWithText(onlineSection.title).assertIsDisplayed()
        rule.onNodeWithText(onlineSection.body).assertIsDisplayed()
    }
}
