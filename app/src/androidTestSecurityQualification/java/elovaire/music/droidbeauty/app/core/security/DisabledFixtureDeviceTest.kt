package elovaire.music.droidbeauty.app.core.security

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DisabledFixtureDeviceTest {
    @Test fun disabledInstalledFixtureRemainsDetectedUntilUninstalled() {
        val detector = KnownToolDetection(InstrumentationRegistry.getInstrumentation().targetContext.packageManager)
        assertEquals(KnownToolDetection.Result.NotObserved, detector.evaluate())
        var fixtureInstalled = false
        try {
            assertTrue(shell("pm install --user 0 /data/local/tmp/elovaire-security-fixture.apk").contains("Success"))
            fixtureInstalled = true
            assertEquals(KnownToolDetection.Result.Detected, detector.evaluate())
            assertTrue(shell("pm disable-user --user 0 elovaire.music.securityfixture.tool").contains("disabled-user"))
            assertEquals(KnownToolDetection.Result.Detected, detector.evaluate())
        } finally {
            if (fixtureInstalled) shell("pm uninstall --user 0 elovaire.music.securityfixture.tool")
        }
        assertEquals(KnownToolDetection.Result.NotObserved, detector.evaluate())
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }
}
