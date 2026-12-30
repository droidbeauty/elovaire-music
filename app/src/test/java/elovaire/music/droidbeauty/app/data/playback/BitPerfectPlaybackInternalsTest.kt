package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioFormat
import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BitPerfectPlaybackInternalsTest {
    @Test
    fun failedOrEmptyActiveRouteDoesNotFallBackToAvailableDevices() {
        var availableReads = 0
        val devices = selectDirectPlaybackRouteDevices(
            routedDevices = null,
            routeQuerySupported = true,
            readActiveDevices = { emptyList() },
            readAvailableDevices = { availableReads++; emptyList() },
        )
        assertTrue(devices.isEmpty())
        assertEquals(0, availableReads)
    }

    @Test
    fun legacyRouteDiscoveryStillReadsAvailableDevices() {
        var availableReads = 0
        selectDirectPlaybackRouteDevices(
            routedDevices = null,
            routeQuerySupported = false,
            readActiveDevices = { error("Legacy devices have no active route query") },
            readAvailableDevices = { availableReads++; emptyList() },
        )
        assertEquals(1, availableReads)
    }

    @Test
    fun directPlaybackEvaluationKeyPreservesRouteAndPcmDetails() {
        val key = DirectPlaybackTrackConfig(
            encoding = C.ENCODING_PCM_24BIT,
            sampleRate = 96_000,
            channelMask = AudioFormat.CHANNEL_OUT_STEREO,
            channelCount = 2,
            tunneling = false,
            offload = false,
        ).toEvaluationKey(
            routeFingerprintHash = 99,
            routeDeviceId = 17,
            routeType = 11,
            effectsActive = false,
        )

        requireNotNull(key)
        assertEquals(99, key.routeFingerprintHash)
        assertEquals(17, key.routeDeviceId)
        assertEquals(11, key.routeType)
        assertEquals(96_000, key.sampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_STEREO, key.channelMask)
        assertEquals(2, key.channelCount)
        assertEquals(AudioFormat.ENCODING_PCM_24BIT_PACKED, key.encoding)
    }

    @Test
    fun unsupportedEncodingIsIneligibleForDirectPlaybackEvaluation() {
        val key = DirectPlaybackTrackConfig(
            encoding = C.ENCODING_AC3,
            sampleRate = 48_000,
            channelMask = AudioFormat.CHANNEL_OUT_STEREO,
            channelCount = 2,
            tunneling = false,
            offload = false,
        ).toEvaluationKey(
            routeFingerprintHash = 44,
            routeDeviceId = 7,
            routeType = 22,
            effectsActive = false,
        )

        assertNull(key)
    }

    @Test
    fun channelCountHelperHandlesCommonChannelMasks() {
        assertEquals(1, AudioFormat.CHANNEL_OUT_MONO.channelCountFromChannelMask())
        assertEquals(2, AudioFormat.CHANNEL_OUT_STEREO.channelCountFromChannelMask())
        assertTrue(AudioFormat.CHANNEL_OUT_5POINT1.channelCountFromChannelMask() >= 6)
    }

    @Test
    fun playbackEffectsControllerCreatesIndependentProcessorsForOverlappingPlayers() {
        val controller = PlaybackEffectsController()

        val first = controller.audioProcessors()
        val second = controller.audioProcessors()

        assertNotSame(first, second)
        assertNotSame(first.single(), second.single())
        assertEquals(1, first.size)
        assertEquals(1, second.size)
    }
}
