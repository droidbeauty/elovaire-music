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
                verifyProductionChain(instrumentation, context, file, frames, speed, skipSilence, changeWhilePlaying)
            }
        } finally {
            file.delete()
        }
    }

    private fun verifyProductionChain(
        instrumentation: android.app.Instrumentation,
        context: Context,
        file: java.io.File,
        frames: Int,
        speed: Float,
        skipSilence: Boolean,
        changeWhilePlaying: Boolean,
    ) {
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

    @Test
    fun pcm24LowBitsReachAudioTrackAfterMedia3StartupRamp() {
        verifyPcmOutput(production = false)
    }

    @Test
    fun neutralProductionChainPreservesPcm24IncludingLowBits() {
        verifyPcmOutput(production = true)
    }

    @Test
    fun neutralPcmMatchesSubmittedChannelsAndPrecision() {
        verifyPcmOutput(true, C.ENCODING_PCM_16BIT, 44_100, 1)
        verifyPcmOutput(true, C.ENCODING_PCM_16BIT, 48_000, 6)
        verifyPcmOutput(true, C.ENCODING_PCM_32BIT, 96_000, 2)
        verifyPcmOutput(true, C.ENCODING_PCM_FLOAT, 48_000, 2)
    }

    private fun verifyPcmOutput(
        production: Boolean,
        encoding: Int = C.ENCODING_PCM_24BIT,
        rate: Int = 48_000,
        channels: Int = 2,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val floating = encoding == C.ENCODING_PCM_FLOAT
        val width = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }
        val frames = rate / 20
        val frameSize = width * channels
        val samples = IntArray(frames * channels) { index ->
            val frame = index / channels
            val channel = index % channels
            when {
                frame < rate / 40 -> index % 255 - 127
                frame == rate / 40 + channel -> 1024
                frame < rate / 30 -> 0
                width == 4 -> (index * 1_103_515_245) shr 5
                else -> (index * 1337 and 2047) - 1024
            }
        }
        val wav = ByteBuffer.allocate(44 + frames * frameSize).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(wav.capacity() - 8)
        wav.put("WAVEfmt ".toByteArray()).putInt(16)
        wav.putShort(if (floating) 3 else 1).putShort(channels.toShort()).putInt(rate)
        wav.putInt(rate * frameSize).putShort(frameSize.toShort()).putShort((width * 8).toShort())
        wav.put("data".toByteArray()).putInt(frames * frameSize)
        samples.forEach { sample ->
            if (floating) wav.putFloat(sample / 2_147_483_648f)
            else repeat(width) { wav.put((sample shr (8 * it)).toByte()) }
        }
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
                        observedSink(context, provider, enableFloatOutput, production),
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
            assertEquals(rate, config.sampleRate)
            assertEquals(if (width == 2) C.ENCODING_PCM_16BIT else C.ENCODING_PCM_FLOAT, config.encoding)
            val input = requireNotNull(sinkInputFormat.get())
            assertEquals(encoding, input.pcmEncoding)
            assertEquals(channels, input.channelCount)
            assertArrayEquals(wav.array().copyOfRange(44, wav.capacity()), sinkInput.toByteArray())
            val output = ByteBuffer.wrap(capture.toByteArray()).order(ByteOrder.nativeOrder())
            assertEquals(samples.size * (if (width == 2) 2 else 4), output.remaining())
            // DefaultAudioSink scales the first 20 ms in signed Q31 before the delegated write.
            val rampFrames = rate / 50
            for (index in samples.indices) {
                val frame = index / channels
                val q31 = samples[index].toLong() shl (32 - width * 8)
                val expected = if (frame < rampFrames) q31 * frame / rampFrames else q31
                if (width == 2) {
                    assertEquals("sample $index", (expected shr 16).toInt(), output.short.toInt())
                } else {
                    // Media3 converts signed PCM32 relative to positive full scale, rounding once.
                    val reference = if (encoding == C.ENCODING_PCM_32BIT && frame >= rampFrames) {
                        (q31.toDouble() / Int.MAX_VALUE).toFloat()
                    } else {
                        expected / 2_147_483_648f
                    }
                    val actual = output.int
                    assertEquals("sample $index", reference.toRawBits(), actual)
                    if (index == rampFrames * channels) {
                        org.junit.Assert.assertThrows(AssertionError::class.java) {
                            assertEquals(reference.toRawBits(), actual xor 1)
                        }
                    }
                }
            }
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }

    private fun observedSink(
        context: Context,
        provider: AudioOutputProvider,
        enableFloatOutput: Boolean,
        production: Boolean,
    ): AudioSink {
        val builder = DefaultAudioSink.Builder(context)
            .setAudioOutputProvider(provider)
            .setEnableFloatOutput(enableFloatOutput)
        if (!production) return builder.build()
        val effects = PlaybackEffectsController()
        val processors = effects.audioProcessors()
        return PrecisionSwitchingAudioSink(
            builder.setAudioProcessorChain(FloatCompatibleAudioProcessorChain(processors)).build(),
            processingRequired = effects::hasSignalAlteringEffects,
            processorsSettled = { processors.all { it is EqualizerAudioProcessor && it.isSettledForBypass } },
            floatOutputEnabled = enableFloatOutput,
        )
    }
}
