package elovaire.music.droidbeauty.app.data.playback.library

import android.content.Intent
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Callable
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import elovaire.music.droidbeauty.app.data.playback.PlaybackCommand
import elovaire.music.droidbeauty.app.data.playback.PlaybackCommandOrigin
import elovaire.music.droidbeauty.app.data.playback.pendingMediaButtonResumption
import elovaire.music.droidbeauty.app.data.playback.toPlayerRepeatMode
import elovaire.music.droidbeauty.app.core.getParcelableExtraCompat
import elovaire.music.droidbeauty.app.domain.model.AppLanguage

@OptIn(UnstableApi::class)
internal class ElovaireMediaLibrarySessionCallback(
    private val catalog: MediaCatalogPort,
    private val playback: MediaPlaybackPort,
    private val readExecutor: MediaLibraryReadExecutor = MediaLibraryReadExecutor(),
    private val readiness: MediaLibraryReadinessPort = StartupReadinessPort(),
    private val language: () -> AppLanguage = { AppLanguage.English },
    private val accessGeneration: () -> Long?,
) : MediaLibrarySession.Callback {
    private val queueResolutionGeneration = AtomicLong(0L)
    private val playerHandler = android.os.Handler(playback.applicationLooper)
    private val playerExecutor = Executor { command ->
        if (!playerHandler.post(command)) throw RejectedExecutionException("Player looper is unavailable")
    }

    override fun onConnectAsync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> =
        Futures.immediateFuture(
            if (MediaLibraryControllerPolicy.allows(controller)) {
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).build()
            } else {
                MediaSession.ConnectionResult.reject()
            },
        )

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        return Futures.immediateFuture(LibraryResult.ofItem(ElovaireMediaItems.root(), params))
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        controller: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val parsed = ElovaireMediaIds.parse(parentId)
            ?: return Futures.immediateFuture(LibraryResult.ofError(invalidMediaIdError()))
        if (!MediaLibraryRequestPolicy.acceptsPage(page, pageSize)) {
            return Futures.immediateFuture(LibraryResult.ofError(invalidMediaIdError()))
        }
        return submitRead {
            LibraryResult.ofItemList(catalog.childrenOfPage(parsed, page, pageSize), params)
        }
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        controller: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        return submitRead {
            val item = catalog.item(mediaId)
                ?: return@submitRead LibraryResult.ofError(invalidMediaIdError())
            LibraryResult.ofItem(item, null)
        }
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> {
        if (!MediaLibraryRequestPolicy.acceptsSearchQuery(query)) {
            return Futures.immediateFuture(LibraryResult.ofError(invalidMediaIdError()))
        }
        val generation = accessGeneration()
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val ranking = submitRead { catalog.rankedSearch(query, BrowserSearchScope(browser, generation)) }
        return transformOnPlayerLooper(ranking) { result ->
            if (accessGeneration() != generation || !result.isCurrent()) {
                return@transformOnPlayerLooper LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            }
            session.notifySearchResultChanged(browser, query, result.count, params)
            LibraryResult.ofVoid(params)
        }
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        controller: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        if (
            !MediaLibraryRequestPolicy.acceptsSearchQuery(query) ||
            !MediaLibraryRequestPolicy.acceptsPage(page, pageSize)
        ) {
            return Futures.immediateFuture(LibraryResult.ofError(invalidMediaIdError()))
        }
        val generation = accessGeneration()
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val offset = page.toLong() * pageSize
        if (offset >= MediaLibraryRequestPolicy.MAX_SEARCH_RESULT_ITEMS) {
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
        }
        return submitRead {
            val result = catalog.rankedSearch(query, BrowserSearchScope(controller, generation))
            val items = result.page(offset.toInt(), pageSize)
            if (accessGeneration() != generation || !result.isCurrent()) {
                return@submitRead LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            }
            LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
        }
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        if (!MediaLibraryRequestPolicy.acceptsStartPositionMs(startPositionMs) ||
            !MediaLibraryRequestPolicy.acceptsStartIndex(startIndex, mediaItems.size)
        ) {
            return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        }
        val generation = accessGeneration() ?: return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        val requested = mediaItems.getOrNull(startIndex.coerceAtLeast(0))
        val query = requested?.requestMetadata?.searchQuery
        if (query != null && !MediaLibraryRequestPolicy.acceptsSearchQuery(query)) {
            return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        }
        val requestGeneration = queueResolutionGeneration.incrementAndGet()
        val resolved = submitRead {
            if (requested == null) catalog.defaultPlayableQueue()
            else catalog.resolvePlayableQueue(requested.mediaId)
                ?: query?.let(catalog::resolveSearchQueue)
                ?: if (requested.mediaId.isBlank() && query.isNullOrBlank()) catalog.defaultPlayableQueue() else null
        }
        return transformOnPlayerLooper(resolved) { queue ->
            if (accessGeneration() != generation || requestGeneration != queueResolutionGeneration.get()) {
                return@transformOnPlayerLooper emptyMediaItemsWithStartPosition()
            }
            if (queue == null) return@transformOnPlayerLooper emptyMediaItemsWithStartPosition()
            val result = queue.toMediaItemsWithStartPosition(startPositionMs)
            // MediaSession applies these items and dispatches prepare/play after this callback returns.
            playback.stageExternalQueue(queue, result.startIndex)
            result
        }
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        val pending = pendingMediaButtonResumption(consume = isForPlayback, generation = generation)
        val requestGeneration = queueResolutionGeneration.incrementAndGet()
        val resolved = submitRead { pending?.queue ?: catalog.resumptionQueue() }
        return transformOnPlayerLooper(resolved) { queue ->
            if (accessGeneration() != generation || requestGeneration != queueResolutionGeneration.get()) {
                return@transformOnPlayerLooper emptyMediaItemsWithStartPosition()
            }
            if (queue == null) return@transformOnPlayerLooper emptyMediaItemsWithStartPosition()
            val result = queue.toMediaItemsWithStartPosition(
                pending?.persisted?.positionMs ?: C.TIME_UNSET,
                pending?.persisted?.currentIndex,
            )
            if (isForPlayback) {
                if (pending != null) {
                    mediaSession.player.repeatMode = pending.persisted.repeatMode.toPlayerRepeatMode()
                    mediaSession.player.shuffleModeEnabled = pending.persisted.shuffleEnabled
                }
                playback.stageExternalQueue(queue, result.startIndex)
            }
            result
        }
    }

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean {
        val keyEvent = intent.getParcelableExtraCompat<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            ?: return false
        if (
            keyEvent.action != KeyEvent.ACTION_DOWN ||
            keyEvent.repeatCount != 0 ||
            keyEvent.keyCode !in PLAYBACK_START_KEY_CODES
        ) {
            return false
        }
        if (!readiness.ready.completedSuccessfully() || !readiness.isOperational()) return false
        val generation = accessGeneration() ?: return false
        val pending = pendingMediaButtonResumption(consume = true, generation = generation) ?: return false
        if (accessGeneration() != generation) return false
        playback.restoreSession(pending.queue.queue, pending.persisted.currentIndex, pending.persisted)
        playback.dispatchPlaybackCommand(PlaybackCommand.Play, PlaybackCommandOrigin.ExternalController)
        return true
    }

    private fun ResolvedPlayableQueue.toMediaItemsWithStartPosition(
        startPositionMs: Long,
        savedIndex: Int? = null,
    ): MediaSession.MediaItemsWithStartPosition {
        val resolvedStartIndex = savedIndex ?: queue.indexOfFirst { it.id == startSong.id }.coerceAtLeast(0)
        val currentLanguage = language()
        val resolvedStartPositionMs = when {
            startPositionMs == C.TIME_UNSET -> C.TIME_UNSET
            startPositionMs <= 0L -> 0L
            startSong.durationMs > 0L -> startPositionMs.coerceAtMost(startSong.durationMs)
            else -> startPositionMs
        }
        return MediaSession.MediaItemsWithStartPosition(
            queue.map { ElovaireMediaItems.playable(it, currentLanguage) },
            resolvedStartIndex,
            resolvedStartPositionMs,
        )
    }

    private fun <T> submitRead(task: () -> T): ListenableFuture<T> {
        return Futures.transformAsync(
            readiness.ready,
            { submitReadDirect(task) },
            MoreExecutors.directExecutor(),
        )
    }

    private fun <T> submitReadDirect(task: () -> T): ListenableFuture<T> {
        return try {
            readExecutor.submit(Callable(task))
        } catch (_: RejectedExecutionException) {
            Futures.immediateFailedFuture(IllegalStateException("Media library query executor is closed"))
        }
    }

    private fun <T, R> transformOnPlayerLooper(
        source: ListenableFuture<T>,
        transform: (T) -> R,
    ): ListenableFuture<R> {
        return Futures.transform(source, transform, playerExecutor)
    }

    private fun invalidMediaIdError(): SessionError {
        return SessionError(SessionError.ERROR_BAD_VALUE, "This item is no longer available.")
    }

    private companion object {
        val PLAYBACK_START_KEY_CODES = setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
        )
    }
}

