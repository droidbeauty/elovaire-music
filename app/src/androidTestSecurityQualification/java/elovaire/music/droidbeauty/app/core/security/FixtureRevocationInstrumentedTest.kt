package elovaire.music.droidbeauty.app.core.security

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.data.settings.AppearanceSettingsWriter
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FixtureRevocationInstrumentedTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test fun installedFixtureRevokesAndRemovalRestoresRuntime() {
        val activity = composeRule.activity
        val app = activity.application as ElovaireApp
        val field = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
        fun delegate() = field.get(app) as Lazy<*>
        composeRule.waitUntil(20_000) { app.integrityCoordinator.allowsAccess() && delegate().isInitialized() }
        val oldContainer = delegate().value
        composeRule.runOnUiThread {
            (app.container.rootSettingsReader as AppearanceSettingsWriter).setThemeMode(ThemeMode.Dark)
        }

        var fixtureInstalled = false
        try {
            assertTrue(shell("pm install --user 0 /data/local/tmp/elovaire-security-fixture.apk").contains("Success"))
            fixtureInstalled = true
            composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            composeRule.waitUntil(30_000) { app.integrityCoordinator.decision.value == IntegrityDecision.DisallowedTool }
            composeRule.waitUntil(30_000) { !delegate().isInitialized() }

            assertTrue(shell("pm uninstall --user 0 elovaire.music.securityfixture.tool").contains("Success"))
            fixtureInstalled = false
            composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            composeRule.waitUntil(30_000) { app.integrityCoordinator.allowsAccess() && delegate().isInitialized() }
            assertNotSame(oldContainer, delegate().value)
            composeRule.waitUntil(10_000) { app.container.rootSettingsReader.themeMode.value == ThemeMode.Dark }
            assertEquals(ThemeMode.Dark, app.container.rootSettingsReader.themeMode.value)
        } finally {
            if (fixtureInstalled) shell("pm uninstall --user 0 elovaire.music.securityfixture.tool")
        }
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }
}
