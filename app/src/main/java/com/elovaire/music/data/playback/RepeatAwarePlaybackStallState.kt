package elovaire.music.droidbeauty.app.data.playback

/** The playback identity and position observed by the no-progress watchdog. */
internal data class PlaybackStallSample(
    val periodUid: Any?,
    val adGroupIndex: Int,
    val adIndexInGroup: Int,
    val positionInPeriodMs: Long,
)

internal sealed interface PlaybackStallCheck {
    data object Inactive : PlaybackStallCheck
    data class CheckAfter(val delayMs: Long) : PlaybackStallCheck
    data object Stalled : PlaybackStallCheck
}

/** Tracks the same no-progress interval as Media3 while counting automatic transitions as progress. */
internal class RepeatAwarePlaybackStallState(private val timeoutMs: Long) {
    private var lastSample: PlaybackStallSample? = null
    private var startedAtMs = 0L

    init { require(timeoutMs > 0L) }

    fun update(
        isPlaying: Boolean,
        sample: PlaybackStallSample,
        automaticTransition: Boolean,
        nowMs: Long,
    ): PlaybackStallCheck {
        if (!isPlaying) {
            lastSample = null
            return PlaybackStallCheck.Inactive
        }
        if (automaticTransition || lastSample != sample) {
            lastSample = sample
            startedAtMs = nowMs
            return PlaybackStallCheck.CheckAfter(timeoutMs)
        }
        val elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)
        return if (elapsed >= timeoutMs) PlaybackStallCheck.Stalled
        else PlaybackStallCheck.CheckAfter(timeoutMs - elapsed)
    }
}
