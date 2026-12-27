package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioMixerAttributes
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

@SdkSuppress(minSdkVersion = 34)
class UsbMixerSelectionInstrumentedTest {
    @Test
    fun onlyFixedRateStereoPcm16CanSkipTheMixerOverride() {
        val key = DirectPlaybackEvaluationKey(
            routeDeviceId = 7, routeType = AudioDeviceInfo.TYPE_USB_HEADSET, routeFingerprintHash = 1,
            sampleRate = 48_000, channelMask = AudioFormat.CHANNEL_OUT_STEREO, channelCount = 2,
            encoding = AudioFormat.ENCODING_PCM_16BIT, effectsActive = false,
        )
        val fixed = intArrayOf(48_000)
        assertFalse(key.needsUsbMixerPreference(fixed))
        assertTrue(key.needsUsbMixerPreference(intArrayOf()))
        assertTrue(key.needsUsbMixerPreference(intArrayOf(44_100, 48_000)))
        assertTrue(key.copy(encoding = AudioFormat.ENCODING_PCM_24BIT_PACKED).needsUsbMixerPreference(fixed))
        assertTrue(key.copy(encoding = AudioFormat.ENCODING_PCM_FLOAT).needsUsbMixerPreference(fixed))
        assertTrue(key.copy(channelMask = AudioFormat.CHANNEL_OUT_MONO, channelCount = 1).needsUsbMixerPreference(fixed))
    }

    @Test
    fun onlyExactVolumePreservingMediaMixerIsEligible() {
        val key = DirectPlaybackEvaluationKey(
            routeDeviceId = 7, routeType = AudioDeviceInfo.TYPE_USB_HEADSET, routeFingerprintHash = 1,
            sampleRate = 96_000, channelMask = AudioFormat.CHANNEL_OUT_STEREO, channelCount = 2,
            encoding = AudioFormat.ENCODING_PCM_FLOAT, effectsActive = false,
        )
        val format = AudioFormat.Builder().setChannelMask(key.channelMask)
            .setEncoding(key.encoding).setSampleRate(key.sampleRate).build()
        val regular = AudioMixerAttributes.Builder(format).build()
        val bypass = AudioMixerAttributes.Builder(format)
            .setMixerBehavior(AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT).build()
        val choices = listOf(bypass, regular)
        assertSame(regular, selectUsbMixer(key, choices))
        assertNull(selectUsbMixer(key, listOf(bypass)))
        assertNull(selectUsbMixer(key, emptyList()))
        assertNull(selectUsbMixer(key.copy(routeDeviceId = null), choices))
        assertNull(selectUsbMixer(key.copy(routeType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP), choices))
        assertNull(selectUsbMixer(key.copy(effectsActive = true), choices))
        assertNull(selectUsbMixer(key.copy(sampleRate = 48_000), choices))
        assertNull(selectUsbMixer(key.copy(channelMask = AudioFormat.CHANNEL_OUT_MONO), choices))
        assertNull(selectUsbMixer(key.copy(encoding = AudioFormat.ENCODING_PCM_16BIT), choices))
    }
}
