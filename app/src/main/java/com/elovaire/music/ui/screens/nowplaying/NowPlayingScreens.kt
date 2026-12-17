package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import elovaire.music.droidbeauty.app.BuildConfig
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.LibraryScanState
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.data.lyrics.LyricsLine
import elovaire.music.droidbeauty.app.data.lyrics.LyricsPayload
import elovaire.music.droidbeauty.app.data.lyrics.toEmbeddedLyricsText
import elovaire.music.droidbeauty.app.data.lyrics.toLyricsIdentity
import elovaire.music.droidbeauty.app.data.artist.ArtistBackdropState
import elovaire.music.droidbeauty.app.data.artist.ArtistImageReader
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.data.playback.EqualizerDspConfig
import elovaire.music.droidbeauty.app.data.playback.EqualizerDspModel
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.playback.PlaybackNowPlayingState
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressState
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressConsumer
import elovaire.music.droidbeauty.app.data.playback.PlaybackQueueState
import elovaire.music.droidbeauty.app.data.playback.PlaybackTransportState
import elovaire.music.droidbeauty.app.data.playback.PlaybackRepeatMode
import elovaire.music.droidbeauty.app.data.playback.PlaybackUiState
import elovaire.music.droidbeauty.app.data.playback.PlaybackVolumeState
import elovaire.music.droidbeauty.app.data.playback.RecentPlaybackState
import elovaire.music.droidbeauty.app.data.playback.SleepTimerOption
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.search.NormalizedSearchQuery
import elovaire.music.droidbeauty.app.domain.search.searchAlbumsForPicker
import elovaire.music.droidbeauty.app.domain.search.searchArtistsForPicker
import elovaire.music.droidbeauty.app.domain.search.searchPlaylists
import elovaire.music.droidbeauty.app.domain.search.searchSongsForPicker
import elovaire.music.droidbeauty.app.ui.components.SmallArtworkPlaceholderIconSize
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.ArtworkImageContent
import elovaire.music.droidbeauty.app.ui.components.invalidateArtworkCaches
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkBitmap
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkGradient
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkPaletteAccent
import elovaire.music.droidbeauty.app.ui.interaction.CompactBarGestureActions
import elovaire.music.droidbeauty.app.ui.interaction.compactBarGestures
import elovaire.music.droidbeauty.app.ui.interaction.consumePointersWithoutSemantics
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.elovairePillActionMotion
import elovaire.music.droidbeauty.app.ui.interaction.elovairePressScale
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedContent
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedVisibility
import elovaire.music.droidbeauty.app.ui.motion.ElovaireCrossfade
import elovaire.music.droidbeauty.app.ui.motion.LocalMotionRuntime
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions
import elovaire.music.droidbeauty.app.ui.motion.MotionVisibilityHost
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.performance.PerformanceState
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.crossfadeToggleAccessibilityLabel
import elovaire.music.droidbeauty.app.ui.i18n.builtInSmartPlaylistTitle
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.ui.i18n.songFavoriteAccessibilityLabel
import elovaire.music.droidbeauty.app.ui.i18n.editLyricsAccessibilityLabel
import elovaire.music.droidbeauty.app.ui.i18n.localizedArtistName
import elovaire.music.droidbeauty.app.ui.i18n.localizedAlbumTitle
import elovaire.music.droidbeauty.app.ui.i18n.localizedAudioFormat
import elovaire.music.droidbeauty.app.ui.i18n.localizedLyricsSaveError
import elovaire.music.droidbeauty.app.ui.i18n.playbackNavigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.closeQueueAccessibilityLabel
import elovaire.music.droidbeauty.app.ui.i18n.lyricsAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.mediaOptionsAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.playerControlAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.MiscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.SettingsLanguageCopy
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.discLabel
import elovaire.music.droidbeauty.app.ui.i18n.availableReleasesLabel
import elovaire.music.droidbeauty.app.ui.i18n.artistTopTracksSubtitle
import elovaire.music.droidbeauty.app.ui.i18n.formatCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.homeCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedAllSongsSource
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookChapterLabel
import elovaire.music.droidbeauty.app.ui.i18n.miscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.playLabel
import elovaire.music.droidbeauty.app.ui.i18n.pauseLabel
import elovaire.music.droidbeauty.app.ui.i18n.playingFromText
import elovaire.music.droidbeauty.app.ui.i18n.queueTitle
import elovaire.music.droidbeauty.app.ui.i18n.randomOrderLabel
import elovaire.music.droidbeauty.app.ui.i18n.repeatModeLabel
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.searchCopy
import elovaire.music.droidbeauty.app.ui.i18n.searchSortModeLabel
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.sleepTimerCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.displayLabel
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorScreen
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorViewModel
import elovaire.music.droidbeauty.app.ui.screens.LocalPlayerHazeState
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import elovaire.music.droidbeauty.app.ui.theme.AboutCardButtonAccent
import elovaire.music.droidbeauty.app.ui.theme.DestructiveRed
import elovaire.music.droidbeauty.app.ui.theme.elovaireResolvedColorScheme
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
import elovaire.music.droidbeauty.app.ui.theme.LocalTextScale
import elovaire.music.droidbeauty.app.ui.theme.rememberElovaireOverscrollFactory
import elovaire.music.droidbeauty.app.ui.theme.InkText
import elovaire.music.droidbeauty.app.ui.theme.RoseAccent
import elovaire.music.droidbeauty.app.ui.theme.ToggleEnabledGreen
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull



