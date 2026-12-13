package elovaire.music.droidbeauty.app.core

import androidx.media3.common.util.UnstableApi
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.library.LibrarySongDuplicateResolver
import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.playback.PlaybackEffects
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.PlaybackIntegrationPort
import elovaire.music.droidbeauty.app.data.playback.PersistedPlaybackSession
import elovaire.music.droidbeauty.app.data.playback.PlaybackSessionPreparation
import elovaire.music.droidbeauty.app.data.playback.PlaybackRepeatMode
import elovaire.music.droidbeauty.app.data.playback.PlaybackSessionPersistence
import elovaire.music.droidbeauty.app.data.settings.PlaybackIntegrationSettings
import elovaire.music.droidbeauty.app.data.settings.PlaybackHistoryStore
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import android.util.Log
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticRecorder
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnostics

@UnstableApi
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Suppress("TooGenericExceptionCaught")
internal class PlaybackIntegrationCoordinator(
    private val scope: CoroutineScope,
    private val preferences: PlaybackIntegrationSettings,
    private val history: PlaybackHistoryStore,
    private val library: LibraryReader,
    private val playback: PlaybackIntegrationPort,
    private val effects: PlaybackEffects,
    private val sessionStore: PlaybackSessionPersistence,
    private val diagnostics: BackendDiagnosticRecorder = BackendDiagnostics,
    private val clock: AppClock = AndroidAppClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private var restorationState = SessionRestorationState.NotAttempted
    private var sessionLoaded = false
    private var pendingSession: PersistedPlaybackSession? = null
    private val requestedPlaybackSourceIds = mutableSetOf<String>()
    private var scopedQueueIntentVersion = 0L
    private var activeQueueScopes: Map<Long, String> = emptyMap()
    private var scopedQueueIds: Set<Long> = emptySet()
    private var scopedOccurrences: List<Long>? = null
    @Volatile
    private var lastDurableSessionKey: SessionKey? = null
    @Volatile
    private var lastSubmittedSessionKey: SessionKey? = null
    private val released = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val sessionWriterScope = CoroutineScope(
        SupervisorJob() +
            ioDispatcher +
            CoroutineName("playback-session-writer") +
            CoroutineExceptionHandler { _, failure ->
                if (failure !is kotlinx.coroutines.CancellationException) {
                    diagnostics.recordWorkerFailure("playback-session-writer", failure)
                }
            },
    )
    private val sessionWrites = Channel<PendingSessionWrite>(Channel.CONFLATED, onUndeliveredElement = {
        it.completion?.complete(false)
    })
    @Volatile
    private var lastSessionWriteFailure: Throwable? = null
    private val sessionDrainResult = CompletableDeferred<PlaybackSessionDrainResult>()
    private val sessionWriterJob: Job = sessionWriterScope.launch(start = CoroutineStart.LAZY) {
        val preparation = PlaybackSessionPreparation()
        for (pending in sessionWrites) {
            try {
                if (pending.absenceEvidence != null &&
                    (library.contentState.value !== pending.absenceEvidence ||
                        playback.queueIntentVersion.value != pending.queueIntentVersion)
                ) {
                    if (lastSubmittedSessionKey == pending.key) lastSubmittedSessionKey = null
                    pending.completion?.complete(false)
                    continue
                }
                if (pending.session == null) sessionStore.clear() else sessionStore.save(preparation.prepare(pending.session))
                lastDurableSessionKey = pending.key
                pending.completion?.complete(true)
            } catch (failure: kotlinx.coroutines.CancellationException) {
                pending.completion?.complete(false)
                throw failure
            } catch (failure: RuntimeException) {
                if (lastSubmittedSessionKey == pending.key) lastSubmittedSessionKey = null
                lastSessionWriteFailure = failure
                pending.completion?.complete(false)
                Log.w(TAG, safePrivacyFailureMessage("Playback session checkpoint failed.", failure))
            }
        }
    }

    init {
        sessionWriterJob.invokeOnCompletion { cause ->
            if (released.get()) {
                val result = when {
                    cause is kotlinx.coroutines.CancellationException -> PlaybackSessionDrainResult.TimedOut(cause)
                    cause != null -> PlaybackSessionDrainResult.Failed(cause)
                    lastSessionWriteFailure != null -> PlaybackSessionDrainResult.Failed(lastSessionWriteFailure)
                    else -> PlaybackSessionDrainResult.Drained
                }
                sessionDrainResult.complete(result)
            }
            sessionWriterScope.cancel()
        }
    }

    fun start() {
        if (released.get() || !started.compareAndSet(false, true)) return
        sessionWriterJob.start()
        scope.launch {
            preferences.eqSettings
                .debounce(40L)
                .distinctUntilChanged()
                .collect { settings ->
                    effects.applyEffectSettings(settings)
                    playback.reevaluateAudioOutputPath()
                }
        }
        scope.launch {
            preferences.upscalerSettings
                .debounce(120L)
                .distinctUntilChanged()
                .collect { settings ->
                    effects.applyUpscalerSettings(settings)
                    playback.reevaluateAudioOutputPath()
                }
        }
        scope.launch {
            preferences.crossfadeEnabled
                .collect(playback::setCrossfadeEnabled)
        }
        scope.launch {
            preferences.crossfadeDurationMs
                .collect(playback::setCrossfadeDurationMs)
        }
        scope.launch {
            preferences.crossfadeSilenceThresholdDb
                .collect(playback::setCrossfadeSilenceThresholdDb)
        }
        scope.launch {
            preferences.volumeNormalizationEnabled
                .collect(playback::setVolumeNormalizationEnabled)
        }
        scope.launch {
            combine(
                history.recentSongIds,
                history.recentAlbumIds,
                history.lastPlayedCollectionKind,
                history.lastPlayedCollectionId,
            ) { songIds, albumIds, collectionKind, collectionId ->
                PersistedRecentPlayback(songIds, albumIds, collectionKind, collectionId)
            }
                .distinctUntilChanged()
                .collect { recent ->
                    playback.hydrateRecentPlayback(
                        recent.songIds,
                        recent.albumIds,
                        recent.collectionKind,
                        recent.collectionId,
                    )
                }
        }
        scope.launch {
            playback.nowPlayingState
                .map { it.currentSong?.id to it.currentSong?.albumId }
                .distinctUntilChanged()
                .collect { (songId, albumId) -> history.recordPlaybackTransition(songId, albumId) }
        }
        scope.launch {
            val projection = QueueLibraryProjection()
            var reconciled: LibraryContentState? = null
            combine(library.contentState, playback.queueIntentVersion) { content, queueIntent ->
                content to queueIntent
            }.collectLatest { (content, queueIntent) ->
                if (queueIntent != 0L && restorationState != SessionRestorationState.Completed) {
                    restorationState = SessionRestorationState.Completed
                    persistSession()
                }
                restoreSessionIfNeeded(content, queueIntent)
                val previous = reconciled
                if (previous != null && previous.songs === content.songs &&
                    previous.playbackEvidence === content.playbackEvidence
                ) return@collectLatest
                if (!playback.hasActiveQueue()) {
                    reconciled = content
                    projection.clear()
                    return@collectLatest
                }
                val queue = playback.activeQueueSongs()
                val scopes = activeQueueScopes
                val current = {
                    library.contentState.value === content && playback.queueIntentVersion.value == queueIntent &&
                        playback.activeQueueSongs() === queue && activeQueueScopes == scopes
                }
                val update = withContext(defaultDispatcher) {
                    projection.resolve(content, queue, scopes)
                }
                if (!current()) return@collectLatest
                if (update == null) {
                    reconciled = content
                    return@collectLatest
                }
                playback.refreshQueuedLibraryMetadataIfNeeded(update.songs, update.authoritative, current)
                if (current()) {
                    reconciled = content
                    projection.applied = update.takeIf { it.songs.size <= queue.size * 4 }
                }
            }
        }
        scope.launch {
            val stateChanges = merge(
                combine(playback.queueState, playback.transportState) { _, _ -> Unit },
                // StateFlow conflates seeks during the delay. Idle sessions need no periodic timer.
                playback.progressState
                    .filter { it.currentMediaId != null && !it.isPlaying }
                    .onEach { delay(PLAYBACK_POSITION_PERSIST_INTERVAL_MS) }
                    .filter { !playback.transportState.value.isPlaying }
                    .map { Unit },
            )
                .map { PlaybackCheckpoint.StateChange }
            val playingCheckpoints = combine(playback.queueState, playback.transportState) { queue, transport ->
                queue.queue.isNotEmpty() && transport.isPlaying
            }
                .distinctUntilChanged()
                .flatMapLatest { isPlaying ->
                    if (!isPlaying) {
                        emptyFlow()
                    } else {
                        flow {
                            delay(PLAYBACK_RECOVERY_CHECKPOINT_INTERVAL_MS)
                            while (true) {
                                emit(PlaybackCheckpoint.RecoveryPosition)
                                delay(PLAYBACK_RECOVERY_CHECKPOINT_INTERVAL_MS)
                            }
                        }
                    }
                }
            merge(stateChanges, playingCheckpoints)
                .collect { checkpoint ->
                    when (checkpoint) {
                        PlaybackCheckpoint.StateChange -> persistSession()
                        PlaybackCheckpoint.RecoveryPosition -> {
                            val positionMs = withContext(Dispatchers.Main.immediate) {
                                playback.currentPositionForPersistence()
                            }
                            persistSession(positionMs)
                        }
                    }
                }
        }
    }

    fun release(): Deferred<PlaybackSessionDrainResult> {
        if (!released.compareAndSet(false, true)) return sessionDrainResult
        persistSessionNow(allowAfterRelease = true)
        sessionWriterJob.start()
        sessionWrites.close()
        sessionWriterScope.launch {
            withTimeoutOrNull(SESSION_DRAIN_TIMEOUT_MS) { sessionWriterJob.join() }
                ?: sessionWriterJob.cancel(PlaybackSessionDrainTimeout())
        }
        return sessionDrainResult
    }

    private suspend fun restoreSessionIfNeeded(
        content: elovaire.music.droidbeauty.app.data.library.LibraryContentState,
        queueIntentVersion: Long,
    ) {
        if (isRestorationTerminal()) return
        if (restorationState == SessionRestorationState.InProgress) return
        if (completeRestorationForActiveQueue()) return
        if (!content.playbackEvidence.available) return
        restorationState = SessionRestorationState.InProgress
        try {
            val persisted = if (sessionLoaded) pendingSession else withContext(ioDispatcher) {
                sessionStore.load()
            }.also { pendingSession = it; sessionLoaded = true }
            if (restorationInvalidated(content, queueIntentVersion)) return
            if (persisted == null || persisted.queueSongIds.isEmpty()) {
                completeEmptyRestoration(content, queueIntentVersion)
                return
            }
            val restoredQueueResult = resolvePersistedQueue(content, persisted)
            val (resolvedOccurrences, hasUnresolvedIdentity) = restoredQueueResult
            val restoredQueue = resolvedOccurrences.map { it.second }
            if (restorationInvalidated(content, queueIntentVersion)) return
            if (hasUnresolvedIdentity ||
                !content.playbackEvidence.absenceAuthoritative && restoredQueue.size != persisted.queueSongIds.size
            ) {
                restorationState = SessionRestorationState.WaitingForLibrary
                requestMissingSources(content, persisted)
                return
            }
            if (restoredQueue.isEmpty()) {
                completeEmptyRestoration(content, queueIntentVersion)
                return
            }
            val currentIndex = resolvedOccurrences.indexOfFirst { (originalIndex, song) ->
                originalIndex == persisted.currentIndex && song.id == persisted.currentSongId
            }.takeIf { it >= 0 }
                ?: persisted.currentSongId
                    ?.let { id -> restoredQueue.indexOfFirst { it.id == id } }
                    ?.takeIf { it >= 0 }
                ?: persisted.currentIndex.coerceIn(restoredQueue.indices)
            activeQueueScopes = persisted.networkSourceScopes
            scopedQueueIds = persisted.queueSongIds.toSet()
            scopedQueueIntentVersion = queueIntentVersion
            if (!playback.restoreSessionFromLibrary(restoredQueue, currentIndex, persisted, queueIntentVersion)) {
                if (!completeRestorationForActiveQueue()) restorationState = SessionRestorationState.RetryableFailure
                return
            }
            restorationState = SessionRestorationState.Completed
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            if (restorationState != SessionRestorationState.Completed) restorationState = SessionRestorationState.RetryableFailure
            throw cancelled
        } catch (failure: RuntimeException) {
            restorationState = SessionRestorationState.RetryableFailure
            Log.w(TAG, safePrivacyFailureMessage("Playback session restoration will be retried.", failure))
        }
    }

    private fun isRestorationTerminal(): Boolean = when (restorationState) {
        SessionRestorationState.Completed, SessionRestorationState.NoSession,
        SessionRestorationState.TerminallyRejected -> true
        else -> false
    }

    private suspend fun restorationInvalidated(
        content: elovaire.music.droidbeauty.app.data.library.LibraryContentState,
        queueIntentVersion: Long,
    ): Boolean {
        if (library.contentState.value !== content) {
            restorationState = SessionRestorationState.RetryableFailure
            return true
        }
        return released.get() || playback.queueIntentVersion.value != queueIntentVersion ||
            restorationState == SessionRestorationState.Completed || completeRestorationForActiveQueue()
    }

    private suspend fun requestMissingSources(
        content: elovaire.music.droidbeauty.app.data.library.LibraryContentState,
        persisted: PersistedPlaybackSession,
    ) {
        val alreadyRequested = requestedPlaybackSourceIds.toSet()
        val unverifiedSources = withContext(defaultDispatcher) {
            val requestedIds = persisted.queueSongIds.toHashSet()
            content.songs.asSequence()
                .filter { it.id in requestedIds &&
                    elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri.isNetworkUri(it.uri) &&
                    (it.id !in content.playbackEvidence.verifiedSongIds ||
                        elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri.sourceId(it.uri) in
                            content.playbackEvidence.blockedNetworkSourceIds)
                }
                .mapNotNull { elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri.sourceId(it.uri) }
                .filterNot(alreadyRequested::contains)
                .toSet()
        }
        if (unverifiedSources.isNotEmpty()) {
            requestedPlaybackSourceIds.addAll(unverifiedSources)
            library.requestPlaybackVerification(unverifiedSources)
        }
    }

    private suspend fun completeEmptyRestoration(
        content: elovaire.music.droidbeauty.app.data.library.LibraryContentState,
        queueIntentVersion: Long,
    ) {
        val acknowledged = CompletableDeferred<Boolean>()
        enqueueSessionWrite(SessionKey.Empty, null, content, queueIntentVersion, acknowledged)
        if (!acknowledged.await()) {
            if (restorationState != SessionRestorationState.Completed) {
                restorationState = SessionRestorationState.RetryableFailure
            }
        } else if (!completeRestorationForActiveQueue() && restorationState != SessionRestorationState.Completed) {
            pendingSession = null
            restorationState = SessionRestorationState.NoSession
        }
    }

    private suspend fun resolvePersistedQueue(
        content: elovaire.music.droidbeauty.app.data.library.LibraryContentState,
        persisted: PersistedPlaybackSession,
    ): Pair<List<Pair<Int, elovaire.music.droidbeauty.app.domain.model.Song>>, Boolean> {
        return withContext(defaultDispatcher) {
            val requestedSongIds = persisted.queueSongIds.toHashSet()
            val songsById = HashMap<Long, elovaire.music.droidbeauty.app.domain.model.Song>()
            val ambiguousIds = HashSet<Long>()
            val untrustedIds = HashSet<Long>()
            content.songs.forEachIndexed { index, song ->
                if (index and 127 == 0) coroutineContext.ensureActive()
                if (song.id in requestedSongIds && song.id in content.playbackEvidence.verifiedSongIds &&
                    song.id !in ambiguousIds
                ) {
                    if (elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri.isNetworkUri(song.uri)) {
                        if (!isSavedNetworkSongCurrent(song, content, persisted)) {
                            untrustedIds.add(song.id)
                            return@forEachIndexed
                        }
                    }
                    val previous = songsById.putIfAbsent(song.id, song)
                    if (previous != null && previous.uri != song.uri) {
                        songsById.remove(song.id)
                        ambiguousIds.add(song.id)
                    }
                }
            }
            val resolved = persisted.queueSongIds.mapIndexedNotNull { index, id ->
                if (index and 127 == 0) coroutineContext.ensureActive()
                songsById[id]?.let { index to it }
            }
            val unknownMissingIds = persisted.queueSongIds.any { id ->
                if (id in songsById || id in ambiguousIds || id in untrustedIds || id > 0) false
                else persisted.networkSourceScopes[id]?.let { it !in content.playbackEvidence.observedNetworkScopes } ?: true
            }
            resolved to (ambiguousIds.isNotEmpty() || untrustedIds.isNotEmpty() || unknownMissingIds)
        }
    }

    private fun isSavedNetworkSongCurrent(
        song: elovaire.music.droidbeauty.app.domain.model.Song,
        content: elovaire.music.droidbeauty.app.data.library.LibraryContentState,
        persisted: PersistedPlaybackSession,
    ): Boolean {
        val sourceId = elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri.sourceId(song.uri)
        if (sourceId in content.playbackEvidence.blockedNetworkSourceIds) return false
        val savedScope = persisted.networkSourceScopes[song.id] ?: return false
        return savedScope == content.playbackEvidence.networkSourceScopes[song.id]
    }

    private suspend fun completeRestorationForActiveQueue(): Boolean {
        if (!playback.hasActiveQueue()) return false
        restorationState = SessionRestorationState.Completed
        persistSession()
        return true
    }

    private suspend fun persistSession(
        positionOverrideMs: Long? = null,
        allowAfterRelease: Boolean = false,
    ) {
        val snapshot = withContext(Dispatchers.Main.immediate) {
            playback.capturePersistenceSnapshot()
        }
        enqueueSession(snapshot, positionOverrideMs, allowAfterRelease)
    }

    private fun persistSessionNow(allowAfterRelease: Boolean) {
        enqueueSession(
            snapshot = playback.capturePersistenceSnapshot(),
            positionOverrideMs = null,
            allowAfterRelease = allowAfterRelease,
        )
    }

    private fun enqueueSession(
        snapshot: elovaire.music.droidbeauty.app.data.playback.PlaybackPersistenceSnapshot,
        positionOverrideMs: Long?,
        allowAfterRelease: Boolean,
    ) {
        if (released.get() && !allowAfterRelease) return
        if (snapshot.queueSongIds.isNotEmpty() && restorationState != SessionRestorationState.Completed) {
            restorationState = SessionRestorationState.Completed
        }
        if (snapshot.queueSongIds.isEmpty() && restorationState in setOf(
                SessionRestorationState.NotAttempted,
                SessionRestorationState.InProgress,
                SessionRestorationState.WaitingForLibrary,
                SessionRestorationState.RetryableFailure,
            )) return
        // A pending write supersedes the durable state, even when returning to an earlier position.
        val latestKey = lastSubmittedSessionKey ?: lastDurableSessionKey
        if (snapshot.queueSongIds.isEmpty()) {
            if (!allowAfterRelease && latestKey == SessionKey.Empty) return
            playback.checkpointAudiobookProgress()
            lastSubmittedSessionKey = SessionKey.Empty
            enqueueSessionWrite(SessionKey.Empty, null)
            return
        }
        val currentIntentVersion = playback.queueIntentVersion.value
        val sourceScopes = library.contentState.value.playbackEvidence.networkSourceScopes
        if (snapshot.queueSongIds !== scopedOccurrences || currentIntentVersion != scopedQueueIntentVersion
        ) {
            val currentQueueIds = if (snapshot.queueSongIds === scopedOccurrences) scopedQueueIds else snapshot.queueSongIds.toSet()
            val newIntent = currentIntentVersion != scopedQueueIntentVersion
            activeQueueScopes = buildMap {
                for (id in currentQueueIds) {
                    val previous = if (newIntent) null else activeQueueScopes[id]
                    val scope = previous ?: sourceScopes[id]?.takeIf { newIntent || id !in scopedQueueIds }
                    if (scope != null) put(id, scope)
                }
            }
            scopedOccurrences = snapshot.queueSongIds
            scopedQueueIntentVersion = currentIntentVersion
            scopedQueueIds = currentQueueIds
        }
        val sessionKey = SessionKey(
            queueSongIds = snapshot.queueSongIds,
            currentSongId = snapshot.currentSongId,
            currentIndex = snapshot.currentIndex,
            repeatMode = snapshot.repeatMode,
            shuffleEnabled = snapshot.shuffleEnabled,
            sourcePlaylistId = snapshot.sourcePlaylistId,
            wasPlaying = snapshot.wasPlaying,
            pausedPositionMs = snapshot.positionMs.takeUnless { snapshot.wasPlaying },
            networkSourceScopes = activeQueueScopes,
        )
        if (positionOverrideMs == null && !allowAfterRelease && sessionKey == latestKey) return
        lastSubmittedSessionKey = sessionKey
        playback.checkpointAudiobookProgress()
        enqueueSessionWrite(
            key = sessionKey,
            session = PersistedPlaybackSession(
                queueSongIds = sessionKey.queueSongIds,
                currentSongId = sessionKey.currentSongId,
                currentIndex = sessionKey.currentIndex,
                positionMs = positionOverrideMs ?: snapshot.positionMs,
                repeatMode = sessionKey.repeatMode,
                shuffleEnabled = sessionKey.shuffleEnabled,
                sourcePlaylistId = sessionKey.sourcePlaylistId,
                wasPlaying = sessionKey.wasPlaying,
                savedAtWallTimeMs = clock.wallTimeMs(),
                networkSourceScopes = sessionKey.networkSourceScopes,
            ),
        )
    }

    private fun enqueueSessionWrite(
        key: SessionKey,
        session: PersistedPlaybackSession?,
        absenceEvidence: elovaire.music.droidbeauty.app.data.library.LibraryContentState? = null,
        queueIntentVersion: Long = 0L,
        completion: CompletableDeferred<Boolean>? = null,
    ) {
        val result = sessionWrites.trySend(PendingSessionWrite(key, session, absenceEvidence, queueIntentVersion, completion))
        if (result.isFailure) {
            completion?.complete(false)
            diagnostics.recordWorkerFailure(
                "playback-session-writer",
                IllegalStateException("Playback session checkpoint was rejected after writer shutdown."),
            )
        }
    }

    private companion object {
        const val TAG = "PlaybackSession"
        const val PLAYBACK_POSITION_PERSIST_INTERVAL_MS = 5_000L
        const val PLAYBACK_RECOVERY_CHECKPOINT_INTERVAL_MS = 10_000L
        const val SESSION_DRAIN_TIMEOUT_MS = 15_000L
    }
}

