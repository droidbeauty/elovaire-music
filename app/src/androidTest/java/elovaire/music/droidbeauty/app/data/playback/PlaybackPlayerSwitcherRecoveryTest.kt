package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.common.AudioAttributes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import java.util.Collections

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackPlayerSwitcherRecoveryTest {
    @Test
    fun sinkReconfigurationDoesNotInterruptAnActivePauseFade() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val frames = 48_000 * 3
        val wav = ByteBuffer.allocate(44 + frames * 6).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + frames * 6)
        wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        wav.putShort(1).putShort(2).putInt(48_000).putInt(48_000 * 6).putShort(6).putShort(24)
        wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(frames * 6)
        val file = File.createTempFile("pause-fade-", ".wav", context.cacheDir)
        file.writeBytes(wav.array())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val secondTrack = CountDownLatch(1)
        val reconfiguredGain = AtomicReference<Float?>()
        val fadeGains = Collections.synchronizedList(mutableListOf<Float>())
        val effects = PlaybackEffectsController()
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                manager = PlaybackManager(
                    context, scope,
                    audioProcessorsProvider = effects::audioProcessors,
                    hasSignalAlteringEffects = effects::hasSignalAlteringEffects,
                )
                val playback = checkNotNull(manager)
                val song = Song(
                    id = 986301, title = "Fade fixture", artist = "Elovaire Test", album = "Elovaire Test",
                    isExplicit = false, releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null,
                    fileName = file.name, albumId = 986302, durationMs = 3_000, trackNumber = 1, discNumber = 1,
                    dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
                )
                playback.stageExternalQueue(listOf(song), 0, null, null)
                val player = (playback.playerInstance as ForwardingPlayer).wrappedPlayer as ExoPlayer
                var initialized = 0
                var trackingFade = false
                player.addListener(object : Player.Listener {
                    override fun onVolumeChanged(volume: Float) {
                        if (trackingFade) fadeGains.add(volume)
                    }
                })
                player.addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                        when (++initialized) {
                            1 -> {
                                trackingFade = true
                                playback.togglePlayback()
                                player.playbackParameters = PlaybackParameters(1.5f)
                            }
                            2 -> {
                                reconfiguredGain.set(player.volume)
                                secondTrack.countDown()
                            }
                        }
                    }
                })
                player.setMediaItem(song.toPlaybackMediaItem())
                player.prepare()
                player.play()
            }
            assertTrue("Audio output was not reconfigured during the fade", secondTrack.await(10, TimeUnit.SECONDS))
            val gain = checkNotNull(reconfiguredGain.get())
            assertTrue("Pause fade was reset to $gain", gain < 0.99f)
            val capturedGains = AtomicReference<List<Float>>()
            instrumentation.runOnMainSync { capturedGains.set(fadeGains.toList()) }
            assertTrue("Pause fade gain increased: ${capturedGains.get()}", capturedGains.get().zipWithNext().all { (a, b) -> b <= a })
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            file.delete()
        }
    }

    @Test
    fun timestampResynchronizationDoesNotRebuildThePlayingPlayer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File.createTempFile("timestamp-gap-", ".mka", context.cacheDir)
        // The silent PCM fixture contains a 400 ms timestamp jump without changing device volume.
        instrumentation.context.assets.open("media-metadata/silent-timestamp-gap.mka").use { input ->
            file.outputStream().use(input::copyTo)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val diagnostic = CountDownLatch(1)
        var manager: PlaybackManager? = null
        var original: Player? = null
        try {
            instrumentation.runOnMainSync {
                manager = PlaybackManager(context, scope)
                val playback = checkNotNull(manager)
                val song = Song(
                    id = 986201, title = "Timestamp fixture", artist = "Elovaire Test", album = "Elovaire Test",
                    isExplicit = false, releaseYear = null, genre = "", audioFormat = "MKA", audioQuality = null,
                    fileName = file.name, albumId = 986202, durationMs = 750, trackNumber = 1, discNumber = 1,
                    dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
                )
                playback.stageExternalQueue(listOf(song), 0, null, null)
                original = playback.playerInstance
                val player = (playback.playerInstance as ForwardingPlayer).wrappedPlayer as ExoPlayer
                player.addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
                        if (audioSinkError is AudioSink.UnexpectedDiscontinuityException) diagnostic.countDown()
                    }
                })
                player.setMediaItem(song.toPlaybackMediaItem())
                player.prepare()
                player.play()
            }
            assertTrue("Timestamp discontinuity was not observed", diagnostic.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertSame(original, checkNotNull(manager).playerInstance)
                assertEquals(0L, checkNotNull(manager).playerInstanceVersion.value)
            }
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            file.delete()
        }
    }

    @Test
    fun fatalSinkConfigurationFailureRebuildsThePausedPlayer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File.createTempFile("sink-recovery-", ".wav", context.cacheDir)
        instrumentation.context.assets.open("media-metadata/playback-fixture.wav").use { input ->
            file.outputStream().use(input::copyTo)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var creations = 0
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                manager = PlaybackManager(context, scope, audioProcessorsProvider = {
                    if (creations++ == 0) arrayOf(object : BaseAudioProcessor() {
                        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
                            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
                        }
                        override fun queueInput(inputBuffer: ByteBuffer) = Unit
                    }) else emptyArray()
                })
                val playback = checkNotNull(manager)
                val song = Song(
                    id = 986101, title = "Recovery fixture", artist = "Elovaire Test", album = "Elovaire Test",
                    isExplicit = false, releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null,
                    fileName = file.name, albumId = 986102, durationMs = 3_000, trackNumber = 1, discNumber = 1,
                    dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
                )
                playback.stageExternalQueue(listOf(song), 0, null, null)
                playback.playerInstance.setMediaItem(song.toPlaybackMediaItem())
                playback.playerInstance.prepare()
            }
            val playback = checkNotNull(manager)
            runBlocking { withTimeout(10_000) { playback.playerInstanceVersion.first { it > 0 } } }
            instrumentation.runOnMainSync {
                assertEquals(1, playback.state.value.queue.size)
                assertEquals(0, playback.playerInstance.currentMediaItemIndex)
                assertTrue(!playback.playerInstance.playWhenReady)
                assertTrue(creations >= 2)
            }
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            file.delete()
        }
    }

    @Test
    fun firstSinkRecoveryPreservesRequestedUpsampling() {
        checkSinkRecoveryWithUpsampling(failFirstRecovery = false)
    }

    @Test
    fun repeatedSinkFailureFallsBackWithoutUnboundedRebuilds() {
        checkSinkRecoveryWithUpsampling(failFirstRecovery = true)
    }

    @Test
    fun disablingFailedUpsamplingRestoresHighResolutionWhilePaused() {
        checkSinkRecoveryWithUpsampling(failFirstRecovery = true, disableAfterFailure = true)
    }

    @Test
    fun unsupportedUpsamplingReportsUnchangedFactor() {
        checkSinkRecoveryWithUpsampling(failFirstRecovery = false, maximumRate = 48_000)
    }

    @Test
    fun floatOutputFailureFallsBackToPcm16WithoutDisablingUpsampling() {
        checkSinkRecoveryWithUpsampling(failFirstRecovery = false, rejectFloatOutput = true)
    }

    @Test
    fun appliedUpsamplingFactorFollowsTrackFormatChanges() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val files = listOf(silentWav(context.cacheDir, 48_000), silentWav(context.cacheDir, 96_000))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val settings = UpscalerSettings(enabled = true, multiplier = 4)
        val outputEncoding = AtomicInteger(-1)
        val outputInitialized = CountDownLatch(1)
        var manager: PlaybackManager? = null
        try {
            val songs = files.mapIndexed { index, file ->
                Song(
                    id = 986501L + index, title = "Factor fixture", artist = "Elovaire Test", album = "Elovaire Test",
                    isExplicit = false, releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null,
                    fileName = file.name, albumId = 986503, durationMs = 3_000, trackNumber = index + 1, discNumber = 1,
                    dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
                )
            }
            instrumentation.runOnMainSync {
                manager = PlaybackManager(
                    context, scope,
                    audioProcessorsProvider = {
                        arrayOf(UpscalerAudioProcessor(settings) { rate, _ -> rate <= 96_000 }.apply {
                            supportsFloatOutput = { rate, _ -> rate <= 96_000 }
                        })
                    },
                    hasSignalAlteringEffects = { true }, upscalerSettingsProvider = { settings },
                )
                val playback = checkNotNull(manager)
                playback.stageExternalQueue(songs, 0, null, null)
                (playback.playerInstance as ForwardingPlayer).wrappedPlayer.let { it as ExoPlayer }.addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                        outputEncoding.compareAndSet(-1, audioTrackConfig.encoding)
                        outputInitialized.countDown()
                    }
                })
                playback.playerInstance.setMediaItems(songs.map { it.toPlaybackMediaItem() })
                playback.playerInstance.prepare()
                playback.playerInstance.play()
            }
            val playback = checkNotNull(manager)
            runBlocking { withTimeout(10_000) { playback.nowPlayingState.first { it.currentSong?.id == songs[0].id && it.effectiveUpscalerFactor == 2 } } }
            assertTrue("Upsampled output was not initialized", outputInitialized.await(10, TimeUnit.SECONDS))
            assertEquals(androidx.media3.common.C.ENCODING_PCM_FLOAT, outputEncoding.get())
            instrumentation.runOnMainSync { playback.playerInstance.seekToNextMediaItem() }
            runBlocking { withTimeout(10_000) { playback.nowPlayingState.first { it.currentSong?.id == songs[1].id && it.effectiveUpscalerFactor == 1 } } }
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            files.forEach(File::delete)
        }
    }

    @Test
    fun playerCreationPropagatesCancellationWithoutStartingFallback() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val cancelled = CancellationException("cancel player creation")
            var providerCalls = 0
            val factory = PlaybackPlayerFactory(
                context = context,
                dataSourceFactory = DefaultDataSource.Factory(context),
                extractorsFactory = DefaultExtractorsFactory(),
                playbackAudioAttributes = AudioAttributes.DEFAULT,
                audioProcessorsProvider = { providerCalls++; throw cancelled },
                preferredOutputDevice = { null },
            )
            var unexpectedPlayer: ExoPlayer? = null
            try {
                var actual: CancellationException? = null
                try {
                    unexpectedPlayer = factory.create(enableSignalProcessing = true)
                } catch (failure: CancellationException) {
                    actual = failure
                }
                assertSame(cancelled, actual)
                assertEquals(1, providerCalls)
            } finally {
                unexpectedPlayer?.release()
            }
        }
    }

    @Test
    fun playerCreationPropagatesCancellationFromOutputPolicies() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val propagated = mutableListOf<Boolean>()
            for (cancelOffload in listOf(true, false)) {
                val cancelled = CancellationException("cancel output policy")
                val factory = PlaybackPlayerFactory(
                    context = context,
                    dataSourceFactory = DefaultDataSource.Factory(context),
                    extractorsFactory = DefaultExtractorsFactory(),
                    playbackAudioAttributes = AudioAttributes.DEFAULT,
                    audioProcessorsProvider = { emptyArray() },
                    preferredOutputDevice = { if (!cancelOffload) throw cancelled else null },
                    offloadPolicyProvider = { if (cancelOffload) throw cancelled else PlaybackOffloadPolicy.Disabled },
                )
                var unexpectedPlayer: ExoPlayer? = null
                try {
                    var actual: CancellationException? = null
                    try {
                        unexpectedPlayer = factory.create(enableSignalProcessing = true)
                    } catch (failure: CancellationException) {
                        actual = failure
                    }
                    propagated += actual === cancelled
                } finally {
                    unexpectedPlayer?.release()
                }
            }
            assertEquals(listOf(true, true), propagated)
        }
    }

    @Test
    fun playerCreationDoesNotHideFatalOutputPolicyFailures() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val propagated = mutableListOf<Boolean>()
            for (failOffload in listOf(true, false)) {
                val fatal = AssertionError("fatal output policy failure")
                val factory = PlaybackPlayerFactory(
                    context = context,
                    dataSourceFactory = DefaultDataSource.Factory(context),
                    extractorsFactory = DefaultExtractorsFactory(),
                    playbackAudioAttributes = AudioAttributes.DEFAULT,
                    audioProcessorsProvider = { emptyArray() },
                    preferredOutputDevice = { if (!failOffload) throw fatal else null },
                    offloadPolicyProvider = { if (failOffload) throw fatal else PlaybackOffloadPolicy.Disabled },
                )
                var unexpectedPlayer: ExoPlayer? = null
                try {
                    var actual: AssertionError? = null
                    try {
                        unexpectedPlayer = factory.create(enableSignalProcessing = true)
                    } catch (failure: AssertionError) {
                        actual = failure
                    }
                    propagated += actual === fatal
                } finally {
                    unexpectedPlayer?.release()
                }
            }
            assertEquals(listOf(true, true), propagated)
        }
    }

    @Test
    fun playerCreationStillFallsBackAfterConfigurationFailure() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var attempts = 0
            val factory = PlaybackPlayerFactory(
                context = context,
                dataSourceFactory = DefaultDataSource.Factory(context),
                extractorsFactory = DefaultExtractorsFactory(),
                playbackAudioAttributes = AudioAttributes.DEFAULT,
                audioProcessorsProvider = { emptyArray() },
                preferredOutputDevice = { null },
                allowHighResolutionOutput = {
                    attempts++
                    if (attempts == 1) throw IllegalStateException("synthetic configuration failure")
                    true
                },
            )
            val player = factory.create(enableSignalProcessing = true)
            try {
                assertEquals(2, attempts)
            } finally {
                player.release()
            }
        }
    }

    @Test
    fun capabilityReselectionRemainsEnabledWhenOffloadPreferencesChange() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val player = PlaybackPlayerFactory(
                context = context,
                dataSourceFactory = DefaultDataSource.Factory(context),
                extractorsFactory = DefaultExtractorsFactory(),
                playbackAudioAttributes = AudioAttributes.DEFAULT,
                audioProcessorsProvider = { emptyArray() },
                preferredOutputDevice = { null },
            ).create(enableSignalProcessing = true)
            try {
                assertTrue((player.trackSelectionParameters as DefaultTrackSelector.Parameters).allowInvalidateSelectionsOnRendererCapabilitiesChange)
                player.applyAudioOffloadPreferences(PlaybackOffloadPolicy(enabled = true).toAudioOffloadPreferences())
                assertTrue((player.trackSelectionParameters as DefaultTrackSelector.Parameters).allowInvalidateSelectionsOnRendererCapabilitiesChange)
            } finally {
                player.release()
            }
        }
    }

    @Test
    fun externalSpeedChangeDisablesOffload() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val updated = CountDownLatch(1)
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                manager = PlaybackManager(context, scope)
                val player = checkNotNull(manager).playerInstance
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setAudioOffloadPreferences(PlaybackOffloadPolicy(enabled = true).toAudioOffloadPreferences())
                    .build()
                player.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        if (player.playbackParameters.speed == 1.5f &&
                            player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode ==
                            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                        ) updated.countDown()
                    }
                })
                player.playbackParameters = PlaybackParameters(1.5f)
            }
            assertTrue("Offload was not disabled after speed changed", updated.await(5, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
        }
    }

    @Test
    fun enablingNormalizationWithoutGainMetadataPreservesRouteEligibility() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val manager = PlaybackManager(context, scope)
            try {
                manager.setCrossfadeEnabled(false)
                manager.setVolumeNormalizationEnabled(false)
                manager.reevaluateAudioOutputPath()
                val player = manager.playerInstance
                val baseline = player.trackSelectionParameters.audioOffloadPreferences
                manager.setVolumeNormalizationEnabled(true)
                assertSame(player, manager.playerInstance)
                assertEquals(baseline, player.trackSelectionParameters.audioOffloadPreferences)
            } finally {
                manager.release()
                scope.cancel()
            }
        }
    }

    @Test
    fun requestingEffectsOrCrossfadeDisablesOffloadBeforeAQueueIsLoaded() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var effectsActive = false
            val manager = PlaybackManager(context, scope, hasSignalAlteringEffects = { effectsActive })
            try {
                val player = manager.playerInstance
                val enabled = PlaybackOffloadPolicy(enabled = true).toAudioOffloadPreferences()
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setAudioOffloadPreferences(enabled)
                    .build()
                manager.setCrossfadeEnabled(true)
                assertEquals(
                    TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
                    player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode,
                )
                manager.setCrossfadeEnabled(false)
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setAudioOffloadPreferences(enabled)
                    .build()
                effectsActive = true
                manager.reevaluateAudioOutputPath()
                assertEquals(
                    TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
                    player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode,
                )
            } finally {
                manager.release()
                scope.cancel()
            }
        }
    }

    @Test
    fun replacementHasTargetGainBeforeObserversCanStartPlayback() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (direct in listOf(false, true)) {
                val original = ExoPlayer.Builder(context).build()
                var replacement: ExoPlayer? = null
                var gainAtAttach = -1f
                try {
                    val switcher = PlaybackPlayerSwitcher(
                        createPlayer = { ExoPlayer.Builder(context).build().also { replacement = it } },
                        releasePlayer = { it.release() },
                        attachPlayerObservers = { gainAtAttach = it.volume },
                        detachPlayerObservers = {},
                        onPlayerReplaced = {},
                        applyPreferredAudioDevice = {},
                        targetPlayerOutputGain = { useDirect -> if (useDirect) 0.75f else 0.25f },
                    )
                    switcher.switchPlayerAudioPath(original, emptyList(), useDirectPlayback = direct)
                    assertEquals(if (direct) 0.75f else 0.25f, gainAtAttach, 0f)
                } finally {
                    original.release()
                    replacement?.release()
                }
            }
        }
    }

    @Test
    fun oldPlayerCleanupFailureDoesNotDiscardThePublishedReplacement() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val original = ExoPlayer.Builder(context).build()
            var published = original
            var replacement: ExoPlayer? = null
            try {
                val switcher = PlaybackPlayerSwitcher(
                    createPlayer = { ExoPlayer.Builder(context).build().also { replacement = it } },
                    releasePlayer = { if (it === original) throw IllegalStateException("cleanup failed") else it.release() },
                    attachPlayerObservers = {}, detachPlayerObservers = {},
                    onPlayerReplaced = { published = it }, applyPreferredAudioDevice = {},
                    targetPlayerOutputGain = { 1f },
                )
                val result = switcher.switchPlayerAudioPath(original, emptyList(), useDirectPlayback = false)
                assertNotSame(original, result)
                assertSame(result, published)
            } finally {
                original.release()
                replacement?.release()
            }
        }
    }

    @Test
    fun publicationFailureRestoresTheOriginalPlayer() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val original = ExoPlayer.Builder(context).build()
            var published = original
            var replacement: ExoPlayer? = null
            try {
                val switcher = PlaybackPlayerSwitcher(
                    createPlayer = { ExoPlayer.Builder(context).build().also { replacement = it } },
                    releasePlayer = {
                        it.release()
                        if (it !== original) throw IllegalStateException("replacement cleanup failed")
                    },
                    attachPlayerObservers = {},
                    detachPlayerObservers = {},
                    onPlayerReplaced = { player ->
                        published = player
                        if (player !== original) throw IllegalStateException("publication failed")
                    },
                    applyPreferredAudioDevice = {},
                    targetPlayerOutputGain = { 1f },
                )
                val result = switcher.switchPlayerAudioPath(original, emptyList(), useDirectPlayback = false)
                assertSame(original, result)
                assertSame(original, published)
            } finally {
                original.release()
                replacement?.release()
            }
        }
    }
}

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackPlayerHandoffTest {
    @Test
    fun cancelledObserverAttachmentRestoresOriginalGenerationAndReleasesCandidate() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val original = ExoPlayer.Builder(context).build()
            val gate = PlaybackPlayerGenerationGate<ExoPlayer>()
            val bindings = mutableMapOf(original to gate.activate(original))
            val cancellation = CancellationException("attachment cancelled")
            var releases = 0
            try {
                val switcher = PlaybackPlayerSwitcher(
                    createPlayer = { ExoPlayer.Builder(context).build() },
                    releasePlayer = {
                        releases++
                        it.release()
                    },
                    attachPlayerObservers = { player ->
                        bindings.getOrPut(player) { gate.activate(player) }
                        if (player !== original) throw cancellation
                    },
                    detachPlayerObservers = {
                        bindings.remove(it)
                        gate.invalidate(it)
                    },
                    onPlayerReplaced = { error("Unexpected publication") },
                    applyPreferredAudioDevice = {},
                    targetPlayerOutputGain = { 1f },
                )
                val failure = runCatching { switcher.switchPlayerAudioPath(original, emptyList(), false) }.exceptionOrNull()
                assertEquals(1, releases)
                assertTrue(gate.isCurrent(original, bindings.getValue(original)))
                assertEquals(setOf(original), bindings.keys)
                assertSame(cancellation, failure)
            } finally {
                original.release()
            }
        }
    }

    @Test
    fun replacementStartsOnlyAfterRoutingAndPausingOriginal() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = silentWav(context.cacheDir, 48_000)
        try {
            val song = Song(
                id = 986511L, title = "Switch", artist = "Fixture", album = "Fixture", isExplicit = false,
                releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null, fileName = file.name,
                albumId = 986512L, durationMs = 3_000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                uri = Uri.fromFile(file), artUri = null,
            )
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val original = ExoPlayer.Builder(context).build()
                var candidate: ExoPlayer? = null
                var routed = false
                var startedAfterHandoff = false
                try {
                    original.play()
                    val switcher = PlaybackPlayerSwitcher(
                        createPlayer = { ExoPlayer.Builder(context).build().also { candidate = it } },
                        releasePlayer = { if (it !== original) it.release() },
                        attachPlayerObservers = { player ->
                            player.addListener(object : Player.Listener {
                                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                                    if (playWhenReady) startedAfterHandoff = routed && !original.playWhenReady
                                }
                            })
                        },
                        detachPlayerObservers = {},
                        onPlayerReplaced = {},
                        applyPreferredAudioDevice = { routed = true },
                        targetPlayerOutputGain = { 1f },
                    )
                    val result = switcher.switchPlayerAudioPath(original, listOf(song), false)
                    assertSame(candidate, result)
                    assertTrue(result.playWhenReady)
                    assertTrue(startedAfterHandoff)
                } finally {
                    original.release()
                    candidate?.release()
                }
            }
        } finally {
            file.delete()
        }
    }
}

