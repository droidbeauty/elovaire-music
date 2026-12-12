package elovaire.music.droidbeauty.app.quality

import android.content.pm.ActivityInfo
import android.view.KeyEvent
import androidx.activity.addCallback
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveActivityRecreationTest {
    @Test
    fun unhandledEscapeDismissesOnlyTheTopLayerOncePerPress() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val dismissed = mutableListOf<String>()
                activity.onBackPressedDispatcher.addCallback(activity) { dismissed.add("editor") }
                activity.onBackPressedDispatcher.addCallback(activity) {
                    dismissed.add("confirmation")
                    remove()
                }
                fun press(repeat: Int = 0, modifiers: Int = 0) {
                    activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, repeat, modifiers))
                }
                press(modifiers = KeyEvent.META_CTRL_ON)
                assertEquals(emptyList<String>(), dismissed)
                press()
                press(repeat = 1)
                assertEquals(listOf("confirmation"), dismissed)
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
                press()
                assertEquals(listOf("confirmation", "editor"), dismissed)
            }
        }
    }

    @Test
    fun mainActivityDoesNotForceOrientationBeforeOrAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
            }
        }
    }
}
