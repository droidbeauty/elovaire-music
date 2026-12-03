package elovaire.music.droidbeauty.app.data.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class HarmonicEnhancerTest {
    @Test fun surroundLfeIsUnchangedAndChannelsKeepIndependentHistory() {
        val enhancer = HarmonicEnhancer().apply { configure(48_000, 6); setAmount(1f) }
        val frame = FloatArray(6)
        repeat(48_000) { i ->
            frame.fill(0f)
            frame[0] = (0.8 * sin(2 * PI * i / 48)).toFloat()
            frame[3] = .8f
            enhancer.processFrame(frame, 6)
            assertTrue(frame[3] == .8f)
            assertTrue(frame[1] == 0f && frame[2] == 0f && frame[4] == 0f && frame[5] == 0f)
        }
    }

    @Test fun disablingTheEnhancerChangesOnlyGraduallyAndClearsItsHistory() {
        val fading = HarmonicEnhancer().apply { configure(48_000, 1); setAmount(1f) }
        val control = HarmonicEnhancer().apply { configure(48_000, 1); setAmount(1f) }
        val a = FloatArray(1)
        val b = FloatArray(1)
        repeat(48_037) { i ->
            val input = (0.8 * sin(2 * PI * 1_000 * i / 48_000)).toFloat()
            a[0] = input; b[0] = input
            fading.processFrame(a, 1); control.processFrame(b, 1)
        }
        fading.setAmount(0f)
        a[0] = .4f; b[0] = .4f
        fading.processFrame(a, 1); control.processFrame(b, 1)
        assertTrue("Disabling changed the effect abruptly", abs(a[0] - b[0]) < 0.0001f)
        repeat(100_000) { a[0] = 0f; fading.processFrame(a, 1) }
        assertTrue(fading.isBypassed())
        fading.setAmount(1f)
        repeat(10_000) { a[0] = 0f; fading.processFrame(a, 1); assertTrue(a[0] == 0f) }
    }

    @Test fun twoToneIntermodulationRemainsBounded() {
        val enhancer = HarmonicEnhancer().apply { configure(48_000, 1); setAmount(1f) }
        val frame = FloatArray(1)
        var real = 0.0
        var imaginary = 0.0
        repeat(72_000) { i ->
            val input = (0.35 * sin(2 * PI * 1_000 * i / 48_000) +
                0.35 * sin(2 * PI * 1_500 * i / 48_000)).toFloat()
            frame[0] = input
            enhancer.processFrame(frame, 1)
            if (i >= 24_000) {
                val difference = frame[0] - input
                real += difference * cos(2 * PI * 500 * i / 48_000)
                imaginary += difference * sin(2 * PI * 500 * i / 48_000)
            }
        }
        val intermodulation = 2 * kotlin.math.hypot(real, imaginary) / 48_000
        assertTrue("500 Hz intermodulation: $intermodulation", intermodulation in 0.0001..0.01)
    }

    @Test fun fundamentalLevelRemainsCloseToUnityAtDifferentInputLevels() {
        for (amplitude in listOf(0.1, 0.4, 0.8)) {
            val enhancer = HarmonicEnhancer().apply { configure(48_000, 1); setAmount(1f) }
            val frame = FloatArray(1)
            var real = 0.0
            var imaginary = 0.0
            repeat(72_000) { i ->
                frame[0] = (amplitude * sin(2 * PI * i / 48)).toFloat()
                enhancer.processFrame(frame, 1)
                if (i >= 24_000) {
                    real += frame[0] * cos(2 * PI * i / 48)
                    imaginary += frame[0] * sin(2 * PI * i / 48)
                }
            }
            val gain = 2 * kotlin.math.hypot(real, imaginary) / (48_000 * amplitude)
            assertTrue("input amplitude=$amplitude fundamental gain=$gain", gain in 0.95..1.07)
        }
    }

    @Test fun dcAndQuietSignalsDoNotCreateAnAudibleOffset() {
        for (sampleRate in listOf(8_000, 44_100, 48_000, 96_000, 192_000)) {
            val enhancer = HarmonicEnhancer().apply { configure(sampleRate, 1); setAmount(1f) }
            val frame = FloatArray(1)
            repeat(sampleRate * 2) {
                frame[0] = .5f
                enhancer.processFrame(frame, 1)
            }
            assertTrue("dc offset at $sampleRate: ${frame[0]}", abs(frame[0] - .5f) < 0.00001f)
            enhancer.configure(sampleRate, 1)
            enhancer.setAmount(1f)
            var maxChange = 0f
            repeat(sampleRate) { i ->
                val input = (0.001 * sin(2 * PI * 1_000 * i / sampleRate)).toFloat()
                frame[0] = input
                enhancer.processFrame(frame, 1)
                maxChange = maxOf(maxChange, abs(frame[0] - input))
            }
            assertTrue("quiet signal at $sampleRate: $maxChange", maxChange < 0.000001f)
        }
    }

    @Test fun generatesABoundedThirdHarmonicWithoutAddingAnythingAtZero() {
        val enhancer = HarmonicEnhancer().apply { configure(48_000, 2) }
        val frame = FloatArray(2)
        repeat(1_000) { i ->
            frame[0] = sin(2 * PI * i / 48).toFloat() * .8f
            frame[1] = -frame[0]
            val original = frame.copyOf()
            enhancer.processFrame(frame, 2)
            assertTrue(frame.contentEquals(original))
        }
        enhancer.setAmount(1f)
        var thirdSin = 0.0
        var thirdCos = 0.0
        val n = 48_000
        repeat(n + 24_000) { i ->
            val x = (sin(2 * PI * i / 48) * .8).toFloat()
            frame[0] = x; frame[1] = -x
            enhancer.processFrame(frame, 2)
            assertTrue(abs(frame[0] + frame[1]) < 1e-6)
            if (i >= 24_000) {
                val difference = frame[0] - x
                thirdSin += difference * sin(2 * PI * i / 16)
                thirdCos += difference * cos(2 * PI * i / 16)
            }
        }
        val amplitude = 2 * kotlin.math.hypot(thirdSin, thirdCos) / n
        assertTrue("third harmonic $amplitude", amplitude in .015..0.03)
        enhancer.setAmount(0f)
        repeat(100_000) { frame.fill(0f); enhancer.processFrame(frame, 2) }
        assertTrue(enhancer.isBypassed())
    }

    @Test fun highFrequencyAliasingIsSuppressedAndSilenceRemainsSilent() {
        val enhancer = HarmonicEnhancer().apply { configure(48_000, 1); setAmount(1f) }
        val frame = FloatArray(1)
        repeat(24_000) { enhancer.processFrame(frame, 1); assertTrue(frame[0] == 0f) }
        var re = 0.0
        var im = 0.0
        repeat(48_000) { i ->
            val input = (0.8 * sin(2 * PI * 11_000 * i / 48_000)).toFloat()
            frame[0] = input
            enhancer.processFrame(frame, 1)
            val added = frame[0] - input
            re += added * cos(2 * PI * 15_000 * i / 48_000)
            im += added * sin(2 * PI * 15_000 * i / 48_000)
        }
        val alias = 2 * kotlin.math.hypot(re, im) / 48_000
        assertTrue("alias=$alias", alias < 0.000002)
    }

    @Test fun nearNyquistAliasIsBoundedAcrossSampleRates() {
        for (rate in listOf(8_000, 44_100, 48_000, 96_000)) {
            val enhancer = HarmonicEnhancer().apply { configure(rate, 1); setAmount(1f) }
            val frequency = (rate * 0.23).toInt()
            val alias = rate - 3 * frequency
            val frame = FloatArray(1)
            var real = 0.0
            var imaginary = 0.0
            repeat(rate * 2) { i ->
                val input = (0.8 * sin(2 * PI * frequency * i / rate)).toFloat()
                frame[0] = input
                enhancer.processFrame(frame, 1)
                if (i >= rate) {
                    val added = frame[0] - input
                    real += added * cos(2 * PI * alias * i / rate)
                    imaginary += added * sin(2 * PI * alias * i / rate)
                }
            }
            val amplitude = 2 * kotlin.math.hypot(real, imaginary) / rate
            assertTrue("rate=$rate alias amplitude=$amplitude", amplitude < 0.00008)
        }
    }
}
