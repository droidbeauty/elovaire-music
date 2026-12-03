package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatCompatibleAudioProcessorChainTest {
    @Test
    fun pcm16SilenceSkippingMatchesMedia3() {
        val samples = fixture()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        val expected = SilenceSkippingAudioProcessor().apply { setEnabled(true); configure(format); flush(AudioProcessor.StreamMetadata.DEFAULT) }
        val actual = FloatCompatibleSilenceSkippingProcessor().apply { setEnabled(true); configure(format); flush(AudioProcessor.StreamMetadata.DEFAULT) }
        val input = pcm16(samples)
        assertArrayEquals(process(expected, input), process(actual, input))
        assertTrue(expected.skippedFrames > 0)
        assertEquals(expected.skippedFrames, actual.skippedFrames)
        expected.reset()
        actual.reset()
    }

    @Test
    fun floatSilenceSkippingMatchesPcm16AndCanBeToggled() {
        val samples = fixture()
        val reference = SilenceSkippingAudioProcessor().apply {
            setEnabled(true)
            configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
            flush(AudioProcessor.StreamMetadata.DEFAULT)
        }
        val expectedPcm = process(reference, pcm16(samples))
        val expected = ByteBuffer.allocate(expectedPcm.size * 2).order(ByteOrder.nativeOrder())
        val expectedSamples = ByteBuffer.wrap(expectedPcm).order(ByteOrder.nativeOrder())
        while (expectedSamples.hasRemaining()) expected.putFloat(expectedSamples.short / 32768f)

        val processor = FloatCompatibleSilenceSkippingProcessor()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        processor.configure(format)
        assertFalse(processor.isActive)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.setEnabled(true)
        assertTrue(processor.isActive)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val input = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.nativeOrder())
        samples.forEach { input.putFloat(it / 32768f) }
        assertArrayEquals(expected.array(), process(processor, input.array()))
        assertEquals(reference.skippedFrames, processor.skippedFrames)
        processor.setEnabled(false)
        assertFalse(processor.isActive)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.reset()
        reference.reset()
    }

    private fun fixture(): ShortArray = ShortArray(48_000 * 2) { index ->
        val frame = index / 2
        if (frame in 9_600 until 38_400) 0 else if (frame % 48 < 24) 12_000 else -12_000
    }

    private fun pcm16(samples: ShortArray): ByteArray =
        ByteBuffer.allocate(samples.size * 2).order(ByteOrder.nativeOrder()).also { buffer -> samples.forEach(buffer::putShort) }.array()

    private fun process(processor: AudioProcessor, bytes: ByteArray): ByteArray {
        val input = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { flip() }
        val output = ByteArrayOutputStream()
        fun drain() {
            val buffer = processor.output
            output.write(ByteArray(buffer.remaining()).also(buffer::get))
        }
        while (input.hasRemaining()) {
            val before = input.position()
            val outputBefore = output.size()
            processor.queueInput(input)
            drain()
            check(input.position() > before || output.size() > outputBefore) { "Audio processor made no progress" }
        }
        processor.queueEndOfStream()
        var attempts = 0
        while (!processor.isEnded && attempts++ < 100) drain()
        check(processor.isEnded) { "Audio processor did not drain" }
        return output.toByteArray()
    }
}
