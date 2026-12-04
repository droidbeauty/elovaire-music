package elovaire.music.droidbeauty.app.data.playback

import android.content.ComponentName
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityCoordinator
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.core.security.KnownToolDetection
import elovaire.music.droidbeauty.app.core.security.SigningIdentityPolicy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.ExecutionException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DelayedMediaAdmissionDeviceTest {
    @Test fun controllerWaitsForVerificationBeforeTheRuntimeIsCreated() = checkDelayedAdmission(authorized = true)

    @Test fun controllerIsRejectedWhenDelayedVerificationFails() = checkDelayedAdmission(authorized = false)

    private fun checkDelayedAdmission(authorized: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as ElovaireApp
        val coordinatorField = ElovaireApp::class.java.getDeclaredField("integrityCoordinator\$delegate")
            .apply { isAccessible = true }
        val originalCoordinator = coordinatorField.get(app)
        val pendingField = ElovaireApp::class.java.getDeclaredField("pendingPlaybackSession")
            .apply { isAccessible = true }
        val containerField = ElovaireApp::class.java.getDeclaredField("containerDelegate")
            .apply { isAccessible = true }
        val verificationStarted = CountDownLatch(1)
        val finishVerification = CountDownLatch(1)
        val coordinator = IntegrityCoordinator(
            verify = {
                verificationStarted.countDown()
                check(finishVerification.await(5, TimeUnit.SECONDS))
                if (authorized) SigningIdentityPolicy.Result.Authorized else SigningIdentityPolicy.Result.Unauthorized
            },
            detectTool = { KnownToolDetection.Result.NotObserved },
            scope = app.integrityScope,
        )
        coordinatorField.set(app, lazyOf(coordinator))
        assertSame(coordinator, app.integrityCoordinator)
        val token = SessionToken(context, ComponentName(context, ElovaireMediaLibraryService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        try {
            assertTrue(verificationStarted.await(5, TimeUnit.SECONDS))
            runBlocking {
                withTimeout(4_000) {
                    while (true) {
                        var pending = false
                        instrumentation.runOnMainSync { pending = pendingField.get(app) != null }
                        if (pending) break
                        delay(10)
                    }
                }
            }
            assertFalse(future.isDone)
            assertFalse((containerField.get(app) as Lazy<*>).isInitialized())
            finishVerification.countDown()
            if (authorized) {
                val controller = future.get(10, TimeUnit.SECONDS)
                instrumentation.runOnMainSync {
                    assertTrue(controller.isConnected)
                    assertTrue(controller.availableCommands.contains(Player.COMMAND_PLAY_PAUSE))
                }
            } else {
                assertTrue(coordinator.decision.value == IntegrityDecision.Checking ||
                    coordinator.decision.value == IntegrityDecision.UnauthorizedSignature)
                try {
                    val controller = future.get(10, TimeUnit.SECONDS)
                    assertEquals(IntegrityDecision.UnauthorizedSignature, coordinator.decision.value)
                    instrumentation.runOnMainSync { assertFalse(controller.isConnected) }
                } catch (_: ExecutionException) {
                } catch (_: CancellationException) {
                }
                assertFalse((containerField.get(app) as Lazy<*>).isInitialized())
            }
        } finally {
            finishVerification.countDown()
            instrumentation.runOnMainSync { MediaController.releaseFuture(future) }
            coordinatorField.set(app, originalCoordinator)
        }
    }
}