internal fun silentWav(directory: File, rate: Int, seconds: Int = 3): File {
    val frames = rate * seconds
    val wav = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
    wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + frames * 4)
    wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
    wav.putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
    wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(frames * 4)
    return File.createTempFile("factor-transition-", ".wav", directory).also { it.writeBytes(wav.array()) }
}

@UnstableApi
private fun checkSinkRecoveryWithUpsampling(
    failFirstRecovery: Boolean,
    maximumRate: Int = 96_000,
    rejectFloatOutput: Boolean = false,
    disableAfterFailure: Boolean = false,
) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val frames = 48_000
    val frameSize = if (disableAfterFailure) 6 else 4
    val wav = ByteBuffer.allocate(44 + frames * frameSize).order(ByteOrder.LITTLE_ENDIAN)
    wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + frames * frameSize)
    wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
    wav.putShort(1).putShort(2).putInt(48_000).putInt(48_000 * frameSize).putShort(frameSize.toShort()).putShort((frameSize * 4).toShort())
    wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(frames * frameSize)
    val file = File.createTempFile("sink-recovery-src-", ".wav", context.cacheDir)
    file.writeBytes(wav.array())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var settings = UpscalerSettings(enabled = true, multiplier = 4)
    val initialized = CountDownLatch(1)
    val outputRate = AtomicReference<Int>()
    val outputEncoding = AtomicInteger(-1)
    var creations = 0
    var manager: PlaybackManager? = null
    try {
        instrumentation.runOnMainSync {
            manager = PlaybackManager(
                context, scope,
                audioProcessorsProvider = {
                    val creation = creations++
                    val upscaler = UpscalerAudioProcessor(settings) { rate, _ -> rate <= maximumRate }.apply {
                        supportsFloatOutput = { rate, _ -> rate <= maximumRate }
                    }
                    if (!settings.enabled) emptyArray() else if (rejectFloatOutput) arrayOf(upscaler, object : BaseAudioProcessor() {
                        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
                            if (inputAudioFormat.encoding == androidx.media3.common.C.ENCODING_PCM_FLOAT) {
                                throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
                            }
                            return AudioProcessor.AudioFormat.NOT_SET
                        }
                        override fun queueInput(inputBuffer: ByteBuffer) = Unit
                    }) else if (creation == 0 || (creation == 1 && failFirstRecovery)) arrayOf(object : BaseAudioProcessor() {
                        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
                            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
                        }
                        override fun queueInput(inputBuffer: ByteBuffer) = Unit
                    }) else arrayOf(upscaler)
                },
                hasSignalAlteringEffects = { settings.enabled },
                upscalerSettingsProvider = { settings },
            )
            val playback = checkNotNull(manager)
            val song = Song(
                id = 986401, title = "Recovery SRC fixture", artist = "Elovaire Test", album = "Elovaire Test",
                isExplicit = false, releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null,
                fileName = file.name, albumId = 986402, durationMs = 1_000, trackNumber = 1, discNumber = 1,
                dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
            )
            playback.stageExternalQueue(listOf(song), 0, null, null)
            playback.playerInstance.setMediaItem(song.toPlaybackMediaItem())
            playback.playerInstance.prepare()
        }
        val playback = checkNotNull(manager)
        val expectedRebuilds = if (failFirstRecovery) 2L else 1L
        runBlocking { withTimeout(10_000) { playback.playerInstanceVersion.first { it >= expectedRebuilds } } }
        instrumentation.runOnMainSync {
            val player = (playback.playerInstance as ForwardingPlayer).wrappedPlayer as ExoPlayer
            player.observeRecoveredOutput(outputRate, outputEncoding, initialized)
            player.stop()
            player.prepare()
            player.play()
        }
        assertTrue("Recovered audio output was not initialized", initialized.await(10, TimeUnit.SECONDS))
        val appliedFactor = if (maximumRate >= 96_000) 2 else 1
        assertEquals(if (failFirstRecovery) 48_000 else 48_000 * appliedFactor, outputRate.get())
        assertEquals(androidx.media3.common.C.ENCODING_PCM_16BIT, outputEncoding.get())
        assertEquals(expectedRebuilds, playback.playerInstanceVersion.value)
        if (!failFirstRecovery) {
            runBlocking { withTimeout(10_000) { playback.nowPlayingState.first { it.effectiveUpscalerFactor == appliedFactor } } }
        }
        if (failFirstRecovery) {
            runBlocking { withTimeout(10_000) { playback.state.first { it.upscalerUnavailableAfterSinkError } } }
            runBlocking { withTimeout(10_000) { playback.nowPlayingState.first { it.upscalerUnavailableAfterSinkError } } }
            val retried = CountDownLatch(1)
            val retriedRate = AtomicReference<Int>()
            val retriedEncoding = AtomicInteger(-1)
            instrumentation.runOnMainSync {
                (playback.playerInstance as ForwardingPlayer).wrappedPlayer.pause()
                settings = if (disableAfterFailure) settings.copy(enabled = false) else
                    settings.copy(headroomDb = settings.headroomDb + 1)
                playback.reevaluateAudioOutputPath()
            }
            runBlocking { withTimeout(10_000) { playback.playerInstanceVersion.first { it > expectedRebuilds } } }
            runBlocking { withTimeout(10_000) { playback.state.first { !it.upscalerUnavailableAfterSinkError } } }
            runBlocking { withTimeout(10_000) { playback.nowPlayingState.first { !it.upscalerUnavailableAfterSinkError } } }
            instrumentation.runOnMainSync {
                val player = (playback.playerInstance as ForwardingPlayer).wrappedPlayer as ExoPlayer
                assertTrue(!player.playWhenReady)
                player.observeRecoveredOutput(retriedRate, retriedEncoding, retried)
                player.stop()
                player.prepare()
                player.play()
            }
            assertTrue("Upsampling was not retried after settings changed", retried.await(10, TimeUnit.SECONDS))
            assertEquals(if (disableAfterFailure) 48_000 else 96_000, retriedRate.get())
            assertEquals(androidx.media3.common.C.ENCODING_PCM_FLOAT, retriedEncoding.get())
            if (!disableAfterFailure) {
                runBlocking { withTimeout(10_000) { playback.nowPlayingState.first { it.effectiveUpscalerFactor == 2 } } }
            }
        }
    } finally {
        instrumentation.runOnMainSync { manager?.release() }
        scope.cancel()
        file.delete()
    }
}

@UnstableApi
private fun ExoPlayer.observeRecoveredOutput(rate: AtomicReference<Int>, encoding: AtomicInteger, initialized: CountDownLatch) {
    addAnalyticsListener(object : AnalyticsListener {
        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
            rate.set(audioTrackConfig.sampleRate)
            encoding.set(audioTrackConfig.encoding)
            initialized.countDown()
        }
    })
}
