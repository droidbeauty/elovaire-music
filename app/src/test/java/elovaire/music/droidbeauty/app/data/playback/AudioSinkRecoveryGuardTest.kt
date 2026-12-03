package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.common.Format
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSinkRecoveryGuardTest {
    @Test
    fun sameFailureGenerationIsRecoveredAtMostOnce() {
        val guard = AudioSinkRecoveryGuard()
        val first = AudioSinkRecoveryKey(1L, 2L, "sink")
        val error = IllegalStateException("sink failure")

        assertTrue(guard.claim(first, error))
        assertFalse(guard.claim(first, error))
        assertTrue(guard.claim(first.copy(routeGeneration = 3L), error))
        guard.reset()
        assertTrue(guard.claim(first, error))
    }

    @Test
    fun timestampResynchronizationDoesNotConsumeTheRecoveryAttempt() {
        val guard = AudioSinkRecoveryGuard()
        val key = AudioSinkRecoveryKey(1L, 2L, "sink")

        assertFalse(guard.claim(key, AudioSink.UnexpectedDiscontinuityException(250_000L, 0L)))
        assertFalse(guard.isSoftwareFallbackActive(2L))
        assertTrue(guard.claim(key, IllegalStateException("sink failure")))
    }

    @Test
    fun fatalPlaybackFailuresExposeOnlyActionableSinkCauses() {
        val format = Format.Builder().build()
        val errors = listOf(
            AudioSink.InitializationException("init", 0, format, false, null),
            AudioSink.WriteException(-6, format, true),
            AudioSink.ConfigurationException("config", format),
        )
        errors.forEach { error ->
            assertSame(error, IllegalStateException("renderer", error).audioSinkFailure())
        }
        assertNull(IllegalStateException("unrelated").audioSinkFailure())
        assertNull(AudioSink.UnexpectedDiscontinuityException(250_000L, 0L).audioSinkFailure())
        val first = IllegalStateException("first")
        val second = IllegalStateException("second", first)
        first.initCause(second)
        assertNull(first.audioSinkFailure())
    }

    @Test
    fun softwareFallbackStaysActiveForFailedRouteAndClearsForAnotherRoute() {
        val guard = AudioSinkRecoveryGuard()

        assertFalse(guard.isSoftwareFallbackActive(routeGeneration = 4L))
        guard.activateSoftwareFallback(routeGeneration = 4L)

        assertTrue(guard.isSoftwareFallbackActive(routeGeneration = 4L))
        assertFalse(guard.isUpscalerFallbackActive(routeGeneration = 4L))
        assertFalse(guard.isSoftwareFallbackActive(routeGeneration = 5L))
    }

    @Test
    fun upscalerFallbackIsASeparateBoundedRecoveryStage() {
        val guard = AudioSinkRecoveryGuard()
        val key = AudioSinkRecoveryKey(1L, 4L, "sink")
        val error = IllegalStateException("sink failure")
        assertTrue(guard.claim(key, error))
        guard.activateSoftwareFallback(4L)
        assertTrue(guard.claim(key, error))
        guard.activateUpscalerFallback(4L)
        assertTrue(guard.isSoftwareFallbackActive(4L))
        assertTrue(guard.isUpscalerFallbackActive(4L))
        assertFalse(guard.claim(key, error))
        assertFalse(guard.isUpscalerFallbackActive(5L))
        guard.retryAfterSettingsChange(5L)
        assertTrue(guard.isUpscalerFallbackActive(4L))
        guard.retryAfterSettingsChange(4L)
        assertFalse(guard.isUpscalerFallbackActive(4L))
        assertFalse(guard.isSoftwareFallbackActive(4L))
        assertTrue(guard.claim(key, error))
        guard.activateSoftwareFallback(5L)
        assertFalse(guard.isUpscalerFallbackActive(5L))
    }
}
