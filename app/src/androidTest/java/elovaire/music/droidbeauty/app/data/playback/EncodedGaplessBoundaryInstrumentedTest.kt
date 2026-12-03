package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class EncodedGaplessBoundaryInstrumentedTest {
    @Test fun repeatedMp3ItemsMatchIndependentDecodedReference() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File.createTempFile("mp3-trim-", ".mp3", instrumentation.targetContext.cacheDir)
        fun capture(items: Int): ByteArray {
            val bytes = ByteArrayOutputStream()
            val format = AtomicReference<AudioProcessor.AudioFormat?>()
            val ended = CountDownLatch(1)
            val failure = AtomicReference<PlaybackException?>()
            var player: ExoPlayer? = null
            try {
                instrumentation.runOnMainSync {
                    val capture = object : BaseAudioProcessor() {
                        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
                            format.set(inputAudioFormat)
                            return inputAudioFormat
                        }
                        override fun queueInput(inputBuffer: ByteBuffer) {
                            val count = inputBuffer.remaining()
                            if (count == 0) return
                            val chunk = ByteArray(count)
                            inputBuffer.get(chunk)
                            bytes.write(chunk)
                            replaceOutputBuffer(count).put(chunk).flip()
                        }
                    }
                    player = PlaybackPlayerFactory(instrumentation.targetContext, DefaultDataSource.Factory(instrumentation.targetContext),
                        DefaultExtractorsFactory(), AudioAttributes.DEFAULT, { arrayOf(capture) }, { null })
                        .create(true).apply {
                            volume = 0f
                            addListener(object : Player.Listener {
                                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended.countDown() }
                                override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                            })
                            setMediaItems(List(items) { MediaItem.fromUri(Uri.fromFile(file)) })
                            prepare()
                            play()
                        }
                }
                assertTrue(ended.await(10, TimeUnit.SECONDS))
                assertNull(failure.get())
                assertEquals(AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT), format.get())
                return bytes.toByteArray()
            } finally { instrumentation.runOnMainSync { player?.release() } }
        }
        try {
            instrumentation.context.assets.open("media-metadata/write-fixture.mp3").use { input ->
                file.outputStream().use(input::copyTo)
            }
            val single = capture(1)
            val pair = capture(2)
            val reference = instrumentation.context.assets.open("media-metadata/mp3-decoded-reference.s16le").use { it.readBytes() }
            assertEquals("Final item contains unexpected delay or padding", reference.size, single.size)
            val expected = ByteBuffer.wrap(reference).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val actual = ByteBuffer.wrap(single).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var squaredError = 0.0
            var peakError = 0
            while (expected.hasRemaining()) {
                val difference = actual.get().toInt() - expected.get().toInt()
                peakError = maxOf(peakError, kotlin.math.abs(difference))
                squaredError += difference.toDouble() * difference
            }
            val rmsError = sqrt(squaredError / expected.limit())
            android.util.Log.i("Mp3ReferenceCheck", "frames=${expected.limit()} rmsError=$rmsError peakError=$peakError PCM16 units")
            // MP3 decoder implementations may round samples differently; 16 PCM16 units
            // RMS is below -66 dBFS and still exposes missing or shifted audio frames.
            assertTrue("MP3 decoded-reference RMS error: $rmsError PCM16 units", rmsError < 16.0)
            assertEquals(reference.size, pair.size - single.size)
            assertArrayEquals(pair.copyOfRange(0, reference.size), pair.copyOfRange(reference.size, reference.size * 2))
        } finally { file.delete() }
    }
}