@Composable
internal fun NowPlayingScreen(
    playbackManager: NowPlayingPlayback,
    audiobookChapterReader: AudiobookChapterReader,
    isPlayerVisible: Boolean,
    playerUiState: PlayerUiState,
    enrichedSongsById: Map<Long, Song>,
    audiobookSettings: AudiobookSettings,
    isFavorite: Boolean,
    playlists: List<Playlist>,
    lyricsUiState: LyricsUiState,
    lyricsEditorUiState: LyricsEditorUiState,
    activeLyricsLineIndex: State<Int>,
    onLyricsVisibilityChanged: (Boolean) -> Unit,
    onSaveLyrics: (String) -> Unit,
    onClearLyricsEditorError: () -> Unit,
    onBack: () -> Unit,
    onOpenCurrentAlbum: (Long) -> Unit,
    onTogglePlayback: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onAddCurrentSongToPlaylist: (Long, Song) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    onQueueItemSelected: (Int) -> Unit,
    onQueueItemRemoved: (Int) -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleCrossfade: () -> Unit,
    onSleepTimerSelected: (SleepTimerOption) -> Unit,
    onVolumeChanged: (Float) -> Unit,
    transitionSnapshot: NowPlayingTransitionSnapshot?,
    presentationGeneration: Long = 0L,
    tabletopHinge: androidx.compose.ui.geometry.Rect? = null,
    bookHinge: androidx.compose.ui.geometry.Rect? = null,
    bookHingeSeparating: Boolean = true,
    windowLayoutReady: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val liveCurrentSong = playerUiState.currentSong
    var playerHasRenderedSong by rememberSaveable { mutableStateOf(liveCurrentSong != null) }
    var playerContainerBoundsInWindow by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var containerOrigin by remember { mutableStateOf(Offset.Zero) }
    val containerModifier = modifier.fillMaxSize().onGloballyPositioned {
        playerContainerBoundsInWindow = it.boundsInWindow()
        containerOrigin = it.localToRoot(Offset.Zero)
    }
    // Keep the dock visible until the route collects its first track.
    if (liveCurrentSong == null && !playerHasRenderedSong) {
        Spacer(containerModifier)
        BackHandler(enabled = isPlayerVisible, onBack = onBack)
        return
    }
    val currentSongChapters = if (isPlayerVisible && liveCurrentSong?.mediaKind == AudioMediaKind.Audiobook) {
        produceState(
            initialValue = emptyList<AudiobookChapter>(),
            key1 = audiobookChapterReader,
            key2 = Triple(liveCurrentSong.uri, liveCurrentSong.durationMs, liveCurrentSong.dateModifiedSeconds),
        ) {
            value = audiobookChapterReader.chapters(liveCurrentSong)
        }.value
    } else {
        emptyList()
    }
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val liveDisplaySong = liveCurrentSong?.let { enrichedSongsById[it.id] ?: it }
    val playerHazeState = rememberHazeState()
    val playerBackdropHazeState = rememberHazeState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val queueGapPx = with(density) { ElovaireSpacing.itemGap.toPx() }
    var playerDismissTriggered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(liveCurrentSong?.id) {
        if (liveCurrentSong == null) {
            if (playerHasRenderedSong && !playerDismissTriggered) {
                playerDismissTriggered = true
                onBack()
            }
        } else {
            playerHasRenderedSong = true
            playerDismissTriggered = false
        }
    }
    val baseSurface = MaterialTheme.colorScheme.background
    // Match the cover request so the backdrop and moving artwork share its decode.
    val playerArtworkSizePx = 1024
    val artwork = key(liveCurrentSong?.artUri) {
        rememberArtworkBitmap(liveCurrentSong?.artUri, size = playerArtworkSizePx)
    }
    // Validate the source once on entry. The dock geometry belongs to the presentation,
    // while the pixels always belong to the live track.
    val activeTransitionSnapshot = remember(transitionSnapshot, liveCurrentSong != null) {
        transitionSnapshot?.takeIf {
            it.songId == liveCurrentSong?.id &&
                it.barBounds.isValidTransitionBounds && it.artworkBounds.isValidTransitionBounds
        }
    }
    val transitionProgress = remember(activeTransitionSnapshot != null) {
        Animatable(if (activeTransitionSnapshot != null) 0f else 1f).apply { updateBounds(0f, 1f) }
    }
    var transitionState by remember(activeTransitionSnapshot != null) {
        mutableStateOf(
            if (activeTransitionSnapshot != null) {
                PlayerOverlayTransitionState.Expanding
            } else {
                PlayerOverlayTransitionState.Expanded
            },
        )
    }
    val expandSettleAnimationSpec = motionSpecs.tween<Float>(
        durationMillis = MotionDuration.ScreenSlide,
        easing = MotionEasing.RefinedDecelerate,
    )
    val collapseSettleAnimationSpec = motionSpecs.tween<Float>(
        durationMillis = MotionDuration.Spacious,
        easing = FastOutSlowInEasing,
    )
    var interactiveTransitionProgress by remember { mutableStateOf<Float?>(null) }
    var dismissAnimationRunning by remember { mutableStateOf(false) }
    var dismissalJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var observedHidden by remember { mutableStateOf(!isPlayerVisible) }
    var visiblePresentationGeneration by remember { mutableLongStateOf(presentationGeneration) }
    var artworkSwipePushTarget by remember(liveCurrentSong?.id) { mutableFloatStateOf(0f) }
    val artworkSwipePushProgress by animateFloatAsState(
        targetValue = artworkSwipePushTarget,
        animationSpec = motionSpecs.tween(
            durationMillis = if (artworkSwipePushTarget > 0f) 80 else 220,
            easing = if (artworkSwipePushTarget > 0f) LinearOutSlowInEasing else MotionEasing.RefinedDecelerate,
        ),
        label = "artwork_swipe_push_progress",
    )
    fun presentationProgress() = interactiveTransitionProgress ?: transitionProgress.value
    val transitionInFlight = transitionState != PlayerOverlayTransitionState.Expanded || dismissAnimationRunning
    val contentColor = MaterialTheme.colorScheme.onBackground
    val secondaryContentColor = contentColor.copy(alpha = 0.84f)
    if (isPlayerVisible) {
        RootSystemBarEffect(
            darkTheme = baseSurface.luminance() < 0.5f,
            showPlayerOverlay = true,
            playerBackdropColor = baseSurface,
        )
    }
    val supportsArtworkBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Older Android versions cannot blur a Compose layer. Use the sampled palette
    // there, and avoid a second artwork request on devices with RenderEffect.
    val tintColor by animateColorAsState(
        targetValue = if (supportsArtworkBlur) baseSurface else rememberArtworkGradient(liveCurrentSong?.artUri).value.first(),
        animationSpec = motionSpecs.tween(MotionDuration.Spacious, easing = MotionEasing.RefinedDecelerate),
        label = "player_tint_color",
    )
    val currentSong = liveCurrentSong
    val displaySong = liveDisplaySong
    val language = LocalAppLanguage.current
    val playbackNavigation = remember(language) { playbackNavigationAccessibilityCopy(language) }
    val playingFromText = remember(language, playerUiState.sourceLabel, playerUiState.sourcePlaylistId, currentSong?.album, currentSong?.id) {
        val source = playerUiState.sourceLabel
            ?.takeIf { it.isNotBlank() }
            ?: currentSong?.album?.takeIf { it.isNotBlank() }?.let { localizedAlbumTitle(it, language) }
            ?: localizedAllSongsSource(language)
        val localizedSource = elovaire.music.droidbeauty.app.ui.i18n.localizedPlaybackSource(source, currentSong?.album, playerUiState.sourcePlaylistId, language)
        playingFromText(elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(localizedSource, currentSong?.id, language), language)
    }
    var showLyricsSheet by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    val lyricsStateHolder = rememberSaveableStateHolder()
    var playerBoundsInWindow by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var artworkTopInWindow by remember { mutableFloatStateOf(-1f) }
    var upperContentBottomInWindow by remember { mutableFloatStateOf(-1f) }
    var metadataHeightPx by remember { mutableFloatStateOf(0f) }
    var queueSummaryHeightPx by remember { mutableFloatStateOf(0f) }
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val singleFoldPane = narrowSeparatingFoldPane(
        bounds = if (bookHingeSeparating && bookHinge != null) playerContainerBoundsInWindow else null,
        hinge = bookHinge,
        separating = bookHingeSeparating,
        minimumPaneWidthPx = with(density) { 300.dp.toPx() },
        isRtl = isRtl,
    )
    // Use the same offset as placement. The inner coordinates still describe the
    // previous frame when a separating hinge first moves the player into a pane.
    val playerOrigin = containerOrigin + Offset(singleFoldPane?.first ?: 0f, 0f)
    val bookPaneWidths = remember(bookHinge, bookHingeSeparating, tabletopHinge, density, isRtl) {
        derivedStateOf {
            bookHinge?.takeIf { bookHingeSeparating }?.let { hinge ->
                val bounds = playerBoundsInWindow
                if (bounds != null &&
                    hinge.top < bounds.bottom && hinge.bottom > bounds.top &&
                    hinge.left - bounds.left >= with(density) { 300.dp.toPx() } &&
                    bounds.right - hinge.right >= with(density) { 300.dp.toPx() }
                ) {
                    val left = with(density) { (hinge.left - bounds.left).toDp() }
                    val right = with(density) { (bounds.right - hinge.right).toDp() }
                    if (isRtl) right to left else left to right
                } else null
            } ?: playerBoundsInWindow?.takeIf { bounds ->
                (bookHinge == null || !bookHingeSeparating) && tabletopHinge == null &&
                    bounds.width >= with(density) { 840.dp.toPx() } &&
                    bounds.height >= with(density) { 600.dp.toPx() }
            }?.let { bounds ->
                val paneWidth = with(density) { (bounds.width / 2f).toDp() }
                paneWidth to paneWidth
            }
        }
    }.value
    var bookQueueInitialized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(bookPaneWidths != null, windowLayoutReady) {
        if (windowLayoutReady && bookPaneWidths != null && !bookQueueInitialized) {
            if (!showLyricsSheet) showQueueSheet = true
            bookQueueInitialized = true
        }
    }
    val compactQueueLayout = showQueueSheet && bookPaneWidths == null
    val activeTabletopHinge = tabletopHinge?.takeIf { hinge ->
        val bounds = playerBoundsInWindow
        bounds != null && !showLyricsSheet &&
            hinge.left < bounds.right && hinge.right > bounds.left &&
            hinge.top - bounds.top >= with(density) { 160.dp.toPx() } &&
            bounds.bottom - hinge.bottom >= with(density) { 300.dp.toPx() }
    }
    var queueTimingBottomInRootPx by remember(currentSong?.id) { mutableFloatStateOf(0f) }
    var queueRegionBottomInRootPx by remember(currentSong?.id) { mutableFloatStateOf(0f) }
    var queueSurfaceTopInRootPx by remember(currentSong?.id) { mutableFloatStateOf(0f) }
    val queueStartInRootPx = maxOf(
        queueTimingBottomInRootPx + queueGapPx,
        activeTabletopHinge?.let { hinge ->
            queueSurfaceTopInRootPx + hinge.bottom - (playerBoundsInWindow?.top ?: hinge.bottom)
        } ?: 0f,
    )
    var queueGeometryReady by remember(currentSong?.id) { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember(currentSong?.id) { mutableStateOf(false) }
    var showSleepTimerDialog by rememberSaveable { mutableStateOf(false) }
    var queueNotice by remember(showQueueSheet, currentSong?.id) { mutableStateOf<QueueNotice?>(null) }
    var queueStatusVersion by remember(currentSong?.id) { mutableLongStateOf(0L) }
    LaunchedEffect(showLyricsSheet, isPlayerVisible) {
        onLyricsVisibilityChanged(showLyricsSheet && isPlayerVisible)
    }
    DisposableEffect(Unit) {
        onDispose { onLyricsVisibilityChanged(false) }
    }
    LaunchedEffect(queueStatusVersion) {
        if (queueNotice != null) {
            delay(2000L)
            queueNotice = null
        }
    }
    DisposableEffect(currentSong?.id) {
        onDispose {
            playbackManager.cancelScrub()
        }
    }

    suspend fun settlePlayerTransition(
        targetValue: Float,
        animationSpec: AnimationSpec<Float>,
        targetState: PlayerOverlayTransitionState,
        initialVelocity: Float = 0f,
    ) {
        val dragProgress = interactiveTransitionProgress
        val startValue = dragProgress ?: transitionProgress.value
        transitionState = if (targetValue >= startValue) {
            PlayerOverlayTransitionState.Expanding
        } else {
            PlayerOverlayTransitionState.Collapsing
        }
        if (dragProgress != null) {
            transitionProgress.snapTo(dragProgress)
            interactiveTransitionProgress = null
        }
        transitionProgress.animateTo(
            targetValue = targetValue,
            animationSpec = animationSpec,
            initialVelocity = initialVelocity,
        )
        transitionState = targetState
    }

    val reopening = isPlayerVisible && (observedHidden || visiblePresentationGeneration != presentationGeneration)
    LaunchedEffect(isPlayerVisible, presentationGeneration, currentSong != null, activeTransitionSnapshot != null) {
        if (!isPlayerVisible) {
            observedHidden = true
            dismissalJob?.cancel()
            dismissalJob = null
            return@LaunchedEffect
        }
        if (reopening) {
            observedHidden = false
            visiblePresentationGeneration = presentationGeneration
            dismissalJob?.cancel()
            dismissalJob = null
            dismissAnimationRunning = false
            if (transitionState == PlayerOverlayTransitionState.Collapsing ||
                transitionState == PlayerOverlayTransitionState.Compact
            ) {
                transitionState = if (activeTransitionSnapshot != null) {
                    PlayerOverlayTransitionState.Expanding
                } else {
                    PlayerOverlayTransitionState.Expanded
                }
            }
        }
        if (currentSong == null || dismissAnimationRunning || transitionState == PlayerOverlayTransitionState.Collapsing) {
            return@LaunchedEffect
        }
        if (activeTransitionSnapshot != null && (interactiveTransitionProgress != null || transitionProgress.value < 1f)) {
            settlePlayerTransition(
                targetValue = 1f,
                animationSpec = expandSettleAnimationSpec,
                targetState = PlayerOverlayTransitionState.Expanded,
            )
        } else if (activeTransitionSnapshot != null && transitionState == PlayerOverlayTransitionState.Expanding) {
            transitionState = PlayerOverlayTransitionState.Expanded
        } else if (activeTransitionSnapshot == null) {
            if (interactiveTransitionProgress != null || transitionProgress.value != 1f) {
                interactiveTransitionProgress = null
                transitionProgress.stop()
                transitionProgress.snapTo(1f)
            }
            transitionState = PlayerOverlayTransitionState.Expanded
        }
    }

    fun dismissNowPlaying(initialVelocity: Float = 0f, afterDismiss: (() -> Unit)? = null) {
        if (!dismissAnimationRunning && transitionState != PlayerOverlayTransitionState.Compact) {
            dismissAnimationRunning = true
            if (activeTransitionSnapshot == null) {
                if (afterDismiss != null) {
                    afterDismiss()
                } else {
                    onBack()
                }
            } else {
                dismissalJob = scope.launch {
                    settlePlayerTransition(
                        targetValue = 0f,
                        animationSpec = if (interactiveTransitionProgress != null) motionSpecs.spring() else collapseSettleAnimationSpec,
                        targetState = PlayerOverlayTransitionState.Compact,
                        initialVelocity = initialVelocity.coerceAtMost(0f),
                    )
                    if (afterDismiss != null) {
                        afterDismiss()
                    } else {
                        onBack()
                    }
                }
            }
        }
    }

    // Give the surface its first frame at the dock before measuring the hidden player.
    // Keep the measured artwork endpoint while the surface finishes collapsing.
    val contentStart = 0.22f
    val controlsStart = 0.39f
    var contentReady by remember { mutableStateOf(false) }
    if (activeTransitionSnapshot != null) {
        LaunchedEffect(transitionProgress) { withFrameNanos { contentReady = true } }
    }
    val contentFadedOut by remember(transitionProgress) {
        derivedStateOf { dismissAnimationRunning && transitionProgress.value <= contentStart }
    }

    BoxWithConstraints(
        modifier = containerModifier
            .then(if (singleFoldPane != null) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)
            .then(if (singleFoldPane != null) Modifier.layout { measurable, constraints ->
                val paneWidth = singleFoldPane.second.roundToInt().coerceIn(0, constraints.maxWidth)
                val pane = measurable.measure(constraints.copy(minWidth = paneWidth, maxWidth = paneWidth))
                layout(constraints.maxWidth, pane.height) {
                    pane.place(singleFoldPane.first.roundToInt().coerceIn(0, constraints.maxWidth - paneWidth), 0)
                }
            } else Modifier)
            .fillMaxSize()
            .onGloballyPositioned { playerBoundsInWindow = it.boundsInWindow() }
            .clipToBounds()
            .then(
                if (transitionInFlight) {
                    Modifier
                } else {
                    Modifier.hazeSource(playerHazeState, zIndex = -1f)
                },
            ),
    ) {
        val singlePane = bookPaneWidths == null && activeTabletopHinge == null
        // A short split window can be nearly square and still need scrollable controls.
        val shortPlayer = singlePane && maxHeight < 420.dp
        val compactLandscape = shortPlayer || (singlePane && maxHeight < 500.dp && maxWidth > maxHeight * 1.2f)
        BackHandler(enabled = isPlayerVisible && !showLyricsSheet) {
            if (showQueueSheet) {
                showQueueSheet = false
            } else {
                dismissNowPlaying()
            }
        }
        val compactArtworkLayout = compactQueueLayout || compactLandscape
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val textScale = LocalTextScale.current
        var fitControlsToHeight by remember(maxWidth, maxHeight, density.fontScale, textScale, compactQueueLayout, activeTabletopHinge, currentSong?.id) {
            mutableStateOf(false)
        }
        val wideControls = maxWidth >= 640.dp
        // In a short, single-column window, leave the first transport row above the fold.
        val shortColumn = shortPlayer && !wideControls
        val fitPlayerToHeight = shortPlayer || bookPaneWidths != null || fitControlsToHeight
        val fullSurfaceBounds = remember(screenWidthPx, screenHeightPx) {
            androidx.compose.ui.geometry.Rect(
                left = 0f,
                top = 0f,
                right = screenWidthPx,
                bottom = screenHeightPx,
            )
        }
        // The dock records root coordinates, while this surface may occupy only
        // one offset foldable pane. Convert before clipping or interpolating.
        val sourceSurfaceBounds = (activeTransitionSnapshot?.barBounds?.translate(-playerOrigin)
            ?: fullSurfaceBounds).coerceWithin(fullSurfaceBounds)
        val sourceArtworkBounds = activeTransitionSnapshot?.artworkBounds
            ?.translate(-playerOrigin)?.coerceWithin(fullSurfaceBounds)
        // The real artwork slot accounts for insets, RTL, scroll, queue layout and paused scale.
        // Only the moving layer observes this endpoint, never the outer composition.
        var artworkEndpoint by remember(fullSurfaceBounds, playerOrigin) {
            mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
        }
        fun artworkReveal() = ((presentationProgress() - 0.08f) / 0.92f).coerceIn(0f, 1f)
        fun contentReveal() = ((presentationProgress() - contentStart) / (1f - contentStart)).coerceIn(0f, 1f)
        val hidePlayerContent = (showLyricsSheet && bookPaneWidths == null) || (compactLandscape && showQueueSheet)
        fun sectionReveal(start: Float): Float = FastOutSlowInEasing.transform(
            ((presentationProgress() - start) / 0.25f).coerceIn(0f, 1f),
        )
        // The queue, lyrics and chapter popup sample these layers. Keep them through
        // overlay exits, but avoid recording two full-screen sources during a plain transition.
        var backdropUsed by remember { mutableStateOf(false) }
        val needsBackdrop = showQueueSheet || showLyricsSheet || currentSong?.mediaKind == AudioMediaKind.Audiobook
        if (needsBackdrop && !backdropUsed) SideEffect { backdropUsed = true }
        val captureBackdrop = !transitionInFlight || needsBackdrop || backdropUsed
        val backgroundArtworkBitmap = artwork.value
        val backdropWidth = maxWidth
        val backdropHeight = maxHeight
        val useSharedArtworkOverlay =
            activeTransitionSnapshot != null &&
                activeTabletopHinge == null && bookPaneWidths == null &&
                transitionState != PlayerOverlayTransitionState.Expanded &&
                sourceArtworkBounds != null && sourceArtworkBounds.isValidTransitionBounds &&
                backgroundArtworkBitmap != null

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (captureBackdrop) Modifier.hazeSource(playerBackdropHazeState, zIndex = -1f) else Modifier),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(baseSurface.copy(alpha = 0.68f * presentationProgress())) },
            )
            Box(
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val bounds = lerpRect(sourceSurfaceBounds, fullSurfaceBounds, presentationProgress())
                        val child = measurable.measure(Constraints.fixed(bounds.width.roundToInt(), bounds.height.roundToInt()))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            child.place(bounds.left.roundToInt(), bounds.top.roundToInt())
                        }
                    }
                    .testTag("player_transition_surface")
                    .graphicsLayer {
                        clip = true
                        shape = RoundedCornerShape(ElovaireRadii.card * (1f - presentationProgress()))
                    }
                    .background(baseSurface)
                    .drawWithCache {
                        // Keep the title and transport legible even on a white cover.
                        val veil = Brush.verticalGradient(
                            0f to baseSurface.copy(alpha = FrostOpacity),
                            0.12f to baseSurface.copy(alpha = 0.60f),
                            0.28f to baseSurface.copy(alpha = 0.40f),
                            0.48f to baseSurface.copy(alpha = 0.65f),
                            0.68f to baseSurface.copy(alpha = FrostOpacity),
                            1f to baseSurface.copy(alpha = 0.83f),
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(veil)
                        }
                    },
            ) {
                if (supportsArtworkBlur) {
                    // Crossfade the small blurred layer. Never decode a second background.
                    val scale = 4f
                    ElovaireCrossfade(
                        targetState = backgroundArtworkBitmap,
                        modifier = Modifier.align(Alignment.Center)
                            .requiredSize(backdropWidth / scale, backdropHeight / scale)
                            .graphicsLayer {
                                scaleX = 1.08f * scale
                                scaleY = 1.08f * scale
                            }
                            .blur(64.dp / scale),
                        animationSpec = motionSpecs.tween(MotionDuration.Spacious, easing = MotionEasing.SoftOut),
                        label = "player_ambient_artwork",
                    ) { bitmap ->
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize().background(tintColor))
                }
            }
        }
        // The dock takes over on the next placement. Keep just the surface and
        // artwork for that handoff, without rebuilding the hidden controls.
        val returnedToDock = !isPlayerVisible && transitionState == PlayerOverlayTransitionState.Compact
        // Read readiness here so mounting the controls never invalidates the entire route.
        // A new presentation takes precedence over the previous dismissal.
        val mountContent = reopening || (!contentFadedOut && (
            contentReady || LocalMotionRuntime.current.reduceMotion ||
                transitionState != PlayerOverlayTransitionState.Expanding || bookHinge != null || tabletopHinge != null
            ))
        if (mountContent && !returnedToDock) CompositionLocalProvider(LocalPlayerHazeState provides playerBackdropHazeState) {
            val flatSplit = bookPaneWidths != null && (bookHinge == null || !bookHingeSeparating)
            val soloOffset = animateDpAsState(
                targetValue = if (flatSplit && bookQueueInitialized && !showQueueSheet && !showLyricsSheet) {
                    maxWidth / 4
                } else 0.dp,
                animationSpec = if (flatSplit) motionSpecs.tween(MotionDuration.Standard) else snap(),
                label = "solo_player_offset",
            )
            Box(
                modifier = Modifier
                    .then(
                        if (bookPaneWidths != null) {
                            Modifier.align(Alignment.TopStart).fillMaxHeight().width(bookPaneWidths.first)
                                .offset { IntOffset(if (flatSplit) soloOffset.value.roundToPx() else 0, 0) }
                        } else if (activeTabletopHinge != null) {
                            Modifier.align(Alignment.TopCenter).fillMaxHeight().widthIn(max = 600.dp).fillMaxWidth()
                        } else Modifier.fillMaxSize(),
                    )
                    .focusProperties { if (hidePlayerContent) canFocus = false }
                    .then(if (compactLandscape && showQueueSheet) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (captureBackdrop) Modifier.hazeSource(playerBackdropHazeState, zIndex = 0f) else Modifier)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = ElovaireSpacing.screenHorizontalPadding, vertical = if (shortColumn) 0.dp else 14.dp)
                    .graphicsLayer { alpha = if (hidePlayerContent) 0f else contentReveal() },
                verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 14.dp),
            ) {
            if (currentSong == null) {
                Spacer(modifier = Modifier.fillMaxSize())
            } else {

            val controlsScroll = if (shortPlayer) rememberScrollState() else null
            PlayerControlLayout(controlsScroll, wideControls, hidePlayerContent) {
            val centeredInfoWidth = 0.97f
            val nowPlayingTitleTopGap = ElovaireSpacing.nowPlayingTitleTopGap
            val nowPlayingTitleBottomGap = ElovaireSpacing.nowPlayingTitleBottomGap
            val transportShowsPause = remember(currentSong.id, playerUiState.transportShowsPause) {
                playerUiState.transportShowsPause
            }
            val queueControlsAlpha by animateFloatAsState(
                targetValue = if (compactQueueLayout) 0f else 1f,
                animationSpec = motionSpecs.tween(MotionDuration.Micro),
                label = "queue_controls_alpha",
            )
            val queueProgressTransition by animateFloatAsState(
                targetValue = if (compactQueueLayout) 1f else 0f,
                animationSpec = motionSpecs.tween(MotionDuration.Medium, easing = MotionEasing.SoftOut),
                label = "queue_progress_transition",
            )
            val animatedArtworkCornerRadius by animateDpAsState(
                targetValue = if (compactQueueLayout) ElovaireRadii.artwork else ElovaireRadii.card,
                animationSpec = motionSpecs.tween(MotionDuration.Medium, easing = MotionEasing.SoftOut),
                label = "queue_artwork_corner_radius",
            )
            fun Modifier.nowPlayingDismissGesture(): Modifier = pointerInput(transitionProgress, presentationGeneration, motionSpecs) {
                var dragDistance = 0f
                var beganDismissDrag = false
                var upwardPushDistance = 0f
                var trackedDistance = 0f
                val velocityTracker = VelocityTracker()
                val dismissDistance = with(density) { 320.dp.toPx() }
                val pushDistance = with(density) { 132.dp.toPx() }
                detectVerticalDragGestures(
                    onDragStart = {
                        beganDismissDrag = false
                        dragDistance = 0f
                        trackedDistance = 0f
                        velocityTracker.resetTracking()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        if (dismissAnimationRunning) return@detectVerticalDragGestures
                        trackedDistance += dragAmount
                        velocityTracker.addPosition(change.uptimeMillis, Offset(0f, trackedDistance))
                        if (dragAmount < 0f && !beganDismissDrag) {
                            change.consume()
                            upwardPushDistance = (upwardPushDistance - dragAmount).coerceIn(0f, pushDistance)
                            artworkSwipePushTarget = (upwardPushDistance / pushDistance).coerceIn(0f, 1f)
                            return@detectVerticalDragGestures
                        }
                        if (dragAmount <= 0f && !beganDismissDrag) return@detectVerticalDragGestures
                        change.consume()
                        upwardPushDistance = 0f
                        artworkSwipePushTarget = 0f
                        if (!beganDismissDrag) {
                            beganDismissDrag = true
                            dragDistance = (1f - presentationProgress()) * dismissDistance
                            scope.launch { transitionProgress.stop() }
                        }
                        dragDistance = (dragDistance + dragAmount).coerceAtLeast(0f)
                        if (dragDistance <= 0f) {
                            interactiveTransitionProgress = 1f
                            transitionState = PlayerOverlayTransitionState.Expanded
                            return@detectVerticalDragGestures
                        }
                        transitionState = PlayerOverlayTransitionState.Dragging
                        interactiveTransitionProgress =
                            (1f - (dragDistance / dismissDistance)).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        if (dismissAnimationRunning) return@detectVerticalDragGestures
                        val progress = interactiveTransitionProgress ?: 1f
                        val velocity = velocityTracker.calculateVelocity().y.coerceIn(
                            -viewConfiguration.maximumFlingVelocity,
                            viewConfiguration.maximumFlingVelocity,
                        )
                        val wasDismissDrag = dragDistance > 0f
                        dragDistance = 0f
                        upwardPushDistance = 0f
                        artworkSwipePushTarget = 0f
                        val dismiss = wasDismissDrag && when {
                            velocity >= viewConfiguration.minimumFlingVelocity -> true
                            velocity <= -viewConfiguration.minimumFlingVelocity -> false
                            else -> progress < 0.6f
                        }
                        if (!beganDismissDrag) return@detectVerticalDragGestures
                        if (dismiss) {
                            dismissNowPlaying(initialVelocity = -velocity / dismissDistance)
                        } else {
                            scope.launch {
                                settlePlayerTransition(
                                    targetValue = 1f,
                                    animationSpec = if (wasDismissDrag) motionSpecs.spring() else expandSettleAnimationSpec,
                                    targetState = PlayerOverlayTransitionState.Expanded,
                                    initialVelocity = (-velocity / dismissDistance).coerceAtLeast(0f),
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        if (dismissAnimationRunning) return@detectVerticalDragGestures
                        dragDistance = 0f
                        upwardPushDistance = 0f
                        artworkSwipePushTarget = 0f
                        if (!beganDismissDrag) return@detectVerticalDragGestures
                        scope.launch {
                            settlePlayerTransition(
                                targetValue = 1f,
                                animationSpec = expandSettleAnimationSpec,
                                targetState = PlayerOverlayTransitionState.Expanded,
                            )
                        }
                    },
                )
            }
            val playerSwipePushModifier = Modifier.graphicsLayer {
                translationY = with(density) { 22.dp.toPx() } * artworkSwipePushProgress
                scaleX = 1f - (0.012f * artworkSwipePushProgress)
                scaleY = 1f - (0.012f * artworkSwipePushProgress)
                alpha = 1f - (0.1f * artworkSwipePushProgress)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fitPlayerToHeight && !shortPlayer) Modifier.weight(1f, fill = false) else Modifier),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else 12.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compactLandscape) 34.dp else 44.dp),
                    ) {
                        HeaderIconButton(
                            iconResId = R.drawable.ic_lucide_chevron_down,
                            contentDescription = playerControlAccessibilityCopy(language).minimize,
                            showBackground = false,
                            tint = contentColor,
                            onClick = { dismissNowPlaying() },
                            modifier = Modifier.align(Alignment.CenterStart),
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 48.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_circle_play),
                                contentDescription = null,
                                tint = secondaryContentColor,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = playingFromText,
                                style = MaterialTheme.typography.labelLarge,
                                color = secondaryContentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (compactQueueLayout || showSleepTimerDialog || (controlsScroll != null && controlsScroll.maxValue > 0)) {
                                    Modifier
                                } else {
                                    Modifier.nowPlayingDismissGesture()
                                },
                            ),
                    ) {
                        val artworkContainerWidth = maxWidth
                        val landscape = maxWidth > maxHeight * 1.15f
                        val defaultArtworkWidth = if (fitPlayerToHeight) {
                            (minOf(maxWidth, maxHeight) - 10.dp).coerceAtLeast(0.dp)
                        } else if (landscape) {
                            minOf(maxWidth, maxHeight * 0.34f).coerceAtLeast(120.dp) - 10.dp
                        } else {
                            maxWidth - 10.dp
                        }
                        val availableArtworkHeight = activeTabletopHinge?.let { hinge ->
                            if (artworkTopInWindow >= 0f) {
                                with(density) {
                                    (hinge.top - artworkTopInWindow -
                                        (if (showQueueSheet) queueSummaryHeightPx else metadataHeightPx) - 14.dp.toPx())
                                        .coerceAtLeast(0f).toDp()
                                }
                            } else null
                        }
                        val heightBoundedArtworkWidth = availableArtworkHeight?.let { minOf(defaultArtworkWidth, it) }
                            ?: defaultArtworkWidth
                        val heightConstrainedSinglePane = singleFoldPane != null ||
                            (bookPaneWidths == null && screenWidthPx >= with(density) { 600.dp.toPx() })
                        val expandedArtworkWidth = if (heightConstrainedSinglePane) {
                            minOf(
                                heightBoundedArtworkWidth,
                                with(density) { (playerBoundsInWindow?.height ?: playerContainerBoundsInWindow?.height ?: 0f).toDp() } * 0.42f,
                            )
                        } else heightBoundedArtworkWidth
                        val defaultCompactArtworkWidth = (maxWidth * 0.28f).coerceIn(72.dp, 104.dp)
                        val compactArtworkWidth = minOf(
                            availableArtworkHeight?.let { minOf(defaultCompactArtworkWidth, it) }
                                ?: defaultCompactArtworkWidth,
                            expandedArtworkWidth,
                        )
                        val animatedArtworkWidth by animateDpAsState(
                            targetValue = when {
                                shortColumn -> (48.dp * density.fontScale.coerceAtLeast(1f)).coerceAtMost(90.dp)
                                compactLandscape -> if (compactQueueLayout) 70.dp else 90.dp
                                compactQueueLayout -> compactArtworkWidth
                                else -> expandedArtworkWidth
                            },
                            animationSpec = if (activeTabletopHinge != null) snap() else motionSpecs.tween(MotionDuration.Medium, easing = MotionEasing.SoftOut),
                            label = "queue_artwork_width",
                        )
                        val pausedArtworkInset by animateDpAsState(
                            targetValue = if (playerUiState.isPlaying || compactArtworkLayout) 0.dp else 10.dp,
                            animationSpec = motionSpecs.tween(MotionDuration.Spacious, easing = MotionEasing.RefinedDecelerate),
                            label = "paused_artwork_inset",
                        )
                        val compactContentStart = (if (compactLandscape) animatedArtworkWidth else compactArtworkWidth) + ElovaireSpacing.moduleInset
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (activeTabletopHinge != null) Modifier.onGloballyPositioned { artworkTopInWindow = it.boundsInWindow().top } else Modifier)
                                    .height(animatedArtworkWidth),
                            ) {
                                AnimatedContent(
                                    targetState = currentSong.id,
                                    transitionSpec = { motionTransitions.quickContentSwapTransform() },
                                    label = "player_artwork_content",
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .offset {
                                            IntOffset(
                                                x = ((artworkContainerWidth - animatedArtworkWidth).toPx() *
                                                    (if (compactLandscape) 0f else 1f - queueProgressTransition) / 2f).roundToInt(),
                                                y = 0,
                                            )
                                        }
                                        .testTag("player_queue_artwork")
                                        .then(
                                            if (activeTransitionSnapshot == null) Modifier else Modifier
                                                .onGloballyPositioned { slot ->
                                                    val origin = slot.localToRoot(Offset.Zero) - playerOrigin
                                                    val inset = with(density) { pausedArtworkInset.toPx() } / 2f
                                                    val side = slot.size.width.toFloat()
                                                    artworkEndpoint = androidx.compose.ui.geometry.Rect(
                                                        origin.x + inset, origin.y + inset,
                                                        origin.x + side - inset, origin.y + side - inset,
                                                    ).takeIf { it.isValidTransitionBounds }
                                                }
                                                .graphicsLayer { alpha = if (useSharedArtworkOverlay) 0f else 1f },
                                        ),
                                ) { songId ->
                                    val animatedSong = playerUiState.queue.firstOrNull { it.id == songId } ?: currentSong
                                    // The outgoing track keeps its own cover while the live track shares the backdrop request.
                                    val cover = if (animatedSong.artUri == currentSong.artUri) {
                                        artwork
                                    } else {
                                        rememberArtworkBitmap(animatedSong.artUri, playerArtworkSizePx)
                                    }
                                    ArtworkImageContent(
                                        artworkBitmap = cover.value,
                                        uri = animatedSong.artUri,
                                        title = elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(animatedSong.title, animatedSong.id, language),
                                        placeholderIconResId = if (animatedSong.mediaKind == AudioMediaKind.Audiobook) {
                                            R.drawable.ic_lucide_book_headphones
                                        } else {
                                            R.drawable.ic_lucide_music
                                        },
                                        modifier = Modifier
                                            .width(animatedArtworkWidth)
                                            .aspectRatio(1f)
                                            .align(Alignment.Center)
                                            .graphicsLayer {
                                                val artworkWidthPx = size.width
                                                val insetPx = pausedArtworkInset.toPx()
                                                val scale = if (artworkWidthPx > 0f) {
                                                    ((artworkWidthPx - insetPx) / artworkWidthPx).coerceAtLeast(0f)
                                                } else {
                                                    1f
                                                }
                                                scaleX = scale
                                                scaleY = scale
                                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                                            }
                                        .shadow(
                                            elevation = if (compactArtworkLayout) 4.dp else 12.dp,
                                            shape = RoundedCornerShape(animatedArtworkCornerRadius),
                                            clip = false,
                                        ),
                                        cornerRadius = animatedArtworkCornerRadius,
                                        requestedSizePx = playerArtworkSizePx,
                                    )
                                }
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = compactArtworkLayout,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .graphicsLayer {
                                            // Reveal metadata only when the cover clears its leading edge.
                                            alpha = if (compactLandscape) 1f else
                                                ((queueProgressTransition - 0.84f) / 0.16f).coerceIn(0f, 1f)
                                        }
                                        .padding(start = compactContentStart, end = if (compactLandscape && !compactQueueLayout) 58.dp else 2.dp)
                                        .then(if (compactLandscape && !compactQueueLayout) {
                                            Modifier.elovaireClickable {
                                                currentSong.takeIf { it.albumId != 0L }?.albumId?.let { albumId ->
                                                    dismissNowPlaying { onOpenCurrentAlbum(albumId) }
                                                }
                                            }
                                        } else Modifier),
                                    enter = fadeIn(animationSpec = motionSpecs.fadeIn()) +
                                        slideInVertically(
                                            animationSpec = motionSpecs.tween(
                                                durationMillis = MotionDuration.Standard,
                                                easing = MotionEasing.SoftOut,
                                            ),
                                            initialOffsetY = { it / 5 },
                                        ),
                                    exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            ExplicitTitleText(
                                                title = elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(currentSong.title, currentSong.id, language),
                                                isExplicit = currentSong.isExplicit,
                                                style = if (shortColumn) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                                color = contentColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Clip,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .basicMarquee(
                                                        iterations = Int.MAX_VALUE,
                                                        animationMode = MarqueeAnimationMode.Immediately,
                                                        repeatDelayMillis = 2500,
                                                        initialDelayMillis = 2500,
                                                        velocity = 24.dp,
                                                    ),
                                            )
                                        }
                                        Text(
                                            text = localizedArtistName(currentSong.artist, LocalAppLanguage.current),
                                            style = if (shortColumn) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                                            color = secondaryContentColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .basicMarquee(
                                                    iterations = Int.MAX_VALUE,
                                                    animationMode = MarqueeAnimationMode.Immediately,
                                                    repeatDelayMillis = 2500,
                                                    initialDelayMillis = 2500,
                                                    velocity = 24.dp,
                                                ),
                                        )
                                    }
                                }
                                if (compactLandscape && !compactQueueLayout) {
                                    Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                                        FavoriteButton(
                                            isFavorite = isFavorite,
                                            tint = contentColor,
                                            onClick = { onToggleFavorite(currentSong.id) },
                                        )
                                    }
                                }
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = compactQueueLayout,
                                enter = fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Fast, delayMillis = 80)) +
                                    expandVertically(
                                        expandFrom = Alignment.Top,
                                        animationSpec = motionSpecs.tween(MotionDuration.Medium),
                                    ),
                                exit = fadeOut(animationSpec = motionSpecs.fadeOut()) +
                                    shrinkVertically(
                                        shrinkTowards = Alignment.Top,
                                        animationSpec = motionSpecs.tween(MotionDuration.Medium),
                                    ),
                            ) {
                                NowPlayingProgressSummary(
                                    playbackManager = playbackManager,
                                    currentSongId = currentSong.id,
                                    songTitle = displaySong?.title ?: currentSong.title,
                                    chapters = currentSongChapters,
                                    audiobookMode = currentSong.mediaKind == AudioMediaKind.Audiobook,
                                    freezeUpdates = transitionInFlight,
                                    format = displaySong?.audioFormat ?: currentSong.audioFormat,
                                    quality = displaySong?.audioQuality ?: currentSong.audioQuality,
                                    contentColor = contentColor,
                                    secondaryContentColor = secondaryContentColor,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("queue_progress_summary")
                                        .padding(top = 4.dp)
                                        .onGloballyPositioned { coordinates ->
                                            if (activeTabletopHinge != null) {
                                                queueSummaryHeightPx = coordinates.size.height.toFloat()
                                            }
                                            queueTimingBottomInRootPx = coordinates.boundsInRoot().bottom
                                            if (
                                                !queueGeometryReady &&
                                                queueRegionBottomInRootPx > queueTimingBottomInRootPx + queueGapPx
                                            ) {
                                                queueGeometryReady = true
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }

            // In portrait the weighted controls absorb the space until the title mounts.
            // Keep the first layout complete when a hinge or height constraint needs it.
            val deferMetadata = singlePane && !fitPlayerToHeight && !compactLandscape &&
                !reopening && deferPlayerControl(
                    expanding = transitionState == PlayerOverlayTransitionState.Expanding,
                    progress = transitionProgress,
                    threshold = 0.08f,
                )
            if (!compactLandscape && !deferMetadata) Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("player_primary_metadata")
                    .then(if (activeTabletopHinge != null) Modifier.onGloballyPositioned {
                        upperContentBottomInWindow = it.boundsInWindow().bottom
                        metadataHeightPx = it.size.height.toFloat()
                    } else Modifier)
                    .padding(top = nowPlayingTitleTopGap, bottom = nowPlayingTitleBottomGap),
                contentAlignment = Alignment.Center,
            ) {
                val metadataClickInteractionSource = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth(centeredInfoWidth)
                        .align(Alignment.Center)
                        .then(playerSwipePushModifier)
                        .graphicsLayer {
                            alpha = queueControlsAlpha * sectionReveal(if (useSharedArtworkOverlay) 0.75f else 0.30f)
                        },
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (compactQueueLayout) {
                                    Modifier
                                } else {
                                    Modifier.elovaireClickable(
                                        interactionSource = metadataClickInteractionSource,
                                        onClick = {
                                            currentSong.takeIf { it.albumId != 0L }?.albumId?.let { albumId ->
                                                dismissNowPlaying {
                                                    onOpenCurrentAlbum(albumId)
                                                }
                                            }
                                        },
                                    )
                                },
                            ),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedContent(
                            targetState = currentSong.id,
                            transitionSpec = { motionTransitions.quickContentSwapTransform() },
                            label = "player_metadata_content",
                            modifier = Modifier.weight(1f),
                        ) { songId ->
                            val animatedSong = playerUiState.queue.firstOrNull { it.id == songId } ?: currentSong
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ExplicitTitleText(
                                        title = elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(animatedSong.title, animatedSong.id, language),
                                        isExplicit = animatedSong.isExplicit,
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = contentColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                animationMode = MarqueeAnimationMode.Immediately,
                                                repeatDelayMillis = 2500,
                                                initialDelayMillis = 2500,
                                                velocity = 28.dp,
                                            ),
                                    )
                                }
                                Text(
                                    text = localizedArtistName(animatedSong.artist, LocalAppLanguage.current),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = secondaryContentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .graphicsLayer { alpha = queueControlsAlpha },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        if (!compactQueueLayout) {
                            FavoriteButton(
                                isFavorite = isFavorite,
                                tint = contentColor,
                                onClick = { onToggleFavorite(currentSong.id) },
                            )
                        }
                    }
                }
            }

            val hingeGap = activeTabletopHinge?.takeUnless { showQueueSheet }?.let { hinge ->
                if (upperContentBottomInWindow >= 0f) {
                    with(density) { (hinge.bottom - upperContentBottomInWindow).coerceAtLeast(0f).toDp() }
                } else 0.dp
            } ?: 0.dp
            if (hingeGap > 0.dp) Spacer(Modifier.height(hingeGap))

            Box(
                modifier = Modifier
                    .fillMaxWidth(centeredInfoWidth)
                    .align(Alignment.CenterHorizontally)
                    .offset(y = (-2).dp)
                    .then(playerSwipePushModifier)
                    .then(if (fitPlayerToHeight) Modifier else Modifier.weight(1f))
                    .onGloballyPositioned { coordinates ->
                        queueRegionBottomInRootPx = coordinates.boundsInRoot().bottom
                        if (
                            !queueGeometryReady &&
                            queueTimingBottomInRootPx > 0f &&
                            queueRegionBottomInRootPx > queueTimingBottomInRootPx + queueGapPx
                        ) {
                            queueGeometryReady = true
                        }
                    },
            ) controls@{
                // The weighted slot already reserves its final bounds. Mount its hidden
                // controls on the next frame, before the first reveal at 39% progress.
                // Only a committed collapse can release the controls. During a drag
                // the user can still reverse direction without losing control state.
                val controlsFadedOut by remember(transitionProgress) {
                    derivedStateOf { dismissAnimationRunning && transitionProgress.value <= controlsStart }
                }
                if (!fitPlayerToHeight && !reopening && controlsFadedOut) return@controls
                var controlsReady by remember {
                    mutableStateOf(transitionState != PlayerOverlayTransitionState.Expanding)
                }
                if (!controlsReady && !fitPlayerToHeight && !LocalMotionRuntime.current.reduceMotion &&
                    transitionState == PlayerOverlayTransitionState.Expanding
                ) {
                    LaunchedEffect(Unit) { withFrameNanos { controlsReady = true } }
                    return@controls
                }
                Column(
                    modifier = if (fitPlayerToHeight) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (fitPlayerToHeight) Modifier else Modifier.weight(1f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .then(if (fitPlayerToHeight) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                                .graphicsLayer {
                                    alpha = sectionReveal(controlsStart) * (1f - queueProgressTransition)
                                },
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            NowPlayingProgressSummary(
                                playbackManager = playbackManager,
                                currentSongId = currentSong.id,
                                songTitle = displaySong?.title ?: currentSong.title,
                                chapters = currentSongChapters,
                                audiobookMode = currentSong.mediaKind == AudioMediaKind.Audiobook,
                                freezeUpdates = transitionInFlight,
                                format = displaySong?.audioFormat ?: currentSong.audioFormat,
                                quality = displaySong?.audioQuality ?: currentSong.audioQuality,
                                contentColor = contentColor,
                                secondaryContentColor = secondaryContentColor,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (fitPlayerToHeight) Spacer(Modifier.height(if (compactLandscape) 8.dp else 16.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (fitPlayerToHeight) Modifier else Modifier.weight(1f))
                                    .onGloballyPositioned { coordinates ->
                                        // Keep the normal spacing until the measured transport area cannot fit its buttons.
                                        if (!fitPlayerToHeight && !compactLandscape && !compactQueueLayout &&
                                            activeTabletopHinge == null &&
                                            coordinates.size.height < with(density) { (PlayerTransportSize + 20.dp).roundToPx() }
                                        ) {
                                            fitControlsToHeight = true
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    modifier = Modifier.graphicsLayer {
                                        alpha = sectionReveal(0.48f) * queueControlsAlpha
                                    },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(22.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (currentSong.mediaKind == AudioMediaKind.Audiobook) {
                                            AudiobookTransportButton(
                                                iconResId = R.drawable.ic_lucide_rotate_ccw,
                                                seconds = audiobookSettings.rewindSeconds,
                                                contentDescription = playbackNavigation.rewind,
                                                tint = contentColor,
                                                onClick = {
                                                    seekCurrentPlaybackBy(
                                                        playbackManager,
                                                        -audiobookSettings.rewindSeconds * 1_000L,
                                                    )
                                                },
                                            )
                                        } else {
                                            PlayerTransportButton(
                                                iconResId = R.drawable.ic_lucide_skip_back,
                                                contentDescription = playbackNavigation.previous,
                                                tint = contentColor,
                                                iconSize = 26.dp,
                                                onClick = onSkipPrevious,
                                            )
                                        }
                                        PlayerTransportButton(
                                            iconResId = if (transportShowsPause) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_play,
                                            contentDescription = if (transportShowsPause) pauseLabel(language) else playLabel(language),
                                            tint = contentColor,
                                            iconSize = 26.dp,
                                            primary = true,
                                            onClick = onTogglePlayback,
                                        )
                                        if (currentSong.mediaKind == AudioMediaKind.Audiobook) {
                                            AudiobookTransportButton(
                                                iconResId = R.drawable.ic_lucide_rotate_cw,
                                                seconds = audiobookSettings.forwardSeconds,
                                                contentDescription = playbackNavigation.forward,
                                                tint = contentColor,
                                                onClick = {
                                                    seekCurrentPlaybackBy(
                                                        playbackManager,
                                                        audiobookSettings.forwardSeconds * 1_000L,
                                                    )
                                                },
                                            )
                                        } else {
                                            PlayerTransportButton(
                                                iconResId = R.drawable.ic_lucide_skip_forward,
                                                contentDescription = playbackNavigation.next,
                                                tint = contentColor,
                                                iconSize = 26.dp,
                                                onClick = onSkipNext,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = queueControlsAlpha * sectionReveal(0.57f)
                            },
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (deferPlayerControl(
                                expanding = transitionState == PlayerOverlayTransitionState.Expanding && !fitPlayerToHeight,
                                progress = transitionProgress,
                                threshold = contentStart,
                            )
                        ) {
                            // Keep the action row stable while the player opens.
                            Spacer(Modifier.height(48.dp))
                            return@Row
                        }
                        PlayerSecondaryActionButton(
                            iconResId = R.drawable.ic_lucide_align_left,
                            contentDescription = lyricsAccessibilityCopy(language).lyrics,
                            tint = contentColor,
                            onClick = {
                                showQueueSheet = false
                                showAddToPlaylistDialog = false
                                showLyricsSheet = true
                            },
                        )
                        PlayerSecondaryActionButton(
                            iconResId = repeatModeIconRes(playerUiState.repeatMode),
                            contentDescription = repeatModeLabel(playerUiState.repeatMode, language),
                            tint = contentColor,
                            showBackground = playerUiState.repeatMode != PlaybackRepeatMode.Off,
                            onClick = onCycleRepeatMode,
                        )
                        PlayerSecondaryActionButton(
                            iconResId = R.drawable.ic_lucide_plus,
                            contentDescription = uiPhrase(language, UiPhrase.AddToPlaylist),
                            tint = contentColor,
                            showBackground = showAddToPlaylistDialog,
                            onClick = {
                                showLyricsSheet = false
                                showQueueSheet = false
                                showAddToPlaylistDialog = true
                            },
                        )
                        PlayerSecondaryActionButton(
                            iconResId = R.drawable.ic_lucide_list_music,
                            contentDescription = queueTitle(language),
                            tint = contentColor,
                            showBackground = showQueueSheet,
                            onClick = {
                                showLyricsSheet = false
                                showAddToPlaylistDialog = false
                                showQueueSheet = !showQueueSheet
                            },
                        )
                    }
                }

                if (compactQueueLayout) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .consumePointersWithoutSemantics(),
                    )
                }

            }

            if (deferPlayerControl(
                    expanding = transitionState == PlayerOverlayTransitionState.Expanding && !fitPlayerToHeight,
                    progress = transitionProgress,
                    threshold = controlsStart,
                )
            ) {
                Spacer(Modifier.height(32.dp))
            } else {
                VolumeControlBar(
                    volume = playerUiState.volume,
                    contentColor = contentColor,
                    onVolumeChanged = onVolumeChanged,
                    modifier = Modifier
                        .then(playerSwipePushModifier)
                        .graphicsLayer {
                            alpha = sectionReveal(0.66f)
                        }
                        .fillMaxWidth(centeredInfoWidth)
                        .align(Alignment.CenterHorizontally),
                )
            }
            }
            }
            }
            }
        }
        if (useSharedArtworkOverlay) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(minOf(maxWidth, maxHeight))
                    .graphicsLayer {
                        val progress = artworkReveal()
                        val bounds = lerpRect(sourceArtworkBounds, artworkEndpoint ?: sourceArtworkBounds, progress)
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = bounds.left - if (isRtl) {
                            fullSurfaceBounds.width - size.width
                        } else 0f
                        translationY = bounds.top
                        scaleX = bounds.width / size.width
                        scaleY = bounds.height / size.height
                        clip = true
                        val targetCorner = if (compactQueueLayout) ElovaireRadii.artwork else ElovaireRadii.card
                        val corner = lerpFloat(ElovaireRadii.artworkSmall.toPx(), targetCorner.toPx(), progress)
                        shape = RoundedCornerShape(corner / scaleX)
                    }
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                val sharedArtworkBitmap = artwork.value
                if (sharedArtworkBitmap != null) {
                    Image(
                        bitmap = sharedArtworkBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (returnedToDock) return@BoxWithConstraints
        CompositionLocalProvider(LocalPlayerHazeState provides playerHazeState) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coordinates ->
                        queueSurfaceTopInRootPx = coordinates.boundsInRoot().top
                    },
            ) {
                if (compactLandscape && showQueueSheet) {
                    Box(Modifier.fillMaxSize().consumePointersWithoutSemantics())
                }
                MotionVisibilityHost(
                    surfaceId = "player.queue",
                    visible = showQueueSheet && (bookPaneWidths != null || compactLandscape || queueGeometryReady),
                    enter = fadeIn(
                        initialAlpha = 0f,
                        animationSpec = motionSpecs.tween(
                            durationMillis = MotionDuration.Medium,
                            easing = LinearOutSlowInEasing,
                        ),
                    ),
                    exit = fadeOut(
                        targetAlpha = 0f,
                        animationSpec = motionSpecs.tween(
                            durationMillis = MotionDuration.Quick,
                            easing = FastOutLinearInEasing,
                        ),
                    ),
                    modifier = (if (bookPaneWidths != null) {
                        Modifier.align(Alignment.TopEnd).width(bookPaneWidths.second).fillMaxHeight()
                            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 18.dp)
                    } else if (compactLandscape) {
                        Modifier.align(Alignment.TopCenter).fillMaxSize()
                            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 18.dp)
                    } else {
                        Modifier
                            .then(if (activeTabletopHinge != null) Modifier.widthIn(max = 600.dp) else Modifier)
                            .fillMaxWidth().padding(horizontal = ElovaireSpacing.screenHorizontalPadding)
                            .align(Alignment.TopCenter)
                            .offset { IntOffset(0, (queueStartInRootPx - queueSurfaceTopInRootPx).roundToInt()) }
                    })
                        .graphicsLayer { alpha = if (!compactLandscape && hidePlayerContent) 0f else contentReveal() }
                        .semantics {
                            if (!showQueueSheet) hideFromAccessibility()
                        }
                        .pointerInput(showQueueSheet) {
                            if (!showQueueSheet) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent().changes.forEach { it.consume() }
                                    }
                                }
                            }
                        },
                ) {
                    val queueVerticalScale by transition.animateFloat(
                        transitionSpec = {
                            motionSpecs.tween(
                                durationMillis = if (targetState == EnterExitState.Visible) {
                                    MotionDuration.Medium
                                } else {
                                    MotionDuration.Quick
                                },
                                easing = if (targetState == EnterExitState.Visible) {
                                    MotionEasing.RefinedDecelerate
                                } else {
                                    MotionEasing.RefinedAccelerate
                                },
                            )
                        },
                        label = "queue_vertical_scale",
                    ) { state ->
                        if (state == EnterExitState.Visible) 1f else 0.99f
                    }
                    QueueSheet(
                        visible = showQueueSheet,
                        queue = playerUiState.queue,
                        currentIndex = playerUiState.currentIndex,
                        backdropHazeState = playerBackdropHazeState,
                        playlists = playlists,
                        playlistSongsById = enrichedSongsById,
                        currentSong = currentSong,
                        audiobookMode = currentSong?.mediaKind == AudioMediaKind.Audiobook,
                        chapters = currentSongChapters,
                        playbackManager = playbackManager,
                        tint = contentColor,
                        secondaryTint = secondaryContentColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (bookPaneWidths != null || compactLandscape) Modifier.fillMaxHeight() else Modifier.layout { measurable, constraints ->
                                val targetHeight = (
                                    queueRegionBottomInRootPx - queueStartInRootPx
                                ).roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minHeight = targetHeight,
                                        maxHeight = targetHeight,
                                    ),
                                )
                                layout(placeable.width, placeable.height) {
                                    placeable.placeRelative(0, 0)
                                }
                            })
                            .graphicsLayer {
                                scaleY = queueVerticalScale
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            },
                        onSongSelected = onQueueItemSelected,
                        onChapterSelected = playbackManager::seekTo,
                        onQueueItemRemoved = onQueueItemRemoved,
                        shuffleEnabled = playerUiState.shuffleEnabled,
                        onToggleShuffle = {
                            queueNotice = QueueNotice.Shuffle
                            queueStatusVersion += 1L
                            onToggleShuffle()
                        },
                        crossfadeEnabled = playerUiState.crossfadeEnabled,
                        onToggleCrossfade = {
                            queueNotice = QueueNotice.Crossfade
                            queueStatusVersion += 1L
                            onToggleCrossfade()
                        },
                        onOpenEqualizer = onOpenEqualizer,
                        sleepTimerActive = playerUiState.sleepTimer.option != SleepTimerOption.Off,
                        onOpenSleepTimer = {
                            showAddToPlaylistDialog = false
                            showSleepTimerDialog = true
                        },
                        onAddSongToPlaylist = onAddCurrentSongToPlaylist,
                        onCreatePlaylist = onCreatePlaylist,
                        notice = queueNotice,
                        onDismiss = { showQueueSheet = false },
                        isPlaying = playerUiState.isPlaying,
                    )
                }
            }
        }
        AnimatedVisibility(
            modifier = if (bookPaneWidths != null) {
                Modifier.align(Alignment.TopEnd).fillMaxHeight().width(bookPaneWidths.second)
            } else {
                Modifier.fillMaxSize()
            },
            visible = showLyricsSheet,
            enter = fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Standard)) +
                slideInVertically(animationSpec = motionSpecs.tween(MotionDuration.Standard, easing = MotionEasing.RefinedDecelerate)) {
                    with(density) { 10.dp.roundToPx() }
                },
            exit = fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Fast)),
        ) {
            lyricsStateHolder.SaveableStateProvider("lyrics_overlay") {
                LyricsOverlay(
                    playbackManager = playbackManager,
                    song = currentSong,
                    lyricsUiState = lyricsUiState,
                    lyricsEditorUiState = lyricsEditorUiState,
                    activeLyricsLineIndex = activeLyricsLineIndex,
                    tintColor = baseSurface.copy(alpha = 0.66f),
                    contentColor = contentColor,
                    secondaryContentColor = secondaryContentColor,
                    isPlaying = playerUiState.transportShowsPause,
                    onTogglePlayback = onTogglePlayback,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onSeekTo = playbackManager::seekTo,
                    onHideLyrics = { showLyricsSheet = false },
                    tabletopHinge = tabletopHinge,
                    showPlaybackControls = bookPaneWidths == null,
                    isActive = isPlayerVisible && showLyricsSheet,
                    onSaveLyrics = onSaveLyrics,
                    onClearLyricsEditorError = onClearLyricsEditorError,
                    backdropHazeState = playerBackdropHazeState,
                )
            }
        }
    }
    AddToPlaylistPickerDialog(
        visible = showAddToPlaylistDialog,
        playlists = playlists,
        playlistSongsById = enrichedSongsById,
        hazeState = playerHazeState,
        onDismiss = { showAddToPlaylistDialog = false },
        onPlaylistSelected = { playlistId ->
            currentSong?.let { onAddCurrentSongToPlaylist(playlistId, it).await() }
                ?: PlaylistMutationResult.InvalidInput
        },
        onCreatePlaylist = onCreatePlaylist,
    )
    ElovaireAnimatedVisibility(
        visible = showSleepTimerDialog,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f),
        enter = motionTransitions.overlayFadeEnter(initialAlpha = 0.86f),
        exit = motionTransitions.overlayFadeExit(targetAlpha = 0.94f),
        label = "SleepTimerSheetOverlay",
    ) {
        CompositionLocalProvider(LocalPlayerHazeState provides playerHazeState) {
            SleepTimerDialog(
                selectedOption = playerUiState.sleepTimer.option,
                visible = showSleepTimerDialog,
                bookPaneWidth = bookPaneWidths?.second,
                onOptionSelected = { option ->
                    onSleepTimerSelected(option)
                    showSleepTimerDialog = false
                },
                onDismiss = { showSleepTimerDialog = false },
            )
        }
    }
}

