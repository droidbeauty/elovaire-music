package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpscalerAudioProcessorTest {
    @Test
    fun stereoMatchesTwoIndependentMonoFiltersAcrossRingWrapAndTail() {
        val left = ShortArray(1025) { (it * 1999).toShort() }
        val right = ShortArray(1025) { (it * -731).toShort() }
        fun interleave(a: ShortArray, b: ShortArray) =
            ShortArray(a.size * 2) { if (it % 2 == 0) a[it / 2] else b[it / 2] }
        for (precise in listOf(false, true)) {
            val settings = UpscalerSettings(true, 4, highPrecision = precise)
            assertArrayEquals(
                interleave(process(left, 1, settings, 128), process(right, 1, settings, 128)),
                process(interleave(left, right), 2, settings, 257),
            )
        }
    }

    @Test
    fun livePrecisionAndHeadroomPreserveEveryFrameAcrossFilterChanges() {
        val settings = UpscalerSettings(true, 2, headroomDb = 0)
        val processor = activeProcessor(1, settings)
        val input = ShortArray(768) { ((it * 513) % 20001 - 10000).toShort() }
        val output = mutableListOf<Short>()
        for (block in 0..2) {
            val current = if (block == 1) settings.copy(highPrecision = true, headroomDb = 6) else settings
            processor.requestSettings(current)
            assertFalse(processor.applyRequestedSettings())
            processor.queueInput(pcm(input.copyOfRange(block * 256, (block + 1) * 256)))
            output.addAll(read(processor).toList())
        }
        processor.queueEndOfStream()
        output.addAll(read(processor).toList())
        val normal = process(input, 1, settings, 256)
        val precise = process(input, 1, settings.copy(highPrecision = true, headroomDb = 6), 256)
        assertEquals(normal.size, output.size)
        assertArrayEquals(normal.copyOfRange(0, 400), output.take(400).toShortArray())
        assertArrayEquals(precise.copyOfRange(672, 940), output.subList(672, 940).toShortArray())
        assertArrayEquals(normal.copyOfRange(1152, normal.size), output.drop(1152).toShortArray())
    }

    @Test
    fun partialFrameAfterAFullProcessingBlockIsCompletedByTheNextBuffer() {
        val channels = 2
        val samples = ShortArray(257 * channels) { ((it * 73) % 20_001 - 10_000).toShort() }
        val expected = process(samples, channels, UpscalerSettings(true, 2, headroomDb = 0), 257)
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach(bytes::putShort)
        val source = bytes.array()
        val processor = activeProcessor(channels, UpscalerSettings(true, 2, headroomDb = 0))
        val output = mutableListOf<Short>()
        for (range in listOf(0 until 1_025, 1_025 until source.size)) {
            val input = ByteBuffer.allocateDirect(range.count()).order(ByteOrder.nativeOrder())
            input.put(source, range.first, range.count()).flip()
            while (input.hasRemaining()) {
                val before = input.position()
                processor.queueInput(input)
                assertTrue(input.position() > before)
                output += read(processor).toList()
            }
        }
        processor.queueEndOfStream()
        output += read(processor).toList()
        assertTrue(processor.isEnded)
        assertArrayEquals(expected, output.toShortArray())
        processor.reset()
    }

    @Test
    fun fragmentedFramesMatchContiguousInputForAllPcmFormats() {
        for ((encoding, bytesPerSample) in listOf(
            C.ENCODING_PCM_16BIT to 2,
            C.ENCODING_PCM_24BIT to 3,
            C.ENCODING_PCM_32BIT to 4,
            C.ENCODING_PCM_FLOAT to 4,
        )) for (channels in listOf(1, 2, 6, 7, 8)) for (factor in listOf(2, 4, 8)) for (precision in listOf(false, true)) {
            val data = ByteArray(129 * channels * bytesPerSample)
            java.util.Random(encoding * 137L + channels * 11L + factor).nextBytes(data)

            val expected = processBytes(data, encoding, channels, factor, precision, fragmented = false)
            assertEquals(129 * channels * factor * 2, expected.size)
            val actual = processBytes(data, encoding, channels, factor, precision, fragmented = true)
            assertArrayEquals("encoding=$encoding channels=$channels factor=$factor precision=$precision", expected, actual)
        }
    }

    @Test
    fun fragmentedFramesMatchContiguousInputWithFloatOutput() {
        for ((encoding, bytesPerSample) in listOf(
            C.ENCODING_PCM_16BIT to 2, C.ENCODING_PCM_24BIT to 3,
            C.ENCODING_PCM_32BIT to 4, C.ENCODING_PCM_FLOAT to 4,
        )) for (channels in listOf(1, 2, 6, 8)) for (factor in listOf(2, 4, 8)) {
            val data = ByteArray(129 * channels * bytesPerSample)
            java.util.Random(encoding * 137L + channels * 11L + factor).nextBytes(data)
            val expected = processBytes(data, encoding, channels, factor, false, fragmented = false, floatOutput = true)
            assertEquals(129 * channels * factor * 4, expected.size)
            val actual = processBytes(data, encoding, channels, factor, false, fragmented = true, floatOutput = true)
            assertArrayEquals("encoding=$encoding channels=$channels factor=$factor", expected, actual)
        }
    }

    @Test
    fun incompleteFinalFrameIsReportedAndFlushDropsTheFragment() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(true, 2, headroomDb = 0)) { _, _ -> true }
        processor.configure(format(channels = 2))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val incomplete = ByteBuffer.allocateDirect(3).order(ByteOrder.nativeOrder())
        incomplete.put(byteArrayOf(1, 2, 3)).flip()
        processor.queueInput(incomplete)
        assertEquals(3, incomplete.position())
        assertThrows(IllegalStateException::class.java) { processor.queueEndOfStream() }
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(pcm(shortArrayOf(1000, -1000)))
        processor.getOutput()
        processor.queueEndOfStream()
        assertArrayEquals(shortArrayOf(1000, -1000), read(processor).copyOfRange(0, 2))
        assertTrue(processor.isEnded)
        processor.reset()
    }

    @Test
    fun interpolationMatchesReferenceAcrossRingWrapAndStreamEdges() {
        for (factor in listOf(2, 4, 8)) for (channels in listOf(1, 2, 6, 8)) {
            for (precision in listOf(false, true)) for (frames in listOf(1, 17, 65, 259)) {
                val samples = ShortArray(frames * channels) { ((it * 7919 % 60001) - 30000).toShort() }
                val settings = UpscalerSettings(true, factor, precision, 0)
                assertArrayEquals(
                    "factor=$factor channels=$channels precision=$precision frames=$frames",
                    referenceInterpolation(samples, channels, factor, if (precision) 32 else 16),
                    process(samples, channels, settings, 11),
                )
            }
        }
    }

    @Test
    fun defaultsBypassAndInvalidPreferencesAreSanitized() {
        assertFalse(UpscalerSettings().enabled)
        assertEquals(UpscalerSettings(multiplier = 2, headroomDb = 6),
            UpscalerSettings(multiplier = 3, headroomDb = 100).sanitized())
        val processor = UpscalerAudioProcessor(UpscalerSettings()) { _, _ -> error("Must bypass") }
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(format()))
        assertFalse(processor.isActive)
    }

    @Test
    fun rateLimitAndOutputSupportReduceFactorWithoutChangingSource() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(enabled = true, multiplier = 8)) { rate, _ -> rate <= 192_000 }
        assertEquals(192_000, processor.configure(format()).sampleRate)
        assertEquals(352_800, UpscalerAudioProcessor(UpscalerSettings(true, 8)) { _, _ -> true }
            .configure(format(rate = 44_100)).sampleRate)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(format(rate = 384_000)))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(format(encoding = C.ENCODING_PCM_8BIT)))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(format(channels = 9)))
    }

    @Test
    fun appliedFactorReportsConfiguredFallbackAndReset() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(enabled = true, multiplier = 4)) { rate, _ -> rate <= 96_000 }
        val observed = mutableListOf<Pair<Int?, Long>>()
        processor.onEffectiveFactorChanged = { factor, generation -> observed += factor to generation }
        processor.configure(format())
        assertEquals(null, processor.effectiveFactor)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertEquals(2, processor.effectiveFactor)
        val firstGeneration = observed.last().second
        assertTrue(processor.isConfigurationCurrent(firstGeneration))
        processor.configure(format(rate = 96_000))
        assertFalse(processor.isConfigurationCurrent(firstGeneration))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertEquals(1, processor.effectiveFactor)
        processor.reset()
        assertEquals(null, processor.effectiveFactor)
        assertEquals(listOf(2, 1, null), observed.map { it.first })
    }

    @Test
    fun floatOutputPreservesInterpolatedFractionsAndFallsBackToPcm16() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(enabled = true, multiplier = 2, headroomDb = 0)) { _, _ -> true }
        processor.preferFloatOutput = true
        processor.supportsFloatOutput = { _, _ -> true }
        assertEquals(C.ENCODING_PCM_FLOAT, processor.configure(format()).encoding)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val input = ShortArray(128) { if (it == 64) 1_000 else 0 }
        processor.queueInput(pcm(input))
        val first = processor.output
        val bytes = ByteArrayOutputStream().apply { write(ByteArray(first.remaining()).also(first::get)) }
        processor.queueEndOfStream()
        val tail = processor.output
        bytes.write(ByteArray(tail.remaining()).also(tail::get))
        assertTrue(processor.isEnded)
        val output = ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder())
        assertEquals(input.size * 2 * 4, output.remaining())
        val floats = FloatArray(output.remaining() / 4) { output.float }
        assertEquals(1_000 / 32768f, floats[128], 0f)
        assertTrue(floats.any { sample -> kotlin.math.abs(sample * 32768f - (sample * 32768f).roundToInt()) > 0.01f })
        processor.supportsFloatOutput = { _, _ -> false }
        assertEquals(C.ENCODING_PCM_16BIT, processor.configure(format()).encoding)
        processor.reset()
    }

    @Test
    fun floatOutputReducesQuantizationErrorAgainstDoublePrecisionReference() {
        val factor = 4
        val radius = 32
        val samples = ShortArray(257) { ((it * 7_919 % 10_001) - 5_000).toShort() }
        val kernels = Array(factor) { phase ->
            val weights = DoubleArray(radius * 2) { tap ->
                val distance = tap - radius + 1 - phase.toDouble() / factor
                val sinc = if (distance == 0.0) 1.0 else sin(PI * distance) / (PI * distance)
                sinc * (0.42 + 0.5 * cos(PI * distance / radius) + 0.08 * cos(2 * PI * distance / radius))
            }
            val total = weights.sum()
            DoubleArray(weights.size) { weights[it] / total }
        }
        val input = pcm16Bytes(samples)
        val pcm = ByteBuffer.wrap(processBytes(input, C.ENCODING_PCM_16BIT, 1, factor, true, false)).order(ByteOrder.nativeOrder())
        val floating = ByteBuffer.wrap(processBytes(input, C.ENCODING_PCM_16BIT, 1, factor, true, false, floatOutput = true)).order(ByteOrder.nativeOrder())
        var pcmSquaredError = 0.0
        var floatSquaredError = 0.0
        repeat(samples.size * factor) { index ->
            val center = index / factor
            val reference = kernels[index % factor].indices.sumOf { tap ->
                val source = center + tap - radius + 1
                if (source in samples.indices) samples[source] / 32768.0 * kernels[index % factor][tap] else 0.0
            }.coerceIn(-1.0, 1.0)
            val pcmError = pcm.short / 32768.0 - reference
            val floatError = floating.float.toDouble() - reference
            pcmSquaredError += pcmError * pcmError
            floatSquaredError += floatError * floatError
        }
        assertTrue("Float interpolation should reduce output quantization error", floatSquaredError * 10_000 < pcmSquaredError)
    }

    @Test
    fun chunkBoundariesDoNotChangeSamplesAndEveryChannelRetainsExactDuration() {
        for (factor in listOf(2, 4, 8)) for (channels in listOf(1, 2, 6, 7, 8)) {
            for (frames in listOf(0, 1, 17, 33, 257, 1001)) {
                val samples = ShortArray(frames * channels) { ((it * 7919 % 12000) - 6000).toShort() }
                val settings = UpscalerSettings(true, factor, highPrecision = channels == 7, headroomDb = 0)
                val whole = process(samples, channels, settings, 4096)
                val split = process(samples, channels, settings, 7)
                assertEquals(frames * channels * factor, whole.size)
                assertArrayEquals("factor=$factor channels=$channels frames=$frames", whole, split)
                // At each original sampling instant sinc interpolation preserves the source exactly.
                samples.indices.forEach { index ->
                    val outputIndex = index / channels * factor * channels + index % channels
                    assertEquals(samples[index], whole[outputIndex])
                }
            }
        }
    }

    @Test
    fun dcGainAndHeadroomAreNormalizedForAllPhases() {
        val samples = ShortArray(512) { 12_000 }
        for (headroom in listOf(0, 3, 6)) {
            val output = process(samples, 1, UpscalerSettings(true, 8, true, headroom), 13)
            val expected = 12_000 * 10.0.pow(-headroom / 20.0)
            output.sliceArray(512 until output.size - 512).forEach {
                assertEquals(expected, it.toDouble(), 1.0)
            }
        }
    }

    @Test
    fun explicitHeadroomLimitsInterpolationOvershootForANearFullScaleStep() {
        val samples = ShortArray(128) { if (it < 64) 29_491 else -29_491 }
        val withoutHeadroom = process(samples, 1, UpscalerSettings(true, 8, true, 0), 13)
        val withHeadroom = process(samples, 1, UpscalerSettings(true, 8, true, 3), 13)
        val zeroDbPeak = withoutHeadroom.maxOf { kotlin.math.abs(it.toInt()) }
        val threeDbPeak = withHeadroom.maxOf { kotlin.math.abs(it.toInt()) }
        println("upscaler step samplePeak=29491 zeroDbPeak=$zeroDbPeak threeDbPeak=$threeDbPeak")
        assertTrue("The test signal did not expose interpolation overshoot", zeroDbPeak >= 32_767)
        assertTrue("Three decibels of headroom did not protect this fixture", threeDbPeak < 32_000)
    }

    @Test
    fun filterPreservesToneAndSuppressesInterpolationImages() {
        val inputRate = 48_000
        val frequency = 10_000.0
        val input = ShortArray(4800) { (8000 * sin(2 * PI * frequency * it / inputRate)).toInt().toShort() }
        for (highPrecision in listOf(false, true)) {
            val output = process(input, 1, UpscalerSettings(true, 2, highPrecision, 0), 37)
            val steady = output.sliceArray(192 until output.size - 192)
            fun amplitude(f: Double): Double {
                var real = 0.0
                var imaginary = 0.0
                steady.forEachIndexed { i, sample ->
                    real += sample * cos(2 * PI * f * i / 96_000)
                    imaginary += sample * sin(2 * PI * f * i / 96_000)
                }
                return 2 * sqrt(real * real + imaginary * imaginary) / steady.size
            }
            assertEquals(8000.0, amplitude(frequency), 8.0)
            assertTrue("Interpolation image must be below -60 dB", amplitude(inputRate - frequency) < 8.0)
        }
    }

    @Test
    fun highPrecisionImprovesResponseNearSourceNyquist() {
        val inputRate = 48_000
        val frequency = 21_600.0
        val input = ShortArray(4_800) { (12_000 * sin(2 * PI * frequency * it / inputRate)).roundToInt().toShort() }
        fun response(highPrecision: Boolean): Pair<Double, Double> {
            val output = process(input, 1, UpscalerSettings(true, 2, highPrecision, 0), 37)
            val steady = output.sliceArray(240 until output.size - 240)
            fun amplitude(hz: Double): Double {
                var real = 0.0
                var imaginary = 0.0
                steady.forEachIndexed { i, sample ->
                    real += sample * cos(2 * PI * hz * i / 96_000)
                    imaginary += sample * sin(2 * PI * hz * i / 96_000)
                }
                return 2 * sqrt(real * real + imaginary * imaginary) / steady.size
            }
            return amplitude(frequency) to amplitude(inputRate - frequency)
        }
        val balanced = response(false)
        val precise = response(true)
        assertTrue("Balanced transition band should attenuate the tone", balanced.first in 11_400.0..11_650.0)
        assertTrue("High precision should retain the tone", precise.first in 11_980.0..12_020.0)
        assertTrue("High precision should suppress the image", precise.second < balanced.second / 100.0)
    }

}

