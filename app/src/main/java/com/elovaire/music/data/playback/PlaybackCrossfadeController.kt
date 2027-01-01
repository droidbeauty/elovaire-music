package elovaire.music.droidbeauty.app.data.playback

import android.os.Handler
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal enum class CrossfadeState {
    Idle,
    Analyzing,
    WaitingForPrewarm,
    BuildingQueue,
    PreparingNext,
    Ready,
    Fading,
    PromotingNext,
    Cancelled,
    Failed,
    Released,
}

internal class CrossfadeEnvelope {
    var outgoing = 1f
        private set
    var incoming = 0f
        private set

    fun update(progress: Float) {
        val angle = progress.coerceIn(0f, 1f) * (PI.toFloat() / 2f)
        outgoing = cos(angle).coerceAtLeast(0f)
        incoming = sin(angle)
    }
}

internal object CrossfadeDurationPolicy {
    const val MIN_DURATION_MS = 1_000L
    const val DEFAULT_DURATION_MS = 3_000L
    const val MAX_DURATION_MS = 12_000L
    const val SETTINGS_MIN_DURATION_MS = 2_000L
    const val SETTINGS_MAX_DURATION_MS = 5_000L
    const val SETTINGS_STEP_MS = 500L

    fun sanitize(durationMs: Long): Long = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)

    fun sanitizeSettingsDuration(durationMs: Long): Long {
        val bounded = durationMs.coerceIn(SETTINGS_MIN_DURATION_MS, SETTINGS_MAX_DURATION_MS)
        return ((bounded - SETTINGS_MIN_DURATION_MS + SETTINGS_STEP_MS / 2L) / SETTINGS_STEP_MS * SETTINGS_STEP_MS + SETTINGS_MIN_DURATION_MS)
            .coerceIn(SETTINGS_MIN_DURATION_MS, SETTINGS_MAX_DURATION_MS)
    }
}

