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
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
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

    @Test
    fun neutralTrimPreservesLowBitsThroughTheFinalFrame() {
        verifyPcmOutput(production = true, delay = 2, padding = 3)
    }

    @Test
    fun liveBypassPreservesNeutralPcmAndRestoresLowBitsAfterEq() {
        val bypass = UpscalerAudioProcessor(UpscalerSettings())
        verifyPcmOutput(true, C.ENCODING_PCM_16BIT, upscaler = bypass)
        verifyPcmOutput(true, C.ENCODING_PCM_24BIT, liveEffect = EqSettings(preampDb = -6f),
            upscaler = UpscalerAudioProcessor(UpscalerSettings()))
    }

    @Test
    fun unsupportedUpsamplingDoesNotTruncateTheOriginal() {
        val upscaler = UpscalerAudioProcessor(UpscalerSettings(enabled = true, multiplier = 2)) { _, _ -> false }
        verifyPcmOutput(production = true, upscaler = upscaler)
        assertEquals(1, upscaler.effectiveFactor)
    }

    @Test
    fun livePreampKeepsPrecisionAndReleasesToExactNeutralPcm() {
        verifyPcmOutput(true, C.ENCODING_PCM_24BIT, liveEffect = EqSettings(preampDb = -6f))
        verifyPcmOutput(true, C.ENCODING_PCM_16BIT, liveEffect = EqSettings(preampDb = -6f))
    }

    @Test
    fun liveEffectsAlterTheSignalThenReleaseToExactLowBits() {
        for (settings in listOf(
            EqSettings(bands = List(18) { if (it == 9) 4f else 0f }),
            EqSettings(bass = 3f),
            EqSettings(midrange = -3f),
            EqSettings(treble = 3f),
            EqSettings(spaciousness = 0.6f),
            EqSettings(reverbProfile = ReverbProfile.Wet, reverbDurationMs = 500),
            EqSettings(harmonicEnabled = true),
            EqSettings(harmonicEnabled = true, bass = 2f, spaciousness = 0.5f),
        )) {
            verifyPcmOutput(true, liveEffect = settings)
        }
    }

    private fun pcmFixture(
        frames: Int,
        channels: Int,
        rate: Int,
        width: Int,
        floating: Boolean,
        liveEffect: EqSettings?,
    ): Pair<IntArray, ByteBuffer> {
        val frameSize = width * channels
        val samples = IntArray(frames * channels) { index ->
            val frame = index / channels
            val channel = index % channels
            when {
                liveEffect?.preampDb == -6f -> if (channel == 0) 10_001 else -8_003
                liveEffect != null -> (index * 1_103_515_245) shr 11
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
        return samples to wav
    }

    private fun verifyPcmOutput(
        production: Boolean,
        encoding: Int = C.ENCODING_PCM_24BIT,
        rate: Int = 48_000,
        channels: Int = 2,
        delay: Int = 0,
        padding: Int = 0,
        liveEffect: EqSettings? = null,
        upscaler: UpscalerAudioProcessor? = null,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val floating = encoding == C.ENCODING_PCM_FLOAT
        val width = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }
        val effects = PlaybackEffectsController()
        val frames = if (liveEffect != null) rate * 2 else rate / 20
        var enabledAt = Int.MAX_VALUE
        var disabledAt = Int.MAX_VALUE
        val frameSize = width * channels
        val (samples, wav) = pcmFixture(frames, channels, rate, width, floating, liveEffect)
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
                        observedSink(context, provider, enableFloatOutput, production, effects, upscaler),
                    ) {
                        override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
                            sinkInputFormat.set(audioSinkConfig.format)
                            if (delay == 0 && padding == 0) return super.configure(audioSinkConfig)
                            val trimmed = audioSinkConfig.format.buildUpon()
                                .setEncoderDelay(delay).setEncoderPadding(padding).build()
                            super.configure(AudioSink.AudioSinkConfig.Builder(trimmed).build())
                        }
                        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                            if (liveEffect != null) {
                                val frame = sinkInput.size() / frameSize
                                if (frame >= rate / 5 && enabledAt == Int.MAX_VALUE) {
                                    enabledAt = frame
                                    effects.applyEffectSettings(liveEffect)
                                } else if (frame >= rate && disabledAt == Int.MAX_VALUE) {
                                    disabledAt = frame
                                    effects.applyEffectSettings(EqSettings())
                                }
                            }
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
            val submittedSamples = (frames - delay - padding) * channels
            assertEquals(submittedSamples * (if (width == 2) 2 else 4), output.remaining())
            verifySamples(output, samples, channels, rate, width, encoding, delay, submittedSamples, liveEffect, enabledAt, disabledAt)
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }

    private fun verifySamples(
        output: ByteBuffer,
        samples: IntArray,
        channels: Int,
        rate: Int,
        width: Int,
        encoding: Int,
        delay: Int,
        submittedSamples: Int,
        liveEffect: EqSettings?,
        enabledAt: Int,
        disabledAt: Int,
    ) {
        // DefaultAudioSink scales the first 20 ms in signed Q31 before the delegated write.
        val rampFrames = rate / 50
        if (liveEffect != null) {
            assertTrue(enabledAt in rate / 5 until rate / 2)
            assertTrue(disabledAt in rate until rate * 3 / 2)
        }
        var changed = false
        for (index in 0 until submittedSamples) {
            val frame = index / channels
            val q31 = samples[index + delay * channels].toLong() shl (32 - width * 8)
            val expected = if (frame < rampFrames) q31 * frame / rampFrames else q31
            if (liveEffect != null && frame in enabledAt until (disabledAt + rate / 2)) {
                val value = if (width == 2) output.short.toDouble() else output.float * 8_388_608.0
                if (frame in (enabledAt + rate / 2) until disabledAt) {
                    if (value != samples[index].toDouble()) changed = true
                    if (liveEffect.preampDb == -6f) {
                        assertEquals(samples[index] * Math.pow(10.0, -6.0 / 20.0), value, 1.0)
                    }
                }
            } else if (width == 2) {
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
        if (liveEffect != null) assertTrue("No active signal change for $liveEffect", changed)
    }

    private fun observedSink(
        context: Context,
        provider: AudioOutputProvider,
        enableFloatOutput: Boolean,
        production: Boolean,
        effects: PlaybackEffectsController,
        upscaler: UpscalerAudioProcessor?,
    ): AudioSink {
        val builder = DefaultAudioSink.Builder(context)
            .setAudioOutputProvider(provider)
            .setEnableFloatOutput(enableFloatOutput)
        if (!production) return builder.build()
        val processors = effects.audioProcessors()
        return ElovaireRenderersFactory(context, if (upscaler == null) processors else processors + upscaler,
            processingRequired = { upscaler?.enabled == true || effects.hasSignalAlteringEffects() })
            .createSink(builder, enableFloatOutput, false)
    }
}