class UpscalerStreamingTest {
    @Test
    fun flushDiscardsLookaheadAndEndOfStreamDoesNotAppendSilence() {
        val processor = activeProcessor(1, UpscalerSettings(true, 8, true, 0))
        processor.queueInput(pcm(ShortArray(9) { 9000 }))
        processor.getOutput()
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(pcm(ShortArray(1) { 3000 }))
        assertFalse(processor.getOutput().hasRemaining())
        processor.queueEndOfStream()
        val result = read(processor)
        assertEquals(8, result.size)
        assertEquals(3000, result[0].toInt())
        assertTrue(processor.isEnded)
        processor.reset()
        assertFalse(processor.isActive)
    }

    @Test
    fun repeatedFlushesAndRateChangesPreserveInterpolation() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(true, 8, true, 0)) { _, _ -> true }
        val samples = ShortArray(73) { ((it * 7919 % 60001) - 30000).toShort() }
        for ((rate, factor) in listOf(48_000 to 8, 48_000 to 8, 96_000 to 4, 48_000 to 8)) {
            processor.configure(format(rate = rate))
            processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
            processor.queueInput(pcm(samples))
            val first = read(processor)
            processor.queueEndOfStream()
            val output = first + read(processor)
            assertArrayEquals(referenceInterpolation(samples, 1, factor, 32), output)
            assertTrue(processor.isEnded)
        }
    }

    @Test
    fun floatInputAndOvershootRemainFiniteAndSaturateSafely() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(true, 4, false, 0)) { _, _ -> true }
        processor.configure(format(encoding = C.ENCODING_PCM_FLOAT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val buffer = ByteBuffer.allocateDirect(5 * 4).order(ByteOrder.nativeOrder())
        listOf(Float.NaN, Float.POSITIVE_INFINITY, 2f, -2f, 0f).forEach(buffer::putFloat)
        buffer.flip()
        processor.queueInput(buffer)
        processor.getOutput()
        processor.queueEndOfStream()
        val result = read(processor)
        assertEquals(20, result.size)
        assertEquals(0, result[0].toInt())
        assertEquals(32767, result[8].toInt())
        assertEquals(-32768, result[12].toInt())
    }

    @Test
    fun highBitDepthPcmIsUpsampledWithSignedSamplesAndChannelsIntact() {
        for (encoding in listOf(C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT)) {
            val processor = UpscalerAudioProcessor(UpscalerSettings(true, 2, headroomDb = 0)) { _, _ -> true }
            assertEquals(96_000, processor.configure(format(channels = 2, encoding = encoding)).sampleRate)
            processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
            val input = ByteBuffer.allocateDirect(if (encoding == C.ENCODING_PCM_24BIT) 6 else 8)
                .order(ByteOrder.nativeOrder())
            if (encoding == C.ENCODING_PCM_24BIT) {
                listOf(0, 0, 0x40, 0, 0, 0xc0).forEach { input.put(it.toByte()) }
            } else {
                input.putInt(0x40000000).putInt(-0x40000000)
            }
            input.flip()
            processor.queueInput(input)
            processor.getOutput()
            processor.queueEndOfStream()
            val result = read(processor)
            assertEquals(4, result.size)
            assertEquals(16384, result[0].toInt())
            assertEquals(-16384, result[1].toInt())
            assertTrue(processor.isEnded)
        }
    }

    @Test
    fun endOfStreamPreservesPendingAndAlreadyReturnedOutputBuffers() {
        for (fetchBeforeEnd in listOf(false, true)) {
            val processor = activeProcessor(1, UpscalerSettings(true, 8, headroomDb = 0))
            processor.queueInput(pcm(ShortArray(50) { 1000 }))
            val held = if (fetchBeforeEnd) processor.getOutput() else null
            val before = held?.duplicate()?.let { b -> ByteArray(b.remaining()).also(b::get) }
            processor.queueEndOfStream()
            assertFalse(processor.isEnded)
            val first = held ?: processor.getOutput()
            assertEquals(272 * 2, first.remaining())
            val actual = ByteArray(first.remaining()).also(first::get)
            if (before != null) assertArrayEquals(before, actual)
            assertEquals(128, read(processor).size)
            assertTrue(processor.isEnded)
        }
    }

    @Test
    fun configuringNextFormatDoesNotChangeTheStreamBeingDrained() {
        val processor = activeProcessor(1, UpscalerSettings(true, 8))
        processor.queueInput(pcm(ShortArray(50) { 1000 }))
        val before = read(processor).size
        processor.configure(format(rate = 384_000))
        processor.queueEndOfStream()
        assertEquals(400, before + read(processor).size)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertFalse(processor.isActive)
    }

    @Test
    fun pendingPcm16ConfigurationDoesNotChangeFloatStreamBeingDrained() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(true, 2, headroomDb = 0)) { _, _ -> true }
        processor.preferFloatOutput = true
        processor.supportsFloatOutput = { _, _ -> true }
        processor.configure(format())
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(pcm(ShortArray(50) { 1_000 }))
        val before = processor.output.remaining()
        processor.preferFloatOutput = false
        assertEquals(C.ENCODING_PCM_16BIT, processor.configure(format()).encoding)
        processor.queueEndOfStream()
        assertEquals(50 * 2 * 4, before + processor.output.remaining())
        assertTrue(processor.isEnded)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(pcm(ShortArray(50) { 1_000 }))
        val next = processor.output.remaining()
        processor.queueEndOfStream()
        assertEquals(50 * 2 * 2, next + processor.output.remaining())
        assertTrue(processor.isEnded)
        processor.reset()
    }

    @Test
    fun pendingFormatDoesNotChangeAnIncompleteFrameInTheActiveStream() {
        val processor = activeProcessor(2, UpscalerSettings(true, 8, headroomDb = 0))
        val samples = shortArrayOf(1000, -1000)
        val bytes = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).apply {
            samples.forEach(::putShort)
        }.array()
        val first = ByteBuffer.allocateDirect(3).order(ByteOrder.nativeOrder()).apply {
            put(bytes, 0, 3).flip()
        }
        processor.queueInput(first)
        assertFalse(first.hasRemaining())
        processor.configure(format(rate = 384_000, channels = 1))
        val last = ByteBuffer.allocateDirect(1).order(ByteOrder.nativeOrder()).apply {
            put(bytes[3]).flip()
        }
        processor.queueInput(last)
        assertFalse(last.hasRemaining())
        processor.getOutput()
        processor.queueEndOfStream()
        val output = read(processor)
        assertEquals(16, output.size)
        assertArrayEquals(samples, output.copyOfRange(0, 2))
        assertTrue(processor.isEnded)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertFalse(processor.isActive)
        processor.reset()
    }

}

