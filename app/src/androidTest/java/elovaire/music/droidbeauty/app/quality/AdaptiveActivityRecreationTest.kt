package elovaire.music.droidbeauty.app.quality

import android.content.pm.ActivityInfo
import android.view.KeyEvent
import androidx.activity.addCallback
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.PendingLaunchIntents
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveActivityRecreationTest {
    @Test
    fun externalRequestSurvivesRecreationButIsCancelledOnReplacementOrRevocation() {
        val gate = CompletableDeferred<Unit>()
        val replacement = CompletableDeferred<Unit>()
        val revoked = CompletableDeferred<Unit>()
        val completions = mutableListOf<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[PendingLaunchIntents::class.java].launchAudio {
                    gate.await()
                    completions.add("retained")
                }
            }
            scenario.recreate()
            scenario.onActivity { gate.complete(Unit) }
            scenario.onActivity { activity ->
                assertEquals(listOf("retained"), completions)
                val owner = ViewModelProvider(activity)[PendingLaunchIntents::class.java]
                owner.launchAudio { replacement.await(); completions.add("obsolete") }
                owner.launchAudio { completions.add("latest") }
                replacement.complete(Unit)
                owner.launchAudio { revoked.await(); completions.add("revoked") }
                owner.clear()
                revoked.complete(Unit)
            }
            scenario.onActivity { assertEquals(listOf("retained", "latest"), completions) }
        }
    }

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
