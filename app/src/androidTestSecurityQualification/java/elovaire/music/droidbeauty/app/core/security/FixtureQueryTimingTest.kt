package elovaire.music.droidbeauty.app.core.security

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FixtureQueryTimingTest {
    @Test fun measuresExactFixtureQueryLatency() {
        val detector = KnownToolDetection(InstrumentationRegistry.getInstrumentation().targetContext.packageManager)
        val samples = List(20) {
            val started = SystemClock.elapsedRealtimeNanos()
            assertEquals(KnownToolDetection.Result.Detected, detector.evaluate())
            SystemClock.elapsedRealtimeNanos() - started
        }.sorted()
        println("Fixture query latency ns: median=${samples[10]}, p95=${samples[18]}, max=${samples.last()}")
    }
}
