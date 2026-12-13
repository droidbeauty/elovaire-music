package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.emptyFlow
import elovaire.music.droidbeauty.app.platform.MediaWriteTarget
import elovaire.music.droidbeauty.app.platform.MediaWriteTargetClassifier
import elovaire.music.droidbeauty.app.platform.mediaStoreWriteRequest
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressConsumer
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.performance.PerformanceScreenState
import elovaire.music.droidbeauty.app.ui.performance.PerformanceState
import elovaire.music.droidbeauty.app.ui.theme.ForceDarkColorScheme

@Composable
internal fun PlaybackProgressEffect(
    consumer: PlaybackProgressConsumer,
    setActive: (PlaybackProgressConsumer, Boolean) -> Unit,
) {
    LifecycleStartEffect(consumer, setActive) {
        setActive(consumer, true)
        onStopOrDispose { setActive(consumer, false) }
    }
}

internal data class RootWindowHinges(
    val tabletop: androidx.compose.ui.geometry.Rect? = null,
    val book: androidx.compose.ui.geometry.Rect? = null,
    val bookSeparating: Boolean = false,
    val ready: Boolean = true,
)

internal val LocalRootWindowHinges = compositionLocalOf<RootWindowHinges?> { null }

internal fun rootWindowHinges(features: List<FoldingFeature>): RootWindowHinges {
    fun FoldingFeature.blocksContent() = isSeparating || occlusionType == FoldingFeature.OcclusionType.FULL
    fun FoldingFeature.asRect() = bounds.let {
        androidx.compose.ui.geometry.Rect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())
    }
    val horizontal = features.firstOrNull {
        it.orientation == FoldingFeature.Orientation.HORIZONTAL && it.blocksContent()
    }
    val verticalFeatures = features.filter { it.orientation == FoldingFeature.Orientation.VERTICAL }
    val vertical = verticalFeatures.firstOrNull { it.blocksContent() }
        ?: verticalFeatures.firstOrNull { it.state == FoldingFeature.State.FLAT }
    return RootWindowHinges(horizontal?.asRect(), vertical?.asRect(), vertical?.blocksContent() == true)
}

@Composable
internal fun rememberWindowHinges(): RootWindowHinges {
    val activity = LocalActivity.current
    val windowInfoFlow = remember(activity) {
        activity?.let { WindowInfoTracker.getOrCreate(it).windowLayoutInfo(it) }
            ?: emptyFlow<WindowLayoutInfo>()
    }
    val windowInfo by windowInfoFlow.collectAsStateWithLifecycle(initialValue = null)
    return rootWindowHinges(windowInfo?.displayFeatures?.filterIsInstance<FoldingFeature>().orEmpty())
        .copy(ready = windowInfo != null || activity == null)
}

@Composable
internal fun rememberTabletopHinge(): androidx.compose.ui.geometry.Rect? = rememberWindowHinges().tabletop

@Composable
internal fun rememberBookHinge(): androidx.compose.ui.geometry.Rect? = rememberWindowHinges().book

