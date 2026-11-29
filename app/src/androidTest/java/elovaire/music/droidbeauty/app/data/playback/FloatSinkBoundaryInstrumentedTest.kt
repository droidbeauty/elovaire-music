package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class FloatSinkBoundaryInstrumentedTest {
    @Test
    fun productionChainSubmitsFloatWithSpeedAndSilenceSkipping() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val frames = 144_000
        val wav = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + frames * 4)
        wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        wav.putShort(1).putShort(2).putInt(48_000).putInt(48_000 * 4).putShort(4).putShort(16)
        wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(frames * 4)
        repeat(frames * 2) { index -> wav.putShort(if (index / 2 in 9_600 until 134_400) 0 else 1_000) }
        val file = java.io.File.createTempFile("float-processed-", ".wav", context.cacheDir)
        file.writeBytes(wav.array())
        try {
            for ((speed, skipSilence, changeWhilePlaying) in listOf(
                Triple(1f, false, false), Triple(1.5f, false, false),
                Triple(1f, true, false), Triple(1f, false, true), Triple(1f, true, true),
            )) {
                val outputEncoding = AtomicInteger()
                val capture = ByteArrayOutputStream()
                val ended = CountDownLatch(1)
                val changedDuringPlayback = CountDownLatch(1)
                val skipRequested = AtomicBoolean()
                val failure = AtomicReference<PlaybackException?>()
                var player: ExoPlayer? = null
                try {
                    instrumentation.runOnMainSync {
                        val upscaler = UpscalerAudioProcessor(UpscalerSettings(enabled = true, multiplier = 2, headroomDb = 0)) { _, _ -> true }.apply {
                            preferFloatOutput = true
                            supportsFloatOutput = { _, _ -> true }
                        }
                        val chain = FloatCompatibleAudioProcessorChain(arrayOf(upscaler))
                        val provider = object : ForwardingAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build()) {
                            override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                                outputEncoding.set(config.encoding)
                                return object : ForwardingAudioOutput(super.getAudioOutput(config)) {
                                    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
                                        val before = buffer.position()
                                        val copy = ByteArray(buffer.remaining()).also { buffer.duplicate().get(it) }
                                        val result = super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
                                        capture.write(copy, 0, buffer.position() - before)
                                        return result
                                    }
                                }
                            }
                        }
                        val renderers = object : DefaultRenderersFactory(context) {
                            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParameters: Boolean): AudioSink {
                                val sink = DefaultAudioSink.Builder(context).setAudioOutputProvider(provider).setAudioProcessorChain(chain).build()
                                return object : ForwardingAudioSink(sink) {
                                    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                                        val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                                        if (changeWhilePlaying && skipRequested.compareAndSet(false, true)) {
                                            Handler(Looper.getMainLooper()).post {
                                                player?.setSkipSilenceEnabled(!skipSilence)
                                                changedDuringPlayback.countDown()
                                            }
                                        }
                                        return consumed
                                    }
                                }
                            }
                        }
                        player = ExoPlayer.Builder(context).setRenderersFactory(renderers).build().apply {
                            volume = 0f
                            playbackParameters = PlaybackParameters(speed)
                            setSkipSilenceEnabled(skipSilence)
                            addListener(object : Player.Listener {
                                override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) ended.countDown() }
                                override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                            })
                            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                            prepare()
                            play()
                        }
                    }
                    assertTrue("Float processor fixture did not finish", ended.await(10, TimeUnit.SECONDS))
                    if (changeWhilePlaying) assertTrue("Silence skipping was not changed during playback", changedDuringPlayback.await(1, TimeUnit.SECONDS))
                    assertNull(failure.get())
                    assertEquals(C.ENCODING_PCM_FLOAT, outputEncoding.get())
                    val outputFrames = capture.size() / 8
                    if (changeWhilePlaying && skipSilence) {
                        val output = ByteBuffer.wrap(capture.toByteArray()).order(ByteOrder.nativeOrder())
                        output.position(1_920 * 8)
                        var restoredFloatDetail = false
                        while (output.hasRemaining()) {
                            val sample = output.float * 32_768f
                            if (kotlin.math.abs(sample - kotlin.math.round(sample)) > 0.01f) restoredFloatDetail = true
                        }
                        assertTrue("Float detail did not return after silence skipping was disabled", restoredFloatDetail)
                    } else if (skipSilence || changeWhilePlaying) {
                        assertTrue("Silence was not shortened: $outputFrames", outputFrames < 200_000)
                        if (!changeWhilePlaying) {
                            val output = ByteBuffer.wrap(capture.toByteArray()).order(ByteOrder.nativeOrder())
                            output.position(1_920 * 8)
                            while (output.hasRemaining()) {
                                val sample = output.float * 32_768f
                                assertTrue("Silence-skipped output was not PCM16 quantized", kotlin.math.abs(sample - kotlin.math.round(sample)) < 0.01f)
                            }
                        }
                    } else if (speed == 1f) {
                        assertEquals(frames * 2, outputFrames)
                        val bytes = ByteBuffer.wrap(capture.toByteArray()).order(ByteOrder.nativeOrder())
                        bytes.position(1_920 * 8)
                        assertEquals(1_000 / 32768f, bytes.float, 0f)
                        var hasFractionalPcm16Step = false
                        while (bytes.hasRemaining()) {
                            val sample = bytes.float * 32_768f
                            if (kotlin.math.abs(sample - kotlin.math.round(sample)) > 0.01f) hasFractionalPcm16Step = true
                        }
                        assertTrue("Float output lost interpolated detail", hasFractionalPcm16Step)
                    } else {
                        assertTrue("Speed was not applied to float output: $outputFrames", outputFrames in 188_000..196_000)
                    }
                } finally {
                    instrumentation.runOnMainSync { player?.release() }
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun pcm24LowBitsReachAudioTrackAfterMedia3StartupRamp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val samples = IntArray(2_400 * 2) { (it % 255) - 127 }
        val wav = ByteBuffer.allocate(44 + samples.size * 3).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + samples.size * 3)
        wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        wav.putShort(1).putShort(2).putInt(48_000).putInt(48_000 * 6).putShort(6).putShort(24)
        wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(samples.size * 3)
        samples.forEach { wav.put(it.toByte()).put((it shr 8).toByte()).put((it shr 16).toByte()) }
        val file = java.io.File.createTempFile("float-boundary-", ".wav", context.cacheDir)
        file.writeBytes(wav.array())
        val capture = ByteArrayOutputStream()
        val outputConfig = AtomicReference<AudioOutputProvider.OutputConfig?>()
        val sinkInputFormat = AtomicReference<androidx.media3.common.Format?>()
        val sinkInput = ByteArrayOutputStream()
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val provider = object : ForwardingAudioOutputProvider(
                    AudioTrackAudioOutputProvider.Builder(context).build(),
                ) {
                    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                        outputConfig.set(config)
                        return object : ForwardingAudioOutput(super.getAudioOutput(config)) {
                            override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
                                val before = buffer.position()
                                val copy = buffer.duplicate()
                                val submitted = ByteArray(copy.remaining()).also(copy::get)
                                val result = super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
                                val consumed = buffer.position() - before
                                capture.write(submitted, 0, consumed)
                                return result
                            }
                        }
                    }
                }
                val renderers = object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(
                        context: Context,
                        enableFloatOutput: Boolean,
                        enableAudioOutputPlaybackParameters: Boolean,
                    ): AudioSink = object : ForwardingAudioSink(
                        DefaultAudioSink.Builder(context)
                            .setAudioOutputProvider(provider)
                            .setEnableFloatOutput(enableFloatOutput)
                            .build(),
                    ) {
                        override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
                            sinkInputFormat.set(audioSinkConfig.format)
                            super.configure(audioSinkConfig)
                        }
                        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                            val before = buffer.position()
                            val copy = buffer.duplicate()
                            val submitted = ByteArray(copy.remaining()).also(copy::get)
                            val result = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                            sinkInput.write(submitted, 0, buffer.position() - before)
                            return result
                        }
                    }
                }.setEnableAudioFloatOutput(true)
                player = ExoPlayer.Builder(context).setRenderersFactory(renderers).build().apply {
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
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
            }
            assertTrue("Fixture did not finish", ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            val config = requireNotNull(outputConfig.get())
            assertEquals(48_000, config.sampleRate)
            assertEquals(C.ENCODING_PCM_FLOAT, config.encoding)
            assertEquals(C.ENCODING_PCM_24BIT, requireNotNull(sinkInputFormat.get()).pcmEncoding)
            assertArrayEquals(wav.array().copyOfRange(44, wav.capacity()), sinkInput.toByteArray())
            val output = ByteBuffer.wrap(capture.toByteArray()).order(ByteOrder.nativeOrder())
            assertEquals(samples.size * 4, output.remaining())
            // Media3 1.11.1 ramps the first 20 ms inside DefaultAudioSink before AudioOutput.write.
            assertEquals(0f, output.float, 0f)
            output.position(960 * 2 * 4)
            for (index in 960 * 2 until samples.size) {
                assertEquals(samples[index] / 8_388_608f, output.float, 0f)
            }
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }
}
