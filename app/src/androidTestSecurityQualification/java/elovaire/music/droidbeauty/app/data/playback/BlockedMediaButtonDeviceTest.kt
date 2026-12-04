package elovaire.music.droidbeauty.app.data.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockedMediaButtonDeviceTest {
    @Test fun fixtureBlocksColdMediaButtonWithoutCreatingRuntime() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.ensureEvaluated())
        val completed = CountDownLatch(1)
        val intent = Intent(context, ElovaireMediaButtonReceiver::class.java).apply {
            action = Intent.ACTION_MEDIA_BUTTON
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
        context.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { completed.countDown() }
        }, Handler(Looper.getMainLooper()), 0, null, null)
        assertTrue("The broadcast did not finish", completed.await(10, TimeUnit.SECONDS))
        val delegate = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
        assertFalse((delegate.get(app) as Lazy<*>).isInitialized())
    }
}
