package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverbProcessorTest {
    @Test
    fun wetFadeUsesTheConfiguredTimeAtDifferentSampleRates() {
        for (sampleRate in listOf(44_100, 48_000, 96_000)) {
            fun processor() = ReverbProcessor().apply {
                configure(sampleRate, 1)
                setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500, smoothingTimeMs = 72))
            }
            val fading = processor()
            val control = processor()
            val input = floatArrayOf(0.2f)
            repeat(sampleRate) {
                input[0] = 0.2f
                fading.processFrame(input, 1)
                input[0] = 0.2f
                control.processFrame(input, 1)
            }
            fading.setConfig(ReverbConfig())
            val actual = floatArrayOf(0f)
            val reference = floatArrayOf(0f)
            repeat(sampleRate * 72 / 1_000) {
                actual[0] = 0f
                reference[0] = 0f
                fading.processFrame(actual, 1)
                control.processFrame(reference, 1)
            }
            assertTrue("Fixture did not produce a reverb tail", abs(reference[0]) > 0.001f)
            val ratio = actual[0] / reference[0]
            assertTrue("Unexpected fade ratio at $sampleRate Hz: $ratio", ratio in 0.34f..0.40f)
        }
    }

    @Test
    fun disablingReverbFadesTheExistingTailBeforeBypassing() {
        for (channels in listOf(1, 2)) {
            fun processor() = ReverbProcessor().apply {
                configure(48_000, channels)
                setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
            }
            val fading = processor()
            val control = processor()
            val fadingFrame = FloatArray(channels)
            val controlFrame = FloatArray(channels)
            repeat(48_000) {
                fadingFrame.fill(0.2f)
                controlFrame.fill(0.2f)
                fading.processFrame(fadingFrame, channels)
                control.processFrame(controlFrame, channels)
            }
            fading.setConfig(ReverbConfig())
            val actual = FloatArray(channels)
            val reference = FloatArray(channels)
            fading.processFrame(actual, channels)
            control.processFrame(reference, channels)
            assertTrue("Fixture did not produce a reverb tail", abs(reference[0]) > 0.001f)
            assertTrue("Disabling reverb abruptly removed its tail", abs(reference[0] - actual[0]) < 0.0001f)
            assertTrue("A fading tail must keep the processor active", !fading.isBypassed())
            repeat(96_000) {
                fadingFrame.fill(0f)
                fading.processFrame(fadingFrame, channels)
            }
            assertTrue("The reverb did not settle into bypass", fading.isBypassed())
        }
    }

    @Test
    fun bypassAndReconfigurationDiscardOldDelayHistory() {
        val settings = ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500)
        val processor = ReverbProcessor()
        processor.configure(48_000, 2)
        processor.setConfig(settings)
        val frame = FloatArray(2)
        repeat(48_000) {
            frame[0] = 0.2f
            frame[1] = -0.2f
            processor.processFrame(frame, 2)
        }
        processor.setConfig(ReverbConfig())
        repeat(96_000) {
            frame.fill(0f)
            processor.processFrame(frame, 2)
        }
        assertTrue(processor.isBypassed())
        processor.setConfig(settings)
        repeat(48_000) {
            frame.fill(0f)
            processor.processFrame(frame, 2)
            assertTrue("Reverb history leaked after bypass", frame.all { it == 0f })
        }
        frame[0] = 0.5f
        frame[1] = 0.5f
        processor.processFrame(frame, 2)
        processor.configure(96_000, 2)
        repeat(96_000) {
            frame.fill(0f)
            processor.processFrame(frame, 2)
            assertTrue("Reverb history leaked after reconfiguration", frame.all { it == 0f })
        }
    }
}