internal fun ListenableFuture<*>.completedSuccessfully(): Boolean {
    if (!isDone || isCancelled) return false
    return runCatching { get() }.isSuccess
}

/** Bounded because Media3 can issue concurrent browser requests from multiple controllers. */
internal class MediaLibraryReadExecutor private constructor(
    private val delegate: ListeningExecutorService,
) : AutoCloseable {
    constructor() : this(MoreExecutors.newDirectExecutorService())

    fun <T> submit(task: Callable<T>): ListenableFuture<T> = delegate.submit(task)

    override fun close() {
        delegate.shutdownNow().forEach { runnable ->
            (runnable as? Future<*>)?.cancel(false)
        }
    }

    companion object {
        fun bounded(): MediaLibraryReadExecutor {
            val executor = ThreadPoolExecutor(
                1,
                2,
                30L,
                TimeUnit.SECONDS,
                ArrayBlockingQueue(32),
                Executors.defaultThreadFactory(),
                ThreadPoolExecutor.AbortPolicy(),
            )
            return MediaLibraryReadExecutor(MoreExecutors.listeningDecorator(executor))
        }
    }
}

@OptIn(UnstableApi::class)
internal class MediaLibraryCallbackRouter(
    private val accessGeneration: () -> Long?,
    private val awaitAdmission: (() -> ListenableFuture<Boolean>)? = null,
) : MediaLibrarySession.Callback {
    private val connectionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val connectionExecutor = Executor { command ->
        if (android.os.Looper.myLooper() == connectionHandler.looper) command.run()
        else if (!connectionHandler.post(command)) throw RejectedExecutionException("Player looper is unavailable")
    }
    @Volatile
    private var delegate: MediaLibrarySession.Callback? = null

    fun setDelegate(delegate: MediaLibrarySession.Callback) {
        this.delegate = delegate
    }

    override fun onConnectAsync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> {
        if (!MediaLibraryControllerPolicy.allows(controller)) {
            return Futures.immediateFuture(MediaSession.ConnectionResult.reject())
        }
        return connectAllowed(session, controller)
    }

    private fun connectAllowed(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> {
        val generation = accessGeneration()
        val currentDelegate = delegate
        if (generation == null || currentDelegate == null) return awaitConnectionAdmission(session, controller)
        val result = currentDelegate.onConnectAsync(session, controller)
        return Futures.transformAsync(result, { connection ->
            if (accessGeneration() == generation) Futures.immediateFuture(connection)
            else awaitConnectionAdmission(session, controller)
        }, connectionExecutor)
    }

    private fun awaitConnectionAdmission(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> {
        val admission = awaitAdmission?.invoke() ?: run {
            session.release()
            return Futures.immediateFuture(MediaSession.ConnectionResult.reject())
        }
        return Futures.transformAsync(admission, { allowed ->
            if (allowed == true && delegate != null) connectAllowed(session, controller)
            else {
                // Media3 keeps trusted controllers connected after rejection unless the
                // session is released. No protected runtime is exposed on this path.
                session.release()
                Futures.immediateFuture(MediaSession.ConnectionResult.reject())
            }
        }, connectionExecutor)
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val result = delegate?.onGetLibraryRoot(session, browser, params)
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_SESSION_SETUP_REQUIRED))
        return guardedResult(result, generation) { LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) }
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val result = delegate?.onGetChildren(session, browser, parentId, page, pageSize, params)
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_SESSION_SETUP_REQUIRED))
        return guardedResult(result, generation) { LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) }
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val result = delegate?.onGetItem(session, browser, mediaId)
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_SESSION_SETUP_REQUIRED))
        return guardedResult(result, generation) { LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) }
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val result = delegate?.onSearch(session, browser, query, params)
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_SESSION_SETUP_REQUIRED))
        return guardedResult(result, generation) { LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) }
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        val result = delegate?.onGetSearchResult(session, browser, query, page, pageSize, params)
            ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_SESSION_SETUP_REQUIRED))
        return guardedResult(result, generation) { LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) }
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        val result = delegate?.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            ?: return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        return guardedResult(result, generation, ::emptyMediaItemsWithStartPosition)
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val generation = accessGeneration() ?: return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        val result = delegate?.onPlaybackResumption(mediaSession, controller, isForPlayback)
            ?: return Futures.immediateFuture(emptyMediaItemsWithStartPosition())
        return guardedResult(result, generation, ::emptyMediaItemsWithStartPosition)
    }

    private fun <T> guardedResult(
        source: ListenableFuture<T>,
        generation: Long,
        denied: () -> T,
    ): ListenableFuture<T> = guardMediaResult(source, generation, accessGeneration, denied)

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean {
        if (accessGeneration() == null) return false
        return delegate?.onMediaButtonEvent(session, controllerInfo, intent) ?: false
    }
}

internal fun <T> guardMediaResult(
    source: ListenableFuture<T>,
    generation: Long,
    accessGeneration: () -> Long?,
    denied: () -> T,
): ListenableFuture<T> = Futures.transform(
    source,
    { value -> if (accessGeneration() == generation) value else denied() },
    MoreExecutors.directExecutor(),
)

@OptIn(UnstableApi::class)
internal object MediaLibraryControllerPolicy {
    fun allows(controller: MediaSession.ControllerInfo): Boolean = allows(controller.isTrusted)

    fun allows(isTrusted: Boolean): Boolean = isTrusted
}

@OptIn(UnstableApi::class)
internal fun emptyMediaItemsWithStartPosition(): MediaSession.MediaItemsWithStartPosition {
    return MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
}