internal sealed interface PlaybackSessionDrainResult {
    data object Drained : PlaybackSessionDrainResult
    data class Failed(val cause: Throwable?) : PlaybackSessionDrainResult
    data class TimedOut(val cause: Throwable?) : PlaybackSessionDrainResult
}

private class PlaybackSessionDrainTimeout : kotlinx.coroutines.CancellationException(
    "Playback session drain timed out.",
)

private data class PendingSessionWrite(
    val key: SessionKey,
    val session: PersistedPlaybackSession?,
    val absenceEvidence: elovaire.music.droidbeauty.app.data.library.LibraryContentState?,
    val queueIntentVersion: Long,
    val completion: CompletableDeferred<Boolean>?,
)

private enum class SessionRestorationState {
    NotAttempted,
    InProgress,
    WaitingForLibrary,
    Completed,
    NoSession,
    TerminallyRejected,
    RetryableFailure,
}

private enum class PlaybackCheckpoint {
    StateChange,
    RecoveryPosition,
}

private data class PersistedRecentPlayback(
    val songIds: List<Long>,
    val albumIds: List<Long>,
    val collectionKind: PlaybackCollectionKind?,
    val collectionId: Long?,
)

private data class SessionKey(
    val queueSongIds: List<Long>,
    val currentSongId: Long?,
    val currentIndex: Int,
    val repeatMode: PlaybackRepeatMode,
    val shuffleEnabled: Boolean,
    val sourcePlaylistId: Long?,
    val wasPlaying: Boolean,
    val pausedPositionMs: Long? = null,
    val networkSourceScopes: Map<Long, String> = emptyMap(),
) {
    companion object {
        val Empty = SessionKey(
            queueSongIds = emptyList(),
            currentSongId = null,
            currentIndex = -1,
            repeatMode = PlaybackRepeatMode.Off,
            shuffleEnabled = false,
            sourcePlaylistId = null,
            wasPlaying = false,
        )
    }
}

