package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class TransparentPcmBoundaryInstrumentedTest {
    @Test
    fun preampReleaseIsContinuousAndLimiterStateReturnsToUnity() {
        val processor = EqualizerAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        // Processor only. Keep the limiter stimulus away from hardware.
        val block = ByteBuffer.allocateDirect(4096 * 4).order(ByteOrder.nativeOrder())
        fun feed(level: Int): ByteBuffer {
            block.clear()
            repeat(4096 * 2) { block.putShort(level.toShort()) }
            block.flip()
            processor.queueInput(block)
            return processor.output
        }
        processor.updateSettings(EqSettings(preampDb = -6f))
        repeat(8) { feed(10_000) }
        val before = feed(10_000).let { it.getShort(it.limit() - 2).toInt() }
        assertEquals(5012.0, before.toDouble(), 2.0)
        processor.updateSettings(EqSettings())
        val after = feed(10_000).short.toInt()
        // One 16-frame control step at the configured 42 ms smoothing time.
        assertTrue("Abrupt preamp release: $before to $after", kotlin.math.abs(after - before) < 100)
        repeat(10) { feed(10_000) }
        assertEquals(10_000, feed(10_000).short.toInt())

        processor.updateSettings(EqSettings(preampDb = 6f))
        repeat(8) { feed(30_000) }
        assertTrue(processor.debugSnapshot().limiterEvents > 0)
        processor.updateSettings(EqSettings())
        repeat(24) { feed(1000) }
        assertTrue(processor.isSettledForBypass)
        assertEquals(0f, processor.debugSnapshot().limiterGainReductionDb, 0f)
        assertEquals(1000, feed(1000).short.toInt())
        processor.reset()
    }

    @Test
    fun changingReverbDurationKeepsThePlayerProcessorOutputContinuous() {
        val pcm = ByteBuffer.allocate(96_000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(96_000) { frame ->
            pcm.putShort((8_000 * kotlin.math.sin(2 * Math.PI * 997 * frame / 48_000)).toInt().toShort())
            pcm.putShort((6_000 * kotlin.math.sin(2 * Math.PI * 1_371 * frame / 48_000)).toInt().toShort())
        }
        val initial = EqSettings(reverbDurationMs = 500, reverbProfile = ReverbProfile.Wet)
        val (_, reference) = playAndCapture(pcm.array(), initial)
        val transitionOffset = AtomicInteger(-1)
        val (_, changed) = playAndCapture(pcm.array(), initial, transitionTo = initial.copy(reverbDurationMs = 50),
            transitionOffset = transitionOffset)
        val offset = transitionOffset.get()
        assertTrue("Reverb transition was not captured", offset in 0 until changed.size - 4)
        val expected = ByteBuffer.wrap(reference).order(ByteOrder.LITTLE_ENDIAN).getShort(offset).toInt()
        val actual = ByteBuffer.wrap(changed).order(ByteOrder.LITTLE_ENDIAN).getShort(offset).toInt()
        Log.i("ReverbDurationQualification", "reference=$expected changed=$actual")
        assertTrue("Changing reverb duration abruptly altered the output: $expected to $actual",
            kotlin.math.abs(expected - actual) < 80)
    }

    @Test
    fun harmonicEnhancementRunsInTheRealPlayerProcessorChain() {
        val pcm = ByteBuffer.allocate(48_000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(48_000) { frame ->
            val sample = (20_000 * kotlin.math.sin(2 * Math.PI * frame / 48)).toInt().toShort()
            pcm.putShort(sample).putShort(sample)
        }
        val (format, output) = playAndCapture(pcm.array(), EqSettings(harmonicEnabled = true, harmonicAmount = 1f))
        assertEquals(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT), format)
        assertEquals(pcm.capacity(), output.size)
        val samples = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN)
        var real = 0.0
        var imaginary = 0.0
        repeat(48_000) { frame ->
            val sample = samples.short.toInt()
            samples.short
            if (frame >= 24_000) {
                real += sample * kotlin.math.cos(2 * Math.PI * frame / 16)
                imaginary += sample * kotlin.math.sin(2 * Math.PI * frame / 16)
            }
        }
        val amplitude = 2 * kotlin.math.hypot(real, imaginary) / 24_000
        Log.i("HarmonicQualification", "thirdHarmonicPcm16=$amplitude")
        assertTrue("Expected a controlled third harmonic, got $amplitude", amplitude in 150.0..1_000.0)
    }

    @Test
    fun reverbDisablingPreservesContinuityAtTheProcessorBoundary() {
        assertEffectTransitionContinuity(
            EqSettings(reverbDurationMs = 500, reverbProfile = ReverbProfile.Wet), EqSettings(), 4_000, 4_000,
        )
    }

    @Test
    fun spatialModeChangePreservesContinuityAtTheProcessorBoundary() {
        assertEffectTransitionContinuity(
            EqSettings(spaciousness = 1f, spaciousnessMode = SpaciousnessMode.StereoWidth),
            EqSettings(spaciousness = 1f, spaciousnessMode = SpaciousnessMode.HaasSpace),
            12_000, -8_000,
        )
    }

    private fun assertEffectTransitionContinuity(initial: EqSettings, next: EqSettings, left: Short, right: Short) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val frames = 96_000
        val wav = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + frames * 4)
        wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        wav.putShort(1).putShort(2).putInt(48_000).putInt(48_000 * 4).putShort(4).putShort(16)
        wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(frames * 4)
        repeat(frames) { wav.putShort(left).putShort(right) }
        val file = File.createTempFile("reverb-transition-", ".wav", context.cacheDir)
        file.writeBytes(wav.array())
        val before = AtomicInteger(Int.MIN_VALUE)
        val after = AtomicInteger(Int.MIN_VALUE)
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val equalizer = EqualizerAudioProcessor().apply {
                    updateSettings(initial)
                }
                val capture = object : BaseAudioProcessor() {
                    private var capturedFrames = 0
                    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat = inputAudioFormat
                    override fun queueInput(inputBuffer: ByteBuffer) {
                        if (!inputBuffer.hasRemaining()) return
                        val count = inputBuffer.remaining() / 4
                        if (count > 0) {
                            val samples = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
                            if (before.get() != Int.MIN_VALUE && after.get() == Int.MIN_VALUE) {
                                after.set(samples.short.toInt())
                            }
                            capturedFrames += count
                            if (capturedFrames >= 48_000 && before.get() == Int.MIN_VALUE) {
                                before.set(samples.getShort(inputBuffer.limit() - 4).toInt())
                                equalizer.updateSettings(next)
                            }
                        }
                        replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
                    }
                }
                player = PlaybackPlayerFactory(
                    context = context,
                    dataSourceFactory = DefaultDataSource.Factory(context),
                    extractorsFactory = DefaultExtractorsFactory(),
                    playbackAudioAttributes = AudioAttributes.DEFAULT,
                    audioProcessorsProvider = { arrayOf(equalizer, capture) },
                    preferredOutputDevice = { null },
                ).create(enableSignalProcessing = true).apply {
                    volume = 0f
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) ended.countDown() }
                        override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
            }
            assertTrue("Effect fixture did not finish", ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertTrue("Effect transition was not captured", before.get() != Int.MIN_VALUE && after.get() != Int.MIN_VALUE)
            Log.i("EffectTransitionQualification", "before=${before.get()} after=${after.get()}")
            assertTrue("Effect output changed abruptly: ${before.get()} to ${after.get()}",
                kotlin.math.abs(before.get() - after.get()) * 200 < kotlin.math.abs(before.get()))
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }

    @Test
    fun stockSinkRejectsFloatProducedInsideItsStandardProcessorChain() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sink = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(object : BaseAudioProcessor() {
            override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
                AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_FLOAT)
            override fun queueInput(inputBuffer: ByteBuffer) = Unit
        })).build()
        try {
            val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setSampleRate(48_000).setChannelCount(2).setPcmEncoding(C.ENCODING_PCM_16BIT).build()
            val failure = assertThrows(AudioSink.ConfigurationException::class.java) {
                sink.configure(AudioSink.AudioSinkConfig.Builder(format).build())
            }
            assertTrue(failure.cause is AudioProcessor.UnhandledAudioFormatException)
        } finally {
            sink.reset()
        }
    }

    @Test
    fun neutralAppProcessorPreservesDecodedPcm16AtTheSinkChainBoundary() {
        val pcm = ByteArray(4 * 2_400) { index -> ((index * 97 + 31) and 0xff).toByte() }
        val (format, output) = playAndCapture(pcm, EqSettings())
        assertEquals(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT), format)
        assertArrayEquals(pcm, output)
    }

    @Test
    fun forcedProcessorCaptureConvertsPcm24ToPcm16() {
        val pcm = ByteArray(2_400 * 2 * 3)
        val expected = ByteBuffer.allocate(2_400 * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(2_400 * 2) { index ->
            val sample = (index % 255) - 127
            pcm[index * 3] = sample.toByte()
            pcm[index * 3 + 1] = (sample shr 8).toByte()
            pcm[index * 3 + 2] = (sample shr 16).toByte()
            expected.putShort((sample shr 8).toShort())
        }
        val (format, output) = playAndCapture(pcm, EqSettings(), bitsPerSample = 24)
        assertEquals(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT), format)
        assertArrayEquals(expected.array(), output)
    }

    @Test
    fun preampGainIsAppliedInTheMedia3ProcessorChain() {
        val pcm = ByteBuffer.allocate(48_000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(48_000 * 2) { pcm.putShort(2_000) }
        val (format, output) = playAndCapture(pcm.array(), EqSettings(preampDb = -6f))
        assertEquals(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT), format)
        assertEquals(pcm.capacity(), output.size)
        val lastFrame = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN).apply {
            position(output.size - 4)
        }
        val expected = 2_000 * Math.pow(10.0, -6.0 / 20.0)
        val left = lastFrame.short.toInt()
        val right = lastFrame.short.toInt()
        Log.i("PcmBoundaryQualification", "preamp=-6dB input=2000 left=$left right=$right")
        assertEquals(expected, left.toDouble(), 3.0)
        assertEquals(expected, right.toDouble(), 3.0)
    }

    @Test
    fun playerCreationFallbackKeepsTheRequestedProcessorChain() {
        val pcm = ByteBuffer.allocate(48_000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(48_000 * 2) { pcm.putShort(2_000) }
        val (format, output) = playAndCapture(pcm.array(), EqSettings(preampDb = -6f), failFirstProcessorCreation = true)
        assertEquals(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT), format)
        assertEquals(pcm.capacity(), output.size)
        val lastFrame = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN).apply { position(output.size - 4) }
        val expected = 2_000 * Math.pow(10.0, -6.0 / 20.0)
        assertEquals(expected, lastFrame.short.toDouble(), 3.0)
        assertEquals(expected, lastFrame.short.toDouble(), 3.0)
    }

    @Test
    fun playerCreationFailureDoesNotSilentlyDiscardRequestedProcessing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        var failure: IllegalStateException? = null
        instrumentation.runOnMainSync {
            try {
                PlaybackPlayerFactory(
                    context = context,
                    dataSourceFactory = DefaultDataSource.Factory(context),
                    extractorsFactory = DefaultExtractorsFactory(),
                    playbackAudioAttributes = AudioAttributes.DEFAULT,
                    audioProcessorsProvider = { error("Injected persistent processor failure") },
                    preferredOutputDevice = { null },
                ).create(enableSignalProcessing = true).release()
            } catch (caught: IllegalStateException) {
                failure = caught
            }
        }
        val actual = requireNotNull(failure)
        assertEquals("Injected persistent processor failure", actual.message)
        assertEquals(1, actual.suppressed.size)
        assertEquals("Injected persistent processor failure", actual.suppressed.single().message)
    }

    private fun playAndCapture(
        pcm: ByteArray,
        settings: EqSettings,
        failFirstProcessorCreation: Boolean = false,
        bitsPerSample: Int = 16,
        transitionTo: EqSettings? = null,
        transitionOffset: AtomicInteger? = null,
    ): Pair<AudioProcessor.AudioFormat?, ByteArray> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val wav = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + pcm.size)
        wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        val frameSize = 2 * (bitsPerSample / 8)
        wav.putShort(1).putShort(2).putInt(48_000).putInt(48_000 * frameSize)
            .putShort(frameSize.toShort()).putShort(bitsPerSample.toShort())
        wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(pcm.size).put(pcm)
        val file = File.createTempFile("pcm-boundary-", ".wav", context.cacheDir)
        file.writeBytes(wav.array())
        val capture = BoundaryCapture()
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        var processorCreations = 0
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                player = PlaybackPlayerFactory(
                    context = context,
                    dataSourceFactory = DefaultDataSource.Factory(context),
                    extractorsFactory = DefaultExtractorsFactory(),
                    playbackAudioAttributes = AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                    audioProcessorsProvider = {
                        if (failFirstProcessorCreation && processorCreations++ == 0) {
                            error("Injected processor factory failure")
                        }
                        val equalizer = EqualizerAudioProcessor().apply { updateSettings(settings) }
                        capture.afterChunk = { bytes ->
                            if (transitionTo != null && transitionOffset != null && bytes >= pcm.size / 2 &&
                                transitionOffset.compareAndSet(-1, bytes)
                            ) equalizer.updateSettings(transitionTo)
                        }
                        arrayOf(equalizer, capture)
                    },
                    preferredOutputDevice = { null },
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
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
            }
            assertTrue("Generated fixture did not finish", ended.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            return capture.configuredFormat to capture.bytes.toByteArray()
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }

    private class BoundaryCapture : BaseAudioProcessor() {
        val bytes = ByteArrayOutputStream()
        var configuredFormat: AudioProcessor.AudioFormat? = null
        var afterChunk: ((Int) -> Unit)? = null

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            configuredFormat = inputAudioFormat
            return inputAudioFormat
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val data = ByteArray(inputBuffer.remaining())
            inputBuffer.get(data)
            bytes.write(data)
            afterChunk?.invoke(bytes.size())
            replaceOutputBuffer(data.size).put(data).flip()
        }
    }
}
