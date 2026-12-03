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
    @Test fun repeatedMp3ItemsPreserveTheTrimmedTransition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File.createTempFile("mp3-trim-", ".mp3", instrumentation.targetContext.cacheDir)
        instrumentation.context.assets.open("media-metadata/write-fixture.mp3").use { input -> file.outputStream().use(input::copyTo) }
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
            val single = capture(1)
            val pair = capture(2)
            // The fixture decodes to 22,050 mono frames after encoder delay and padding.
            // Subtracting the final item isolates trimming at the inter-item boundary.
            assertEquals(22050 * 2, pair.size - single.size)
            assertArrayEquals(pair.copyOfRange(0, 22050 * 2), pair.copyOfRange(22050 * 2, 44100 * 2))
        } finally { file.delete() }
    }
}