private class QueueLibraryProjection {
    data class Update(val queue: List<Song>, val songs: List<Song>, val authoritative: Boolean)

    private class Candidates(
        val catalog: List<Song>,
        val keys: Set<String>,
        val paths: Set<String>,
        val ids: Set<Long>,
        val omitted: Set<String>,
        val songs: List<Song>?,
    ) {
        fun verified(authoritative: Boolean, eligible: (Song) -> Boolean): List<Song>? {
            val matches = songs?.filter(eligible) ?: return null
            if (omitted.isEmpty() && !authoritative) return matches
            val counts = matches.groupingBy(MediaIdentityResolver::stableKey).eachCount()
            // Omitted rows cannot affect a key with two verified matches. Otherwise check the full catalog.
            if (omitted.any { (counts[it] ?: 0) < 2 }) return null
            if (authoritative && keys.any { counts[it] != 1 }) return null
            return matches
        }
    }

    private var candidates: Candidates? = null
    var applied: Update? = null

    fun clear() {
        candidates = null
        applied = null
    }

    private suspend fun select(all: List<Song>, queue: List<Song>): Candidates {
        val identities = queue.mapTo(hashSetOf(), MediaIdentityResolver::stableKey)
        val paths = queue.mapNotNullTo(hashSetOf()) { LibrarySongDuplicateResolver.normalizedRealPath(it.libraryPath) }
        val ids = queue.mapTo(hashSetOf()) { it.id }
        val previous = candidates
        if (previous != null && previous.catalog === all && previous.keys == identities && previous.paths == paths) {
            if (previous.ids.containsAll(ids)) return previous
            if (previous.ids.size <= queue.size * 2) ids.addAll(previous.ids)
        }
        val matches = ArrayList<Song>(queue.size)
        val skipped = hashSetOf<String>()
        val seen = hashSetOf<String>()
        val duplicates = hashSetOf<String>()
        val limit = queue.size * 4
        for ((index, song) in all.withIndex()) {
            if (index and 127 == 0) kotlin.coroutines.coroutineContext.ensureActive()
            val key = MediaIdentityResolver.stableKey(song)
            val direct = song.id in ids || LibrarySongDuplicateResolver.normalizedRealPath(song.libraryPath)?.let(paths::contains) == true
            if (key !in identities && !direct) continue
            if (!seen.add(key) && !duplicates.add(key) && !direct) {
                skipped.add(key)
                continue
            }
            matches.add(song)
            if (matches.size > limit) break
        }
        return Candidates(all, identities, paths, ids, skipped, matches.takeIf { it.size <= limit }).also { candidates = it }
    }

