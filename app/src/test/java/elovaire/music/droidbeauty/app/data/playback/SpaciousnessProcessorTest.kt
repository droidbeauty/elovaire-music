package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaciousnessProcessorTest {
    @Test
    fun disablingEachSpatialModeFadesItsContributionBeforeBypassing() {
        for (mode in SpaciousnessMode.entries.filter { it != SpaciousnessMode.Off }) {
            fun processor() = SpaciousnessProcessor().apply {
                configure(sampleRateHz = 48_000, channelCount = 2)
                setConfig(SpaciousnessConfig(enabled = true, mode = mode, amountNormalized = 1f))
            }
            val fading = processor()
            val control = processor()
            val frame = FloatArray(2)
            fun input(index: Int) {
                frame[0] = (0.5 * kotlin.math.sin(2 * Math.PI * 1_503 * index / 48_000)).toFloat()
                frame[1] = (0.2 * kotlin.math.cos(2 * Math.PI * 791 * index / 48_000)).toFloat()
            }
            repeat(48_037) { index ->
                input(index)
                fading.processFrame(frame, 2)
                input(index)
                control.processFrame(frame, 2)
            }
            fading.setConfig(SpaciousnessConfig(enabled = false, mode = mode))
            input(48_037)
            val dry = frame.copyOf()
            fading.processFrame(frame, 2)
            val actual = frame.copyOf()
            input(48_037)
            control.processFrame(frame, 2)
            val effect = maxOf(abs(frame[0] - dry[0]), abs(frame[1] - dry[1]))
            val transition = maxOf(abs(frame[0] - actual[0]), abs(frame[1] - actual[1]))
            assertTrue("Fixture did not produce a spatial effect for $mode", effect > 0.001f)
            assertTrue("Disabling $mode abruptly removed the effect", transition < effect * 0.005f)
            assertTrue("The fading effect must keep processing active", !fading.isBypassed())
            repeat(96_000) {
                frame.fill(0f)
                fading.processFrame(frame, 2)
            }
            assertTrue("$mode did not settle into bypass", fading.isBypassed())
        }
    }

    @Test
    fun mappedAmountLookup_staysCloseToReferenceCurve() {
        listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f).forEach { amount ->
            val expected = amount.toDouble().pow(1.18).toFloat()
            val actual = SpaciousnessProcessorModel.mappedAmount(amount)

            assertTrue("amount=$amount actual=$actual expected=$expected", abs(actual - expected) < 0.0002f)
        }
    }

    @Test
    fun headroomLookup_returnsFiniteGainForEveryMode() {
        SpaciousnessMode.entries.forEach { mode ->
            assertTrue(SpaciousnessProcessorModel.headroomGain(mode, 0.5f).isFinite())
        }
    }

    @Test
    fun stereoModesRemainFiniteAcrossRepeatedDelayWraps() {
        SpaciousnessMode.entries.filter { it != SpaciousnessMode.Off }.forEach { mode ->
            val processor = SpaciousnessProcessor()
            processor.configure(sampleRateHz = 8_000, channelCount = 2)
            processor.setConfig(SpaciousnessConfig(enabled = true, mode = mode, amountNormalized = 0.8f))
            val frame = FloatArray(2)
            repeat(10_000) { index ->
                frame[0] = if (index % 2 == 0) 0.7f else -0.7f
                frame[1] = if (index % 3 == 0) -0.5f else 0.5f
                processor.processFrame(frame, 2)
                assertTrue("mode=$mode frame=$index", frame[0].isFinite() && frame[1].isFinite())
            }
        }
    }
}
