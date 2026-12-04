package elovaire.music.droidbeauty.app.data.playback

import android.content.ComponentName
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockedMediaServiceDeviceTest {
    @Test fun fixturePreventsColdControllerAdmissionAndRuntimeCreation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.DisallowedTool, withTimeout(10_000) {
            app.integrityCoordinator.decision.first { it != IntegrityDecision.Checking }
        })
        val token = SessionToken(context, ComponentName(context, ElovaireMediaLibraryService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        try {
            try {
                future.get(5, TimeUnit.SECONDS)
                fail("A blocked controller must not connect")
            } catch (_: ExecutionException) {
            } catch (_: CancellationException) {
            }
            val delegate = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
            assertFalse((delegate.get(app) as Lazy<*>).isInitialized())
        } finally {
            MediaController.releaseFuture(future)
        }
    }
}
