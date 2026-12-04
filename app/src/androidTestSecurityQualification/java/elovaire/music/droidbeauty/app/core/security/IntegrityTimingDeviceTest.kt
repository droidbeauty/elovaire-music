package elovaire.music.droidbeauty.app.core.security

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IntegrityTimingDeviceTest {
    @Test fun measuresLocalSignatureAndToolChecks() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val coordinator = IntegrityCoordinator(
            verify = InstalledSigningIdentity(context)::evaluate,
            detectTool = KnownToolDetection(context.packageManager)::evaluate,
            scope = (context.applicationContext as elovaire.music.droidbeauty.app.ElovaireApp).integrityScope,
        )
        val samples = List(30) {
            val start = SystemClock.elapsedRealtimeNanos()
            assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
            SystemClock.elapsedRealtimeNanos() - start
        }.sorted()
        println("Elovaire integrity timing ns: median=${samples[15]}, p95=${samples[28]}, max=${samples.last()}")
    }
}
