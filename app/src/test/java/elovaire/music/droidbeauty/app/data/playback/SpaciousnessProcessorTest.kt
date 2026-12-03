package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaciousnessProcessorTest {
    @Test
    fun stereoModesProduceFiniteStereoAndAnAudibleMonoFoldDown() {
        for (mode in SpaciousnessMode.entries.filter { it != SpaciousnessMode.Off }) {
            val processor = SpaciousnessProcessor().apply {
                configure(48_000, 2)
                setConfig(SpaciousnessConfig(enabled = true, mode = mode, amountNormalized = 0.8f))
            }
            val frame = FloatArray(2)
            var leftEnergy = 0.0
            var rightEnergy = 0.0
            var cross = 0.0
            var monoEnergy = 0.0
            var peak = 0f
            repeat(144_000) { i ->
                frame[0] = (0.25 * kotlin.math.sin(2 * Math.PI * 997 * i / 48_000)).toFloat()
                frame[1] = (0.25 * kotlin.math.sin(2 * Math.PI * 1_371 * i / 48_000)).toFloat()
                processor.processFrame(frame, 2)
                assertTrue("Non-finite $mode output", frame[0].isFinite() && frame[1].isFinite())
                if (i >= 96_000) {
                    val left = frame[0].toDouble()
                    val right = frame[1].toDouble()
                    leftEnergy += left * left
                    rightEnergy += right * right
                    cross += left * right
                    monoEnergy += ((left + right) * 0.5).let { it * it }
                    peak = maxOf(peak, abs(frame[0]), abs(frame[1]))
                }
            }
            val correlation = cross / kotlin.math.sqrt(leftEnergy * rightEnergy)
            val leftRms = kotlin.math.sqrt(leftEnergy / 48_000)
            val rightRms = kotlin.math.sqrt(rightEnergy / 48_000)
            val monoRms = kotlin.math.sqrt(monoEnergy / 48_000)
            println("spatial mode=$mode leftRms=$leftRms rightRms=$rightRms monoRms=$monoRms correlation=$correlation peak=$peak")
            assertTrue("$mode lost a channel", leftRms > 0.001 && rightRms > 0.001)
            assertTrue("$mode lost the mono fold-down", monoRms > 0.001)
            assertTrue("$mode produced an unbounded peak", peak <= 1f)
        }
    }

    @Test
    fun monoInputRetainsAnAudibleFoldDownInEverySpatialMode() {
        for (mode in SpaciousnessMode.entries.filter { it != SpaciousnessMode.Off }) {
            val processor = SpaciousnessProcessor().apply {
                configure(48_000, 2)
                setConfig(SpaciousnessConfig(enabled = true, mode = mode, amountNormalized = 0.8f))
            }
            val frame = FloatArray(2)
            var leftEnergy = 0.0
            var rightEnergy = 0.0
            var monoEnergy = 0.0
            repeat(144_000) { i ->
                val input = (0.25 * kotlin.math.sin(2 * Math.PI * 997 * i / 48_000)).toFloat()
                frame[0] = input; frame[1] = input
                processor.processFrame(frame, 2)
                if (i >= 96_000) {
                    leftEnergy += frame[0].toDouble() * frame[0]
                    rightEnergy += frame[1].toDouble() * frame[1]
                    val mono = (frame[0] + frame[1]) * 0.5
                    monoEnergy += mono * mono
                }
            }
            val leftRms = kotlin.math.sqrt(leftEnergy / 48_000)
            val rightRms = kotlin.math.sqrt(rightEnergy / 48_000)
            val monoRms = kotlin.math.sqrt(monoEnergy / 48_000)
            println("spatialMono mode=$mode leftRms=$leftRms rightRms=$rightRms monoRms=$monoRms")
            assertTrue("$mode lost mono content", monoRms > 0.001)
            assertTrue("$mode produced non-finite output", leftRms.isFinite() && rightRms.isFinite() && monoRms.isFinite())
        }
    }

    @Test
    fun reconfigurationClearsThePreviousStreamsSpatialHistory() {
        for (mode in SpaciousnessMode.entries.filter { it != SpaciousnessMode.Off }) {
            val processor = SpaciousnessProcessor()
            processor.configure(48_000, 2)
            processor.setConfig(SpaciousnessConfig(enabled = true, mode = mode, amountNormalized = 1f))
            val frame = FloatArray(2)
            repeat(48_000) {
                frame[0] = 0.7f
                frame[1] = -0.4f
                processor.processFrame(frame, 2)
            }
            processor.configure(44_100, 2)
            repeat(4_410) {
                frame.fill(0f)
                processor.processFrame(frame, 2)
                assertTrue("Old stream history leaked after reconfiguring $mode", frame[0] == 0f && frame[1] == 0f)
            }
        }
    }

    @Test
    fun changingSpatialModeTransitionsWithoutDroppingThePreviousEffect() {
        fun processor() = SpaciousnessProcessor().apply {
            configure(48_000, 2)
            setConfig(SpaciousnessConfig(enabled = true, mode = SpaciousnessMode.StereoWidth, amountNormalized = 1f))
        }
        val transitioning = processor()
        val control = processor()
        val frame = FloatArray(2)
        fun input(index: Int) {
            frame[0] = (0.5 * kotlin.math.sin(2 * Math.PI * 1_503 * index / 48_000)).toFloat()
            frame[1] = (0.2 * kotlin.math.cos(2 * Math.PI * 791 * index / 48_000)).toFloat()
        }
        repeat(48_037) { index ->
            input(index)
            transitioning.processFrame(frame, 2)
            input(index)
            control.processFrame(frame, 2)
        }
        transitioning.setConfig(SpaciousnessConfig(enabled = true, mode = SpaciousnessMode.HaasSpace, amountNormalized = 1f))
        input(48_037)
        val dry = frame.copyOf()
        transitioning.processFrame(frame, 2)
        val actual = frame.copyOf()
        input(48_037)
        control.processFrame(frame, 2)
        val effect = maxOf(abs(frame[0] - dry[0]), abs(frame[1] - dry[1]))
        val transition = maxOf(abs(frame[0] - actual[0]), abs(frame[1] - actual[1]))
        assertTrue("Fixture did not produce a spatial effect", effect > 0.001f)
        assertTrue("Changing spatial mode abruptly removed the effect", transition < effect * 0.005f)
        repeat(96_000) {
            frame.fill(0f)
            transitioning.processFrame(frame, 2)
        }
        assertTrue("The new spatial mode was not applied", transitioning.diagnosticsSnapshot().mode == SpaciousnessMode.HaasSpace)
    }

    @Test
    fun rapidModeChangesHonorTheLatestRequest() {
        val processor = SpaciousnessProcessor().apply {
            configure(48_000, 2)
            setConfig(SpaciousnessConfig(enabled = true, mode = SpaciousnessMode.StereoWidth, amountNormalized = 1f))
        }
        val frame = floatArrayOf(0.3f, -0.2f)
        repeat(48_000) {
            frame[0] = 0.3f
            frame[1] = -0.2f
            processor.processFrame(frame, 2)
        }
        processor.setConfig(SpaciousnessConfig(enabled = true, mode = SpaciousnessMode.HaasSpace, amountNormalized = 1f))
        repeat(480) {
            frame[0] = 0.3f
            frame[1] = -0.2f
            processor.processFrame(frame, 2)
        }
        val before = frame.copyOf()
        processor.setConfig(SpaciousnessConfig(enabled = true, mode = SpaciousnessMode.StereoWidth, amountNormalized = 1f))
        frame[0] = 0.3f
        frame[1] = -0.2f
        processor.processFrame(frame, 2)
        assertTrue("Cancelling the transition caused a discontinuity", abs(frame[0] - before[0]) < 0.001f)
        repeat(48_000) {
            frame[0] = 0.3f
            frame[1] = -0.2f
            processor.processFrame(frame, 2)
        }
        assertTrue(processor.diagnosticsSnapshot().mode == SpaciousnessMode.StereoWidth)
        processor.setConfig(SpaciousnessConfig(enabled = true, mode = SpaciousnessMode.HaasSpace, amountNormalized = 1f))
        processor.setConfig(SpaciousnessConfig(enabled = false))
        repeat(96_000) {
            frame.fill(0f)
            processor.processFrame(frame, 2)
        }
        assertTrue("The latest bypass request was lost", processor.isBypassed())
    }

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
