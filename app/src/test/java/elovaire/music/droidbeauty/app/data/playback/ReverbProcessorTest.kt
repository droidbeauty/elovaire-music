package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverbProcessorTest {
    @Test
    fun disablingReverbFadesTheExistingTailBeforeBypassing() {
        for (channels in listOf(1, 2)) {
            fun processor() = ReverbProcessor().apply {
                configure(48_000, channels)
                setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
            }
            val fading = processor()
            val control = processor()
            repeat(48_000) {
                fading.processFrame(FloatArray(channels) { 0.2f }, channels)
                control.processFrame(FloatArray(channels) { 0.2f }, channels)
            }
            fading.setConfig(ReverbConfig())
            val actual = FloatArray(channels)
            val reference = FloatArray(channels)
            fading.processFrame(actual, channels)
            control.processFrame(reference, channels)
            assertTrue("Fixture did not produce a reverb tail", abs(reference[0]) > 0.001f)
            assertTrue("Disabling reverb abruptly removed its tail", abs(reference[0] - actual[0]) < 0.0001f)
            assertTrue("A fading tail must keep the processor active", !fading.isBypassed())
            repeat(96_000) { fading.processFrame(FloatArray(channels), channels) }
            assertTrue("The reverb did not settle into bypass", fading.isBypassed())
        }
    }
}
