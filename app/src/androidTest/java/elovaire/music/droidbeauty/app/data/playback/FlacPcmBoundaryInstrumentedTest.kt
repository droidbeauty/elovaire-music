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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class FlacPcmBoundaryInstrumentedTest {
    // The FLAC fixtures encode the deterministic stereo sequences checked below.
    @Test fun stereoFlacMatchesOriginalPcmAtProcessorBoundary() = checkFlac(false, false)

    @Test fun stereoFlacWithPreampPreservesSampleShape() = checkFlac(true, false)

    @Test fun stereoFlacUpscalingPreservesOriginalSamplePositions() = checkFlac(false, true)

    @Test fun neutralStereoFlacReachesAudioOutputWithCorrectSamples() = checkNeutralOutput(false, 44_100)

    @Test fun neutral24BitStereoFlacPreservesLowBits() = checkNeutralOutput(true, 44_100)

    @Test fun neutral96kHz24BitStereoFlacPreservesLowBits() = checkNeutralOutput(true, 96_000)

    private fun checkNeutralOutput(highResolution: Boolean, sampleRate: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File.createTempFile("flac-output-", ".flac", context.cacheDir)
        val captured = ByteArrayOutputStream()
        val configs = java.util.Collections.synchronizedList(mutableListOf<String>())
        val inputBytes = java.util.concurrent.atomic.AtomicLong()
        val outputFormat = AtomicReference<AudioOutputProvider.OutputConfig?>()
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        try {
            val fixture = when {
                sampleRate == 96_000 -> "flac-stereo-24-96-reference.flac"
                highResolution -> "flac-stereo-24-reference.flac"
                else -> "flac-stereo-reference.flac"
            }
            instrumentation.context.assets.open("media-metadata/$fixture").use { input ->
                file.outputStream().use(input::copyTo)
            }
            instrumentation.runOnMainSync {
                val equalizer = EqualizerAudioProcessor()
                val provider = object : ForwardingAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build()) {
                    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                        configs.add("encoding=${config.encoding},rate=${config.sampleRate},bytesBefore=${captured.size()}")
                        outputFormat.set(config)
                        return object : ForwardingAudioOutput(super.getAudioOutput(config)) {
                            override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
                                val before = buffer.position()
                                val copy = buffer.duplicate()
                                val bytes = ByteArray(copy.remaining()).also(copy::get)
                                val result = super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
                                captured.write(bytes, 0, buffer.position() - before)
                                return result
                            }
                        }
                    }
                }
                val renderers = object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean,
                        enableAudioOutputPlaybackParameters: Boolean): AudioSink {
                        val sink = DefaultAudioSink.Builder(context).setAudioOutputProvider(provider)
                            .setAudioProcessorChain(FloatCompatibleAudioProcessorChain(arrayOf(equalizer)))
                            .setEnableFloatOutput(enableFloatOutput).build()
                        return object : ForwardingAudioSink(PrecisionSwitchingAudioSink(sink, { false },
                            { equalizer.isSettledForBypass }, floatOutputEnabled = enableFloatOutput)) {
                            override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
                                configs.add("input=${audioSinkConfig.format.pcmEncoding},rate=${audioSinkConfig.format.sampleRate}")
                                super.configure(audioSinkConfig)
                            }
                            override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                                val before = buffer.position()
                                val result = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                                inputBytes.addAndGet((buffer.position() - before).toLong())
                                return result
                            }
                        }
                    }
                }.setEnableAudioFloatOutput(true)
                renderers.setMediaCodecSelector(flacSafeMediaCodecSelector())
                player = ExoPlayer.Builder(context).setRenderersFactory(renderers).build().apply {
                    volume = 0f
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                            initializedTimestampMs: Long, initializationDurationMs: Long) {
                            configs.add("decoder=$decoderName")
                        }
                    })
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended.countDown() }
                        override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
            }
            assertTrue("FLAC output did not finish", ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            val config = requireNotNull(outputFormat.get())
            assertEquals(sampleRate, config.sampleRate)
            if (needsFlacDecoderWorkaround(android.os.Build.MODEL, android.os.Build.VERSION.SDK_INT, "audio/flac", false, false)) {
                assertTrue("FLAC decoder: $configs", "decoder=c2.android.flac.decoder" in configs)
            }
            val samples = ByteBuffer.wrap(captured.toByteArray()).order(ByteOrder.nativeOrder())
            val bytesPerSample = when (config.encoding) {
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_FLOAT -> 4
                else -> error("Unexpected output encoding ${config.encoding}")
            }
            if (highResolution) assertEquals("High-resolution output", C.ENCODING_PCM_FLOAT, config.encoding)
            val words = ByteBuffer.wrap(captured.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var matches = 0
            val availableFrames = minOf(words.remaining() / 2, 22_050)
            repeat(availableFrames) { frame ->
                val left = words.get().toInt()
                val right = words.get().toInt()
                if (frame >= 2_048 && left == (frame * 73 + 5_000) % 30_000 - 15_000 &&
                    right == (frame * 131 + 7_000) % 28_000 - 14_000) matches++
            }
            assertEquals("output configurations: $configs, input bytes=${inputBytes.get()}, PCM16 matches=$matches/$availableFrames",
                22_050 * 2 * bytesPerSample, samples.remaining())
            repeat(22_050) { frame ->
                val left = if (bytesPerSample == 4) samples.float * 32768f else samples.short.toFloat()
                val right = if (bytesPerSample == 4) samples.float * 32768f else samples.short.toFloat()
                if (frame >= 2_048) {
                    val expectedLeft = if (highResolution) ((frame * 1871 + 42001) % 12000000 - 6000000) / 256f
                        else ((frame * 73 + 5_000) % 30_000 - 15_000).toFloat()
                    val expectedRight = if (highResolution) ((frame * 2519 + 71003) % 10000000 - 5000000) / 256f
                        else ((frame * 131 + 7_000) % 28_000 - 14_000).toFloat()
                    assertEquals("left frame $frame", expectedLeft, left, if (highResolution) 0.01f else 1f)
                    assertEquals("right frame $frame", expectedRight, right, if (highResolution) 0.01f else 1f)
                }
            }
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }

    private fun checkFlac(processed: Boolean, upscaled: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File.createTempFile("flac-reference-", ".flac", instrumentation.targetContext.cacheDir)
        val captured = ByteArrayOutputStream()
        val format = AtomicReference<AudioProcessor.AudioFormat?>()
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        try {
            instrumentation.context.assets.open("media-metadata/flac-stereo-reference.flac").use { input ->
                file.outputStream().use(input::copyTo)
            }
            instrumentation.runOnMainSync {
                val capture = object : BaseAudioProcessor() {
                    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
                        format.set(inputAudioFormat)
                        return inputAudioFormat
                    }
                    override fun queueInput(inputBuffer: ByteBuffer) {
                        val chunk = ByteArray(inputBuffer.remaining())
                        inputBuffer.get(chunk)
                        captured.write(chunk)
                        replaceOutputBuffer(chunk.size).put(chunk).flip()
                    }
                }
                val equalizer = EqualizerAudioProcessor().apply {
                    updateSettings(if (processed) EqSettings(preampDb = -6f) else EqSettings())
                }
                val upscaler = UpscalerAudioProcessor(UpscalerSettings(enabled = upscaled, multiplier = 2, headroomDb = 0))
                player = PlaybackPlayerFactory(
                    instrumentation.targetContext, DefaultDataSource.Factory(instrumentation.targetContext),
                    DefaultExtractorsFactory(), AudioAttributes.DEFAULT, { arrayOf(equalizer, upscaler, capture) }, { null },
                ).create(true).apply {
                    volume = 0f
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended.countDown() }
                        override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
            }
            assertTrue("FLAC playback did not finish", ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals(AudioProcessor.AudioFormat(if (upscaled) 88_200 else 44_100, 2, C.ENCODING_PCM_16BIT), format.get())
            val data = captured.toByteArray()
            assertEquals(22_050 * 4 * if (upscaled) 2 else 1, data.size)
            val samples = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var squaredError = 0.0
            var count = 0
            repeat(22_050) { frame ->
                val expectedLeft = (frame * 73 + 5_000) % 30_000 - 15_000
                val expectedRight = (frame * 131 + 7_000) % 28_000 - 14_000
                val left = samples.get().toInt()
                val right = samples.get().toInt()
                if (!processed) {
                    assertTrue("left frame $frame: $left != $expectedLeft", kotlin.math.abs(expectedLeft - left) <= if (upscaled) 1 else 0)
                    assertTrue("right frame $frame: $right != $expectedRight", kotlin.math.abs(expectedRight - right) <= if (upscaled) 1 else 0)
                } else if (frame >= 16_000) {
                    val leftError = left - expectedLeft * 0.5011872336
                    val rightError = right - expectedRight * 0.5011872336
                    squaredError += leftError * leftError + rightError * rightError
                    count += 2
                }
                if (upscaled) { samples.get(); samples.get() }
            }
            if (processed) assertTrue("Preamp RMS error: ${kotlin.math.sqrt(squaredError / count)} PCM16 units",
                kotlin.math.sqrt(squaredError / count) < 100.0)
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }
}
