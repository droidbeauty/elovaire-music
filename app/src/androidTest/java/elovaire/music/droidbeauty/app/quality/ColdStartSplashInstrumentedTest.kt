package elovaire.music.droidbeauty.app.quality

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.core.performance.MotionDiagnosticRecorder
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ColdStartSplashInstrumentedTest {
    @Test
    fun coldStartShowsSplashAndRecreationDoesNotReplayIt() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val reported = CountDownLatch(1)
            lateinit var app: ElovaireApp
            scenario.onActivity {
                app = it.application as ElovaireApp
                it.fullyDrawnReporter.addOnReportDrawnListener { reported.countDown() }
            }
            assertTrue("Activity never became fully drawn", reported.await(15, TimeUnit.SECONDS))
            val coldEvents = MotionDiagnosticRecorder.eventsSince(0).second
                .filter { it.surfaceId == "ColdStartSplashVisibility" }
            assertTrue("Cold start did not show the splash", coldEvents.any { it.phase == "motion_enter" && it.visible == true })
            assertTrue("Cold start did not dismiss the splash", coldEvents.any { it.phase == "motion_exit" && it.visible == false })

            val marker = MotionDiagnosticRecorder.sequenceMarker()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            runBlocking { withTimeout(10_000) { app.integrityCoordinator.decision.first { it == IntegrityDecision.Allowed } } }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.recreate()
            val recreated = CountDownLatch(1)
            scenario.onActivity { it.fullyDrawnReporter.addOnReportDrawnListener { recreated.countDown() } }
            assertTrue("Recreated activity never became fully drawn", recreated.await(15, TimeUnit.SECONDS))
            assertFalse("Splash replayed after resume or recreation", MotionDiagnosticRecorder.eventsSince(marker).second.any {
                it.surfaceId == "ColdStartSplashVisibility" && it.phase == "motion_enter"
            })
        }
    }
}
