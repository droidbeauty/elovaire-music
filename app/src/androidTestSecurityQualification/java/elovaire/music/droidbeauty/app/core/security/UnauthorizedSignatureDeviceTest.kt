package elovaire.music.droidbeauty.app.core.security

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.data.settings.appLanguageForDeviceLocale
import elovaire.music.droidbeauty.app.ui.i18n.integrityWarningCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UnauthorizedSignatureDeviceTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test fun independentlyUntrustedSignerBlocksStartupWithAuthenticityMessage() {
        val activity = composeRule.activity
        val app = activity.application as ElovaireApp
        composeRule.waitUntil(10_000) { app.integrityCoordinator.decision.value != IntegrityDecision.Checking }
        assertEquals(IntegrityDecision.UnauthorizedSignature, app.integrityCoordinator.decision.value)
        val container = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
        assertFalse((container.get(app) as Lazy<*>).isInitialized())
        val copy = integrityWarningCopy(appLanguageForDeviceLocale(activity.resources.configuration.locales[0]))
        composeRule.onNodeWithText(copy.title).assertIsDisplayed()
        composeRule.onNodeWithText(copy.unauthorizedSignature).assertIsDisplayed()
    }
}
