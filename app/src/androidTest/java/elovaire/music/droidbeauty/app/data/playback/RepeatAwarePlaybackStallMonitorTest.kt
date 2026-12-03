package elovaire.music.droidbeauty.app.data.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class RepeatAwarePlaybackStallMonitorTest {
    @Test
    fun stalledPlaybackTriggersTheScheduledCheck() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val stalled = CountDownLatch(1)
        lateinit var monitor: RepeatAwarePlaybackStallMonitor
        instrumentation.runOnMainSync {
            val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
                when (method.name) {
                    "addListener", "removeListener" -> null
                    "isPlaying" -> true
                    "getCurrentTimeline" -> androidx.media3.common.Timeline.EMPTY
                    "getCurrentPeriodIndex" -> 0
                    "getCurrentAdGroupIndex", "getCurrentAdIndexInAdGroup" -> C.INDEX_UNSET
                    "getCurrentPosition" -> 15L
                    else -> error("Unexpected Player call: ${method.name}")
                }
            } as Player
            monitor = RepeatAwarePlaybackStallMonitor(
                player, Handler(Looper.getMainLooper()), { stalled.countDown() }, timeoutMs = 50L,
            )
        }
        try {
            assertTrue("Scheduled stall check did not run", stalled.await(5, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { monitor.close() }
        }
    }

    @Test
    fun releaseCancelsThePendingStallCheck() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val stalled = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
                when (method.name) {
                    "addListener", "removeListener" -> null
                    "isPlaying" -> true
                    "getCurrentTimeline" -> androidx.media3.common.Timeline.EMPTY
                    "getCurrentPeriodIndex" -> 0
                    "getCurrentAdGroupIndex", "getCurrentAdIndexInAdGroup" -> C.INDEX_UNSET
                    "getCurrentPosition" -> 15L
                    else -> error("Unexpected Player call: ${method.name}")
                }
            } as Player
            RepeatAwarePlaybackStallMonitor(
                player, Handler(Looper.getMainLooper()), { stalled.countDown() }, timeoutMs = 50L,
            ).close()
        }
        assertFalse("Released monitor delivered a stale stall", stalled.await(250, TimeUnit.MILLISECONDS))
    }

    @Test
    fun automaticRepeatRemainsPlayingButARealStallIsDetectedAndReleaseCancelsMonitoring() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var now = 0L
            var playing = true
            var stalls = 0
            var listener: Player.Listener? = null
            val timeline = SinglePeriodTimeline(5_000_000L, true, false, false, null, MediaItem.EMPTY)
            val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
                when (method.name) {
                    "addListener" -> { listener = args!![0] as Player.Listener; null }
                    "removeListener" -> { listener = null; null }
                    "isPlaying" -> playing
                    "getCurrentTimeline" -> timeline
                    "getCurrentPeriodIndex" -> 0
                    "getCurrentAdGroupIndex", "getCurrentAdIndexInAdGroup" -> C.INDEX_UNSET
                    "getCurrentPosition" -> 15L
                    else -> error("Unexpected Player call: ${method.name}")
                }
            } as Player
            val monitor = RepeatAwarePlaybackStallMonitor(
                player, Handler(Looper.getMainLooper()), { stalls++ }, { now }, 10_000L,
            )
            val events = Player.Events(FlagSet.Builder().add(Player.EVENT_POSITION_DISCONTINUITY).build())
            val position = Player.PositionInfo(null, 0, null, null, 0, 15, 15, C.INDEX_UNSET, C.INDEX_UNSET)
            repeat(40) {
                now += 5_000
                listener!!.onPositionDiscontinuity(position, position, Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
                listener!!.onEvents(player, events)
            }
            assertEquals(0, stalls)
            now += 10_000
            listener!!.onEvents(player, events)
            assertEquals(1, stalls)
            listener!!.onEvents(player, events)
            assertEquals(1, stalls)
            playing = false
            listener!!.onEvents(player, events)
            playing = true
            listener!!.onEvents(player, events)
            now += 9_999
            listener!!.onEvents(player, events)
            assertEquals(1, stalls)
            monitor.close()
            assertEquals(null, listener)
        }
    }
}