@UnstableApi
internal class PlaybackCrossfadeController(
    private val handler: Handler,
    private val scope: CoroutineScope,
    private val cueAnalyzer: CrossfadeCueAnalyzer,
    private val createPlayer: () -> ExoPlayer,
    private val releasePlayer: (ExoPlayer) -> Unit,
    private val onPromote: (outgoing: ExoPlayer, incoming: ExoPlayer) -> Unit,
    private val onFailed: () -> Unit,
    private val clock: AppClock = AndroidAppClock,
    private val language: () -> elovaire.music.droidbeauty.app.domain.model.AppLanguage = { elovaire.music.droidbeauty.app.domain.model.AppLanguage.English },
    private val preparationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    var state: CrossfadeState = CrossfadeState.Idle
        private set

    internal val hasSecondaryPlayer: Boolean
        get() = incoming != null

    private var outgoing: ExoPlayer? = null
    private var incoming: ExoPlayer? = null
    private var incomingReady = false
    private var secondaryListener: Player.Listener? = null
    private val envelope = CrossfadeEnvelope()
    private var outgoingGain = 1f
    private var incomingGain = 1f
    private var queue: List<Song> = emptyList()
    private var nextQueueIndex = -1
    private var outgoingSong: Song? = null
    private var incomingSong: Song? = null
    private var outgoingDurationMs = 0L
    private var currentCue: CrossfadeCue? = null
    private var configuredFadeDurationMs = CrossfadeDurationPolicy.DEFAULT_DURATION_MS
    private var configuredSilenceLevelDb = CrossfadeSilencePolicy.BASE_LEVEL_DB
    private var plan: CrossfadeTransitionPlan? = null
    private var fadeDurationMs = CrossfadeDurationPolicy.DEFAULT_DURATION_MS
    private var fadeStartedAtElapsedMs = 0L
    private var transitionToken = 0L
    private var analysisJob: Job? = null
    private var prewarmJob: Job? = null

    private var analysisRunnable: Runnable? = null
    private var prewarmRunnable: Runnable? = null
    private var startRunnable: Runnable? = null
    private val frameRunnable = object : Runnable {
        override fun run() {
            val outgoingPlayer = outgoing ?: return cancel()
            val incomingPlayer = incoming ?: return cancel()
            val elapsed = clock.elapsedTimeMs() - fadeStartedAtElapsedMs
            val progress = (elapsed.toFloat() / fadeDurationMs.coerceAtLeast(1L))
                .coerceIn(0f, 1f)
            envelope.update(progress)
            outgoingPlayer.volume = (outgoingGain * envelope.outgoing).coerceIn(0f, 1f)
            incomingPlayer.volume = (incomingGain * envelope.incoming).coerceIn(0f, 1f)
            if (progress >= 1f) {
                promote()
            } else {
                handler.postDelayed(this, FRAME_INTERVAL_MS)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun prepare(
        primary: ExoPlayer,
        queue: List<Song>,
        nextQueueIndex: Int,
        outgoingSong: Song,
        incomingSong: Song,
        outgoingGain: Float,
        incomingGain: Float,
        fadeDurationMs: Long = CrossfadeDurationPolicy.DEFAULT_DURATION_MS,
        silenceLevelDb: Float = CrossfadeSilencePolicy.BASE_LEVEL_DB,
    ) {
        if (state != CrossfadeState.Idle || queue.isEmpty() || nextQueueIndex !in queue.indices) return
        val durationMs = primary.duration.takeIf { it > 0L } ?: outgoingSong.durationMs
        if (durationMs <= 0L || primary.getPauseAtEndOfMediaItems()) return

        configuredFadeDurationMs = CrossfadeDurationPolicy.sanitize(fadeDurationMs)
        configuredSilenceLevelDb = CrossfadeSilencePolicy.sanitizeLevelDb(silenceLevelDb)
        val token = ++transitionToken
        state = CrossfadeState.Analyzing
        outgoing = primary
        this.queue = queue.toList()
        this.nextQueueIndex = nextQueueIndex
        this.outgoingSong = outgoingSong
        this.incomingSong = incomingSong
        this.outgoingDurationMs = durationMs
        this.outgoingGain = outgoingGain.coerceIn(0f, 1f)
        this.incomingGain = incomingGain.coerceIn(0f, 1f)
        currentCue = null
        logDebug(
            "prepare crossfade_enabled=true configured_duration_ms=$configuredFadeDurationMs " +
                "configured_silence_db=$configuredSilenceLevelDb",
        )
        scheduleAnalysis(token)
    }

    private fun scheduleAnalysis(token: Long) {
        val outgoingPlayer = outgoing ?: return cancel()
        val delayMs = crossfadeAnalysisDelayMs(
            outgoingDurationMs = outgoingDurationMs,
            currentPositionMs = outgoingPlayer.currentPosition,
        )
        logDebug(
            "analysis_scheduled delay_ms=$delayMs duration_ms=$outgoingDurationMs " +
                "position_ms=${outgoingPlayer.currentPosition}",
        )
        analysisRunnable?.let(handler::removeCallbacks)
        val runnable = object : Runnable {
            override fun run() {
                if (analysisRunnable === this) analysisRunnable = null
                startAnalysis(token)
            }
        }
        analysisRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun startAnalysis(token: Long) {
        if (token != transitionToken || state != CrossfadeState.Analyzing) return
        val outgoingTrack = outgoingSong ?: return cancel()
        val incomingTrack = incomingSong ?: return cancel()
        val outgoingDuration = outgoingDurationMs
        val silenceLevelDb = configuredSilenceLevelDb
        analysisJob = scope.launch {
            val cue = try {
                cueAnalyzer.analyzePair(
                    outgoing = outgoingTrack,
                    incoming = incomingTrack,
                    silenceLevelDb = silenceLevelDb,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = "controller_analysis_exception:${error.javaClass.simpleName}"
                logDebug("analysis_fallback reason=$reason")
                CrossfadeCue.fallback(outgoingDuration).copy(
                    outgoingFallbackReason = reason,
                    incomingFallbackReason = reason,
                )
            }
            handler.post {
                if (token != transitionToken || state != CrossfadeState.Analyzing) return@post
                currentCue = cue
                plan = CrossfadeTransitionPlan.from(
                    cue = cue,
                    outgoingDurationMs = outgoingDuration,
                    incomingDurationMs = incomingTrack.durationMs,
                    fadeDurationMs = configuredFadeDurationMs,
                )
                state = CrossfadeState.WaitingForPrewarm
                logDebug(
                    "cue configured_duration_ms=$configuredFadeDurationMs " +
                        "analyzer_silence_db=$silenceLevelDb duration=$outgoingDuration " +
                        "detected_mix_out_ms=${cue.outgoingMixOutMs} " +
                        "detected_mix_in_ms=${cue.incomingMixInMs} " +
                        "trailing_silence_ms=${cue.outgoingTrailingSilenceMs} " +
                        "leading_silence_ms=${cue.incomingLeadingSilenceMs} " +
                        "planned_fade_ms=${plan?.fadeDurationMs} planned_fade_start_ms=${plan?.fadeStartMs} " +
                        "analysis_success=${cue.outgoingAnalysisSucceeded}/${cue.incomingAnalysisSucceeded} " +
                        "fallback_reason=${cue.outgoingFallbackReason ?: cue.incomingFallbackReason ?: "none"}",
                )
                schedulePrewarm(token)
            }
        }
    }

    fun updateSettings(
        primary: ExoPlayer,
        fadeDurationMs: Long,
        silenceLevelDb: Float,
    ) {
        if (state == CrossfadeState.Released) return
        val normalizedDuration = CrossfadeDurationPolicy.sanitize(fadeDurationMs)
        val normalizedSilence = CrossfadeSilencePolicy.sanitizeLevelDb(silenceLevelDb)
        val durationChanged = configuredFadeDurationMs != normalizedDuration
        val silenceChanged = configuredSilenceLevelDb != normalizedSilence
        configuredFadeDurationMs = normalizedDuration
        configuredSilenceLevelDb = normalizedSilence
        if (!durationChanged && !silenceChanged) return
        if (state == CrossfadeState.Fading || state == CrossfadeState.PromotingNext) return

        if (silenceChanged && state != CrossfadeState.Idle) {
            val currentQueue = queue
            val currentNextQueueIndex = nextQueueIndex
            val currentOutgoingSong = outgoingSong
            val currentIncomingSong = incomingSong
            val currentOutgoingGain = outgoingGain
            val currentIncomingGain = incomingGain
            cancel()
            if (
                currentOutgoingSong != null &&
                currentIncomingSong != null &&
                currentQueue.isNotEmpty() &&
                currentNextQueueIndex in currentQueue.indices
            ) {
                prepare(
                    primary = primary,
                    queue = currentQueue,
                    nextQueueIndex = currentNextQueueIndex,
                    outgoingSong = currentOutgoingSong,
                    incomingSong = currentIncomingSong,
                    outgoingGain = currentOutgoingGain,
                    incomingGain = currentIncomingGain,
                    fadeDurationMs = configuredFadeDurationMs,
                    silenceLevelDb = configuredSilenceLevelDb,
                )
            }
        } else if (durationChanged && currentCue != null) {
            replanForDuration(primary)
        }
    }

    fun refreshGains(primary: ExoPlayer, target: Float, gainForIncoming: (Song) -> Float): Float {
        if (primary !== outgoing) return target
        outgoingGain = target.coerceIn(0f, 1f)
        incomingSong?.let { incomingGain = gainForIncoming(it).coerceIn(0f, 1f) }
        if (state != CrossfadeState.Fading) return outgoingGain
        // A gain change between fade frames must preserve both envelope positions.
        incoming?.volume = incomingGain * envelope.incoming
        return (outgoingGain * envelope.outgoing).coerceIn(0f, 1f)
    }

    fun cancel() {
        if (state == CrossfadeState.Released || state == CrossfadeState.Idle) return
        transitionToken += 1L
        analysisJob?.cancel()
        analysisJob = null
        prewarmJob?.cancel()
        prewarmJob = null
        analysisRunnable?.let(handler::removeCallbacks)
        analysisRunnable = null
        prewarmRunnable?.let(handler::removeCallbacks)
        prewarmRunnable = null
        startRunnable?.let(handler::removeCallbacks)
        startRunnable = null
        handler.removeCallbacks(frameRunnable)
        outgoing?.volume = outgoingGain
        incoming?.let { secondary ->
            secondaryListener?.let(secondary::removeListener)
            secondaryListener = null
            incoming = null
            releasePlayer(secondary)
        }
        outgoing = null
        incomingReady = false
        queue = emptyList()
        nextQueueIndex = -1
        outgoingSong = null
        incomingSong = null
        outgoingDurationMs = 0L
        currentCue = null
        plan = null
        state = CrossfadeState.Cancelled
        state = CrossfadeState.Idle
    }

    fun release() {
        cancel()
        state = CrossfadeState.Released
    }

    private fun replanForDuration(primary: ExoPlayer) {
        val cue = currentCue ?: return
        val incomingTrack = incomingSong ?: return
        val durationMs = primary.duration.takeIf { it > 0L } ?: outgoingDurationMs
        if (durationMs <= 0L) return
        plan = CrossfadeTransitionPlan.from(
            cue = cue,
            outgoingDurationMs = durationMs,
            incomingDurationMs = incomingTrack.durationMs,
            fadeDurationMs = configuredFadeDurationMs,
        )
        prewarmRunnable?.let(handler::removeCallbacks)
        prewarmRunnable = null
        startRunnable?.let(handler::removeCallbacks)
        startRunnable = null
        when (state) {
            CrossfadeState.WaitingForPrewarm -> schedulePrewarm(transitionToken)
            CrossfadeState.PreparingNext -> if (incomingReady) scheduleFadeWhenReady(transitionToken)
            CrossfadeState.Ready -> {
                state = CrossfadeState.PreparingNext
                scheduleFadeWhenReady(transitionToken)
            }
            else -> Unit
        }
        logDebug(
            "duration_replan configured_duration_ms=$configuredFadeDurationMs " +
                "planned_fade_ms=${plan?.fadeDurationMs} planned_fade_start_ms=${plan?.fadeStartMs}",
        )
    }

    private fun schedulePrewarm(token: Long) {
        val outgoingPlayer = outgoing ?: return cancel()
        val transitionPlan = plan ?: return cancel()
        val currentPositionMs = outgoingPlayer.currentPosition.coerceAtLeast(0L)
        val prewarmPositionMs = (transitionPlan.fadeStartMs - CrossfadeCuePolicy.PREWARM_LEAD_MS)
            .coerceAtLeast(currentPositionMs)
        val delayMs = (prewarmPositionMs - currentPositionMs).coerceAtLeast(0L)
        prewarmRunnable?.let(handler::removeCallbacks)
        val runnable = object : Runnable {
            override fun run() {
                if (prewarmRunnable === this) prewarmRunnable = null
                prewarmIncoming(token)
            }
        }
        prewarmRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun prewarmIncoming(token: Long) {
        if (token != transitionToken || state != CrossfadeState.WaitingForPrewarm) return
        val outgoingPlayer = outgoing ?: return cancel()
        val transitionPlan = plan ?: return cancel()
        state = CrossfadeState.BuildingQueue
        logDebug("prewarm position=${outgoingPlayer.currentPosition} fadeStart=${transitionPlan.fadeStartMs}")
        prepareMediaItems(token, queue)
    }

    private fun prepareMediaItems(token: Long, songs: List<Song>) {
        val selectedLanguage = try {
            language()
        } catch (_: RuntimeException) {
            fail("secondary_media_item_setup_failure")
            return
        }
        prewarmJob?.cancel()
        prewarmJob = scope.launch(preparationDispatcher) {
            val items = try {
                val context = currentCoroutineContext()
                songs.mapIndexed { index, song ->
                    if (index % 128 == 0) context.ensureActive()
                    song.toPlaybackMediaItem(selectedLanguage)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                handler.post {
                    if (token == transitionToken && state == CrossfadeState.BuildingQueue) {
                        fail("secondary_media_item_setup_failure")
                    }
                }
                return@launch
            }
            handler.post {
                if (token != transitionToken || state != CrossfadeState.BuildingQueue) return@post
                prewarmJob = null
                val currentLanguage = try {
                    language()
                } catch (_: RuntimeException) {
                    fail("secondary_media_item_setup_failure")
                    return@post
                }
                if (currentLanguage != selectedLanguage) {
                    prepareMediaItems(token, songs)
                } else {
                    finishPrewarm(token, items)
                }
            }
        }
    }

    private fun finishPrewarm(token: Long, items: List<MediaItem>) {
        if (token != transitionToken || state != CrossfadeState.BuildingQueue) return
        val outgoingPlayer = outgoing ?: return cancel()
        val transitionPlan = plan ?: return cancel()
        val secondary = try {
            createPlayer()
        } catch (_: RuntimeException) {
            fail("secondary_player_creation_failure")
            return
        }
        incoming = secondary
        state = CrossfadeState.PreparingNext
        try {
            secondary.volume = 0f
            secondary.repeatMode = outgoingPlayer.repeatMode
            secondary.shuffleModeEnabled = outgoingPlayer.shuffleModeEnabled
            try {
                secondary.setMediaItems(
                    items,
                    nextQueueIndex,
                    transitionPlan.incomingMixInMs,
                )
            } catch (_: RuntimeException) {
                try {
                    secondary.setMediaItems(items, nextQueueIndex, 0L)
                } catch (_: RuntimeException) {
                    fail("secondary_media_item_setup_failure")
                    return
                }
            }
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (secondary !== incoming || token != transitionToken) return
                    incomingReady = playbackState == Player.STATE_READY
                    when {
                        incomingReady -> scheduleFadeWhenReady(token)
                        state == CrossfadeState.Fading || playbackState == Player.STATE_ENDED ->
                            fail("secondary_no_longer_ready")
                        state == CrossfadeState.Ready -> {
                            startRunnable?.let(handler::removeCallbacks)
                            startRunnable = null
                            state = CrossfadeState.PreparingNext
                        }
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (secondary === incoming && token == transitionToken && secondary.currentMediaItemIndex != nextQueueIndex) {
                        fail("secondary_advanced_before_promotion")
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (secondary === incoming && token == transitionToken) fail("secondary_player_error")
                }
            }
            secondaryListener = listener
            secondary.addListener(listener)
            secondary.prepare()
        } catch (_: RuntimeException) {
            fail("secondary_prepare_failure")
            return
        }
    }

    private fun scheduleFadeWhenReady(token: Long) {
        if (token != transitionToken || !incomingReady || state != CrossfadeState.PreparingNext) return
        val outgoingPlayer = outgoing ?: return cancel()
        val transitionPlan = plan ?: return cancel()
        val currentPositionMs = outgoingPlayer.currentPosition.coerceAtLeast(0L)
        state = CrossfadeState.Ready
        scheduleStartFade(token, transitionPlan.fadeStartMs - currentPositionMs)
    }

    private fun scheduleStartFade(token: Long, delayMs: Long) {
        startRunnable?.let(handler::removeCallbacks)
        val runnable = object : Runnable {
            override fun run() {
                if (startRunnable === this) startRunnable = null
                startFade(token)
            }
        }
        startRunnable = runnable
        handler.postDelayed(runnable, delayMs.coerceAtLeast(0L))
    }

    private fun startFade(token: Long) {
        if (token != transitionToken || state != CrossfadeState.Ready) return
        val outgoingPlayer = outgoing ?: return cancel()
        val incomingPlayer = incoming ?: return cancel()
        if (!incomingReady || !outgoingPlayer.isPlaying) return cancel()
        val transition = plan ?: return cancel()
        val position = outgoingPlayer.currentPosition.coerceAtLeast(0L)
        val delayMs = transition.fadeStartMs - position
        // Handler time can lead or lag the audio clock after decoder startup.
        if (delayMs > FRAME_INTERVAL_MS) return scheduleStartFade(token, delayMs)
        fadeDurationMs = min(transition.fadeDurationMs, transition.outgoingMixOutMs - position).coerceAtLeast(1L)
        state = CrossfadeState.Fading
        logDebug("fade duration=$fadeDurationMs position=$position")
        envelope.update(0f)
        fadeStartedAtElapsedMs = clock.elapsedTimeMs()
        incomingPlayer.play()
        if (token == transitionToken && state == CrossfadeState.Fading) frameRunnable.run()
    }

    // With no trailing silence Media3 can advance before the last volume frame.
    fun finishOnAutomaticTransition(primary: ExoPlayer): Boolean {
        if (state != CrossfadeState.Fading || primary !== outgoing ||
            primary.currentMediaItemIndex != nextQueueIndex || incoming?.isPlaying != true
        ) return false
        promote()
        return true
    }

    private fun promote() {
        val outgoingPlayer = outgoing ?: return cancel()
        val incomingPlayer = incoming ?: return cancel()
        state = CrossfadeState.PromotingNext
        transitionToken += 1L
        analysisJob = null
        prewarmRunnable?.let(handler::removeCallbacks)
        prewarmRunnable = null
        startRunnable?.let(handler::removeCallbacks)
        startRunnable = null
        handler.removeCallbacks(frameRunnable)
        secondaryListener?.let(incomingPlayer::removeListener)
        secondaryListener = null
        incomingPlayer.volume = incomingGain
        outgoing = null
        incoming = null
        incomingReady = false
        queue = emptyList()
        nextQueueIndex = -1
        outgoingSong = null
        incomingSong = null
        outgoingDurationMs = 0L
        currentCue = null
        plan = null
        logDebug("promote")
        state = CrossfadeState.Idle
        onPromote(outgoingPlayer, incomingPlayer)
    }

    fun onPlayerStalled(target: ExoPlayer) {
        if (target === incoming) fail("secondary_player_stalled")
    }

    private fun fail(reason: String) {
        if (state == CrossfadeState.Released) return
        state = CrossfadeState.Failed
        logDebug("fallback normal transition fallback_reason=$reason")
        cancel()
        onFailed()
    }

    private fun logDebug(message: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message)
    }

    private companion object {
        const val FRAME_INTERVAL_MS = 16L
        const val TAG = "PlaybackCrossfade"
    }
}
