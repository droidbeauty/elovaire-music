package elovaire.music.droidbeauty.app.data.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class RepeatAwarePlaybackStallMonitorTest {
    private lateinit var delegate: ExoPlayer

    @Before
    fun createPlayer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { delegate = ExoPlayer.Builder(instrumentation.targetContext).build() }
    }

    @After
    fun releasePlayer() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { delegate.release() }
    }

    @Test
    fun stalledPlaybackTriggersTheScheduledCheck() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val stalled = CountDownLatch(1)
        lateinit var monitor: RepeatAwarePlaybackStallMonitor
        instrumentation.runOnMainSync {
            val player = MonitorTestPlayer(delegate)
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
            val player = MonitorTestPlayer(delegate)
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
            var stalls = 0
            val timeline = SinglePeriodTimeline(5_000_000L, true, false, false, null, MediaItem.EMPTY)
            val player = MonitorTestPlayer(delegate).apply { testTimeline = timeline }
            val monitor = RepeatAwarePlaybackStallMonitor(
                player, Handler(Looper.getMainLooper()), { stalls++ }, { now }, 10_000L,
            )
            val events = Player.Events(FlagSet.Builder().add(Player.EVENT_POSITION_DISCONTINUITY).build())
            val position = Player.PositionInfo(null, 0, null, null, 0, 15, 15, C.INDEX_UNSET, C.INDEX_UNSET)
            repeat(40) {
                now += 5_000
                player.listener!!.onPositionDiscontinuity(position, position, Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
                player.listener!!.onEvents(player, events)
            }
            assertEquals(0, stalls)
            now += 10_000
            player.listener!!.onEvents(player, events)
            assertEquals(1, stalls)
            player.listener!!.onEvents(player, events)
            assertEquals(1, stalls)
            player.playing = false
            player.listener!!.onEvents(player, events)
            player.playing = true
            player.listener!!.onEvents(player, events)
            now += 9_999
            player.listener!!.onEvents(player, events)
            assertEquals(1, stalls)
            monitor.close()
            assertEquals(null, player.listener)
        }
    }
}

@UnstableApi
private class MonitorTestPlayer(delegate: Player) : ForwardingPlayer(delegate) {
    var listener: Player.Listener? = null
    var playing = true
    var testTimeline: Timeline = Timeline.EMPTY

    override fun addListener(listener: Player.Listener) { this.listener = listener }
    override fun removeListener(listener: Player.Listener) { if (this.listener === listener) this.listener = null }
    override fun isPlaying(): Boolean = playing
    override fun getCurrentTimeline(): Timeline = testTimeline
    override fun getCurrentPeriodIndex(): Int = 0
    override fun getCurrentAdGroupIndex(): Int = C.INDEX_UNSET
    override fun getCurrentAdIndexInAdGroup(): Int = C.INDEX_UNSET
    override fun getCurrentPosition(): Long = 15L
}