private fun referenceInterpolation(samples: ShortArray, channels: Int, factor: Int, radius: Int): ShortArray {
    val kernels = Array(factor) { phase ->
        val fraction = phase.toDouble() / factor
        val weights = DoubleArray(radius * 2) { tap ->
            val distance = tap - radius + 1 - fraction
            val sinc = if (distance == 0.0) 1.0 else sin(PI * distance) / (PI * distance)
            val window = 0.42 + 0.5 * cos(PI * distance / radius) + 0.08 * cos(2 * PI * distance / radius)
            sinc * window
        }
        val sum = weights.sum()
        FloatArray(weights.size) { (weights[it] / sum).toFloat() }
    }
    val frames = samples.size / channels
    return ShortArray(frames * factor * channels) { index ->
        val outputFrame = index / channels
        val channel = index % channels
        val center = outputFrame / factor
        var sample = 0f
        kernels[outputFrame % factor].forEachIndexed { tap, weight ->
            val source = center + tap - radius + 1
            if (source in 0 until frames) sample += (samples[source * channels + channel] / 32768f) * weight
        }
        (sample * 32768f).roundToInt().coerceIn(-32768, 32767).toShort()
    }
}

private fun process(samples: ShortArray, channels: Int, settings: UpscalerSettings, chunkFrames: Int): ShortArray {
    val processor = activeProcessor(channels, settings)
    val output = mutableListOf<Short>()
    var offset = 0
    while (offset < samples.size) {
        val end = (offset + chunkFrames * channels).coerceAtMost(samples.size)
        val input = pcm(samples.copyOfRange(offset, end))
        while (input.hasRemaining()) {
            processor.queueInput(input)
            output += read(processor).toList()
        }
        offset = end
    }
    processor.queueEndOfStream()
    output += read(processor).toList()
    assertTrue(processor.isEnded)
    return output.toShortArray()
}

