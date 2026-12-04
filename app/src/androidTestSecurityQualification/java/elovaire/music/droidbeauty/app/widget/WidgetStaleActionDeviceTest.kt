package elovaire.music.droidbeauty.app.widget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityCoordinator
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.core.security.KnownToolDetection
import elovaire.music.droidbeauty.app.core.security.SigningIdentityPolicy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetStaleActionDeviceTest {
    @Test fun widgetCommandIsNotReplayedAfterAnIntegrityRecheck() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as ElovaireApp
        val field = ElovaireApp::class.java.getDeclaredField("integrityCoordinator\$delegate")
            .apply { isAccessible = true }
        val original = field.get(app)
        val calls = AtomicInteger()
        val recheckStarted = CountDownLatch(1)
        val finishRecheck = CountDownLatch(1)
        val coordinator = IntegrityCoordinator(
            verify = {
                if (calls.incrementAndGet() > 1) {
                    recheckStarted.countDown()
                    check(finishRecheck.await(5, TimeUnit.SECONDS))
                }
                SigningIdentityPolicy.Result.Authorized
            },
            detectTool = { KnownToolDetection.Result.NotObserved },
            scope = app.integrityScope,
        )
        field.set(app, lazyOf(coordinator))
        try {
            assertEquals(IntegrityDecision.Allowed, coordinator.ensureEvaluated())
            instrumentation.runOnMainSync {
                app.container.startPlayback()
                assertFalse(app.container.playbackPlayer.playWhenReady)
            }
            val generation = coordinator.accessGeneration()
            assertNotNull(generation)
            val recheck = async(start = CoroutineStart.UNDISPATCHED) { coordinator.evaluate() }
            assertTrue(recheckStarted.await(5, TimeUnit.SECONDS))
            val action = async(start = CoroutineStart.UNDISPATCHED) {
                Media3WidgetPlaybackCommandGateway(context, requireNotNull(generation))
                    .dispatch(WidgetPlaybackAction.TogglePlayback)
            }
            finishRecheck.countDown()
            assertEquals(IntegrityDecision.Allowed, withTimeout(10_000) { recheck.await() })
            withTimeout(10_000) { action.await() }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { assertFalse(app.container.playbackPlayer.playWhenReady) }
        } finally {
            finishRecheck.countDown()
            field.set(app, original)
        }
    }
}
