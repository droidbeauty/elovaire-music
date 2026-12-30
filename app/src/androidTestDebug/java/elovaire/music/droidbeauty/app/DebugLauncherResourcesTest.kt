package elovaire.music.droidbeauty.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DebugLauncherResourcesTest {
    @Test
    fun leakCanaryDoesNotAddLauncherEntries() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        assertFalse(resources.getBoolean(R.bool.leak_canary_add_launcher_icon))
        assertFalse(resources.getBoolean(R.bool.leak_canary_add_dynamic_shortcut))
    }
}
