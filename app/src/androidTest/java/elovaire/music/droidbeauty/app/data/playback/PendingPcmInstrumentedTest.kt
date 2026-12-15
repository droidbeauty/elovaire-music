package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class PendingPcmInstrumentedTest {
    @Test
    fun newFormatCannotReinterpretAPartiallyAcceptedConvertedFrame() = exerciseSwitch(flush = false)

    @Test
    fun flushDiscardsTheOldRemainderButKeepsTheNewFormat() = exerciseSwitch(flush = true)

    private fun exerciseSwitch(flush: Boolean) {
        val accepted = ByteArrayOutputStream()
        val timestamps = mutableListOf<Long>()
        val configured = mutableListOf<Int>()
        var pending: ByteBuffer? = null
        val delegate = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                "flush" -> {
                    pending = null
                    null
                }
                "configure" -> {
                    configured += (args!![0] as AudioSink.AudioSinkConfig).format.pcmEncoding
                    null
                }
                "handleBuffer" -> {
                    val output = args!![0] as ByteBuffer
                    pending?.let { assertSame(it, output) }
                    timestamps += args[1] as Long
                    val count = when (timestamps.size) {
                        1 -> 0
                        2 -> 1
                        else -> output.remaining()
                    }
                    repeat(count) { accepted.write(output.get().toInt()) }
                    pending = output.takeIf { it.hasRemaining() }
                    pending == null
                }
                else -> error(method.name)
            }
        } as AudioSink
        var processing = true
        val sink = PrecisionSwitchingAudioSink(delegate, { processing }, { true })
        fun config(encoding: Int) = AudioSink.AudioSinkConfig.Builder(
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setSampleRate(48_000).setChannelCount(2).setPcmEncoding(encoding).build(),
        ).build()
        sink.configure(config(C.ENCODING_PCM_24BIT))
        val first = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        first.put(byteArrayOf(99, 1, 2, 3, 4, 5, 6, 98)).position(1).limit(7)
        assertFalse(sink.handleBuffer(first, 123, 1))
        assertEquals(1, first.position())
        assertFalse(sink.handleBuffer(first, 123, 1))
        assertEquals(1, first.position())
        processing = false
        sink.configure(config(C.ENCODING_PCM_FLOAT))
        if (flush) {
            sink.flush()
        } else {
            assertTrue(sink.handleBuffer(first, 123, 1))
            assertEquals(7, first.position())
        }
        val second = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        second.putFloat(-0.5f).putFloat(0.5f).flip()
        assertTrue(sink.handleBuffer(second, 144, 1))
        assertEquals(if (flush) listOf(123L, 123L, 144L) else listOf(123L, 123L, 123L, 144L), timestamps)
        assertEquals(listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT), configured)
        val prefix = if (flush) byteArrayOf(2) else byteArrayOf(2, 3, 5, 6)
        assertArrayEquals(prefix + byteArrayOf(0, 0, 0, -65, 0, 0, 0, 63), accepted.toByteArray())
    }
}
