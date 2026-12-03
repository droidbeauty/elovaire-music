package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class TrimmedHighResolutionBoundaryInstrumentedTest {
    @Test fun simulatedEncoderTrimPreservesFramesAcrossTheItemBoundary() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val frames = 4800
        val expected = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        val pcm = ByteBuffer.allocate(frames * 6).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { i ->
            val left = (i * 3 - 7000).toShort()
            val right = (5000 - i * 2).toShort()
            expected.putShort(left).putShort(right)
            pcm.put(0).putShort(left).put(0).putShort(right)
        }
        val wav = ByteBuffer.allocate(44 + pcm.capacity()).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + pcm.capacity()).put("WAVEfmt ".toByteArray()).putInt(16)
        wav.putShort(1).putShort(2).putInt(48000).putInt(288000).putShort(6).putShort(24)
        wav.put("data".toByteArray()).putInt(pcm.capacity()).put(pcm.array())
        val file = File.createTempFile("trim-boundary-", ".wav", context.cacheDir).apply { writeBytes(wav.array()) }
        val captured = ByteArrayOutputStream()
        val ended = CountDownLatch(1)
        val inputEncoding = AtomicInteger(C.ENCODING_INVALID)
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val capture = object : BaseAudioProcessor() {
                    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat = inputAudioFormat
                    override fun queueInput(inputBuffer: ByteBuffer) {
                        val count = inputBuffer.remaining()
                        if (count == 0) return
                        val bytes = ByteArray(count)
                        inputBuffer.get(bytes)
                        captured.write(bytes)
                        replaceOutputBuffer(count).put(bytes).flip()
                    }
                }
                val renderers = object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParameters: Boolean): AudioSink {
                        val stock = DefaultAudioSink.Builder(context).setEnableFloatOutput(true).setAudioProcessors(arrayOf(capture)).build()
                        val switching = PrecisionSwitchingAudioSink(stock, { false }, { true })
                        return object : ForwardingAudioSink(switching) {
                            override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
                                // WAV has no encoder trim metadata; inject it at the renderer boundary.
                                inputEncoding.set(audioSinkConfig.format.pcmEncoding)
                                val format = audioSinkConfig.format.buildUpon().setEncoderDelay(2).setEncoderPadding(3).build()
                                super.configure(AudioSink.AudioSinkConfig.Builder(format).build())
                            }
                        }
                    }
                }.setEnableAudioFloatOutput(true)
                player = ExoPlayer.Builder(context).setRenderersFactory(renderers).build().apply {
                    volume = 0f
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) ended.countDown() }
                        override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                    })
                    setMediaItems(List(2) { MediaItem.fromUri(Uri.fromFile(file)) })
                    prepare()
                    play()
                }
            }
            assertTrue(ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals(C.ENCODING_PCM_24BIT, inputEncoding.get())
            val first = expected.array().copyOfRange(2 * 4, (frames - 3) * 4)
            val second = expected.array().copyOfRange(2 * 4, (frames - 3) * 4)
            val expectedPrefix = first + second
            val actual = captured.toByteArray()
            // Media3 may drain the final item's padding at end of stream; only the
            // inter-item boundary is required to discard it before the next item.
            assertTrue(actual.size in expectedPrefix.size..expectedPrefix.size + 3 * 4)
            assertTrue(actual.size % 4 == 0)
            assertArrayEquals(expectedPrefix, actual.copyOf(expectedPrefix.size))
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }
}
