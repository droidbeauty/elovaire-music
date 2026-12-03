package elovaire.music.droidbeauty.app.data.playback

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.Closeable

/** Replaces Media3's position-only playing watchdog, which mistakes short repeats for a stall. */
@UnstableApi
internal class RepeatAwarePlaybackStallMonitor(
    private val player: Player,
    private val handler: Handler,
    private val onStalled: () -> Unit,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
    timeoutMs: Long = ExoPlayer.Builder.DEFAULT_STUCK_PLAYING_DETECTION_TIMEOUT_MS.toLong(),
) : Player.Listener, Closeable {
    private val state = RepeatAwarePlaybackStallState(timeoutMs)
    private val period = Timeline.Period()
    private var automaticTransition = false
    private var scheduledAtMs: Long? = null
    private var closed = false
    private var stallReported = false
    private val check = Runnable {
        scheduledAtMs = null
        evaluate()
    }

    init {
        player.addListener(this)
        evaluate()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) automaticTransition = true
    }

    override fun onEvents(player: Player, events: Player.Events) {
        evaluate()
    }

    private fun evaluate() {
        if (closed) return
        val nowMs = elapsedRealtimeMs()
        val timeline = player.currentTimeline
        val periodIndex = player.currentPeriodIndex
        val uid = if (!timeline.isEmpty && periodIndex in 0 until timeline.periodCount) {
            timeline.getPeriod(periodIndex, period, true).uid
        } else null
        val position = player.currentPosition - if (uid != null) period.positionInWindowMs else 0L
        val sample = PlaybackStallSample(uid, player.currentAdGroupIndex, player.currentAdIndexInAdGroup, position)
        val result = state.update(player.isPlaying, sample, automaticTransition, nowMs)
        automaticTransition = false
        when (result) {
            PlaybackStallCheck.Inactive -> {
                stallReported = false
                cancelCheck()
            }
            PlaybackStallCheck.Stalled -> {
                cancelCheck()
                if (!stallReported) {
                    stallReported = true
                    onStalled()
                }
            }
            is PlaybackStallCheck.CheckAfter -> {
                stallReported = false
                val dueAt = nowMs + result.delayMs
                if (scheduledAtMs != dueAt) {
                    cancelCheck()
                    scheduledAtMs = dueAt
                    handler.postDelayed(check, result.delayMs)
                }
            }
        }
    }

    private fun cancelCheck() {
        if (scheduledAtMs != null) handler.removeCallbacks(check)
        scheduledAtMs = null
    }

    override fun close() {
        if (closed) return
        closed = true
        cancelCheck()
        player.removeListener(this)
    }
}
