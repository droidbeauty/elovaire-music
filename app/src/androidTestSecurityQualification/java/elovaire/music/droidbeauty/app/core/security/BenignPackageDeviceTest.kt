package elovaire.music.droidbeauty.app.core.security

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenignPackageDeviceTest {
    @Test fun similarlyNamedFixtureDoesNotTriggerExactPackageDetection() {
        val packageName = "elovaire.music.securityfixture.tool.benign"
        var fixtureInstalled = false
        try {
            assertTrue(shell("pm install --user 0 /data/local/tmp/elovaire-security-benign.apk").contains("Success"))
            fixtureInstalled = true
            assertTrue(shell("pm list packages --user 0 $packageName").contains("package:$packageName"))
            val detector = KnownToolDetection(InstrumentationRegistry.getInstrumentation().targetContext.packageManager)
            assertEquals(KnownToolDetection.Result.NotObserved, detector.evaluate())
        } finally {
            if (fixtureInstalled) shell("pm uninstall --user 0 $packageName")
        }
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }
}