    suspend fun resolve(content: LibraryContentState, queue: List<Song>, scopes: Map<Long, String>): Update? {
        val evidence = content.playbackEvidence
        val authoritative = evidence.absenceAuthoritative && queue.all { song ->
            !NetworkResourceUri.isNetworkUri(song.uri) || scopes[song.id]?.let { it in evidence.observedNetworkScopes } == true
        }
        val context = kotlin.coroutines.coroutineContext
        fun eligible(song: Song) = song.id in evidence.verifiedSongIds &&
            (!NetworkResourceUri.isNetworkUri(song.uri) ||
                (NetworkResourceUri.sourceId(song.uri) !in evidence.blockedNetworkSourceIds &&
                    scopes[song.id]?.let { it == evidence.networkSourceScopes[song.id] } == true))

        val all = content.songs
        if (queue.isNotEmpty() && queue.size < all.size / 2 && evidence.verifiedSongIds.isNotEmpty()) {
            val verified = select(all, queue).verified(authoritative, ::eligible)
            if (verified != null) {
                val previous = applied
                if (previous != null && previous.queue === queue && previous.authoritative == authoritative &&
                    previous.songs == verified
                ) return null
                return Update(queue, verified, authoritative)
            }
        } else {
            clear()
        }
        // Missing or ambiguous identities require the controller's full collision and relocation rules.
        applied = null
        val eligibleSongs = buildList {
            if (evidence.verifiedSongIds.isNotEmpty()) {
                all.forEachIndexed { index, song ->
                    if (index and 127 == 0) context.ensureActive()
                    if (eligible(song)) add(song)
                }
            }
        }
        return Update(queue, eligibleSongs, authoritative)
    }
}
