package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class UpscalerPlaybackInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun nativeRateTransitionsPreservePcmAndKeepTheQueuePlaying() {
        val audio = context.getSystemService(AudioManager::class.java)
        val usb = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).singleOrNull { it.type.isEligibleUsbOutputType() }
        val route = BitPerfectUsbManager(audio, android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build())
        val rates = listOf(44_100, 48_000, 44_100)
        val files = rates.map { silentWav(context.cacheDir, it, seconds = 1) }
        val started = mutableListOf<Int>()
        val finished = CountDownLatch(1)
        val errors = mutableListOf<String>()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                route.refreshConnectedDevices()
                player = PlaybackPlayerFactory(
                    context, DefaultDataSource.Factory(context), DefaultExtractorsFactory(),
                    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                    audioProcessorsProvider = { emptyArray() }, preferredOutputDevice = route::preferredOutputDevice,
                ).create(false).apply {
                    volume = 0f
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                            route.updateCurrentAudioTrackConfig(audioTrackConfig)
                            if (usb != null && android.os.Build.VERSION.SDK_INT >= 33 &&
                                route.status.value.attributesRouteDeviceId != usb.id
                            ) errors += "USB route lost"
                            started += audioTrackConfig.sampleRate
                            if (audioTrackConfig.encoding != C.ENCODING_PCM_16BIT ||
                                Integer.bitCount(audioTrackConfig.channelConfig) != 2) errors += "Unexpected PCM format"
                        }
                        override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                            errors += "Underrun after ${elapsedSinceLastFeedMs}ms"
                        }
                    })
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) finished.countDown()
                        }
                        override fun onPlayerError(error: PlaybackException) {
                            errors += error.errorCodeName
                            finished.countDown()
                        }
                    })
                    setMediaItems(files.map { MediaItem.fromUri(Uri.fromFile(it)) })
                    prepare()
                    play()
                }
            }
            assertTrue(finished.await(12, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertTrue(errors.toString(), errors.isEmpty())
                assertEquals(rates, started)
            }
        } finally {
            instrumentation.runOnMainSync {
                player?.release()
                route.release()
            }
            files.forEach(File::delete)
        }
    }

    @Test
    fun allFactorsReachAudioTrackAndPreserveDecodedChannels() {
        val fixtures = listOf("playback-fixture.wav", "aac-6ch.m4a", "aac-7ch.m4a", "aac-8ch.m4a")
        for (fixture in fixtures) {
            val file = copyFixture(fixture)
            try {
                for (factor in listOf(2, 4, 8)) assertOutput(file, factor)
            } finally {
                assertTrue(file.delete())
            }
        }
    }

    private fun assertOutput(file: File, factor: Int) {
        val settings = UpscalerSettings(true, factor, highPrecision = true)
        val channels = when {
            file.name.contains("6ch") -> 6
            file.name.contains("7ch") -> 7
            file.name.contains("8ch") -> 8
            else -> 1
        }
        val sourceRate = if (file.extension == "wav") 44_100 else 48_000
        val expected = UpscalerAudioProcessor(settings).configure(
            AudioProcessor.AudioFormat(sourceRate, channels, C.ENCODING_PCM_16BIT),
        )
        val outputRate = if (expected == AudioProcessor.AudioFormat.NOT_SET) sourceRate else expected.sampleRate
        val ended = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
        val trackRate = AtomicInteger()
        val trackChannels = AtomicInteger()
        val underruns = AtomicInteger()
        var player: ExoPlayer? = null
        instrumentation.runOnMainSync {
            player = PlaybackPlayerFactory(
                context, DefaultDataSource.Factory(context), DefaultExtractorsFactory(),
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                audioProcessorsProvider = { PlaybackEffectsController().apply { applyUpscalerSettings(settings) }.audioProcessors() },
                preferredOutputDevice = { null },
            ).create(true).apply {
                volume = 0f
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) { failure.set(error); ended.countDown() }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) ended.countDown()
                    }
                })
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                        trackRate.set(audioTrackConfig.sampleRate)
                        trackChannels.set(Integer.bitCount(audioTrackConfig.channelConfig))
                    }
                    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                        underruns.incrementAndGet()
                    }
                })
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                play()
            }
        }
        try {
            assertTrue("${file.name} ${factor}x did not finish", ended.await(15, TimeUnit.SECONDS))
            assertNull("${file.name} ${factor}x playback failed", failure.get())
            assertEquals("AudioTrack rate for ${file.name} ${factor}x", outputRate, trackRate.get())
            assertEquals(channels, trackChannels.get())
            assertEquals("Audio upscaling must keep up with real-time playback", 0, underruns.get())
        } finally {
            instrumentation.runOnMainSync { player?.release() }
        }
    }

    @Test
    fun liveEffectsKeepThePlayerQueuePositionAndPauseState() {
        val file = silentWav(context.cacheDir, 48_000, seconds = 10)
        val effects = PlaybackEffectsController()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                manager = PlaybackManager(context, scope, audioProcessorsProvider = effects::audioProcessors,
                    hasSignalAlteringEffects = effects::hasSignalAlteringEffects,
                    upscalerSettingsProvider = { effects.upscalerSettings }).apply {
                    val song = Song(
                        id = 986001, title = "Upscaler fixture", artist = "Elovaire Test", album = "Upscaler Test",
                        isExplicit = false, releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null,
                        fileName = file.name, albumId = 986002, durationMs = 10_000, trackNumber = 1, discNumber = 1,
                        dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
                    )
                    playAlbum(Album(986002, "Upscaler Test", "Elovaire Test", null, 1, 10_000, listOf(song)))
                }
            }
            val playback = checkNotNull(manager)
            runBlocking { withTimeout(10_000) { playback.state.first { it.isPlaying } } }
            val version = playback.playerInstanceVersion.value
            val interruptions = AtomicInteger()
            val tracks = AtomicInteger()
            val rate = AtomicInteger()
            instrumentation.runOnMainSync {
                playback.playerInstance.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!isPlaying) interruptions.incrementAndGet()
                    }
                })
                ((playback.playerInstance as ForwardingPlayer).wrappedPlayer as ExoPlayer).addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                        tracks.incrementAndGet()
                        rate.set(audioTrackConfig.sampleRate)
                    }
                    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                        interruptions.incrementAndGet()
                    }
                })
            }
            runBlocking(Dispatchers.Main) {
                for (factor in listOf(2, 4)) {
                    effects.applyUpscalerSettings(UpscalerSettings(true, factor))
                    playback.reevaluateAudioOutputPath()
                    withTimeout(5_000) { playback.nowPlayingState.first { it.effectiveUpscalerFactor == factor } }
                    withTimeout(3_000) { while (rate.get() != 48_000 * factor) delay(10) }
                    val count = tracks.get()
                    repeat(3) { step ->
                        effects.applyUpscalerSettings(UpscalerSettings(true, factor, step == 1, step))
                        effects.applyEffectSettings(EqSettings(preampDb = -step.toFloat()))
                        playback.reevaluateAudioOutputPath()
                        val position = playback.playerInstance.currentPosition
                        withTimeout(3_000) { while (playback.playerInstance.currentPosition < position + 120) delay(10) }
                    }
                    assertEquals(count, tracks.get())
                }
                effects.applyUpscalerSettings(UpscalerSettings())
                playback.reevaluateAudioOutputPath()
                withTimeout(3_000) { while (rate.get() != 48_000) delay(10) }
                val position = playback.playerInstance.currentPosition
                withTimeout(3_000) { while (playback.playerInstance.currentPosition < position + 120) delay(10) }
                assertEquals(0, interruptions.get())
                assertEquals(version, playback.playerInstanceVersion.value)
                playback.togglePlayback()
            }
            // The UI reports paused before the player's fade finishes.
            runBlocking(Dispatchers.Main) {
                withTimeout(5_000) { while (playback.playerInstance.playWhenReady) delay(10) }
            }
            instrumentation.runOnMainSync { playback.seekTo(800) }
            val originalQueue = playback.state.value.queue.map { it.id }
            for (settings in listOf(UpscalerSettings(true, 2), UpscalerSettings(true, 8, true, 6), UpscalerSettings())) {
                instrumentation.runOnMainSync { effects.applyUpscalerSettings(settings); playback.reevaluateAudioOutputPath() }
                assertEquals(version, playback.playerInstanceVersion.value)
                instrumentation.runOnMainSync {
                    assertEquals(originalQueue, playback.state.value.queue.map { it.id })
                    assertFalse(playback.playerInstance.playWhenReady)
                    assertEquals(800L, playback.playerInstance.currentPosition)
                    assertEquals(0, playback.playerInstance.currentMediaItemIndex)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                manager?.release()
            }
            scope.cancel()
            assertTrue(file.delete())
        }
    }

    @Test
    fun eightChannelHighPrecisionProcessingRunsFasterThanRealtime() {
        val processor = UpscalerAudioProcessor(UpscalerSettings(true, 8, true)) { _, _ -> true }
        processor.configure(AudioProcessor.AudioFormat(48_000, 8, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val buffer = ByteBuffer.allocateDirect(256 * 8 * 2).order(ByteOrder.nativeOrder())
        repeat(256 * 8) { buffer.putShort(1200) }
        val started = SystemClock.elapsedRealtime()
        repeat(188) { buffer.flip(); processor.queueInput(buffer); processor.getOutput() }
        processor.queueEndOfStream()
        processor.getOutput()
        val elapsed = SystemClock.elapsedRealtime() - started
        assertTrue("One second of worst-case processing took ${elapsed}ms", elapsed < 1000)
        processor.reset()
    }

    private fun copyFixture(name: String): File = File.createTempFile("upscaler-", "-$name", context.cacheDir).also { file ->
        instrumentation.context.assets.open("media-metadata/$name").use { input -> file.outputStream().use(input::copyTo) }
    }
}
