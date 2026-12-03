package elovaire.music.droidbeauty.app.data.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatAwarePlaybackStallStateTest {
    private val sample = PlaybackStallSample("period", -1, -1, 15L)

    @Test
    fun repeatedAutomaticTransitionsCountAsProgressEvenAtTheSamePosition() {
        val state = RepeatAwarePlaybackStallState(10_000L)
        assertEquals(PlaybackStallCheck.CheckAfter(10_000L), state.update(true, sample, false, 0L))
        repeat(40) { index ->
            assertEquals(PlaybackStallCheck.CheckAfter(10_000L), state.update(true, sample, true, (index + 1) * 5_000L))
        }
    }

    @Test
    fun unchangedPlaybackStillTriggersTheOriginalTimeout() {
        val state = RepeatAwarePlaybackStallState(10_000L)
        state.update(true, sample, false, 0L)
        assertEquals(PlaybackStallCheck.CheckAfter(1L), state.update(true, sample, false, 9_999L))
        assertEquals(PlaybackStallCheck.Stalled, state.update(true, sample, false, 10_000L))
    }

    @Test
    fun progressAndPauseRestartTheInterval() {
        val state = RepeatAwarePlaybackStallState(10_000L)
        state.update(true, sample, false, 0L)
        val advanced = sample.copy(positionInPeriodMs = 16L)
        assertEquals(PlaybackStallCheck.CheckAfter(10_000L), state.update(true, advanced, false, 9_000L))
        assertEquals(PlaybackStallCheck.Inactive, state.update(false, advanced, false, 15_000L))
        assertEquals(PlaybackStallCheck.CheckAfter(10_000L), state.update(true, advanced, false, 20_000L))
        assertEquals(PlaybackStallCheck.Stalled, state.update(true, advanced, false, 30_000L))
    }
}