@Composable
private fun rememberRenderedPlaybackProgress(
    playbackManager: NowPlayingPlayback,
    currentSongId: Long?,
    freezeUpdates: Boolean,
): PlaybackProgressState {
    if (freezeUpdates) {
        return remember(playbackManager, currentSongId) { playbackManager.progressState.value }
    }
    return playbackManager.progressState.collectAsStateWithLifecycle().value
}

internal fun audiobookChapterIndexAt(chapters: List<AudiobookChapter>, positionMs: Long): Int {
    val activeIndex = chapters.indexOfLast { positionMs >= it.startMs && positionMs < it.endMs }
    return activeIndex.takeIf { it >= 0 }
        ?: chapters.indexOfLast { positionMs >= it.startMs }
}

@Composable
private fun NowPlayingProgressSummary(
    playbackManager: NowPlayingPlayback,
    currentSongId: Long,
    songTitle: String,
    chapters: List<AudiobookChapter>,
    audiobookMode: Boolean,
    freezeUpdates: Boolean,
    format: String,
    quality: String?,
    contentColor: Color,
    secondaryContentColor: Color,
    modifier: Modifier = Modifier,
) {
    val playbackProgress = rememberRenderedPlaybackProgress(
        playbackManager = playbackManager,
        currentSongId = currentSongId,
        freezeUpdates = freezeUpdates,
    )
    val progress = remember(playbackProgress.displayPositionMs, playbackProgress.durationMs) {
        if (playbackProgress.durationMs > 0L) {
            (playbackProgress.displayPositionMs.toFloat() / playbackProgress.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    }
    val chapterIndex = remember(chapters, playbackProgress.displayPositionMs) {
        audiobookChapterIndexAt(chapters, playbackProgress.displayPositionMs).coerceAtLeast(0)
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        PlaybackProgressBar(
            progress = progress,
            songTitle = songTitle,
            chapters = chapters,
            durationMs = playbackProgress.durationMs,
            isInteracting = playbackProgress.isUserScrubbing,
            chapterPopupNumber = if (audiobookMode) chapterIndex + 1 else null,
            contentColor = contentColor,
            onScrubStarted = playbackManager::beginScrub,
            onScrubCancelled = playbackManager::cancelScrub,
            onScrubFractionChanged = { fraction ->
                val target = fractionToDurationPosition(
                    fraction = fraction,
                    durationMs = playbackProgress.durationMs,
                )
                playbackManager.updateScrubPosition(target)
            },
            onScrubFinished = { fraction ->
                val target = fractionToDurationPosition(
                    fraction = fraction,
                    durationMs = playbackProgress.durationMs,
                )
                playbackManager.finishScrub(target)
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = formatPlaybackPosition(playbackProgress.displayPositionMs),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = contentColor,
                )
            }
            Box(
                Modifier.fillMaxWidth(0.52f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                SongFileInfoPill(
                    format = format,
                    quality = quality,
                    tint = contentColor,
                    modifier = Modifier.background(contentColor.copy(alpha = 0.10f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    text = formatDuration(playbackProgress.durationMs),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = secondaryContentColor,
                )
            }
        }
    }
}

@Composable
internal fun SongFileInfoPill(
    format: String,
    quality: String?,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_lucide_audio_waveform),
            contentDescription = null,
            tint = tint.copy(alpha = 0.64f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = localizedAudioFormat(format, LocalAppLanguage.current),
            style = MaterialTheme.typography.labelSmall,
            color = tint.copy(alpha = 0.86f),
            maxLines = 1,
        )
        if (!quality.isNullOrBlank()) {
            Text(
                text = quality,
                style = MaterialTheme.typography.labelSmall,
                color = tint.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private enum class QueueNotice { Shuffle, Crossfade }

@Composable
@OptIn(ExperimentalHazeApi::class)
private fun QueueSheet(
    visible: Boolean,
    queue: List<Song>,
    currentIndex: Int,
    backdropHazeState: HazeState,
    playlists: List<Playlist>,
    playlistSongsById: Map<Long, Song>,
    currentSong: Song?,
    audiobookMode: Boolean,
    chapters: List<AudiobookChapter>,
    playbackManager: NowPlayingPlayback,
    tint: Color,
    secondaryTint: Color,
    onSongSelected: (Int) -> Unit,
    onChapterSelected: (Long) -> Unit,
    onQueueItemRemoved: (Int) -> Unit,
    shuffleEnabled: Boolean,
    onToggleShuffle: () -> Unit,
    crossfadeEnabled: Boolean,
    onToggleCrossfade: () -> Unit,
    onOpenEqualizer: () -> Unit,
    sleepTimerActive: Boolean,
    onOpenSleepTimer: () -> Unit,
    onAddSongToPlaylist: (Long, Song) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    notice: QueueNotice?,
    onDismiss: () -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val playbackProgress by playbackManager.progressState.collectAsStateWithLifecycle()
    val progressPositionMs = playbackProgress.displayPositionMs
    val playbackDurationMs = playbackProgress.durationMs
    val listState = rememberElovaireLazyListState("now_playing_queue")
    val queueEdgeHazeState = rememberHazeState()
    val audiobookChapters = remember(audiobookMode, chapters, currentSong, playbackDurationMs) {
        if (!audiobookMode) {
            emptyList()
        } else if (chapters.isNotEmpty()) {
            chapters
        } else {
            val durationMs = playbackDurationMs.takeIf { it > 0L }
                ?: currentSong?.durationMs?.coerceAtLeast(0L)
                ?: 0L
            listOf(AudiobookChapter(currentSong?.title.orEmpty(), 0L, durationMs))
        }
    }
    val activeChapterIndex = remember(audiobookChapters, progressPositionMs) {
        audiobookChapterIndexAt(audiobookChapters, progressPositionMs).coerceAtLeast(0)
    }
    var playlistTargetSong by remember(currentSong?.id, queue) { mutableStateOf<Song?>(null) }
    val status = when (notice) {
        QueueNotice.Shuffle -> QueueStatus(randomOrderLabel(language), shuffleEnabled)
        QueueNotice.Crossfade -> QueueStatus(settingsCopy(language).crossfadeTitle, crossfadeEnabled)
        null -> QueueStatus(
            if (audiobookMode) audiobookChapters.size.toString() else localizedCountLabel(queue.size, "track", language),
        )
    }
    var lastAutomaticScroll by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(currentIndex, queue.size, audiobookMode, activeChapterIndex) {
        val scrollKey = "$currentIndex:${queue.size}:$audiobookMode:$activeChapterIndex"
        if (lastAutomaticScroll == scrollKey) return@LaunchedEffect
        if (audiobookMode && activeChapterIndex in audiobookChapters.indices) {
            listState.scrollToItem((activeChapterIndex - 2).coerceAtLeast(0))
        } else if (!audiobookMode && currentIndex in queue.indices) {
            listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
        }
        lastAutomaticScroll = scrollKey
    }
    Box(
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            QueueSheetHeader(
                status = status,
                title = if (audiobookMode) audiobookCopy(language).chapters else queueTitle(language),
                tint = tint,
                secondaryTint = secondaryTint,
                modifier = Modifier.hazeSource(backdropHazeState, zIndex = 1f),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (audiobookMode) {
                    AudiobookChapterList(
                        chapters = audiobookChapters,
                        activeIndex = activeChapterIndex,
                        tint = tint,
                        secondaryTint = secondaryTint,
                        listState = listState,
                        queueEdgeHazeState = queueEdgeHazeState,
                        backdropHazeState = backdropHazeState,
                        isPlaying = isPlaying,
                        onChapterSelected = onChapterSelected,
                    )
                } else {
                    QueueSongList(
                        queue = queue,
                        currentIndex = currentIndex,
                        tint = tint,
                        secondaryTint = secondaryTint,
                        listState = listState,
                        queueEdgeHazeState = queueEdgeHazeState,
                        backdropHazeState = backdropHazeState,
                        isPlaying = isPlaying,
                        onSongSelected = onSongSelected,
                        onQueueItemRemoved = onQueueItemRemoved,
                        onAddToPlaylist = { playlistTargetSong = it },
                    )
                }
            }
            QueueSheetFooter(
                visible = visible,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .hazeSource(backdropHazeState, zIndex = 1f),
                tint = tint,
                language = language,
                audiobookMode = audiobookMode,
                crossfadeEnabled = crossfadeEnabled,
                onToggleCrossfade = onToggleCrossfade,
                onDismiss = onDismiss,
                onOpenEqualizer = onOpenEqualizer,
                sleepTimerActive = sleepTimerActive,
                onOpenSleepTimer = onOpenSleepTimer,
                shuffleEnabled = shuffleEnabled,
                onToggleShuffle = onToggleShuffle,
            )
        }
    }
    val targetSong = playlistTargetSong
    AddToPlaylistPickerDialog(
        visible = targetSong != null,
        playlists = playlists,
        playlistSongsById = playlistSongsById,
        onDismiss = { playlistTargetSong = null },
        onPlaylistSelected = { playlistId ->
            targetSong?.let { onAddSongToPlaylist(playlistId, it).await() }
                ?: PlaylistMutationResult.InvalidInput
        },
        onCreatePlaylist = onCreatePlaylist,
    )
}

private data class QueueStatus(val label: String, val enabled: Boolean? = null)

@Composable
private fun QueueSheetHeader(
    status: QueueStatus,
    title: String,
    tint: Color,
    secondaryTint: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_lucide_list_music), null, Modifier.size(18.dp), tint = tint)
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        ElovaireCrossfade(
            targetState = status,
            modifier = Modifier.weight(1.5f),
            label = "queue_status_text",
        ) { value ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = value.label,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = secondaryTint,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (value.enabled != null) {
                    Icon(
                        painterResource(if (value.enabled) R.drawable.ic_lucide_check else R.drawable.ic_lucide_x),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = tint,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueSheetFooter(
    visible: Boolean,
    modifier: Modifier,
    tint: Color,
    language: AppLanguage,
    audiobookMode: Boolean,
    crossfadeEnabled: Boolean,
    onToggleCrossfade: () -> Unit,
    onDismiss: () -> Unit,
    onOpenEqualizer: () -> Unit,
    sleepTimerActive: Boolean,
    onOpenSleepTimer: () -> Unit,
    shuffleEnabled: Boolean,
    onToggleShuffle: () -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = motionSpecs.fadeIn()),
            exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
        ) {
            Row(
                modifier = Modifier.widthIn(max = if (audiobookMode) 216.dp else 360.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!audiobookMode) {
                    PlayerSecondaryActionButton(
                        iconResId = R.drawable.ic_lucide_send_to_back,
                        contentDescription = crossfadeToggleAccessibilityLabel(crossfadeEnabled, language),
                        tint = tint,
                        showBackground = crossfadeEnabled,
                        onClick = onToggleCrossfade,
                    )
                }
                PlayerSecondaryActionButton(
                    iconResId = R.drawable.ic_lucide_sliders_vertical,
                    contentDescription = settingsCopy(language).equalizer,
                    tint = tint,
                    onClick = {
                        onDismiss()
                        onOpenEqualizer()
                    },
                )
                PlayerSecondaryActionButton(
                    iconResId = R.drawable.ic_lucide_timer,
                    contentDescription = sleepTimerCopy(language).title,
                    tint = tint,
                    showBackground = sleepTimerActive,
                    onClick = onOpenSleepTimer,
                )
                if (!audiobookMode) {
                    PlayerSecondaryActionButton(
                        iconResId = R.drawable.ic_lucide_shuffle,
                        contentDescription = randomOrderLabel(language),
                        tint = tint,
                        showBackground = shuffleEnabled,
                        onClick = onToggleShuffle,
                    )
                }
                PlayerSecondaryActionButton(
                    iconResId = R.drawable.ic_lucide_x,
                    contentDescription = closeQueueAccessibilityLabel(language),
                    tint = tint,
                    close = true,
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class)
private fun AudiobookChapterList(
    chapters: List<AudiobookChapter>,
    activeIndex: Int,
    tint: Color,
    secondaryTint: Color,
    listState: LazyListState,
    queueEdgeHazeState: HazeState,
    backdropHazeState: HazeState,
    isPlaying: Boolean,
    onChapterSelected: (Long) -> Unit,
) {
    val fadeTop = listState.canScrollBackward
    val fadeBottom = listState.canScrollForward
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithCache {
                    val top = if (fadeTop) (20.dp.toPx() / size.height).coerceIn(0f, 0.5f) else 0f
                    val bottom = if (fadeBottom) (30.dp.toPx() / size.height).coerceIn(0f, 0.5f) else 0f
                    val mask = Brush.verticalGradient(
                        0f to if (fadeTop) Color.Transparent else Color.Black,
                        top to Color.Black,
                        (1f - bottom) to Color.Black,
                        1f to if (fadeBottom) Color.Transparent else Color.Black,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                }
                .hazeSource(queueEdgeHazeState, zIndex = 1f)
                .hazeSource(backdropHazeState, zIndex = 1f)
                .ensureSingleItemRubberBand(listState),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(
                items = chapters,
                key = { _, chapter -> chapter.startMs },
                contentType = { _, _ -> "audiobook-chapter" },
            ) { index, chapter ->
                val active = index == activeIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .queueHighlight(active, tint)
                        .elovaireClickable(onClick = { onChapterSelected(chapter.startMs) })
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(if (active) tint.copy(alpha = 0.12f) else tint.copy(alpha = 0.06f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (active && isPlaying) {
                            AnimatedAudioLinesIcon(tint = tint, modifier = Modifier.size(18.dp))
                        } else {
                            Text(
                                text = (index + 1).toString(),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = if (active) tint else secondaryTint.copy(alpha = 0.78f),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                    ) {
                        Text(
                            text = chapter.title.ifBlank { (index + 1).toString() },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (active) tint else tint.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatPlaybackPosition(chapter.startMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = secondaryTint.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = formatDuration((chapter.endMs - chapter.startMs).coerceAtLeast(0L)),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = secondaryTint.copy(alpha = 0.78f),
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(min = 40.dp),
                    )
                }
            }
        }
        QueueEdgeHaze(
            visible = listState.canScrollBackward,
            alignment = Alignment.TopCenter,
            hazeState = queueEdgeHazeState,
            startIntensity = 1f,
            endIntensity = 0f,
        )
        QueueEdgeHaze(
            visible = listState.canScrollForward,
            alignment = Alignment.BottomCenter,
            hazeState = queueEdgeHazeState,
            startIntensity = 0f,
            endIntensity = 1f,
            edgeHeight = 30.dp,
        )
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class)
private fun QueueSongList(
    queue: List<Song>,
    currentIndex: Int,
    tint: Color,
    secondaryTint: Color,
    listState: LazyListState,
    queueEdgeHazeState: HazeState,
    backdropHazeState: HazeState,
    isPlaying: Boolean,
    onSongSelected: (Int) -> Unit,
    onQueueItemRemoved: (Int) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    val fadeTop = listState.canScrollBackward
    val fadeBottom = listState.canScrollForward
    val queueKeys = remember(queue) {
        val occurrences = mutableMapOf<Long, Int>()
        queue.map { song ->
            val occurrence = occurrences[song.id] ?: 0
            occurrences[song.id] = occurrence + 1
            song.id to occurrence
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .testTag("now_playing_queue_list")
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithCache {
                    val top = if (fadeTop) (20.dp.toPx() / size.height).coerceIn(0f, 0.5f) else 0f
                    val bottom = if (fadeBottom) (30.dp.toPx() / size.height).coerceIn(0f, 0.5f) else 0f
                    val mask = Brush.verticalGradient(
                        0f to if (fadeTop) Color.Transparent else Color.Black,
                        top to Color.Black,
                        (1f - bottom) to Color.Black,
                        1f to if (fadeBottom) Color.Transparent else Color.Black,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                }
                .hazeSource(queueEdgeHazeState, zIndex = 1f)
                .hazeSource(backdropHazeState, zIndex = 1f)
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(vertical = 0.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(
                items = queue,
                key = { index, _ -> queueKeys[index] },
                contentType = { _, _ -> "queue-song" },
            ) { index, song ->
                Box(
                    modifier = Modifier
                        .animateItem(
                            placementSpec = motionSpecs.tween(
                                durationMillis = MotionDuration.ListPlacement,
                                easing = MotionEasing.RefinedDecelerate,
                            ),
                        ),
                ) {
                    QueueSongRow(
                        song = song,
                        active = index == currentIndex,
                        tint = tint,
                        secondaryTint = secondaryTint,
                        onClick = { onSongSelected(index) },
                        isPlaying = isPlaying,
                        onAddToPlaylist = { onAddToPlaylist(song) },
                        onRemoveFromQueue = { onQueueItemRemoved(index) },
                    )
                }
            }
        }
        QueueEdgeHaze(
            visible = listState.canScrollBackward,
            alignment = Alignment.TopCenter,
            hazeState = queueEdgeHazeState,
            startIntensity = 1f,
            endIntensity = 0f,
        )
        QueueEdgeHaze(
            visible = listState.canScrollForward,
            alignment = Alignment.BottomCenter,
            hazeState = queueEdgeHazeState,
            startIntensity = 0f,
            endIntensity = 1f,
            edgeHeight = 30.dp,
        )
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class)
internal fun BoxScope.QueueEdgeHaze(
    visible: Boolean,
    alignment: Alignment,
    hazeState: HazeState,
    startIntensity: Float,
    endIntensity: Float,
    edgeHeight: Dp = 20.dp,
) {
    if (!visible) return
    val edgeMask = remember(startIntensity, endIntensity) {
        val stops = 17
        Brush.verticalGradient(colorStops = Array(stops) { index ->
            val fraction = index / (stops - 1).toFloat()
            val towardEdge = startIntensity + (endIntensity - startIntensity) * fraction
            val fadeIn = (towardEdge * towardEdge * (3f - 2f * towardEdge))
            val fadeOut = 1f - fadeIn
            fraction to Color.Black.copy(alpha = (4f * fadeIn * fadeOut * 0.85f).coerceIn(0f, 1f))
        })
    }
    Box(
        modifier = Modifier
            .align(alignment)
            .fillMaxWidth()
            .height(edgeHeight)
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = HazeBlurStyle {
                    blurRadius(34.dp)
                    noiseFactor(0f)
                },
                performanceMode = HazePerformanceMode.Quality,
            )
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = edgeMask,
                    blendMode = BlendMode.DstIn,
                )
            },
    )
}

private fun softEdgeBlurMask(
    startIntensity: Float,
    endIntensity: Float,
): Brush {
    fun smoothStep(fraction: Float): Float = fraction * fraction * (3f - 2f * fraction)
    fun intensityAt(fraction: Float): Float =
        (startIntensity + (endIntensity - startIntensity) * smoothStep(fraction))
            .coerceIn(0f, 1f)

    val stopCount = 17
    return Brush.verticalGradient(
        colorStops = Array(stopCount) { index ->
            val fraction = index / (stopCount - 1).toFloat()
            fraction to Color.Black.copy(alpha = intensityAt(fraction))
        },
    )
}

@Composable
private fun rememberSoftEdgeBlurMask(
    startIntensity: Float,
    endIntensity: Float,
): Brush = remember(startIntensity, endIntensity) {
    softEdgeBlurMask(startIntensity, endIntensity)
}

@Composable
private fun Modifier.queueHighlight(active: Boolean, tint: Color): Modifier {
    val emphasis = animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = rememberMotionSpecs().tween(MotionDuration.Component, easing = MotionEasing.RefinedDecelerate),
        label = "queue_selection",
    )
    return clip(RoundedCornerShape(ElovaireRadii.card))
        .drawBehind { drawRect(tint.copy(alpha = 0.12f * emphasis.value)) }
        .semantics { selected = active }
}

@Composable
@Suppress("LongMethod")
internal fun SleepTimerDialog(
    selectedOption: SleepTimerOption,
    visible: Boolean,
    onOptionSelected: (SleepTimerOption) -> Unit,
    onDismiss: () -> Unit,
    bookPaneWidth: Dp? = null,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { sleepTimerCopy(language) }
    val motionSpecs = rememberMotionSpecs()
    var selectedMinutes by rememberSaveable(selectedOption) {
        mutableFloatStateOf(
            selectedOption.durationMs?.div(60_000L)?.toFloat() ?: 30f,
        )
    }
    var pendingEndOfSong by rememberSaveable(selectedOption) {
        mutableStateOf(selectedOption == SleepTimerOption.EndOfSong)
    }
    BackHandler(onBack = onDismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        PopupCardMotionHost(
            surfaceId = "player.sleep_timer",
            modifier = Modifier
                .align(if (bookPaneWidth != null) Alignment.BottomEnd else Alignment.BottomCenter)
                .then(if (bookPaneWidth != null) Modifier.width(bookPaneWidth) else Modifier)
                .widthIn(max = 600.dp)
                .fillMaxWidth(),
            visible = visible,
        ) {
            FrostedSheet(
                onDismiss = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_timer),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = copy.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                                .elovaireClickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_x),
                                contentDescription = copy.close,
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedContent(
                            targetState = selectedMinutes.roundToInt(),
                            modifier = Modifier.alignByBaseline(),
                            transitionSpec = {
                                val direction = if (targetState >= initialState) 1 else -1
                                (fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Fast)) +
                                    slideInVertically(animationSpec = motionSpecs.tween(MotionDuration.Fast)) {
                                        direction * it / 6
                                    }) togetherWith fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick))
                            },
                            label = "sleep_timer_minutes",
                        ) { minutes ->
                            Text(
                                text = minutes.toString(),
                                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = copy.minuteSuffix.trim(),
                            modifier = Modifier.alignByBaseline().padding(start = 6.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = readableSecondaryTextColor(),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SleepTimerSlider(
                            value = selectedMinutes,
                            onValueChange = {
                                selectedMinutes = it
                                pendingEndOfSong = false
                            },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "10",
                                style = MaterialTheme.typography.labelLarge,
                                color = readableSecondaryTextColor(),
                            )
                            Text(
                                text = "30",
                                style = MaterialTheme.typography.labelLarge,
                                color = readableSecondaryTextColor(),
                            )
                            Text(
                                text = "60",
                                style = MaterialTheme.typography.labelLarge,
                                color = readableSecondaryTextColor(),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                .elovaireClickable { onOptionSelected(SleepTimerOption.Off) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_timer_reset),
                                contentDescription = playerControlAccessibilityCopy(LocalAppLanguage.current).resetTimer,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        SleepTimerAction(
                            text = copy.endOfSong,
                            selected = pendingEndOfSong,
                            modifier = Modifier.weight(1f),
                            onClick = { pendingEndOfSong = true },
                        )
                        SleepTimerAction(
                            text = copy.confirm,
                            selected = !pendingEndOfSong &&
                                selectedOption.durationMs == selectedMinutes.roundToInt() * 60_000L,
                            modifier = Modifier.weight(1f),
                            emphasized = true,
                            onClick = {
                                if (pendingEndOfSong) {
                                    onOptionSelected(SleepTimerOption.EndOfSong)
                                } else {
                                    SleepTimerOption.forMinutes(selectedMinutes.roundToInt())?.let(onOptionSelected)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepTimerSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    val copy = sleepTimerCopy(LocalAppLanguage.current)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val fraction = sleepTimerFractionForMinutes(value)
    val lineColor = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        InkText
    } else {
        Color.White
    }
    val barCount = 41
    val motionSpecs = rememberMotionSpecs()
    val isDragging = remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    val dragFraction = remember { mutableFloatStateOf(fraction) }
    val animatedBarPosition = animateFloatAsState(
        targetValue = sleepTimerSliderPosition(
            isDragging = isDragging.value,
            dragFraction = dragFraction.floatValue,
            selectedFraction = fraction,
            barCount = barCount,
        ),
        animationSpec = if (isDragging.value) {
            snap()
        } else {
            motionSpecs.tween(
                durationMillis = 220,
                easing = FastOutSlowInEasing,
            )
        },
        label = "sleep_timer_slider_position",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .testTag("sleep_timer_slider")
            .onFocusChanged { isFocused = it.isFocused }
            .then(if (isFocused) Modifier.border(1.dp, lineColor, RoundedCornerShape(ElovaireRadii.artworkSmall)) else Modifier)
            .semantics {
                contentDescription = copy.title
                stateDescription = "${value.roundToInt()}${copy.minuteSuffix}"
                progressBarRangeInfo = ProgressBarRangeInfo(value, 10f..60f, steps = 9)
                setProgress { requested ->
                    if (!requested.isFinite()) return@setProgress false
                    val next = ((requested.coerceIn(10f, 60f) / 5f).roundToInt() * 5).toFloat()
                    if (next == value) false else {
                        currentOnValueChange(next)
                        true
                    }
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else {
                    val delta = sleepTimerKeyDelta(event.key)
                    if (delta == 0f) false else {
                        currentOnValueChange((value + delta).coerceIn(10f, 60f))
                        true
                    }
                }
            }
            .focusable()
            .horizontalGestureSafe(),
    ) {
        val maxWidthPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
        val updateFromX: (Float) -> Unit = { xPosition ->
            val normalized = (xPosition / maxWidthPx).coerceIn(0f, 1f)
            currentOnValueChange(sleepTimerMinutesForFraction(normalized))
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(maxWidthPx) {
                    detectTapGestures { offset -> updateFromX(offset.x) }
                }
                .pointerInput(maxWidthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging.value = true
                            dragFraction.floatValue = (offset.x / maxWidthPx).coerceIn(0f, 1f)
                            updateFromX(offset.x)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction.floatValue = (change.position.x / maxWidthPx).coerceIn(0f, 1f)
                            updateFromX(change.position.x)
                        },
                        onDragEnd = { isDragging.value = false },
                        onDragCancel = { isDragging.value = false },
                    )
                },
        ) {
            SleepTimerBars(
                barCount = barCount,
                lineColor = lineColor,
                animatedBarPosition = animatedBarPosition,
                modifier = Modifier.fillMaxWidth().height(22.dp).align(Alignment.Center),
            )
        }
    }
}

private fun sleepTimerKeyDelta(key: Key): Float = when (key) {
    Key.DirectionLeft, Key.DirectionDown -> -5f
    Key.DirectionRight, Key.DirectionUp -> 5f
    else -> 0f
}

@Composable
private fun SleepTimerBars(
    barCount: Int,
    lineColor: Color,
    animatedBarPosition: State<Float>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val barWidth = 2.dp.toPx()
        val availableWidth = (size.width - barWidth).coerceAtLeast(0f)
        val inactiveHeight = 13.dp.toPx()
        val activeHeight = 21.dp.toPx()
        val barPosition = animatedBarPosition.value
        repeat(barCount) { index ->
            val distance = barPosition - index
            val thresholdFill = ((distance + 0.5f) / 1f).coerceIn(0f, 1f)
            val waveFill = ((1f - (kotlin.math.abs(distance) / 2.75f)).coerceIn(0f, 1f)) * 0.16f
            val fill = (thresholdFill + waveFill).coerceIn(0f, 1f)
            val height = inactiveHeight + ((activeHeight - inactiveHeight) * fill)
            val alpha = 0.3f + (0.7f * fill)
            drawRoundRect(
                color = lineColor.copy(alpha = alpha),
                topLeft = Offset(
                    x = (availableWidth * index / (barCount - 1)) ,
                    y = size.height - height,
                ),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

internal fun sleepTimerFractionForMinutes(value: Float): Float {
    return when (val minutes = value.coerceIn(10f, 60f)) {
        in 10f..30f -> (minutes - 10f) / 40f
        else -> 0.5f + ((minutes - 30f) / 60f)
    }.coerceIn(0f, 1f)
}

internal fun sleepTimerMinutesForFraction(fraction: Float): Float {
    val normalized = fraction.coerceIn(0f, 1f)
    val minutes = if (normalized <= 0.5f) {
        10f + (normalized * 40f)
    } else {
        30f + ((normalized - 0.5f) * 60f)
    }
    return (minutes / 5f).roundToInt() * 5f
}

internal fun sleepTimerSliderPosition(
    isDragging: Boolean,
    dragFraction: Float,
    selectedFraction: Float,
    barCount: Int,
): Float {
    val fraction = (if (isDragging) dragFraction else selectedFraction).coerceIn(0f, 1f)
    return fraction * (barCount - 1).coerceAtLeast(0)
}

@Composable
private fun SleepTimerAction(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val backgroundColor = when {
        emphasized -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    }
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .semantics { if (!emphasized) this.selected = selected }
            .clip(RoundedCornerShape(ElovaireRadii.pill))
            .background(backgroundColor)
            .elovaireActionBump(
                interactionSource = interactionSource,
                label = "sleep_timer_action_bump",
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (emphasized) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QueueSongRow(
    song: Song,
    active: Boolean,
    isPlaying: Boolean,
    tint: Color,
    secondaryTint: Color,
    onClick: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromQueue: () -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .queueHighlight(active, tint)
            .elovaireClickable(
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(42.dp),
            contentAlignment = Alignment.Center,
        ) {
            ArtworkImage(
                uri = song.artUri,
                title = localizedAlbumTitle(song.album, LocalAppLanguage.current),
                modifier = Modifier.matchParentSize(),
                cornerRadius = ElovaireRadii.artworkSmall,
                placeholderIconSize = SmallArtworkPlaceholderIconSize,
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = active && isPlaying,
                modifier = Modifier.matchParentSize(),
                enter = fadeIn(animationSpec = motionSpecs.tween(MotionDuration.Fast)),
                exit = fadeOut(animationSpec = motionSpecs.tween(MotionDuration.Fast)),
            ) {
                PlaybackActiveArtworkOverlay(
                    modifier = Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(ElovaireRadii.artworkSmall)),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ExplicitTitleText(
                title = elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(song.title, song.id, LocalAppLanguage.current),
                isExplicit = song.isExplicit,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (active) tint else tint.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = localizedArtistName(song.artist, LocalAppLanguage.current),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = secondaryTint.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDuration(song.durationMs),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = secondaryTint.copy(alpha = 0.80f),
                maxLines = 1,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 40.dp),
            )
            QueueSongOverflowMenuButton(
                tint = tint,
                onAddToPlaylist = onAddToPlaylist,
                onRemoveFromQueue = onRemoveFromQueue,
            )
        }
    }
}

@Composable
private fun QueueSongOverflowMenuButton(
    tint: Color,
    onAddToPlaylist: () -> Unit,
    onRemoveFromQueue: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val motionSpecs = rememberMotionSpecs()
    var expanded by remember { mutableStateOf(false) }
    var shouldRenderMenu by remember { mutableStateOf(false) }
    val interactionSource = rememberElovaireInteractionSource()
    LaunchedEffect(expanded) {
        if (expanded) {
            shouldRenderMenu = true
        }
    }

    Box {
        Box(
            modifier = Modifier
                .size(48.dp)
                .elovairePressScale(
                    animationSpec = motionSpecs.tween(
                        durationMillis = MotionDuration.Standard,
                        easing = MotionEasing.RefinedDecelerate,
                    ),
                    interactionSource = interactionSource,
                    label = "queue_song_overflow_scale",
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = { expanded = true },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_ellipsis_vertical),
                contentDescription = mediaOptionsAccessibilityCopy(LocalAppLanguage.current).queueSong,
                tint = tint.copy(alpha = 0.82f),
                modifier = Modifier.size(18.dp),
            )
        }

        if (shouldRenderMenu) {
            OverflowContextMenuPopup(
                expanded = expanded,
                surfaceId = "player.queue_overflow",
                onDismissRequest = { expanded = false },
                onExitFinished = { shouldRenderMenu = false },
            ) {
                QueueContextMenuSurface(
                    modifier = Modifier.width(232.dp),
                ) {
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_list_plus,
                        text = uiPhrase(language, UiPhrase.AddToPlaylist),
                        tint = tint,
                        onClick = {
                            expanded = false
                            onAddToPlaylist()
                        },
                    )
                    DividerLine()
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_list_x,
                        text = uiPhrase(language, UiPhrase.RemoveFromList),
                        tint = tint,
                        onClick = {
                            expanded = false
                            onRemoveFromQueue()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueContextMenuSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DynamicBackdropSurface(
        modifier = modifier,
        shape = RoundedCornerShape(ElovaireRadii.card),
        borderColor = blurSurfaceBorderColor(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            content()
        }
    }
}

private fun seekCurrentPlaybackBy(
    playbackManager: NowPlayingPlayback,
    deltaMs: Long,
) {
    val progress = playbackManager.progressState.value
    val target = (progress.positionMs + deltaMs).coerceAtLeast(0L)
    playbackManager.seekTo(progress.durationMs.takeIf { it > 0L }?.let(target::coerceAtMost) ?: target)
}

// In short windows the header, transport and volume must not compete for remaining height.
@Composable
private fun ColumnScope.PlayerControlLayout(
    scrollState: ScrollState?,
    wide: Boolean,
    hidden: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (scrollState == null) {
        content()
        return
    }
    // The scroll container is itself a focus target. Gate its descendants too.
    val scroll = Modifier.fillMaxSize().verticalScroll(scrollState)
        .focusProperties { if (hidden) canFocus = false }
    if (!wide) {
        Column(scroll, verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
        return
    }
    androidx.compose.ui.layout.Layout(content = { content() }, modifier = scroll) { children, constraints ->
        val gap = 16.dp.roundToPx()
        val width = (constraints.maxWidth - gap) / 2
        val pane = constraints.copy(minWidth = 0, maxWidth = width, minHeight = 0)
        val header = children[0].measure(pane)
        val controls = children[1].measure(pane)
        val volume = children[2].measure(pane)
        val leftHeight = header.height + gap + volume.height
        val height = maxOf(constraints.minHeight, leftHeight, controls.height)
        layout(constraints.maxWidth, height) {
            val top = (height - leftHeight) / 2
            header.placeRelative(0, top)
            volume.placeRelative((width - volume.width) / 2, top + header.height + gap)
            controls.placeRelative(width + gap + (width - controls.width) / 2, (height - controls.height) / 2)
        }
    }
}

private val PlayerTransportSize = 62.dp

@Composable
private fun AudiobookTransportButton(
    iconResId: Int,
    seconds: Int,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(contentAlignment = Alignment.Center) {
        PlayerTransportButton(
            iconResId = iconResId,
            contentDescription = contentDescription,
            tint = tint,
            iconSize = 26.dp,
            onClick = onClick,
        )
        Text(
            text = seconds.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = elovaireScaledSp(8f),
                fontWeight = FontWeight.SemiBold,
            ),
            color = tint.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun PlayerTransportButton(
    iconResId: Int,
    primary: Boolean = false,
    contentDescription: String,
    tint: Color,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val motionSpecs = rememberMotionSpecs()
    Box(
        modifier = Modifier
            .size(PlayerTransportSize)
            .elovairePressScale(
                animationSpec = motionSpecs.tween(
                    durationMillis = MotionDuration.Standard,
                    easing = MotionEasing.RefinedDecelerate,
                ),
                interactionSource = interactionSource,
                label = "${contentDescription}_transport_scale",
            )
            .clip(CircleShape)
            .background(if (primary) tint else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = iconResId,
            transitionSpec = {
                fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Fast)) togetherWith
                    fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick))
            },
            label = "${contentDescription}_transport_icon",
        ) { currentIcon ->
            Icon(
                painter = painterResource(id = currentIcon),
                contentDescription = contentDescription,
                tint = if (primary) MaterialTheme.colorScheme.background else tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
internal fun FavoriteButton(
    isFavorite: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    albumTitle: String? = null,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val description = if (albumTitle == null) {
        listOf(songFavoriteAccessibilityLabel(isFavorite, LocalAppLanguage.current))
    } else {
        listOf(builtInSmartPlaylistTitle(BuiltInSmartPlaylistType.Favorites, LocalAppLanguage.current), albumTitle)
    }
    Box(
        modifier = modifier
            .size(48.dp)
            .elovairePillActionMotion(
                interactionSource = interactionSource,
                label = "favorite_button_bump",
            )
            .clip(CircleShape)
            .semantics {
                this[SemanticsProperties.ContentDescription] = description
                toggleableState = ToggleableState(isFavorite)
            }
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (albumTitle == null) {
            Box(
                Modifier.size(36.dp).background(tint.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { FavoriteIcon(isFavorite, tint, inline = false) }
        } else {
            FavoriteIcon(isFavorite, tint, inline = false)
        }
    }
}

@Composable
internal fun AlbumHeaderActionButton(
    iconResId: Int,
    contentDescription: String,
    tint: Color,
    backgroundColor: Color,
    iconSize: Dp = 20.dp,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()

    Box(
        modifier = Modifier
            .size(40.dp)
            .elovaireActionBump(
                interactionSource = interactionSource,
                label = "${contentDescription}_album_header_bump",
            )
            .clip(CircleShape)
            .background(backgroundColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
internal fun AlbumHeaderPlayButton(
    tint: Color,
    backgroundColor: Color,
    onClick: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val interactionSource = rememberElovaireInteractionSource()

    Surface(
        modifier = Modifier.elovaireActionBump(
            interactionSource = interactionSource,
            label = "album_play_button_bump",
        ),
        onClick = onClick,
        shape = RoundedCornerShape(ElovaireRadii.pill),
        color = backgroundColor,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier.padding(ElovaireSpacing.actionPadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_play),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = playLabel(language),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = tint,
            )
        }
    }
}

@Composable
internal fun inlineMediaActionSize(): Dp =
    if (LocalRootWindowSizeClass.current.width == RootWindowWidthClass.Compact) 40.dp else 48.dp

@Composable
internal fun InlineFavoriteSongButton(
    isFavorite: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val label = songFavoriteAccessibilityLabel(isFavorite, LocalAppLanguage.current)
    Box(
        modifier = Modifier
            .size(inlineMediaActionSize())
            .elovairePillActionMotion(
                interactionSource = interactionSource,
                label = "inline_favorite_bump",
            )
            .semantics {
                contentDescription = label
                toggleableState = ToggleableState(isFavorite)
            }
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        FavoriteIcon(isFavorite, tint, inline = true)
    }
}

@Composable
private fun FavoriteIcon(isFavorite: Boolean, tint: Color, inline: Boolean) {
    val motionSpecs = rememberMotionSpecs()
    AnimatedContent(
        targetState = isFavorite,
        transitionSpec = {
            (fadeIn(motionSpecs.fadeIn(MotionDuration.Standard)) +
                scaleIn(motionSpecs.refinedEnter(MotionDuration.Standard), initialScale = 0.94f)) togetherWith
                fadeOut(motionSpecs.fadeOut(MotionDuration.Quick))
        },
        label = "favorite_button_icon",
    ) { favorite ->
        Icon(
            painter = painterResource(
                id = if (favorite) R.drawable.ic_lucide_star_filled else R.drawable.ic_lucide_star,
            ),
            contentDescription = null,
            tint = if (inline) tint.copy(alpha = if (favorite) 1f else 0.82f) else tint,
            modifier = Modifier.size(if (inline) 18.dp else 20.dp),
        )
    }
}

private val OverflowMenuIconSize = 18.dp


@Composable
private fun OverflowContextMenuPopup(
    expanded: Boolean,
    surfaceId: String,
    onDismissRequest: () -> Unit,
    onExitFinished: () -> Unit,
    content: @Composable () -> Unit,
) {
    val placement = rememberAnchoredMenu(sort = false)
    val density = LocalDensity.current
    Popup(
        popupPositionProvider = placement,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        PopupCardMotionHost(
            surfaceId = surfaceId,
            visible = expanded,
            modifier = with(density) {
                Modifier.widthIn(max = placement.widthPx.toDp()).heightIn(max = placement.heightPx.toDp())
            },
            onExitFinished = onExitFinished,
        ) {
            content()
        }
    }
}

@Composable
internal fun AlbumOverflowMenuButton(
    menuOpen: androidx.compose.runtime.MutableState<Boolean>,
    album: Album,
    playlists: List<Playlist>,
    playlistSongsById: Map<Long, Song>,
    tint: Color,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: (Long) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction?,
    onDeleteAlbum: () -> Unit,
) {
    val language = LocalAppLanguage.current
    var expanded by menuOpen
    var shouldRenderMenu by remember(album.id) { mutableStateOf(false) }
    var showPlaylistDialog by remember(album.id) { mutableStateOf(false) }
    val interactionSource = rememberElovaireInteractionSource()

    LaunchedEffect(expanded) {
        if (expanded) {
            shouldRenderMenu = true
        }
    }

    Box {
        Box(
            modifier = Modifier
                .size(inlineMediaActionSize())
                .elovaireActionBump(
                    interactionSource = interactionSource,
                    label = "album_overflow_bump",
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = { expanded = true },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_ellipsis_vertical),
                contentDescription = mediaOptionsAccessibilityCopy(LocalAppLanguage.current).album,
                tint = tint.copy(alpha = 0.82f),
                modifier = Modifier.size(OverflowMenuIconSize),
            )
        }

        if (shouldRenderMenu) {
            OverflowContextMenuPopup(
                expanded = expanded,
                surfaceId = "player.album_overflow",
                onDismissRequest = { expanded = false },
                onExitFinished = { shouldRenderMenu = false },
            ) {
                FrostedContextMenuSurface(
                    modifier = Modifier.width(208.dp),
                ) {
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_plus,
                        text = uiPhrase(language, UiPhrase.AddToQueue),
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            expanded = false
                            onAddToQueue()
                        },
                    )
                    DividerLine()
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_list_music,
                        text = uiPhrase(language, UiPhrase.AddToPlaylist),
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            expanded = false
                            showPlaylistDialog = true
                        },
                    )
                    DividerLine()
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_trash_2,
                        text = uiPhrase(language, UiPhrase.DeleteAlbum),
                        tint = DestructiveRed,
                        containerColor = DestructiveRed.copy(alpha = 0.2f),
                        cornerRadius = (ElovaireRadii.card * 0.72f) - 2.dp,
                        bottomPadding = 10.dp,
                        onClick = {
                            expanded = false
                            onDeleteAlbum()
                        },
                    )
                }
            }
        }
    }

    AddToPlaylistPickerDialog(
        visible = showPlaylistDialog,
        playlists = playlists,
        playlistSongsById = playlistSongsById,
        onDismiss = { showPlaylistDialog = false },
        onPlaylistSelected = { playlistId ->
            onAddToPlaylist(playlistId).await()
        },
        onCreatePlaylist = onCreatePlaylist,
    )
}

@Composable
internal fun SongOverflowMenuButton(
    song: Song,
    tint: Color,
    showGoToAlbum: Boolean = true,
    menuOpen: androidx.compose.runtime.MutableState<Boolean> = remember(song.id) { mutableStateOf(false) },
) {
    val actions = LocalSongMenuActions.current
    val language = LocalAppLanguage.current
    var expanded by menuOpen
    var shouldRenderMenu by remember(song.id) { mutableStateOf(false) }
    var showPlaylistDialog by remember(song.id) { mutableStateOf(false) }
    var showOfflineDialog by remember(song.id) { mutableStateOf(false) }
    val interactionSource = rememberElovaireInteractionSource()
    LaunchedEffect(expanded) {
        if (expanded) {
            shouldRenderMenu = true
        }
    }

    Box {
        Box(
            modifier = Modifier
                .size(inlineMediaActionSize())
                .elovaireActionBump(
                    interactionSource = interactionSource,
                    label = "song_overflow_bump",
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        expanded = true
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_ellipsis_vertical),
                contentDescription = mediaOptionsAccessibilityCopy(LocalAppLanguage.current).song,
                tint = tint.copy(alpha = 0.82f),
                modifier = Modifier.size(OverflowMenuIconSize),
            )
        }

        if (shouldRenderMenu) {
            OverflowContextMenuPopup(
                expanded = expanded,
                surfaceId = "player.song_overflow",
                onDismissRequest = { expanded = false },
                onExitFinished = { shouldRenderMenu = false },
            ) {
                FrostedContextMenuSurface(
                    modifier = Modifier.width(208.dp),
                ) {
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_list_music,
                        text = uiPhrase(language, UiPhrase.AddToPlaylist),
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            expanded = false
                            showPlaylistDialog = true
                        },
                    )
                    DividerLine()
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_plus,
                        text = uiPhrase(language, UiPhrase.AddToQueue),
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            expanded = false
                            actions.onAddToQueue(song)
                        },
                    )
                    if (showGoToAlbum) {
                        SongContextMenuItem(
                            iconResId = R.drawable.ic_lucide_disc_album,
                            text = uiPhrase(language, UiPhrase.GoToAlbum),
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                expanded = false
                                actions.onGoToAlbum(song)
                            },
                        )
                    }
                    if (actions.offline?.supports(song) == true) {
                        SongContextMenuItem(
                            iconResId = R.drawable.ic_lucide_download,
                            text = elovaire.music.droidbeauty.app.ui.i18n.offlineDownloadActionLabel(language),
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                expanded = false
                                showOfflineDialog = true
                            },
                        )
                    }
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_trash_2,
                        text = uiPhrase(language, actions.deletePhrase),
                        tint = DestructiveRed,
                        containerColor = DestructiveRed.copy(alpha = 0.2f),
                        cornerRadius = (ElovaireRadii.card * 0.72f) - 2.dp,
                        bottomPadding = 10.dp,
                        onClick = {
                            expanded = false
                            actions.onDeleteFromLibrary(song)
                        },
                    )
                }
            }
        }
    }

    if (showOfflineDialog) {
        actions.offline?.let { offline ->
            OfflineTrackDialog(song, offline, onDismiss = { showOfflineDialog = false })
        }
    }

    AddToPlaylistPickerDialog(
        visible = showPlaylistDialog,
        playlists = actions.playlists,
        playlistSongsById = actions.songsById,
        onDismiss = { showPlaylistDialog = false },
        onPlaylistSelected = { playlistId ->
            actions.onAddToPlaylist(playlistId, song).await()
        },
        onCreatePlaylist = actions.onCreatePlaylist,
    )
}

@Composable
private fun FrostedContextMenuSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(ElovaireRadii.card)
    DynamicBackdropSurface(
        modifier = modifier,
        shape = shape,
        borderColor = blurSurfaceBorderColor(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            content()
        }
    }
}

@Composable
internal fun TopBarContextMenuOverlay(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenChangelog: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val motionTransitions = rememberMotionTransitions()
    val language = LocalAppLanguage.current
    val settingsCopy = remember(language) { settingsCopy(language) }
    BackHandler(enabled = expanded, onBack = onDismiss)
    Box(
        modifier = modifier,
    ) {
        ElovaireAnimatedVisibility(
            visible = expanded,
            modifier = Modifier.fillMaxSize(),
            enter = motionTransitions.overlayFadeEnter(initialAlpha = 0.86f),
            exit = motionTransitions.overlayFadeExit(),
            label = "TopBarContextMenuScrim",
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }
        PopupCardMotionHost(
            surfaceId = "root.top_bar_menu",
            visible = expanded,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 6.dp, end = 10.dp),
        ) {
            FrostedContextMenuSurface(
                modifier = Modifier.width(190.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { testTagsAsResourceId = true }
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    SongContextMenuItem(
                        modifier = Modifier.testTag("top_menu_settings"),
                        iconResId = R.drawable.ic_lucide_settings,
                        text = settingsCopy.settings,
                        tint = MaterialTheme.colorScheme.onSurface,
                        topPadding = 8.dp,
                        onClick = onOpenSettings,
                    )
                    DividerLine()
                    SongContextMenuItem(
                        modifier = Modifier.testTag("top_menu_equalizer"),
                        iconResId = R.drawable.ic_lucide_audio_waveform,
                        text = settingsCopy.equalizer,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenEqualizer,
                    )
                    DividerLine()
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_list,
                        text = settingsCopy.changelog,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenChangelog,
                    )
                    DividerLine()
                    SongContextMenuItem(
                        iconResId = R.drawable.ic_lucide_info,
                        text = uiPhrase(language, UiPhrase.About),
                        tint = MaterialTheme.colorScheme.onSurface,
                        topPadding = 6.dp,
                        bottomPadding = 8.dp,
                        onClick = onOpenAbout,
                    )
                }
            }
        }
    }
}

@Composable
private fun SongContextMenuItem(
    modifier: Modifier = Modifier,
    @DrawableRes iconResId: Int,
    text: String,
    tint: Color,
    containerColor: Color = Color.Transparent,
    cornerRadius: Dp = ElovaireRadii.card * 0.72f,
    topPadding: Dp = 4.dp,
    bottomPadding: Dp = 4.dp,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val motionSpecs = rememberMotionSpecs()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 10.dp, top = topPadding, end = 10.dp, bottom = bottomPadding)
            .elovairePressScale(
                pressedScale = 0.985f,
                animationSpec = motionSpecs.tween(
                    durationMillis = MotionDuration.Standard,
                    easing = MotionEasing.RefinedDecelerate,
                ),
                interactionSource = interactionSource,
                label = "${text}_context_menu_scale",
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = iconResId),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                color = tint,
            )
        }
    }
}

private data class LyricsContentState(
    val songKey: String?,
    val lyrics: LyricsUiState,
    val editing: Boolean,
)

@Composable
internal fun LyricsOverlay(
    playbackManager: NowPlayingPlayback,
    song: Song?,
    lyricsUiState: LyricsUiState,
    lyricsEditorUiState: LyricsEditorUiState,
    activeLyricsLineIndex: State<Int>,
    tintColor: Color,
    contentColor: Color,
    secondaryContentColor: Color,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onHideLyrics: () -> Unit,
    onSaveLyrics: (String) -> Unit,
    onClearLyricsEditorError: () -> Unit,
    backdropHazeState: HazeState? = null,
    tabletopHinge: androidx.compose.ui.geometry.Rect? = null,
    showPlaybackControls: Boolean = true,
    isActive: Boolean = true,
) {
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val language = LocalAppLanguage.current
    val copy = remember(language) { rootUiCopy(language) }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val songKey = remember(song) { song?.toLyricsIdentity()?.cacheKeys?.first() }
    val currentLyricsState = if (lyricsUiState is LyricsUiState.Ready && lyricsUiState.songKey != songKey) {
        LyricsUiState.Loading
    } else {
        lyricsUiState
    }
    val hideButtonArea = 112.dp
    val lyricsBottomBlurArea = 92.dp
    val lyricsTopSoftEdgeHeight = 20.dp
    val lyricsDividerBottomGap = 14.dp
    val lyricsButtonArea = 72.dp
    val navigationBarInset = navigationBarInsetDp()
    val bottomBlurSurfaceHeight = lyricsBottomBlurArea + navigationBarInset
    val lyricsHazeState = backdropHazeState ?: rememberHazeState()
    val surface = MaterialTheme.colorScheme.surface
    val listState = rememberSaveable(songKey, saver = LazyListState.Saver) { LazyListState() }
    var lyricsOverlayTopPx by remember(songKey) { mutableFloatStateOf(0f) }
    var lyricsWindowBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var lyricsViewportTopPx by remember(songKey) { mutableFloatStateOf(0f) }
    var autoScrollHeld by remember(songKey) { mutableStateOf(false) }
    var autoScrollResumeJob by remember(songKey) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var userLyricsScrollActive by remember(songKey) { mutableStateOf(false) }
    val lyricsEditState = key(songKey) {
        Triple(
            rememberSaveable { mutableStateOf(false) },
            rememberSaveable { mutableStateOf("") },
            rememberSaveable { mutableLongStateOf(lyricsEditorUiState.savedRevision) },
        )
    }
    var isEditingLyrics by lyricsEditState.first
    var lyricsDraft by lyricsEditState.second
    var observedSaveRevision by lyricsEditState.third
    val canSubmitLyricsEdit = !lyricsEditorUiState.isSaving &&
        (lyricsDraft.isNotBlank() || currentLyricsState is LyricsUiState.Ready)
    val density = LocalDensity.current
    val tabletopUpperHeight = tabletopHinge?.let { hinge ->
        val bounds = lyricsWindowBounds
        if (bounds != null && hinge.left < bounds.right && hinge.right > bounds.left &&
            hinge.top - bounds.top >= with(density) { 160.dp.toPx() } &&
            bounds.bottom - hinge.bottom >= with(density) { 300.dp.toPx() }
        ) {
            with(density) { (hinge.top - bounds.top).toDp() }
        } else null
    }

    BackHandler(enabled = isActive) {
        if (isEditingLyrics) {
            isEditingLyrics = false
            onClearLyricsEditorError()
        } else {
            onHideLyrics()
        }
    }

    LaunchedEffect(currentLyricsState, songKey, isEditingLyrics) {
        if (!isEditingLyrics) {
            lyricsDraft = (currentLyricsState as? LyricsUiState.Ready)
                ?.payload
                ?.toEmbeddedLyricsText()
                .orEmpty()
        }
    }
    LaunchedEffect(lyricsEditorUiState.savedRevision) {
        if (lyricsEditorUiState.savedRevision > observedSaveRevision) {
            observedSaveRevision = lyricsEditorUiState.savedRevision
            isEditingLyrics = false
            focusManager.clearFocus(force = true)
        }
    }

    LaunchedEffect(listState.isScrollInProgress, userLyricsScrollActive) {
        if (userLyricsScrollActive && !listState.isScrollInProgress) {
            autoScrollResumeJob?.cancel()
            autoScrollResumeJob = scope.launch {
                delay(1_600L)
                autoScrollHeld = false
                userLyricsScrollActive = false
            }
        }
    }

    DisposableEffect(songKey) {
        onDispose { autoScrollResumeJob?.cancel() }
    }

    val lyricsScrollObserver = remember(songKey) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    autoScrollHeld = true
                    userLyricsScrollActive = true
                    autoScrollResumeJob?.cancel()
                }
                return Offset.Zero
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                lyricsOverlayTopPx = coordinates.boundsInRoot().top
                if (tabletopHinge != null) lyricsWindowBounds = coordinates.boundsInWindow()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(lyricsHazeState, zIndex = 2f)
                .then(if (backdropHazeState == null) Modifier.background(surface) else Modifier)
                .drawWithCache {
                    val veil = Brush.verticalGradient(
                        listOf(
                            tintColor.copy(alpha = 0.38f),
                            tintColor.copy(alpha = 0.20f),
                            tintColor.copy(alpha = 0.44f),
                        ),
                    )
                    onDrawBehind { drawRect(veil) }
                },
        ) {
            // Constrain the editor and Cancel to the same usable rectangle. Apply IME
            // insets before the tabletop cap so a keyboard below the hinge isn't counted twice.
            Column(
                modifier = Modifier
                    .then(if (tabletopUpperHeight != null) Modifier.align(Alignment.TopCenter).widthIn(max = 600.dp) else Modifier)
                    .fillMaxWidth()
                    .then(if (isEditingLyrics) Modifier.imePadding().navigationBarsPadding() else Modifier)
                    .then(tabletopUpperHeight?.let { Modifier.height(it) } ?: Modifier.fillMaxHeight())
                    .statusBarsPadding()
                    .then(if (isEditingLyrics) Modifier.padding(bottom = lyricsButtonArea) else Modifier.navigationBarsPadding())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_circle_play),
                            contentDescription = null,
                            tint = secondaryContentColor,
                            modifier = Modifier.size(18.dp),
                        )
                        AnimatedContent(
                            targetState = song?.let { elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(it.title, it.id, language) to it.artist },
                            modifier = Modifier.weight(1f),
                            transitionSpec = {
                                (fadeIn(animationSpec = motionSpecs.tween(MotionDuration.Standard)) +
                                    slideInVertically(
                                        animationSpec = motionSpecs.tween(MotionDuration.Medium, easing = MotionEasing.RefinedDecelerate),
                                        initialOffsetY = { it / 8 },
                                    )) togetherWith fadeOut(animationSpec = motionSpecs.tween(MotionDuration.Quick))
                            },
                            label = "lyrics_track_header",
                        ) { metadata ->
                            if (metadata != null) Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Text(
                                    text = metadata.first,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = localizedArtistName(metadata.second, language),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = secondaryContentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    ElovaireAnimatedVisibility(
                        visible = isEditingLyrics || currentLyricsState is LyricsUiState.Ready,
                        enter = motionTransitions.contextMenuEnter(),
                        exit = motionTransitions.contextMenuExit(),
                        label = "lyrics_edit_action_visibility",
                    ) {
                        LyricsEditorActionButton(
                            iconResId = if (isEditingLyrics) {
                                R.drawable.ic_lucide_check
                            } else {
                                R.drawable.ic_lucide_square_pen
                            },
                            contentDescription = if (isEditingLyrics) copy.save else editLyricsAccessibilityLabel(language),
                            tint = contentColor,
                            enabled = !isEditingLyrics || canSubmitLyricsEdit,
                            onClick = {
                                if (isEditingLyrics) {
                                    onSaveLyrics(lyricsDraft)
                                } else {
                                    lyricsDraft = (currentLyricsState as? LyricsUiState.Ready)
                                        ?.payload
                                        ?.toEmbeddedLyricsText()
                                        .orEmpty()
                                    onClearLyricsEditorError()
                                    isEditingLyrics = true
                                }
                            },
                        )
                    }
                }

                Box(
                    Modifier.padding(top = 14.dp, bottom = lyricsDividerBottomGap)
                        .fillMaxWidth()
                        .height(with(density) { 1.toDp() })
                        .background(contentColor.copy(alpha = 0.18f)),
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("lyrics_content_viewport")
                        .onGloballyPositioned { coordinates ->
                            lyricsViewportTopPx = coordinates.boundsInRoot().top
                        },
                ) {
                    AnimatedContent(
                        targetState = LyricsContentState(songKey, currentLyricsState, isEditingLyrics),
                        transitionSpec = {
                            fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Standard)) togetherWith
                                fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick))
                        },
                        contentKey = { it },
                        modifier = Modifier.fillMaxSize().clipToBounds(),
                        label = "lyrics_content_state",
                    ) { content ->
                        if (content.editing) {
                            LyricsTextEditor(
                                value = lyricsDraft,
                                onValueChange = {
                                    lyricsDraft = it
                                    onClearLyricsEditorError()
                                },
                                contentColor = contentColor,
                                errorMessage = lyricsEditorUiState.errorMessage?.let { localizedLyricsSaveError(it, language) },
                            )
                        } else when (val state = content.lyrics) {
                            LyricsUiState.Empty -> {
                                LyricsUnavailableContent(
                                    noLyricsText = copy.noLyrics,
                                    contentColor = contentColor,
                                    onAddLyrics = {
                                        lyricsDraft = ""
                                        onClearLyricsEditorError()
                                        isEditingLyrics = true
                                    },
                                )
                            }
                            LyricsUiState.Hidden, LyricsUiState.Loading -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = copy.loadingLyrics,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = contentColor,
                                    )
                                }
                            }

                            is LyricsUiState.Ready -> {
                                if (state.payload.lines.isEmpty()) {
                                    LyricsUnavailableContent(
                                        noLyricsText = copy.noLyrics,
                                        contentColor = contentColor,
                                        onAddLyrics = {
                                            lyricsDraft = ""
                                            onClearLyricsEditorError()
                                            isEditingLyrics = true
                                        },
                                    )
                                } else {
                                    LyricsReadyContent(
                                        songKey = content.songKey,
                                        payload = state.payload,
                                        activeLyricLineIndex = if (content.songKey == songKey) activeLyricsLineIndex.value else -1,
                                        listState = remember(content.songKey) { listState },
                                        autoScrollHeld = autoScrollHeld || !isActive || isEditingLyrics ||
                                            content.songKey != songKey || currentLyricsState != state,
                                        setAutoScrollHeld = { autoScrollHeld = it },
                                        autoScrollResumeJob = autoScrollResumeJob,
                                        setAutoScrollResumeJob = { autoScrollResumeJob = it },
                                        setUserLyricsScrollActive = { userLyricsScrollActive = it },
                                        lyricsScrollObserver = lyricsScrollObserver,
                                        hideButtonArea = if (tabletopUpperHeight != null) 0.dp else hideButtonArea,
                                        topSoftEdgeHeight = lyricsTopSoftEdgeHeight,
                                        lyricsBottomBlurArea = if (tabletopUpperHeight != null) 20.dp else lyricsBottomBlurArea,
                                        contentColor = contentColor,
                                        onSeekTo = { position ->
                                            if (content.songKey == songKey && currentLyricsState == state && !isEditingLyrics) {
                                                onSeekTo(position)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val lyricsTopEdgeOffsetPx = lyricsViewportTopPx - lyricsOverlayTopPx -
            with(density) { lyricsDividerBottomGap.toPx() }
        val lyricsTopEdgeOffset = with(density) { lyricsTopEdgeOffsetPx.toDp() }
        ElovaireAnimatedVisibility(
            visible = isActive && !isEditingLyrics && lyricsTopEdgeOffsetPx > 0f,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = lyricsTopEdgeOffset)
                .fillMaxWidth()
                .height(lyricsTopSoftEdgeHeight)
                .zIndex(3f),
            enter = fadeIn(animationSpec = motionSpecs.tween(MotionDuration.Standard)),
            exit = fadeOut(animationSpec = motionSpecs.tween(MotionDuration.Fast)),
            label = "lyrics_top_soft_edge_visibility",
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val edgeMask = rememberSoftEdgeBlurMask(
                    startIntensity = 1f,
                    endIntensity = 0f,
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .hazeBlur(
                            input = HazeInput.Sources(lyricsHazeState),
                            style = HazeBlurStyle {
                                blurRadius(34.dp)
                                backgroundColor(surface.copy(alpha = 0.42f))
                                colorEffects(listOf(
                                    HazeColorEffect.tint(surface.copy(alpha = 0.12f)),
                                    HazeColorEffect.tint(tintColor.copy(alpha = 0.025f)),
                                ))
                                noiseFactor(0.012f)
                            },
                            performanceMode = HazePerformanceMode.Balanced,
                        )
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = edgeMask,
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    surface.copy(alpha = 0.7f),
                                    surface.copy(alpha = 0.18f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomBlurSurfaceHeight)
                .clipToBounds()
                .zIndex(3f),
        ) {
            ElovaireAnimatedVisibility(
                visible = !isEditingLyrics,
                modifier = Modifier.matchParentSize(),
                enter = motionTransitions.standardEnter(),
                exit = motionTransitions.standardExit(),
                label = "lyrics_bottom_shadow_visibility",
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val edgeMask = rememberSoftEdgeBlurMask(
                        startIntensity = 0f,
                        endIntensity = 1f,
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .hazeBlur(
                                input = HazeInput.Sources(lyricsHazeState),
                                style = HazeBlurStyle {
                                    blurRadius(34.dp)
                                    backgroundColor(surface.copy(alpha = 0.42f))
                                    colorEffects(listOf(
                                        HazeColorEffect.tint(surface.copy(alpha = 0.12f)),
                                        HazeColorEffect.tint(tintColor.copy(alpha = 0.025f)),
                                    ))
                                    noiseFactor(0.012f)
                                },
                                performanceMode = HazePerformanceMode.Balanced,
                            )
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = edgeMask,
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        surface.copy(alpha = 0.18f),
                                        surface.copy(alpha = 0.7f),
                                    ),
                                ),
                            ),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(hideButtonArea + navigationBarInset)
                .padding(bottom = navigationBarInset)
                .zIndex(4f),
        ) {
            ElovaireAnimatedVisibility(
                visible = isActive && !isEditingLyrics,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(lyricsButtonArea)
                    .offset(y = (-42).dp)
                    .padding(horizontal = 20.dp),
                enter = fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Standard)) +
                    slideInVertically(animationSpec = motionSpecs.tween(MotionDuration.Standard)) { it / 8 },
                exit = fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Fast)),
                label = "lyrics_transport_controls_visibility",
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showPlaybackControls) {
                        LyricsControlButton(
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            lyricsHazeState = lyricsHazeState,
                            contentColor = contentColor,
                            onClick = onTogglePlayback,
                            label = "lyrics_play_pause",
                        ) {
                            LyricsPlaybackProgressRing(playbackManager, contentColor)
                            AnimatedContent(
                                targetState = isPlaying,
                                transitionSpec = {
                                    fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Fast)) togetherWith
                                        fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick))
                                },
                                contentAlignment = Alignment.Center,
                                label = "lyrics_play_pause_icon",
                            ) { playing ->
                                Icon(
                                    painter = painterResource(
                                        id = if (playing) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_play,
                                    ),
                                    contentDescription = if (playing) pauseLabel(language) else playLabel(language),
                                    tint = contentColor,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        LyricsSkipControl(
                            lyricsHazeState = lyricsHazeState,
                            contentColor = contentColor,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                        )
                    }
                        LyricsControlButton(
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            lyricsHazeState = lyricsHazeState,
                            contentColor = contentColor,
                            onClick = onHideLyrics,
                            label = "lyrics_hide",
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_log_out),
                                contentDescription = copy.hideLyrics,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .then(tabletopUpperHeight?.let { Modifier.height(it) } ?: Modifier.fillMaxHeight())
                .zIndex(4f),
        ) {
            ElovaireAnimatedVisibility(
                visible = isEditingLyrics,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(hideButtonArea),
                enter = motionTransitions.standardEnter(),
                exit = motionTransitions.standardExit(),
                label = "cancel_lyrics_edit_action_visibility",
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(lyricsButtonArea)
                            .offset(y = (-22).dp)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val cancelLyricsInteractionSource = rememberElovaireInteractionSource()
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(ElovaireRadii.pill))
                                .then(
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        Modifier.hazeBlur(
                                            input = HazeInput.Sources(lyricsHazeState),
                                            style = HazeBlurStyle {
                                                blurRadius(34.dp)
                                                backgroundColor(surface.copy(alpha = 0.18f))
                                                colorEffects(listOf(
                                                    HazeColorEffect.tint(surface.copy(alpha = 0.08f)),
                                                    HazeColorEffect.tint(contentColor.copy(alpha = 0.02f)),
                                                ))
                                                noiseFactor(0.012f)
                                            },
                                            performanceMode = HazePerformanceMode.Quality,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Surface(
                                onClick = {
                                    isEditingLyrics = false
                                    focusManager.clearFocus(force = true)
                                    onClearLyricsEditorError()
                                },
                                interactionSource = cancelLyricsInteractionSource,
                                modifier = Modifier.elovaireActionBump(
                                    interactionSource = cancelLyricsInteractionSource,
                                    label = "cancel_lyrics_edit_bump",
                                ),
                                shape = RoundedCornerShape(ElovaireRadii.pill),
                                color = contentColor.copy(alpha = 0.18f),
                                contentColor = contentColor,
                            ) {
                                Text(
                                    text = uiPhrase(language, UiPhrase.Cancel),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.padding(ElovaireSpacing.actionPadding),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsUnavailableContent(
    noLyricsText: String,
    contentColor: Color,
    onAddLyrics: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val action = lyricsAccessibilityCopy(LocalAppLanguage.current).addLyrics
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = noLyricsText,
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
                modifier = Modifier.fillMaxWidth(0.8f),
                textAlign = TextAlign.Center,
            )
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = 0.12f))
                    .elovaireClickable(role = Role.Button, onClick = onAddLyrics)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_lucide_plus), null, Modifier.size(16.dp), tint = contentColor)
                Text(
                    text = action,
                    color = contentColor,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = action },
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class)
internal fun LyricsSkipControl(
    lyricsHazeState: HazeState,
    contentColor: Color,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
) {
    val shape = RoundedCornerShape(ElovaireRadii.pill)
    val language = LocalAppLanguage.current
    val navigationCopy = remember(language) { playbackNavigationAccessibilityCopy(language) }
    Box(
        modifier = Modifier
            .width(144.dp)
            .height(44.dp),
    ) {
        DynamicBackdropSurface(
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            hazeState = lyricsHazeState,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = shape,
                color = contentColor.copy(alpha = 0.08f),
                contentColor = contentColor,
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val previousInteractionSource = rememberElovaireInteractionSource()
                    Surface(
                        onClick = onSkipPrevious,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .elovaireActionBump(
                                interactionSource = previousInteractionSource,
                                label = "lyrics_previous_bump",
                            ),
                        shape = RoundedCornerShape(0.dp),
                        color = Color.Transparent,
                        contentColor = contentColor,
                        interactionSource = previousInteractionSource,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_skip_back),
                                contentDescription = navigationCopy.previous,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    val nextInteractionSource = rememberElovaireInteractionSource()
                    Surface(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .elovaireActionBump(
                                interactionSource = nextInteractionSource,
                                label = "lyrics_next_bump",
                            ),
                        shape = RoundedCornerShape(0.dp),
                        color = Color.Transparent,
                        contentColor = contentColor,
                        interactionSource = nextInteractionSource,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_skip_forward),
                                contentDescription = navigationCopy.next,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier.align(Alignment.Center)
                    .width(1.dp).height(16.dp)
                    .background(contentColor.copy(alpha = 0.3f)),
            )
        }
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class)
internal fun LyricsControlButton(
    modifier: Modifier,
    shape: Shape,
    lyricsHazeState: HazeState,
    contentColor: Color,
    onClick: () -> Unit,
    label: String,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    Box(
        modifier = modifier,
    ) {
        DynamicBackdropSurface(
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            hazeState = lyricsHazeState,
        ) {
            Surface(
                onClick = onClick,
                interactionSource = interactionSource,
                modifier = Modifier
                    .fillMaxSize()
                    .elovaireActionBump(
                        interactionSource = interactionSource,
                        label = label,
                    ),
                shape = shape,
                color = contentColor.copy(alpha = 0.08f),
                contentColor = contentColor,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun LyricsPlaybackProgressRing(
    playbackManager: NowPlayingPlayback,
    contentColor: Color,
) {
    val progress by playbackManager.progressState.collectAsStateWithLifecycle()
    val fraction = remember(progress.displayPositionMs, progress.durationMs) {
        if (progress.durationMs > 0L) {
            (progress.displayPositionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokeWidth = size.minDimension * 0.1f
        val arcInset = strokeWidth / 2f + 2.2f
        val arcSize = Size(
            width = size.width - (arcInset * 2f),
            height = size.height - (arcInset * 2f),
        )
        drawArc(
            color = contentColor.copy(alpha = 0.18f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(arcInset, arcInset),
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        drawArc(
            color = contentColor,
            startAngle = -90f,
            sweepAngle = 360f * fraction,
            useCenter = false,
            topLeft = Offset(arcInset, arcInset),
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun LyricsEditorActionButton(
    @DrawableRes iconResId: Int,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    Box(
        modifier = Modifier
            .size(44.dp)
            .elovaireActionBump(
                enabled = enabled,
                interactionSource = interactionSource,
                label = "lyrics_editor_action_bump",
            )
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconResId),
            contentDescription = contentDescription,
            tint = tint.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun LyricsTextEditor(
    value: String,
    onValueChange: (String) -> Unit,
    contentColor: Color,
    errorMessage: String?,
) {
    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        focusRequester.requestFocus()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.titleMedium.copy(
                color = contentColor,
                fontWeight = FontWeight.Medium,
                lineHeight = elovaireScaledSp(26f),
            ),
            cursorBrush = SolidColor(contentColor),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .focusRequester(focusRequester)
                .background(contentColor.copy(alpha = 0.07f), RoundedCornerShape(ElovaireRadii.input))
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .ensureSingleItemRubberBand(scrollState)
                .verticalScroll(scrollState, overscrollEffect = null),
        )
        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor.copy(alpha = 0.7f),
            )
        }
    }
}

private enum class LyricsFollowAction { None, Jump, Animate }

@Composable
private fun LyricsReadyContent(
    songKey: String?,
    payload: LyricsPayload,
    activeLyricLineIndex: Int,
    listState: LazyListState,
    autoScrollHeld: Boolean,
    setAutoScrollHeld: (Boolean) -> Unit,
    autoScrollResumeJob: kotlinx.coroutines.Job?,
    setAutoScrollResumeJob: (kotlinx.coroutines.Job?) -> Unit,
    setUserLyricsScrollActive: (Boolean) -> Unit,
    lyricsScrollObserver: NestedScrollConnection,
    hideButtonArea: Dp,
    topSoftEdgeHeight: Dp,
    lyricsBottomBlurArea: Dp,
    contentColor: Color,
    onSeekTo: (Long) -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    val density = LocalDensity.current
    val autoScrollTopInsetPx = with(density) { topSoftEdgeHeight.roundToPx() }
    val latestActiveLineIndex = rememberUpdatedState(activeLyricLineIndex)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    var pendingSeekIndex by remember(songKey, payload) { mutableStateOf<Int?>(null) }
    LaunchedEffect(pendingSeekIndex, activeLyricLineIndex) {
        val target = pendingSeekIndex ?: return@LaunchedEffect
        if (activeLyricLineIndex != target) delay(1_600L)
        if (pendingSeekIndex == target) pendingSeekIndex = null
    }
    LaunchedEffect(songKey, payload, listState, autoScrollTopInsetPx, autoScrollHeld, pendingSeekIndex) {
        if (autoScrollHeld || pendingSeekIndex != null || !payload.isSynced) return@LaunchedEffect
        snapshotFlow { latestActiveLineIndex.value }
            .distinctUntilChanged()
            .collectLatest { index ->
                if (index !in payload.lines.indices) return@collectLatest
                snapshotFlow {
                    val visible = listState.layoutInfo.visibleItemsInfo
                    val position = visible.indexOfFirst { it.index == index }
                    when {
                        visible.isEmpty() -> LyricsFollowAction.None
                        position < 0 -> LyricsFollowAction.Jump
                        shouldPageLyricsToActiveLine(position, visible.size) -> LyricsFollowAction.Animate
                        else -> LyricsFollowAction.None
                    }
                }.distinctUntilChanged().collect { action ->
                    when (action) {
                        LyricsFollowAction.None -> Unit
                        LyricsFollowAction.Jump -> listState.scrollToItem(index, -autoScrollTopInsetPx)
                        LyricsFollowAction.Animate -> listState.animateScrollToItem(index, -autoScrollTopInsetPx)
                    }
                }
            }
    }

    val bottomMaskHeightPx = with(LocalDensity.current) {
        (hideButtonArea + lyricsBottomBlurArea).toPx()
    }
    LazyColumn(
        state = listState,
        overscrollEffect = null,
        modifier = Modifier
            .testTag("lyrics_lines_list")
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithCache {
                val maskStartY = (size.height - bottomMaskHeightPx).coerceAtLeast(0f)
                val edgeMask = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startY = maskStartY,
                    endY = size.height,
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(
                        brush = edgeMask,
                        topLeft = Offset(0f, maskStartY),
                        size = androidx.compose.ui.geometry.Size(size.width, size.height - maskStartY),
                        blendMode = BlendMode.DstOut,
                    )
                }
            }
            .nestedScroll(lyricsScrollObserver)
            .ensureSingleItemRubberBand(listState),
        contentPadding = PaddingValues(
            top = 12.dp,
            bottom = hideButtonArea + lyricsBottomBlurArea,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(
            items = payload.lines,
            key = { _, line -> "${line.index}:${line.startTimeMs}:${line.text}" },
            contentType = { _, _ -> "lyric_line" },
        ) { index, line ->
            val isActive = payload.isSynced && index == activeLyricLineIndex
            val lineAlpha = animateFloatAsState(
                targetValue = when {
                    !payload.isSynced -> 0.92f
                    isActive -> 1f
                    else -> 0.60f
                },
                animationSpec = motionSpecs.tween(MotionDuration.Medium, easing = MotionEasing.RefinedDecelerate),
                label = "lyrics_line_alpha_$index",
            )
            Text(
                text = line.text,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier
                    .animateItem(placementSpec = motionSpecs.listPlacement())
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = lineAlpha.value
                    }
                    .clickable(
                        enabled = payload.isSynced && line.startTimeMs != null,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        lyricsSeekPositionMs(
                            lines = payload.lines,
                            index = index,
                            isSynced = payload.isSynced,
                        )?.let { seekPositionMs ->
                            pendingSeekIndex = index
                            setAutoScrollHeld(false)
                            setUserLyricsScrollActive(false)
                            autoScrollResumeJob?.cancel()
                            setAutoScrollResumeJob(null)
                            latestOnSeekTo(seekPositionMs)
                        }
                    },
            )
        }
    }
}

// Reserve the final bounds during entry. Read progress only at the preceding section's
// reveal boundary, so each hidden group mounts before its own fade without a per-frame read.
@Composable
private fun deferPlayerControl(
    expanding: Boolean,
    progress: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    threshold: Float,
): Boolean {
    if (!expanding || LocalMotionRuntime.current.reduceMotion) return false
    val waiting by remember(progress, threshold) { derivedStateOf { progress.value < threshold } }
    return waiting
}

@Composable
private fun PlayerSecondaryActionButton(
    iconResId: Int,
    contentDescription: String,
    tint: Color,
    showBackground: Boolean? = null,
    close: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = rememberElovaireInteractionSource()
    val motion = rememberMotionSpecs()
    val highlight = animateFloatAsState(
        targetValue = if (showBackground == true) 1f else 0f,
        animationSpec = motion.tween(MotionDuration.Component, easing = MotionEasing.RefinedDecelerate),
        label = "player_action_highlight",
    )
    Box(
        modifier = Modifier.size(48.dp)
            .elovairePressScale(interactionSource = interaction, label = "player_action_press",
                animationSpec = motion.pressDown())
            .drawBehind {
                drawCircle(
                    color = tint.copy(alpha = if (close) 0.13f else 0.16f * highlight.value),
                    radius = 18.dp.toPx(),
                )
                if (highlight.value > 0f) {
                    drawCircle(tint, 1.5.dp.toPx() * highlight.value, Offset(center.x, center.y + 21.dp.toPx()))
                }
            }
            .semantics { if (showBackground != null) selected = showBackground }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(iconResId),
            contentDescription = contentDescription,
            tint = tint.copy(alpha = 0.94f),
            modifier = Modifier.size(if (close) 17.dp else 20.dp),
        )
    }
}

@Composable
internal fun PlaybackProgressBar(
    progress: Float,
    songTitle: String,
    chapters: List<AudiobookChapter>,
    durationMs: Long,
    isInteracting: Boolean,
    chapterPopupNumber: Int?,
    contentColor: Color,
    onScrubStarted: () -> Unit,
    onScrubCancelled: () -> Unit,
    onScrubFractionChanged: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnScrubStarted by rememberUpdatedState(onScrubStarted)
    val latestOnScrubCancelled by rememberUpdatedState(onScrubCancelled)
    val latestOnScrubFractionChanged by rememberUpdatedState(onScrubFractionChanged)
    val latestOnScrubFinished by rememberUpdatedState(onScrubFinished)
    val sliderWidth = remember { mutableIntStateOf(0) }
    var isFocused by remember { mutableStateOf(false) }
    val motion = rememberMotionSpecs()
    val scrubEmphasis = animateFloatAsState(
        targetValue = if (isInteracting || isFocused) 1f else 0f,
        animationSpec = if (isInteracting) motion.pressDown() else motion.chromeRelease(),
        label = "playback_track_emphasis",
    )
    val clampedProgress = progress.coerceIn(0f, 1f)
    fun seekToFraction(requested: Float): Boolean {
        if (durationMs <= 0L || !requested.isFinite()) return false
        val target = requested.coerceIn(0f, 1f)
        if (target == clampedProgress) return false
        latestOnScrubStarted()
        latestOnScrubFractionChanged(target)
        latestOnScrubFinished(target)
        return true
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .onSizeChanged { sliderWidth.intValue = it.width }
                .testTag("playback_progress_slider")
                .onFocusChanged { isFocused = it.isFocused }
                .then(if (isFocused) Modifier.border(1.dp, contentColor, RoundedCornerShape(ElovaireRadii.artwork)) else Modifier)
                .semantics {
                    contentDescription = songTitle
                    progressBarRangeInfo = ProgressBarRangeInfo(clampedProgress, 0f..1f)
                    stateDescription = "${formatPlaybackPosition((clampedProgress * durationMs).toLong())} / ${formatDuration(durationMs)}"
                    if (durationMs > 0L) setProgress { requested -> seekToFraction(requested) }
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || durationMs <= 0L) false else {
                        val direction = when (event.key) {
                            Key.DirectionLeft -> -1f
                            Key.DirectionRight -> 1f
                            else -> 0f
                        }
                        if (direction == 0f) false else {
                            val step = if (event.nativeKeyEvent.isShiftPressed) 30_000f else 5_000f
                            seekToFraction(clampedProgress + direction * step / durationMs)
                        }
                    }
                }
                .focusable(),
        ) {
            val density = LocalDensity.current
            val segmentGapPx = with(density) { 2.dp.toPx() }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .align(Alignment.CenterStart)
                    .pointerInput(sliderWidth.intValue) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val maxWidthPx = size.width.toFloat()
                            if (maxWidthPx <= 0f) return@awaitEachGesture
                            latestOnScrubStarted()
                            var committed = false
                            try {
                                var latestFraction = (down.position.x / maxWidthPx).coerceIn(0f, 1f)
                                latestOnScrubFractionChanged(latestFraction)

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (size.width.toFloat() != maxWidthPx) break
                                    if (!change.pressed) {
                                        if (!change.isConsumed) {
                                            latestOnScrubFinished(latestFraction)
                                            committed = true
                                        }
                                        break
                                    }
                                    latestFraction = (change.position.x / maxWidthPx).coerceIn(0f, 1f)
                                    latestOnScrubFractionChanged(latestFraction)
                                    change.consume()
                                }
                            } finally {
                                if (!committed) latestOnScrubCancelled()
                            }
                        }
                    },
            ) {
                drawPlaybackProgress(durationMs, chapters, contentColor, clampedProgress, segmentGapPx, scrubEmphasis.value)
            }
            ChapterScrubPopup(progress, isInteracting, chapterPopupNumber, contentColor) { sliderWidth.intValue }
        }
    }
}