@Composable
internal fun NowPlayingRouteHost(
    viewModel: NowPlayingViewModel,
    playbackManager: NowPlayingPlayback,
    audiobookChapterReader: AudiobookChapterReader,
    isPlayerVisible: Boolean,
    presentationGeneration: Long,
    enrichedSongsById: Map<Long, Song>,
    audiobookSettings: AudiobookSettings,
    isFavorite: Boolean,
    playlists: List<Playlist>,
    onBack: () -> Unit,
    onOpenCurrentAlbum: (Long) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onAddCurrentSongToPlaylist: (Long, Song) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    onOpenEqualizer: () -> Unit,
    transitionSnapshot: NowPlayingTransitionSnapshot?,
    modifier: Modifier = Modifier,
) {
    val playerUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lyricsUiState by viewModel.lyricsUiState.collectAsStateWithLifecycle()
    val lyricsEditorUiState by viewModel.lyricsEditorUiState.collectAsStateWithLifecycle()
    val activeLyricsLineIndex = viewModel.activeLyricsLineIndex.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val (tabletopHinge, bookHinge, bookHingeSeparating, windowLayoutReady) = LocalRootWindowHinges.current ?: rememberWindowHinges()
    PerformanceScreenState("now_playing")
    PerformanceState(key = "interaction", value = if (lyricsUiState is LyricsUiState.Ready) "lyrics" else "idle")
    var pendingLyricsOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingLyricsMediaUri by rememberSaveable { mutableStateOf<String?>(null) }
    val lyricsWriteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val operationId = pendingLyricsOperationId
        val mediaUri = pendingLyricsMediaUri?.let(Uri::parse)
        if (operationId != null && mediaUri != null) {
            viewModel.onLyricsWritePermissionResult(
                operationId = operationId,
                mediaUri = mediaUri,
                resultCode = result.resultCode,
            )
        }
        pendingLyricsOperationId = null
        pendingLyricsMediaUri = null
    }
    LaunchedEffect(viewModel) {
        viewModel.lyricsEditorEvents.collect { event ->
            when (event) {
                is LyricsEditorEvent.RequestWritePermission -> {
                    pendingLyricsOperationId = event.operationId
                    pendingLyricsMediaUri = event.mediaUri.toString()
                    val request = if (
                        MediaWriteTargetClassifier.classify(context, event.mediaUri) is
                            MediaWriteTarget.MediaStoreItem
                    ) {
                        mediaStoreWriteRequest(context, listOf(event.mediaUri))
                    } else {
                        null
                    } ?: IntentSenderRequest.Builder(event.request.intentSender).build()
                    lyricsWriteLauncher.launch(request)
                }
            }
        }
    }
    PlaybackProgressEffect(PlaybackProgressConsumer.NowPlaying, viewModel::setProgressConsumerActive)
    if ((lyricsUiState as? LyricsUiState.Ready)?.payload?.isSynced == true) {
        PlaybackProgressEffect(PlaybackProgressConsumer.SyncedLyrics, viewModel::setProgressConsumerActive)
    }
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.setLyricsVisible(false)
        }
    }
    ForceDarkColorScheme {
        NowPlayingScreen(
            playbackManager = playbackManager,
            audiobookChapterReader = audiobookChapterReader,
            isPlayerVisible = isPlayerVisible,
            presentationGeneration = presentationGeneration,
            playerUiState = playerUiState,
            enrichedSongsById = enrichedSongsById,
            audiobookSettings = audiobookSettings,
            isFavorite = isFavorite,
            playlists = playlists,
            lyricsUiState = lyricsUiState,
            lyricsEditorUiState = lyricsEditorUiState,
            activeLyricsLineIndex = activeLyricsLineIndex,
            onLyricsVisibilityChanged = viewModel::setLyricsVisible,
            onSaveLyrics = viewModel::requestSaveLyrics,
            onClearLyricsEditorError = viewModel::clearLyricsEditorError,
            onBack = onBack,
            onOpenCurrentAlbum = onOpenCurrentAlbum,
            onTogglePlayback = viewModel::togglePlayback,
            onSkipPrevious = viewModel::skipPrevious,
            onSkipNext = viewModel::skipNext,
            onCycleRepeatMode = viewModel::cycleRepeatMode,
            onToggleShuffle = viewModel::toggleShuffle,
            onToggleFavorite = onToggleFavorite,
            onAddCurrentSongToPlaylist = onAddCurrentSongToPlaylist,
            onCreatePlaylist = onCreatePlaylist,
            onQueueItemSelected = viewModel::playQueueIndex,
            onQueueItemRemoved = viewModel::removeQueueIndex,
            onOpenEqualizer = onOpenEqualizer,
            onToggleCrossfade = viewModel::toggleCrossfade,
            onSleepTimerSelected = viewModel::setSleepTimer,
            onVolumeChanged = viewModel::setVolume,
            transitionSnapshot = transitionSnapshot,
            tabletopHinge = tabletopHinge,
            bookHinge = bookHinge,
            bookHingeSeparating = bookHingeSeparating,
            windowLayoutReady = windowLayoutReady,
            modifier = modifier,
        )
    }
}
