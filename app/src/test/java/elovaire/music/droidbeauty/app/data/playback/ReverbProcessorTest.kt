package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverbProcessorTest {
    @Test
    fun longestTapSurvivesRingWrap() {
        val processor = ReverbProcessor()
        processor.configure(48_000, 1)
        processor.setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
        val frame = FloatArray(1)
        repeat(48_000) { processor.processFrame(frame, 1) }
        val longestDelay = ReverbProcessorModel.tapDurationsMs(500).diffuseMs * 48
        for (index in 0..longestDelay) {
            frame[0] = if (index == 0) 0.5f else 0f
            processor.processFrame(frame, 1)
        }
        assertTrue(frame[0] > 0.001f)
    }

    @Test
    fun newStreamStartsWithFreshFeedbackAndDamping() {
        fun render(processor: ReverbProcessor): FloatArray {
            processor.configure(44_100, 1)
            processor.setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Dry, decayMs = 50))
            val frame = FloatArray(1)
            return FloatArray(9_000) { index ->
                frame[0] = if (index % 173 == 0) 0.3f else 0f
                processor.processFrame(frame, 1)
                frame[0]
            }
        }

        val reused = ReverbProcessor()
        reused.configure(96_000, 2)
        reused.setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
        val silence = FloatArray(2)
        repeat(48_000) { reused.processFrame(silence, 2) }
        assertArrayEquals(render(ReverbProcessor()), render(reused), 0f)
    }

    @Test
    fun silentDecayDoesNotRetainSubnormalDelayState() {
        for (channels in listOf(1, 2)) {
            val processor = ReverbProcessor().apply {
                configure(48_000, channels)
                setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
            }
            val frame = FloatArray(channels)
            repeat(48_000) { processor.processFrame(frame, channels) }
            frame.fill(1e-38f)
            processor.processFrame(frame, channels)
            assertTrue("The dry signal was altered", frame.all { it == 1e-38f })
            repeat(48_000) {
                frame.fill(0f)
                processor.processFrame(frame, channels)
                assertTrue("Subnormal reverb tail was retained", frame.all { it == 0f })
            }
        }
    }

    @Test
    fun impulseTailsRemainBoundedBalancedAndDecayAcrossRates() {
        for (rate in listOf(44_100, 48_000, 96_000)) {
            for (profile in ReverbProfile.entries) {
                for (duration in listOf(50, 250, 500)) {
                    val processor = ReverbProcessor().apply {
                        configure(rate, 2)
                        setConfig(ReverbConfig(enabled = true, profile = profile, decayMs = duration))
                    }
                    val frame = FloatArray(2)
                    repeat(rate) { processor.processFrame(frame, 2) }
                    var earlyEnergy = 0.0
                    var lateEnergy = 0.0
                    val energyBins = DoubleArray(1_000)
                    repeat(rate * 10) { i ->
                        frame[0] = if (i == 0) 0.5f else 0f
                        frame[1] = frame[0]
                        processor.processFrame(frame, 2)
                        assertTrue("Non-finite or unbounded reverb at $rate Hz", frame[0].isFinite() && abs(frame[0]) <= 1f)
                        assertTrue("Stereo imbalance at $rate Hz", abs(frame[0] - frame[1]) < 0.000001f)
                        val energy = frame[0].toDouble() * frame[0]
                        if (i > 0) energyBins[i * 100 / rate] += energy
                        if (i in 1 until rate) earlyEnergy += energy
                        if (i >= rate * 9) lateEnergy += energy
                    }
                    assertTrue("Missing reverb response for $profile $duration ms at $rate Hz", earlyEnergy > 0.00000001)
                    assertTrue("Reverb tail grew for $profile $duration ms at $rate Hz: early=$earlyEnergy late=$lateEnergy", lateEnergy < earlyEnergy)
                    val totalEnergy = energyBins.sum()
                    var remaining = totalEnergy
                    var minus5Bin = -1
                    var minus35Bin = -1
                    energyBins.forEachIndexed { index, energy ->
                        remaining -= energy
                        if (minus5Bin < 0 && remaining <= totalEnergy * 0.316227766) minus5Bin = index
                        if (minus35Bin < 0 && remaining <= totalEnergy * 0.000316228) minus35Bin = index
                    }
                    val t30ExtrapolatedMs = if (minus5Bin >= 0 && minus35Bin >= minus5Bin) {
                        (minus35Bin - minus5Bin) * 20
                    } else null
                    println("reverb rate=$rate profile=$profile durationMs=$duration earlyEnergy=$earlyEnergy lateEnergy=$lateEnergy t30ExtrapolatedMs=$t30ExtrapolatedMs")
                }
            }
        }
    }

    @Test
    fun rapidDecayChangesKeepTheCurrentTransitionContinuous() {
        fun processor() = ReverbProcessor().apply {
            configure(48_000, 1)
            setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
        }
        val transitioning = processor()
        val control = processor()
        val a = FloatArray(1)
        val b = FloatArray(1)
        fun process(i: Int) {
            val input = (0.25 * kotlin.math.sin(2 * Math.PI * 997 * i / 48_000)).toFloat()
            a[0] = input; b[0] = input
            transitioning.processFrame(a, 1); control.processFrame(b, 1)
        }
        repeat(48_000, ::process)
        val first = ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 50)
        transitioning.setConfig(first)
        control.setConfig(first)
        repeat(200) { process(48_000 + it) }
        transitioning.setConfig(first.copy(decayMs = 250))
        process(48_200)
        assertTrue("A rapid change interrupted the current tap transition", abs(a[0] - b[0]) < 0.0001f)
        val reference = ReverbProcessor().apply {
            configure(48_000, 1)
            setConfig(first.copy(decayMs = 250))
        }
        repeat(192_000) { i ->
            val input = (0.25 * kotlin.math.sin(2 * Math.PI * 997 * (48_201 + i) / 48_000)).toFloat()
            a[0] = input; b[0] = input
            transitioning.processFrame(a, 1)
            reference.processFrame(b, 1)
            assertTrue(a[0].isFinite() && abs(a[0]) <= 1f)
            if (i >= 187_200) {
                assertTrue("The latest requested decay was not applied", abs(a[0] - b[0]) < 0.001f)
            }
        }
    }

    @Test
    fun changingDecayDoesNotSwitchDelayTapsAbruptly() {
        fun processor() = ReverbProcessor().apply {
            configure(48_000, 2)
            setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 500))
        }
        val transitioning = processor()
        val control = processor()
        val a = FloatArray(2)
        val b = FloatArray(2)
        fun input(i: Int, frame: FloatArray) {
            frame[0] = (0.25 * kotlin.math.sin(2 * Math.PI * 997 * i / 48_000)).toFloat()
            frame[1] = (0.18 * kotlin.math.sin(2 * Math.PI * 1_371 * i / 48_000)).toFloat()
        }
        repeat(48_000) { i ->
            input(i, a); input(i, b)
            transitioning.processFrame(a, 2); control.processFrame(b, 2)
        }
        transitioning.setConfig(ReverbConfig(enabled = true, profile = ReverbProfile.Wet, decayMs = 50))
        input(48_000, a); input(48_000, b)
        transitioning.processFrame(a, 2); control.processFrame(b, 2)
        assertTrue("Changing decay abruptly switched delay taps: ${a.toList()} vs ${b.toList()}",
            abs(a[0] - b[0]) < 0.0001f && abs(a[1] - b[1]) < 0.0001f)
    }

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