@Composable
private fun BoxScope.ChapterScrubPopup(
    progress: Float,
    isInteracting: Boolean,
    chapterPopupNumber: Int?,
    contentColor: Color,
    sliderWidth: () -> Int,
) {
    if (chapterPopupNumber == null) return
    val motionSpecs = rememberMotionSpecs()
    var chapterPillWidthPx by remember { mutableIntStateOf(0) }
    val popupFraction = progress.coerceIn(0f, 1f)
    androidx.compose.animation.AnimatedVisibility(
        visible = isInteracting,
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset {
                val widthPx = sliderWidth()
                IntOffset(
                    x = (widthPx * popupFraction - chapterPillWidthPx / 2)
                        .roundToInt()
                        .coerceIn(0, (widthPx - chapterPillWidthPx).coerceAtLeast(0)),
                    y = (-28).dp.roundToPx(),
                )
            },
        enter = fadeIn(animationSpec = motionSpecs.tween(MotionDuration.Quick)) +
            scaleIn(
                animationSpec = motionSpecs.spring(dampingRatio = 1f, stiffness = 480f),
                initialScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 1f),
            ),
        exit = fadeOut(animationSpec = motionSpecs.tween(MotionDuration.Quick)) +
            scaleOut(
                animationSpec = motionSpecs.tween(MotionDuration.Quick),
                targetScale = 0.98f,
                transformOrigin = TransformOrigin(0.5f, 1f),
            ),
    ) {
        DynamicBackdropSurface(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .onGloballyPositioned { coordinates ->
                    if (chapterPillWidthPx != coordinates.size.width) {
                        chapterPillWidthPx = coordinates.size.width
                    }
                },
            shape = RoundedCornerShape(ElovaireRadii.button),
            borderColor = blurSurfaceBorderColor(),
            hazeState = LocalPlayerHazeState.current,
        ) {
            Surface(
                modifier = Modifier,
                shape = RoundedCornerShape(ElovaireRadii.button),
                color = Color.Transparent,
                contentColor = contentColor,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${audiobookChapterLabel(LocalAppLanguage.current)}:",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = elovaireScaledSp(14f),
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = contentColor,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    AnimatedContent(
                        targetState = chapterPopupNumber,
                        transitionSpec = {
                            val direction = if (targetState >= initialState) 1 else -1
                            (fadeIn(animationSpec = motionSpecs.tween(MotionDuration.Quick)) +
                                slideInVertically(
                                    animationSpec = motionSpecs.tween(MotionDuration.Quick),
                                    initialOffsetY = { direction * it / 6 },
                                )) togetherWith (
                                fadeOut(animationSpec = motionSpecs.tween(MotionDuration.Quick)) +
                                    slideOutVertically(
                                        animationSpec = motionSpecs.tween(MotionDuration.Quick),
                                        targetOffsetY = { -direction * it / 6 },
                                    )
                                )
                        },
                        label = "chapter_scrub_number_flip",
                    ) { number ->
                        Text(
                            text = number.toString(),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = elovaireScaledSp(14f),
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawPlaybackProgress(
    durationMs: Long,
    chapters: List<AudiobookChapter>,
    contentColor: Color,
    progress: Float,
    segmentGapPx: Float,
    emphasis: Float,
) {
    val barHeight = (if (chapters.isEmpty()) 5.dp else 6.dp).toPx() + 4.dp.toPx() * emphasis
    val top = (size.height - barHeight) / 2f
    val cornerRadius = CornerRadius(barHeight / 2f)
    if (durationMs > 0L && chapters.isNotEmpty()) {
        chapters.forEachIndexed { index, chapter ->
            val chapterStart = (chapter.startMs.toFloat() / durationMs.toFloat())
                .coerceIn(0f, 1f) * size.width
            val chapterEnd = (chapter.endMs.toFloat() / durationMs.toFloat())
                .coerceIn(0f, 1f) * size.width
            val inset = if (index == 0 || chapterStart <= 0f) 0f else segmentGapPx / 2f
            val endInset = if (index == chapters.lastIndex || chapterEnd >= size.width) {
                0f
            } else {
                segmentGapPx / 2f
            }
            val segmentLeft = chapterStart + inset
            val segmentRight = (chapterEnd - endInset).coerceAtLeast(segmentLeft)
            val segmentWidth = segmentRight - segmentLeft
            if (segmentWidth <= 0f) return@forEachIndexed
            drawRoundRect(
                color = contentColor.copy(alpha = 0.22f),
                topLeft = Offset(segmentLeft, top),
                size = Size(segmentWidth, barHeight),
                cornerRadius = cornerRadius,
            )
            val filledWidth = ((size.width * progress) - segmentLeft)
                .coerceIn(0f, segmentWidth)
            if (filledWidth > 0f) {
                drawRoundRect(
                    color = contentColor,
                    topLeft = Offset(segmentLeft, top),
                    size = Size(filledWidth, barHeight),
                    cornerRadius = cornerRadius,
                )
            }
        }
    } else {
        drawRoundRect(
            color = contentColor.copy(alpha = 0.22f),
            topLeft = Offset(0f, top),
            size = Size(size.width, barHeight),
            cornerRadius = cornerRadius,
        )
        val position = size.width * progress
        drawRoundRect(
            color = contentColor,
            topLeft = Offset(0f, top),
            size = Size(position, barHeight),
            cornerRadius = cornerRadius,
        )
        if (durationMs > 0L && emphasis > 0f) {
            drawCircle(
                color = contentColor,
                radius = (barHeight / 2f) + 2.dp.toPx() * emphasis,
                center = Offset(position, center.y),
            )
        }
    }
}

@Composable
internal fun VolumeControlBar(
    volume: Float,
    contentColor: Color,
    onVolumeChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionSpecs = rememberMotionSpecs()
    var isDragging by remember { mutableStateOf(false) }
    val animatedVolume by animateFloatAsState(
        targetValue = volume.coerceIn(0f, 1f),
        animationSpec = motionSpecs.spring(
            dampingRatio = 1f,
            stiffness = 480f,
        ),
        label = "player_volume_slider",
    )
    val displayedVolume = if (isDragging) volume.coerceIn(0f, 1f) else animatedVolume
    val latestOnVolumeChanged by rememberUpdatedState(onVolumeChanged)
    val accessibilityCopy = playerControlAccessibilityCopy(LocalAppLanguage.current)
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    var isFocused by remember { mutableStateOf(false) }
    fun changeVolume(requested: Float): Boolean {
        if (!requested.isFinite()) return false
        val next = requested.coerceIn(0f, 1f)
        if (next == volume.coerceIn(0f, 1f)) return false
        latestOnVolumeChanged(next)
        return true
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_volume_x),
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.72f),
            modifier = Modifier.size(14.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .testTag("player_volume_control")
                .onFocusChanged { isFocused = it.isFocused }
                .then(if (isFocused) Modifier.border(1.dp, contentColor, RoundedCornerShape(ElovaireRadii.artwork)) else Modifier)
                .semantics {
                    contentDescription = "${accessibilityCopy.mutedVolume} – ${accessibilityCopy.maximumVolume}"
                    progressBarRangeInfo = ProgressBarRangeInfo(volume.coerceIn(0f, 1f), 0f..1f)
                    setProgress { requested -> changeVolume(requested) }
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false else {
                        val direction = volumeKeyDirection(event.key, isRtl)
                        if (direction == 0f) false else changeVolume(volume + direction * 0.05f)
                    }
                }
                .focusable(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .align(Alignment.CenterStart)
                    .pointerInput(isRtl) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val maxWidthPx = size.width.toFloat()
                            if (maxWidthPx <= 0f) return@awaitEachGesture
                            isDragging = true
                            try {
                                var latestFraction = volumeFraction(down.position.x, maxWidthPx, isRtl)
                                latestOnVolumeChanged(latestFraction)

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull() ?: break
                                    if (!change.pressed) break
                                    latestFraction = volumeFraction(change.position.x, maxWidthPx, isRtl)
                                    latestOnVolumeChanged(latestFraction)
                                    change.consume()
                                }
                            } finally {
                                isDragging = false
                            }
                        }
                    },
            ) {
                VolumeTrack(displayedVolume, contentColor)
            }
        }
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_volume_2),
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.72f),
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun BoxScope.VolumeTrack(displayedVolume: Float, contentColor: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(ElovaireRadii.pill))
            .background(contentColor.copy(alpha = 0.22f))
            .align(Alignment.CenterStart),
    )

    Box(
        modifier = Modifier
            .fillMaxWidth(displayedVolume)
            .height(5.dp)
            .clip(RoundedCornerShape(ElovaireRadii.pill))
            .background(contentColor)
            .align(Alignment.CenterStart),
    )
}

private fun volumeKeyDirection(key: Key, isRtl: Boolean): Float = when (key) {
    Key.DirectionLeft -> if (isRtl) 1f else -1f
    Key.DirectionRight -> if (isRtl) -1f else 1f
    Key.DirectionDown -> -1f
    Key.DirectionUp -> 1f
    else -> 0f
}

private fun volumeFraction(x: Float, width: Float, isRtl: Boolean): Float {
    val fraction = (x / width).coerceIn(0f, 1f)
    return if (isRtl) 1f - fraction else fraction
}

private fun repeatModeIconRes(repeatMode: PlaybackRepeatMode): Int {
    return when (repeatMode) {
        PlaybackRepeatMode.Off -> R.drawable.ic_lucide_repeat
        PlaybackRepeatMode.One -> R.drawable.ic_lucide_repeat_1
        PlaybackRepeatMode.All -> R.drawable.ic_lucide_repeat
    }
}