private fun processBytes(
    data: ByteArray,
    encoding: Int,
    channels: Int,
    factor: Int,
    precision: Boolean,
    fragmented: Boolean,
    floatOutput: Boolean = false,
): ByteArray {
    val settings = UpscalerSettings(true, factor, highPrecision = precision, headroomDb = 0)
    val processor = UpscalerAudioProcessor(settings) { _, _ -> true }
    processor.preferFloatOutput = floatOutput
    processor.supportsFloatOutput = { _, _ -> true }
    processor.configure(format(channels = channels, encoding = encoding))
    processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
    val result = ByteArrayOutputStream()
    var offset = 0
    while (offset < data.size) {
        val count = if (fragmented) minOf((offset % 13) + 1, data.size - offset) else data.size
        val buffer = ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder())
        buffer.put(data, offset, count).flip()
        while (buffer.hasRemaining()) {
            val before = buffer.position()
            processor.queueInput(buffer)
            assertTrue("input must make progress", buffer.position() > before)
            val output = processor.getOutput()
            val bytes = ByteArray(output.remaining())
            output.get(bytes)
            result.write(bytes)
        }
        offset += count
    }
    processor.queueEndOfStream()
    val tail = processor.getOutput()
    val tailBytes = ByteArray(tail.remaining())
    tail.get(tailBytes)
    result.write(tailBytes)
    assertTrue(processor.isEnded)
    processor.reset()
    return result.toByteArray()
}

private fun activeProcessor(channels: Int, settings: UpscalerSettings) =
    UpscalerAudioProcessor(settings) { _, _ -> true }.apply {
        configure(format(channels))
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

private fun read(processor: UpscalerAudioProcessor): ShortArray {
    val output = processor.getOutput().order(ByteOrder.nativeOrder())
    return ShortArray(output.remaining() / 2) { output.short }
}

private fun pcm(samples: ShortArray): ByteBuffer =
    ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
        samples.forEach(::putShort)
        flip()
    }

private fun pcm16Bytes(samples: ShortArray): ByteArray =
    ByteBuffer.allocate(samples.size * 2).order(ByteOrder.nativeOrder()).also { buffer -> samples.forEach(buffer::putShort) }.array()

private fun format(channels: Int = 1, rate: Int = 48_000, encoding: Int = C.ENCODING_PCM_16BIT) =
    AudioProcessor.AudioFormat(rate, channels, encoding)

