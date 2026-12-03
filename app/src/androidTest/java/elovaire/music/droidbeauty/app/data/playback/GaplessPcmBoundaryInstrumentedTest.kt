package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.AudioAttributes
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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class GaplessPcmBoundaryInstrumentedTest {
    @Test
    fun adjacentPcmItemsPreserveEveryFrameInOrderAtTheProcessorBoundary() {
        assertAdjacentPcmItems(48_000, 48_000)
    }

    @Test
    fun differentSampleRatesPreserveFramesAcrossTheItemBoundary() {
        assertAdjacentPcmItems(44_100, 48_000)
    }

    @Test
    fun initialSeekPreservesRemainingPcmAndTheNextItem() {
        assertAdjacentPcmItems(48_000, 48_000, seekMs = 50L)
    }

    private fun assertAdjacentPcmItems(firstRate: Int, secondRate: Int, seekMs: Long = 0L) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val framesPerItem = 4_800
        val expected = ByteBuffer.allocate(framesPerItem * 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(framesPerItem * 2) { frame ->
            expected.putShort(((frame * 37) % 20_000 - 10_000).toShort())
            expected.putShort(((frame * 59) % 16_000 - 8_000).toShort())
        }
        val firstPcm = expected.array().copyOfRange(0, framesPerItem * 4)
        val secondPcm = expected.array().copyOfRange(framesPerItem * 4, expected.capacity())
        fun fixture(pcm: ByteArray, sampleRate: Int): File {
            val wav = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + pcm.size)
            wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
            wav.putShort(1).putShort(2).putInt(sampleRate).putInt(sampleRate * 4).putShort(4).putShort(16)
            wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(pcm.size).put(pcm)
            return File.createTempFile("gapless-pcm-", ".wav", context.cacheDir).apply { writeBytes(wav.array()) }
        }
        val first = fixture(firstPcm, firstRate)
        val second = fixture(secondPcm, secondRate)
        val captured = ByteArrayOutputStream(expected.capacity())
        val sampleRates = Collections.synchronizedList(mutableListOf<Int>())
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val capture = object : BaseAudioProcessor() {
                    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
                        sampleRates.add(inputAudioFormat.sampleRate)
                        return inputAudioFormat
                    }
                    override fun queueInput(inputBuffer: ByteBuffer) {
                        val count = inputBuffer.remaining()
                        if (count == 0) return
                        val bytes = ByteArray(count)
                        inputBuffer.get(bytes)
                        captured.write(bytes)
                        replaceOutputBuffer(count).put(bytes).flip()
                    }
                }
                player = PlaybackPlayerFactory(
                    context, DefaultDataSource.Factory(context), DefaultExtractorsFactory(),
                    AudioAttributes.DEFAULT, { arrayOf(capture) }, { null },
                ).create(enableSignalProcessing = true).apply {
                    volume = 0f
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) ended.countDown()
                        }
                        override fun onPlayerError(error: PlaybackException) {
                            failure.set(error)
                            ended.countDown()
                        }
                    })
                    setMediaItems(listOf(MediaItem.fromUri(Uri.fromFile(first)), MediaItem.fromUri(Uri.fromFile(second))))
                    if (seekMs != 0L) seekTo(seekMs)
                    prepare()
                    play()
                }
            }
            assertTrue("Gapless PCM fixture did not finish", ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            val firstRateIndex = sampleRates.indexOf(firstRate)
            assertTrue("First item sample rate was not observed: $sampleRates", firstRateIndex >= 0)
            if (firstRate != secondRate) {
                assertTrue("Second item sample rate was not observed after the first: $sampleRates",
                    sampleRates.drop(firstRateIndex + 1).contains(secondRate))
            }
            val skippedBytes = (seekMs * firstRate / 1_000L * 4L).toInt()
            assertArrayEquals(expected.array().copyOfRange(skippedBytes, expected.capacity()), captured.toByteArray())
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            first.delete()
            second.delete()
        }
    }
}
