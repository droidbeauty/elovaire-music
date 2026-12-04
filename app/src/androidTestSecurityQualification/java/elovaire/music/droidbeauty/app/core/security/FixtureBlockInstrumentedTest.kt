package elovaire.music.droidbeauty.app.core.security

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.data.settings.appLanguageForDeviceLocale
import elovaire.music.droidbeauty.app.ui.i18n.integrityWarningCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FixtureBlockInstrumentedTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()
    @Test fun fixtureBlocksActualStartup() {
        val activity = composeRule.activity
        val coordinator = (activity.application as ElovaireApp).integrityCoordinator
        composeRule.waitUntil(10_000) { coordinator.decision.value != IntegrityDecision.Checking }
        assertEquals(IntegrityDecision.DisallowedTool, coordinator.decision.value)
        val containerDelegate = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
        assertFalse((containerDelegate.get(activity.application) as Lazy<*>).isInitialized())
        val copy = integrityWarningCopy(appLanguageForDeviceLocale(activity.resources.configuration.locales[0]))
        composeRule.onNodeWithText(copy.title).assertIsDisplayed()
        composeRule.onNodeWithText(copy.detectedTool).assertIsDisplayed()
        requireNotNull(activity.getExternalFilesDir(null)).resolve("integrity-fixture-blocked.png").outputStream().use { output ->
            check(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
        }
        val result = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("pm uninstall --user 0 elovaire.music.securityfixture.tool")
        val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(result).bufferedReader().use { it.readText() }
        assertTrue(output, output.contains("Success"))
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitUntil(20_000) {
            coordinator.decision.value == IntegrityDecision.Allowed &&
                (containerDelegate.get(activity.application) as Lazy<*>).isInitialized()
        }
    }
}
