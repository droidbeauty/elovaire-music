package elovaire.music.droidbeauty.app.ui.screens
import androidx.compose.ui.semantics.Role
import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import elovaire.music.droidbeauty.app.ui.components.FrostedArtwork
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import elovaire.music.droidbeauty.app.ui.interaction.mediaContextClick
import elovaire.music.droidbeauty.app.ui.screens.common.homeModuleTitleStyle
import elovaire.music.droidbeauty.app.ui.screens.common.SectionTitleRow
import elovaire.music.droidbeauty.app.ui.screens.common.SortOptionsPopup
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.screens.common.secondaryBodyTextStyle
import elovaire.music.droidbeauty.app.ui.screens.common.readableMutedIconColor
import elovaire.music.droidbeauty.app.ui.screens.common.toggleSelection
import elovaire.music.droidbeauty.app.ui.i18n.albumAddedMonthLabel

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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.key
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import elovaire.music.droidbeauty.app.ui.motion.ElovaireCrossfade
import elovaire.music.droidbeauty.app.ui.motion.elovaireContentChangeMotion
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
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
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeProgressive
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
import elovaire.music.droidbeauty.app.data.lyrics.LyricsResult
import elovaire.music.droidbeauty.app.data.lyrics.toEmbeddedLyricsText
import elovaire.music.droidbeauty.app.data.artist.ArtistBackdropState
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyResult
import elovaire.music.droidbeauty.app.data.artist.ArtistImageReader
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
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.sumDurationMs
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.search.NormalizedSearchQuery
import elovaire.music.droidbeauty.app.domain.search.searchAlbumsForPicker
import elovaire.music.droidbeauty.app.domain.search.searchArtistsForPicker
import elovaire.music.droidbeauty.app.domain.search.searchPlaylists
import elovaire.music.droidbeauty.app.domain.search.searchSongsForPicker
import elovaire.music.droidbeauty.app.ui.components.SmallArtworkPlaceholderIconSize
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.rememberAlbumArtworkUri
import elovaire.music.droidbeauty.app.ui.components.rememberAvailableArtworkUri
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
import elovaire.music.droidbeauty.app.ui.motion.elovaireListReveal
import elovaire.music.droidbeauty.app.ui.motion.LocalMotionRuntime
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.motion.MotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.MotionRevealRegistry
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionRevealRegistry
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.performance.PerformanceState
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.localizedArtistName
import elovaire.music.droidbeauty.app.ui.i18n.localizedAlbumTitle
import elovaire.music.droidbeauty.app.ui.i18n.shuffleAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.artistInfoCopy
import elovaire.music.droidbeauty.app.ui.i18n.closeArtistInfoLabel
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
import elovaire.music.droidbeauty.app.ui.i18n.localizedSelectedCount
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.miscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.playLabel
import elovaire.music.droidbeauty.app.ui.i18n.playingFromPrefix
import elovaire.music.droidbeauty.app.ui.i18n.queueTitle
import elovaire.music.droidbeauty.app.ui.i18n.repeatModeLabel
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedGenreName
import elovaire.music.droidbeauty.app.ui.i18n.searchCopy
import elovaire.music.droidbeauty.app.ui.i18n.searchSortModeLabel
import elovaire.music.droidbeauty.app.ui.i18n.albumSortLabel
import elovaire.music.droidbeauty.app.ui.i18n.songSortLabel
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.sleepTimerCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.displayLabel
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorScreen
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorViewModel
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.AboutCardButtonAccent
import elovaire.music.droidbeauty.app.ui.theme.DestructiveRed
import elovaire.music.droidbeauty.app.ui.theme.elovaireResolvedColorScheme
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
import elovaire.music.droidbeauty.app.ui.theme.rememberElovaireOverscrollFactory
import elovaire.music.droidbeauty.app.ui.theme.RoseAccent
import elovaire.music.droidbeauty.app.ui.theme.ToggleEnabledGreen
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull



@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun HomeScreen(
    lastPlayedAlbum: Album?,
    lastPlayedPlaylist: Playlist?,
    songsById: Map<Long, Song>,
    recentlyAddedAlbums: List<Album>,
    recentSongs: List<Song>,
    favoriteAlbums: List<Album>,
    playbackState: PlaybackUiState,
    isLibraryLoading: Boolean,
    isLibraryAuthoritative: Boolean,
    libraryScanProgress: Float,
    favoriteSongIds: Set<Long>,
    topPadding: Dp,
    bottomPadding: Dp,
    scrollToTopRequestVersion: Long,
    resetScrollOnColdStart: Boolean,
    playInitialReveal: Boolean,
    onInitialRevealFinished: () -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    onPlaylistSelected: (Playlist) -> Unit,
    onPlayAlbum: (Album) -> Unit,
    onShuffleAlbum: (Album) -> Unit = {},
    onPlayPlaylist: (Playlist, List<Song>) -> Unit,
    onShufflePlaylist: (Playlist, List<Song>) -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onSongSelected: (Song) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    albumOfDay: Album? = null,
    homeLayout: List<HomeModule> = defaultHomeLayout,
) {
    val listState = rememberElovaireLazyListState(
        "home_screen",
        resetAtStart = resetScrollOnColdStart,
    )
    val language = LocalAppLanguage.current
    val homeCopy = remember(language) { homeCopy(language) }
    val motionRuntime = LocalMotionRuntime.current
    val motionSpecs = rememberMotionSpecs()
    val motionTransitions = rememberMotionTransitions()
    var revealModules by rememberSaveable(playInitialReveal) { mutableStateOf(!playInitialReveal) }
    var coldStartResetApplied by key(android.os.Process.myPid()) {
        rememberSaveable { mutableStateOf(false) }
    }
    LaunchedEffect(resetScrollOnColdStart, coldStartResetApplied) {
        if (resetScrollOnColdStart && !coldStartResetApplied) {
            lazyListPositionCache["home_screen"] = 0 to 0
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            listState.scrollToItem(0, 0)
            coldStartResetApplied = true
        }
    }
    LaunchedEffect(scrollToTopRequestVersion) {
        if (scrollToTopRequestVersion > 0L && listState.firstVisibleItemIndex + listState.firstVisibleItemScrollOffset > 0) {
            listState.animateScrollToItem(0)
        }
    }
    LaunchedEffect(playInitialReveal) {
        if (playInitialReveal) {
            revealModules = false
            delay(motionRuntime.duration(70L))
            revealModules = true
            delay(motionRuntime.duration(520L))
            onInitialRevealFinished()
        } else {
            revealModules = true
        }
    }
    val hasMusic = remember(songsById) {
        songsById.values.any { it.mediaKind == AudioMediaKind.Music }
    }
    val showInitialLoadingState = isLibraryLoading &&
        !hasMusic &&
        recentlyAddedAlbums.isEmpty() &&
        favoriteAlbums.isEmpty() &&
        playbackState.recentSongIds.isEmpty()
    val showEmptyLibraryState = shouldShowHomeEmptyLibraryState(
        isLibraryLoading = isLibraryLoading,
        isLibraryAuthoritative = isLibraryAuthoritative,
        hasMusic = hasMusic,
        hasHomeContent = recentlyAddedAlbums.isNotEmpty() ||
            favoriteAlbums.isNotEmpty() ||
            recentSongs.isNotEmpty(),
    )
    val lastPlayedPlaylistSongs = remember(lastPlayedPlaylist, songsById) {
        lastPlayedPlaylist?.songIds
            ?.mapNotNull(songsById::get)
            ?.filter { it.mediaKind == AudioMediaKind.Music }
            .orEmpty()
    }
    Box(modifier = Modifier.fillMaxSize()) {
        ElovaireAnimatedContent(
            targetState = when {
                showInitialLoadingState -> HomeScreenState.Loading
                showEmptyLibraryState -> HomeScreenState.Empty
                else -> HomeScreenState.Content
            },
            transitionSpec = {
                if (targetState == HomeScreenState.Loading) {
                    fadeIn(animationSpec = motionSpecs.fadeIn()) togetherWith
                        fadeOut(animationSpec = motionSpecs.fadeOut())
                } else {
                    (fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Spacious, delayMillis = 40)) +
                        slideInVertically(
                            animationSpec = motionSpecs.tween(
                                durationMillis = MotionDuration.Screen,
                                easing = MotionEasing.SoftOut,
                            ),
                            initialOffsetY = { -it / 14 },
                        )) togetherWith fadeOut(animationSpec = motionSpecs.fadeOut())
                }
            },
            label = "HomeLoadingTransition",
        ) { state ->
            when (state) {
                HomeScreenState.Loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_disc_3),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = homeCopy.indexingTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = homeCopy.indexingMessage,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    LinearProgressIndicator(
                        progress = { libraryScanProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(ElovaireRadii.button)),
                        color = MaterialTheme.colorScheme.onSurface,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                        drawStopIndicator = {},
                    )
                }
                }

                HomeScreenState.Empty -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_folder_x),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = homeCopy.emptyLibraryTitle,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = homeCopy.emptyLibraryMessage,
                                style = secondaryBodyTextStyle(),
                                color = readableSecondaryTextColor(),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(0.74f),
                            )
                        }
                    }
                }

                HomeScreenState.Content -> {
                ElovaireAnimatedVisibility(
                    visible = revealModules,
                    enter = fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Spacious)) +
                        slideInVertically(
                            animationSpec = motionSpecs.tween(
                                durationMillis = MotionDuration.Standard,
                                easing = MotionEasing.SoftOut,
                            ),
                            initialOffsetY = { -it / 18 },
                        ),
                    exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
                    label = "HomeFirstLaunchModulesReveal",
                ) {
                    LazyColumn(
                        state = listState,
                        overscrollEffect = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .ensureSingleItemRubberBand(listState),
                        contentPadding = PaddingValues(
                            start = ElovaireSpacing.screenHorizontalPadding,
                            top = topPadding,
                            end = ElovaireSpacing.screenHorizontalPadding,
                            bottom = bottomPadding + 12.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionVerticalGap),
                    ) {
                        var hasLeadingHomeItem = false
                        fun homeItemKey(key: String): String {
                            if (!hasLeadingHomeItem) {
                                hasLeadingHomeItem = true
                                return "home_leading_module"
                            }
                            return key
                        }
                        homeLayout.forEach { module ->
                        when (module) {
                        HomeModule.LastPlayed -> {
                        when {
                            lastPlayedPlaylist != null && lastPlayedPlaylistSongs.isNotEmpty() -> item(
                                key = homeItemKey("home_last_played_playlist_${lastPlayedPlaylist.id}"),
                            ) {
                                LastPlayedPlaylistModule(
                                    playlist = lastPlayedPlaylist,
                                    songs = lastPlayedPlaylistSongs,
                                    onOpen = { onPlaylistSelected(lastPlayedPlaylist) },
                                    onPlay = { onPlayPlaylist(lastPlayedPlaylist, lastPlayedPlaylistSongs) },
                                    onShuffle = { onShufflePlaylist(lastPlayedPlaylist, lastPlayedPlaylistSongs) },
                                )
                            }
                            lastPlayedAlbum != null -> item(
                                key = homeItemKey("home_last_played_album_${lastPlayedAlbum.id}"),
                            ) {
                                val album = lastPlayedAlbum
                                LastPlayedAlbumModule(
                                    album = album,
                                    onOpen = { origin -> onAlbumSelected(album, origin) },
                                    onPlay = { onPlayAlbum(album) },
                                )
                            }
                        }

                        }
                        HomeModule.RecentlyAdded -> {
                        if (recentlyAddedAlbums.isNotEmpty()) {
                            item(key = homeItemKey("home_recently_added")) {
                                RecentAlbumShelf(recentlyAddedAlbums, onOpenRecentlyAdded, onAlbumSelected)
                            }
                        }

                    }
                    HomeModule.RecentlyPlayed -> {
                    item(key = homeItemKey("home_recently_played")) {
                        Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap)) {
                            Text(
                                text = homeCopy.recentlyPlayedSongsTitle,
                                modifier = Modifier.semantics { heading() },
                                style = homeModuleTitleStyle(),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (recentSongs.isEmpty()) {
                                Text(
                                    text = homeCopy.recentlyPlayedSongsEmpty,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = readableSecondaryTextColor(),
                                )
                            } else {
                                Column {
                                    recentSongs.forEachIndexed { index, song ->
                                        HomeRecentSongRow(
                                            song = song,
                                            isFavorite = song.id in favoriteSongIds,
                                            onClick = { onSongSelected(song) },
                                            onToggleFavorite = { onToggleFavorite(song.id) },
                                            showDivider = index != recentSongs.lastIndex,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    }
                    HomeModule.AlbumOfDay -> {
                    if (albumOfDay != null) {
                        item(key = homeItemKey("home_album_of_day")) {
                            AlbumOfDayModule(
                                album = albumOfDay,
                                onOpen = { origin -> onAlbumSelected(albumOfDay, origin) },
                                onPlay = { onPlayAlbum(albumOfDay) },
                                onShuffle = { onShuffleAlbum(albumOfDay) },
                                modifier = Modifier.animateItem(placementSpec = motionSpecs.listPlacement()),
                            )
                        }
                    }
                    }
                    HomeModule.FavoriteAlbums -> {
                    if (favoriteAlbums.isNotEmpty()) {
                        item(key = homeItemKey("home_favorite_albums")) {
                            FavoriteAlbumsModule(
                                albums = favoriteAlbums.take(6),
                                title = homeCopy.favoriteAlbumsTitle,
                                onAlbumSelected = onAlbumSelected,
                            )
                        }
                    } else if (!isLibraryLoading) {
                        item(key = homeItemKey("home_favorite_albums_empty")) {
                            EmptyStateCard(
                                title = homeCopy.noFavoriteAlbumsTitle,
                                message = homeCopy.noFavoriteAlbumsMessage,
                            )
                        }
                    }
                    }
                    }
                    }
                    }
                }
            }
        }
    }
}
}


@Composable
private fun LastPlayedAlbumModule(
    album: Album,
    onOpen: (ExpandOrigin) -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenSizePx = screenContainerSizePx()
    val screenWidthPx = screenSizePx.width.toFloat()
    val screenHeightPx = screenSizePx.height.toFloat()
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val sharedSourceToken = remember { AlbumSharedTransitionToken.next() }
    val sharedTransitionController = LocalAlbumSharedTransitionController.current
    val albumArtworkUri = rememberAlbumArtworkUri(album)
    val language = LocalAppLanguage.current
    val artist = localizedArtistName(album.artist, language)
    val year = remember(album.songs) { album.songs.firstNotNullOfOrNull { it.releaseYear } }
    ListeningFeature(
        modifier = modifier.onGloballyPositioned { bounds = it.boundsInWindow() },
        title = localizedAlbumTitle(album.title, language),
        subtitle = listOfNotNull(artist, year).joinToString("  ·  "),
        artwork = rememberArtworkBitmap(albumArtworkUri, size = 512).value,
        hasCover = albumArtworkUri != null,
        artworkModifier = Modifier.albumSharedArtwork(albumId = album.id, sourceToken = sharedSourceToken),
        onOpen = {
            sharedTransitionController?.select(album.id, sharedSourceToken)
            onOpen(bounds.toExpandOrigin(screenWidthPx, screenHeightPx))
        },
        playDescription = rootUiCopy(language).playAlbum,
        onPlay = onPlay,
    )
}

@Composable
private fun LastPlayedPlaylistModule(
    playlist: Playlist,
    songs: List<Song>,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val cover = remember(songs) { songs.firstOrNull { it.artUri != null }?.artUri }
    val duration = remember(songs, language) { formatPlaylistDuration(songs.sumDurationMs(), language) }
    ListeningFeature(
        title = playlist.name,
        subtitle = "${localizedCountLabel(songs.size, "track", language)}  ·  $duration",
        artwork = rememberArtworkBitmap(cover, size = 512).value,
        hasCover = cover != null,
        onOpen = onOpen,
        playDescription = playLabel(language),
        onPlay = onPlay,
        onShuffle = onShuffle,
        modifier = modifier,
    )
}

@Composable
private fun ListeningFeature(
    title: String,
    subtitle: String,
    artwork: ImageBitmap?,
    hasCover: Boolean,
    onOpen: () -> Unit,
    playDescription: String,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    onShuffle: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val frame = RoundedCornerShape(ElovaireRadii.module)
    val language = LocalAppLanguage.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(frame)
            .elovaireClickable(role = Role.Button, onClick = onOpen)
            .border(Dp.Hairline, colors.outlineVariant, frame),
    ) {
        val coverSize = minOf(maxWidth * 0.30f, 104.dp)
        FrostedArtwork(artwork)
        Row(
            Modifier.fillMaxWidth().padding(ElovaireSpacing.itemGap),
            horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasCover) {
                Box(
                    modifier = Modifier.size(coverSize).then(artworkModifier)
                        .clip(RoundedCornerShape(ElovaireRadii.artwork))
                        .background(colors.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artwork != null) {
                        Image(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Icon(painterResource(R.drawable.ic_lucide_disc_3), null, Modifier.size(24.dp), colors.onSurfaceVariant)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = homeLayoutEditorCopy(language).lastPlayed,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface.copy(alpha = 0.76f),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurface.copy(alpha = 0.82f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HomePlaybackActions(
                accent = colors.onSurface,
                playLabel = playDescription,
                onPlay = onPlay,
                shuffleLabel = shuffleAccessibilityCopy(language).playlist,
                onShuffle = onShuffle,
            )
        }
    }
}

@Composable
internal fun HomePlaybackActions(
    accent: Color,
    playLabel: String,
    onPlay: () -> Unit,
    shuffleLabel: String? = null,
    onShuffle: (() -> Unit)? = null,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (onShuffle != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .elovaireClickable(role = Role.Button, onClick = onShuffle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_lucide_shuffle),
                    contentDescription = shuffleLabel,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .elovaireClickable(role = Role.Button, onClick = onPlay)
                .padding(3.dp)
            .background(accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_lucide_play),
                contentDescription = playLabel,
                tint = dockFallbackContentColor(accent),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RecentAlbumShelf(
    albums: List<Album>,
    onOpenCollection: () -> Unit,
    onOpenAlbum: (Album, ExpandOrigin) -> Unit,
) {
    val visibleAlbums = albums.take(4)
    val columns = recentAlbumColumnCount(LocalRootWindowSizeClass.current.width, visibleAlbums.size)
    val gap = ElovaireSpacing.itemGap
    Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap)) {
        Row(
            modifier = Modifier.fillMaxWidth().semantics { heading() }
                .elovaireClickable(role = Role.Button, onClick = onOpenCollection).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = miscPhrase(LocalAppLanguage.current, MiscPhrase.RecentlyAdded),
                modifier = Modifier.weight(1f),
                style = homeModuleTitleStyle(),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Icon(
                painterResource(R.drawable.ic_lucide_chevron_left),
                contentDescription = null,
                tint = readableMutedIconColor(),
                modifier = Modifier.size(18.dp).rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = columns.coerceAtLeast(3)
            val tileWidth = if (visibleAlbums.size > count) {
                (maxWidth - gap * (count - 1)) / (count - 0.42f)
            } else {
                (maxWidth - gap * (count - 1)) / count
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                items(visibleAlbums, key = { it.id }) { album ->
                    AlbumGridCard(
                        album = album,
                        modifier = Modifier.width(tileWidth.coerceIn(1.dp, 280.dp)),
                        showArtworkGlow = false,
                        onOpen = { origin -> onOpenAlbum(album, origin) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun Modifier.libraryRemovalAnimation(isRemoving: Boolean): Modifier {
    val motionSpecs = rememberMotionSpecs()
    val alpha by animateFloatAsState(
        targetValue = if (isRemoving) 0f else 1f,
        animationSpec = motionSpecs.tween(if (isRemoving) MotionDuration.Standard else MotionDuration.Fast),
        label = "library_item_removal_alpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (isRemoving) 0.96f else 1f,
        animationSpec = motionSpecs.tween(if (isRemoving) MotionDuration.Standard else MotionDuration.Fast),
        label = "library_item_removal_scale",
    )
    return graphicsLayer {
        this.alpha = alpha
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun AlbumMonthSeparator(
    month: java.time.YearMonth,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    Row(
        modifier = modifier.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = albumAddedMonthLabel(month, language),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)),
        )
    }
}

@Composable
internal fun AlbumCollectionContent(
    albums: List<Album>,
    openedAlbumId: Long? = null,
    removingAlbumIds: Set<Long> = emptySet(),
    playlists: List<Playlist>,
    layoutMode: AlbumLayoutMode,
    sortMode: AlbumSortMode,
    topPadding: Dp,
    bottomPadding: Dp,
    title: String = rootUiCopy(AppLanguage.English).allAlbumsTitle,
    subtitle: String = rootUiCopy(AppLanguage.English).allAlbumsSubtitle,
    onLayoutModeChanged: (AlbumLayoutMode) -> Unit,
    onSortModeChanged: (AlbumSortMode) -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    onAddAlbumToQueue: (Album) -> Unit,
    onAddAlbumToPlaylist: (Long, Album) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    playlistSongsById: Map<Long, Song>,
    favoriteSongIds: Set<Long>,
    onSetAlbumFavorite: (List<Long>, Boolean) -> Unit,
    onDeleteAlbumFromDevice: (Album) -> Unit,
) {
    val revealRegistry = rememberMotionRevealRegistry()
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val widthClass = LocalRootWindowSizeClass.current.width
    var showSortOptions by rememberSaveable { mutableStateOf(false) }
    var selectedAlbumIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var showPlaylistPicker by rememberSaveable { mutableStateOf(false) }
    val listState = rememberElovaireLazyListState("album_collection_list", title)
    val gridState = rememberElovaireLazyGridState("album_collection_grid", title)
    val selectionHazeState = rememberHazeState()
    val selectionModeActive = selectedAlbumIds.isNotEmpty()
    val albumSortEntries = remember(albums) { albumCollectionSortEntries(albums) }
    val sortedAlbums = remember(albumSortEntries, sortMode) {
        sortAlbumCollection(albumSortEntries, sortMode)
    }
    val displayItems = remember(sortedAlbums, sortMode) {
        albumCollectionDisplayItems(sortedAlbums, sortMode)
    }
    RevealCollectionSelection(openedAlbumId, displayItems, layoutMode, listState, gridState) { item, id ->
        item is AlbumCollectionDisplayItem.AlbumItem && item.album.id == id
    }
    val selectedAlbums = remember(sortedAlbums, selectedAlbumIds) {
        sortedAlbums.filter { it.id in selectedAlbumIds }
    }
    val selectedAlbumSongs = remember(selectedAlbums) {
        selectedAlbums.flatMap { it.songs }.distinctBy { it.id }
    }
    val selectionTopInset by animateDpAsState(
        targetValue = if (selectionModeActive) 50.dp else 0.dp,
        animationSpec = motionSpecs.contentSize(),
        label = "album_selection_top_inset",
    )
    BackHandler(enabled = selectionModeActive) {
        selectedAlbumIds = emptySet()
        showPlaylistPicker = false
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(selectionHazeState, zIndex = -1f)
                .background(MaterialTheme.colorScheme.background)
                .elovaireContentChangeMotion(layoutMode),
        ) {
        fun androidx.compose.foundation.lazy.LazyListScope.compactAlbumItems() {
        itemsIndexed(
            items = displayItems,
            key = { _, item -> item.collectionKey() },
            contentType = { _, item -> item.collectionContentType("album_compact_row") },
        ) { displayIndex, item ->
            when (item) {
                is AlbumCollectionDisplayItem.MonthHeader -> AlbumMonthSeparator(
                    month = item.month,
                    modifier = Modifier.animateItem(placementSpec = motionSpecs.listPlacement()),
                )
                is AlbumCollectionDisplayItem.AlbumItem -> {
                    val album = item.album
                    Box(
                        modifier = Modifier
                            .animateItem(placementSpec = motionSpecs.listPlacement())
                            .elovaireListReveal(
                                itemKey = album.id,
                                index = item.revealIndex,
                                registry = revealRegistry,
                            )
                            .libraryRemovalAnimation(album.id in removingAlbumIds)
                            .openedCollectionRow(!selectionModeActive && album.id == openedAlbumId),
                    ) {
                        CompactAlbumRow(
                            album = album,
                            selectionMode = selectionModeActive,
                            selected = album.id in selectedAlbumIds,
                            isFavorite = album.songs.isNotEmpty() && album.songs.all { it.id in favoriteSongIds },
                            showFavoriteButton = true,
                            playlists = playlists,
                            playlistSongsById = playlistSongsById,
                            onOpen = { origin ->
                                if (selectionModeActive) {
                                    selectedAlbumIds = selectedAlbumIds.toggleSelection(album.id)
                                } else {
                                    onAlbumSelected(album, origin)
                                }
                            },
                            onToggleFavorite = {
                                onSetAlbumFavorite(
                                    album.songs.map(Song::id),
                                    album.songs.any { it.id !in favoriteSongIds },
                                )
                            },
                            onAddToQueue = { onAddAlbumToQueue(album) },
                            onAddToPlaylist = { playlistId -> onAddAlbumToPlaylist(playlistId, album) },
                            onCreatePlaylist = onCreatePlaylist,
                            onDeleteAlbum = { onDeleteAlbumFromDevice(album) },
                            onLongPress = {
                                showSortOptions = false
                                selectedAlbumIds = selectedAlbumIds + album.id
                            },
                        )
                    }
                    if (
                        item.revealIndex != sortedAlbums.lastIndex &&
                        displayItems.getOrNull(displayIndex + 1) !is AlbumCollectionDisplayItem.MonthHeader
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            DividerLine(
                                modifier = Modifier.fillMaxWidth(0.9f),
                            )
                        }
                    }
                }
            }
        }
        }
        @Composable
        fun AlbumGridContent() {
            val dense = layoutMode == AlbumLayoutMode.DenseGrid
            LazyVerticalGrid(
                state = gridState,
                overscrollEffect = null,
                columns = collectionGridCells(widthClass, dense),
                modifier = Modifier
                    .fillMaxSize()
                    .ensureSingleItemRubberBand(gridState),
                contentPadding = PaddingValues(
                    start = if (dense) 6.dp else 20.dp,
                    top = topPadding + selectionTopInset + 8.dp,
                    end = if (dense) 6.dp else 20.dp,
                    bottom = bottomPadding + 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(if (dense) 2.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (dense) 2.dp else 16.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().then(if (dense) Modifier.padding(horizontal = 14.dp) else Modifier),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumSortControl(
                            selected = sortMode,
                            expanded = showSortOptions,
                            onToggleExpanded = { showSortOptions = !showSortOptions },
                            onSelect = { selectedMode ->
                                onSortModeChanged(selectedMode)
                                showSortOptions = false
                            },
                        )
                        Spacer(modifier = Modifier.width(11.dp))
                        LibraryModeToggle(
                            layoutMode = layoutMode,
                            onLayoutModeChanged = onLayoutModeChanged,
                        )
                    }
                    if (dense) Spacer(modifier = Modifier.height(14.dp))
                }

                albumGridItems(
                    displayItems, motionSpecs, revealRegistry, removingAlbumIds, selectionModeActive,
                    selectedAlbumIds, dense,
                    openedAlbumId = openedAlbumId,
                    onOpen = { album, origin ->
                        if (selectionModeActive) selectedAlbumIds = selectedAlbumIds.toggleSelection(album.id)
                        else onAlbumSelected(album, origin)
                    },
                    onLongPress = { album ->
                        showSortOptions = false
                        selectedAlbumIds = selectedAlbumIds + album.id
                    },
                )
            }
            FastScrollbar(
                state = gridState,
                topInset = topPadding + selectionTopInset + 16.dp,
                bottomInset = bottomPadding + 16.dp,
            )
        }
        @Composable
        fun AlbumListContent() {
            LazyColumn(
                state = listState,
                overscrollEffect = null,
                modifier = Modifier
                    .fillMaxSize()
                    .ensureSingleItemRubberBand(listState),
                contentPadding = PaddingValues(
                    start = ElovaireSpacing.screenHorizontalPadding,
                    top = topPadding + selectionTopInset + 8.dp,
                    end = ElovaireSpacing.screenHorizontalPadding,
                    bottom = bottomPadding + 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumSortControl(
                            selected = sortMode,
                            expanded = showSortOptions,
                            onToggleExpanded = { showSortOptions = !showSortOptions },
                            onSelect = { selectedMode ->
                                onSortModeChanged(selectedMode)
                                showSortOptions = false
                            },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        LibraryModeToggle(
                            layoutMode = layoutMode,
                            onLayoutModeChanged = onLayoutModeChanged,
                        )
                    }
                }

                compactAlbumItems()
            }
            FastScrollbar(
                state = listState,
                topInset = topPadding + selectionTopInset + 16.dp,
                bottomInset = bottomPadding + 16.dp,
            )
        }
        when (layoutMode) {
            AlbumLayoutMode.Grid, AlbumLayoutMode.DenseGrid -> AlbumGridContent()
            AlbumLayoutMode.Compact -> AlbumListContent()
        }
        }
        AnimatedVisibility(
            visible = selectionModeActive,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .zIndex(3f),
            enter = motionTransitions.verticalRevealEnter(),
            exit = motionTransitions.verticalRevealExit(),
        ) {
            TopBarSelectionMenu(
                topBarHeight = topPadding,
                hazeState = selectionHazeState,
                onAddToPlaylist = { showPlaylistPicker = true },
                onDelete = {
                    onDeleteAlbumFromDevice(combinedSelectionAlbum(selectedAlbumSongs))
                    selectedAlbumIds = emptySet()
                },
            )
        }
    }
    val language = LocalAppLanguage.current
    PlaylistSelectionDialog(
        visible = showPlaylistPicker && selectionModeActive,
        title = uiPhrase(language, UiPhrase.AddToPlaylist),
        subtitle = albumSelectionSubtitle(selectedAlbums, selectedAlbumSongs, language),
        playlists = playlists.filterNot { it.isSystem },
        playlistSongsById = playlistSongsById,
        onDismiss = { showPlaylistPicker = false },
        onPlaylistSelected = { playlistId ->
            val songs = selectedAlbums.flatMap(Album::songs).distinctBy(Song::id)
            val combinedAlbum = combinedSelectionAlbum(songs)
            val result = onAddAlbumToPlaylist(playlistId, combinedAlbum).await()
            if (result is PlaylistMutationResult.Success) {
                showPlaylistPicker = false
                selectedAlbumIds = emptySet()
            }
            result
        },
        onCreatePlaylist = onCreatePlaylist,
    )
}

private fun combinedSelectionAlbum(songs: List<Song>): Album = Album(
    id = -1L,
    title = "",
    artist = "",
    artUri = null,
    songCount = songs.size,
    durationMs = songs.sumDurationMs(),
    songs = songs,
)

private fun albumSelectionSubtitle(albums: List<Album>, songs: List<Song>, language: AppLanguage): String =
    when (albums.size) {
        1 -> localizedAlbumTitle(albums.first().title, language)
        else -> "${localizedSelectedCount(albums.size, "album", language)} • ${localizedCountLabel(songs.size, "song", language)}"
    }

internal fun AlbumCollectionDisplayItem.collectionKey(): String = when (this) {
    is AlbumCollectionDisplayItem.MonthHeader -> "month:$month"
    is AlbumCollectionDisplayItem.AlbumItem -> "album:${album.id}"
}

internal fun AlbumCollectionDisplayItem.collectionContentType(albumType: String): String =
    if (this is AlbumCollectionDisplayItem.MonthHeader) "album_month_header" else albumType

internal fun collectionGridCells(width: RootWindowWidthClass, dense: Boolean): GridCells =
    if (width == RootWindowWidthClass.Compact) GridCells.Fixed(if (dense) 3 else 2)
    else GridCells.Adaptive(if (dense) 130.dp else 170.dp)

@Composable
internal fun <T, K : Any> RevealCollectionSelection(
    selection: K?,
    items: List<T>,
    layout: AlbumLayoutMode,
    listState: LazyListState,
    gridState: LazyGridState,
    matches: (T, K) -> Boolean,
) {
    LaunchedEffect(selection, items, layout) {
        if (selection == null) return@LaunchedEffect
        val index = items.indexOfFirst { matches(it, selection) }
        if (index < 0) return@LaunchedEffect
        // Item zero holds the controls. Keep the preceding row for context when possible.
        val target = index + 1
        if (layout == AlbumLayoutMode.Compact) {
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) listState.scrollToItem(index)
        } else if (gridState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
            gridState.scrollToItem(index)
        }
    }
}

@Composable
internal fun Modifier.openedCollectionRow(open: Boolean): Modifier {
    if (!open) return this
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(ElovaireRadii.artwork)
    return semantics { selected = true }
        .background(accent.copy(alpha = 0.1f), shape)
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.albumGridItems(
    displayItems: List<AlbumCollectionDisplayItem>,
    motionSpecs: MotionSpecs,
    revealRegistry: MotionRevealRegistry,
    removingAlbumIds: Set<Long>,
    selectionModeActive: Boolean,
    selectedAlbumIds: Set<Long>,
    dense: Boolean,
    openedAlbumId: Long?,
    onOpen: (Album, ExpandOrigin) -> Unit,
    onLongPress: (Album) -> Unit,
) {
    itemsIndexed(
        items = displayItems,
        key = { _, item -> item.collectionKey() },
        contentType = { _, item -> item.collectionContentType("album_grid_card") },
        span = { _, item ->
            if (item is AlbumCollectionDisplayItem.MonthHeader) GridItemSpan(maxLineSpan) else GridItemSpan(1)
        },
    ) { _, item ->
        when (item) {
            is AlbumCollectionDisplayItem.MonthHeader -> AlbumMonthSeparator(
                month = item.month,
                modifier = Modifier.animateItem(placementSpec = motionSpecs.listPlacement()),
            )
            is AlbumCollectionDisplayItem.AlbumItem -> {
                val album = item.album
                AlbumGridCard(
                    album = album,
                    modifier = Modifier
                        .animateItem(placementSpec = motionSpecs.listPlacement())
                        .elovaireListReveal(
                            itemKey = album.id,
                            index = item.revealIndex,
                            registry = revealRegistry,
                        )
                        .libraryRemovalAnimation(album.id in removingAlbumIds),
                    opened = !selectionModeActive && album.id == openedAlbumId,
                    selectionMode = selectionModeActive,
                    selected = album.id in selectedAlbumIds,
                    showText = !dense,
                    artworkCornerRadius = if (dense) 0.dp else ElovaireRadii.artwork,
                        enableSharedTransition = !selectionModeActive,
                    onOpen = { origin -> onOpen(album, origin) },
                    onLongPress = { onLongPress(album) },
                )
            }
        }
    }
}

@Composable
internal fun TopBarSelectionMenu(
    topBarHeight: Dp,
    hazeState: HazeState,
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val language = LocalAppLanguage.current
    val (hingePositionModifier, hingeWidths) = rememberTopBarActionHingeLayout()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(topBarHeight + 50.dp),
    ) {
        FrostedTopBarBackground(
            darkTheme = darkTheme,
            modifier = Modifier.matchParentSize(),
            hazeState = hazeState,
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 14.dp)
                .then(hingePositionModifier),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumCollectionActionButton(
                iconResId = R.drawable.ic_lucide_list_plus,
                label = uiPhrase(language, UiPhrase.AddToPlaylist),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = hingeWidths?.let { Modifier.width(it.first) } ?: Modifier.weight(1f),
                onClick = onAddToPlaylist,
            )
            TopBarActionSeparator(hingeWidths?.second)
            AlbumCollectionActionButton(
                iconResId = R.drawable.ic_lucide_trash_2,
                label = uiPhrase(language, UiPhrase.Delete),
                tint = MaterialTheme.colorScheme.error,
                modifier = hingeWidths?.let { Modifier.width(it.third) } ?: Modifier.weight(1f),
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun rememberTopBarActionHingeLayout(): Pair<Modifier, Triple<Dp, Dp, Dp>?> {
    val density = LocalDensity.current
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val windowHinges = LocalRootWindowHinges.current
    var actionBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val hinge = windowHinges?.book?.takeIf { windowHinges.bookSeparating }
    val hingeWidths = hinge?.let { fold ->
        actionBounds?.takeIf { bounds ->
            fold.top < bounds.bottom && fold.bottom > bounds.top &&
                fold.left > bounds.left && fold.right < bounds.right
        }?.let { bounds ->
            val safetyInset = with(density) { 1.dp.toPx() }
            val left = (fold.left - bounds.left - safetyInset).coerceAtLeast(0f)
            val right = (bounds.right - fold.right - safetyInset).coerceAtLeast(0f)
            with(density) {
                Triple((if (isRtl) right else left).toDp(), (fold.width + 2f * safetyInset).toDp(), (if (isRtl) left else right).toDp())
            }
        }
    }
    return Modifier.onGloballyPositioned { actionBounds = it.boundsInWindow() } to hingeWidths
}

@Composable
private fun TopBarActionSeparator(hingeWidth: Dp?) {
    if (hingeWidth != null) {
        Spacer(Modifier.width(hingeWidth))
    } else {
        Box(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .width(1.dp)
                .height(20.dp)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)),
        )
    }
}

internal data class TopBarMenuAction(
    @DrawableRes val iconResId: Int,
    val label: String,
    val tint: Color,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
internal fun TopBarDualActionMenu(
    topBarHeight: Dp,
    leadingAction: TopBarMenuAction,
    trailingAction: TopBarMenuAction,
    modifier: Modifier = Modifier,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (hingePositionModifier, hingeWidths) = rememberTopBarActionHingeLayout()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(topBarHeight + 50.dp),
    ) {
        FrostedTopBarBackground(
            darkTheme = darkTheme,
            modifier = Modifier.matchParentSize(),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 14.dp)
                .then(hingePositionModifier),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumCollectionActionButton(
                iconResId = leadingAction.iconResId,
                label = leadingAction.label,
                tint = leadingAction.tint,
                enabled = leadingAction.enabled,
                modifier = hingeWidths?.let { Modifier.width(it.first) } ?: Modifier.weight(1f),
                onClick = leadingAction.onClick,
            )
            TopBarActionSeparator(hingeWidths?.second)
            AlbumCollectionActionButton(
                iconResId = trailingAction.iconResId,
                label = trailingAction.label,
                tint = trailingAction.tint,
                enabled = trailingAction.enabled,
                modifier = hingeWidths?.let { Modifier.width(it.third) } ?: Modifier.weight(1f),
                onClick = trailingAction.onClick,
            )
        }
    }
}

@Composable
private fun AlbumCollectionActionButton(
    @DrawableRes iconResId: Int,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = rememberElovaireInteractionSource()
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(ElovaireRadii.pill))
            .elovaireActionBump(
                enabled = enabled,
                interactionSource = interactionSource,
                label = "${label}_album_collection_action_bump",
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = iconResId),
                contentDescription = null,
                tint = tint.copy(alpha = if (enabled) 1f else 0.5f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = tint.copy(alpha = if (enabled) 1f else 0.5f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AlbumSortControl(
    selected: AlbumSortMode,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelect: (AlbumSortMode) -> Unit,
) {
    val language = LocalAppLanguage.current
    val motionSpecs = rememberMotionSpecs()
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motionSpecs.mediaRelease(),
        label = "album_sort_chevron",
    )
    val interactionSource = rememberElovaireInteractionSource()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box {
            Surface(
                modifier = Modifier.elovaireActionBump(
                    interactionSource = interactionSource,
                    label = "album_sort_bump",
                ),
                onClick = onToggleExpanded,
                interactionSource = interactionSource,
                shape = RoundedCornerShape(ElovaireRadii.pill),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_arrow_down_up),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = albumSortLabel(language, selected),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_chevron_down),
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = chevronRotation.value },
                    )
                }
            }

            SortOptionsPopup(
                expanded = expanded,
                onDismissRequest = { if (expanded) onToggleExpanded() },
            ) {
                Surface(
                    shape = RoundedCornerShape(ElovaireRadii.card),
                    color = Color.Transparent,
                ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    AlbumSortMode.entries.forEachIndexed { index, mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .elovaireClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    onClick = { onSelect(mode) },
                                )
                                .padding(horizontal = ElovaireSpacing.moduleInset, vertical = ElovaireSpacing.itemGap),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = albumSortLabel(language, mode),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (mode == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                            )
                            if (mode == selected) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_lucide_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (index != AlbumSortMode.entries.lastIndex) {
                            DividerLine()
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
internal fun LibraryHubScreen(
    libraryState: LibraryUiState,
    progressForBook: (String) -> elovaire.music.droidbeauty.app.data.playback.AudiobookProgress? = { null },
    currentSongId: Long? = null,
    topPadding: Dp,
    bottomPadding: Dp,
    scrollToTopRequestVersion: Long,
    onOpenCollection: (LibraryCollectionKind) -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onOpenAudiobooks: () -> Unit,
    onAudiobookSelected: (elovaire.music.droidbeauty.app.domain.model.Audiobook) -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
) {
    val language = LocalAppLanguage.current
    val common = remember(language) { commonUiCopy(language) }
    val musicSongs = remember(libraryState.songs) {
        libraryState.songs.filter { it.mediaKind == AudioMediaKind.Music }
    }
    val totalSongs = musicSongs.size
    val totalAlbums = libraryState.albums.size
    val recentlyAddedAlbums = remember(libraryState.albums) {
        recentlyAddedAlbumsFor(libraryState, limit = 4)
    }
    val totalArtists = remember(musicSongs) {
        distinctMusicArtistCount(musicSongs)
    }
    val totalGenres = remember(musicSongs) {
        distinctMusicGenreCount(musicSongs)
    }

    val listState = rememberElovaireLazyListState("library_hub")
    LaunchedEffect(scrollToTopRequestVersion) {
        if (scrollToTopRequestVersion > 0L) {
            listState.animateScrollToItem(0)
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = topPadding,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = if (maxWidth >= 620.dp && LocalDensity.current.fontScale <= 1.35f) 2 else 1
                    val entries = listOf(
                        LibraryMetric(LibraryCollectionKind.Songs, R.drawable.ic_lucide_music, common.songs, totalSongs),
                        LibraryMetric(LibraryCollectionKind.Albums, R.drawable.ic_lucide_disc_album, common.albums, totalAlbums),
                        LibraryMetric(LibraryCollectionKind.Artists, R.drawable.ic_lucide_mic_vocal, common.artists, totalArtists),
                        LibraryMetric(LibraryCollectionKind.Genres, R.drawable.ic_lucide_guitar, common.genres, totalGenres),
                    )
                    Column(Modifier.fillMaxWidth().groupedSurface()) {
                        entries.chunked(columns).forEachIndexed { index, group ->
                            if (index > 0) DividerLine(Modifier.padding(horizontal = ElovaireSpacing.moduleInset))
                            Row(Modifier.fillMaxWidth()) {
                                group.forEach { entry ->
                                    LibraryMetricButton(
                                        entry = entry,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onOpenCollection(entry.kind) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (recentlyAddedAlbums.isNotEmpty()) {
                item {
                    RecentAlbumShelf(recentlyAddedAlbums, onOpenRecentlyAdded, onAlbumSelected)
                }
            }

            if (libraryState.audiobooks.isNotEmpty()) {
                item(key = "library_audiobooks") {
                    AudiobookMiniGallery(
                        books = libraryState.audiobooks,
                        progressForBook = progressForBook,
                        currentSongId = currentSongId,
                        onOpenCollection = onOpenAudiobooks,
                        onBookSelected = onAudiobookSelected,
                    )
                }
            }
        }
    }
}

private data class LibraryMetric(
    val kind: LibraryCollectionKind,
    val icon: Int,
    val title: String,
    val count: Int,
)

@Composable
private fun LibraryMetricButton(
    entry: LibraryMetric,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val formattedCount = remember(entry.count, locale) {
        java.text.NumberFormat.getIntegerInstance(locale).format(entry.count)
    }
    Row(
        modifier
            .elovaireClickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = ElovaireSpacing.moduleInset, vertical = ElovaireSpacing.itemGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
    ) {
        Icon(painterResource(entry.icon), null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(entry.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(
            formattedCount,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = readableSecondaryTextColor(),
        )
        Icon(
            painterResource(R.drawable.ic_lucide_chevron_left),
            contentDescription = null,
            tint = readableMutedIconColor(),
            modifier = Modifier.size(16.dp).rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
        )
    }
}

@Composable
internal fun LibraryCollectionScreen(
    kind: LibraryCollectionKind,
    openedAlbumId: Long? = null,
    openedArtist: String? = null,
    libraryState: LibraryUiState,
    artistImageRepository: ArtistImageReader,
    playlists: List<Playlist>,
    songPlayCounts: Map<Long, Int>,
    favoriteSongIds: Set<Long>,
    albumCollectionLayoutMode: AlbumLayoutMode,
    songCollectionLayoutMode: AlbumLayoutMode,
    albumSortMode: AlbumSortMode,
    songSortMode: SongSortMode,
    currentSongId: Long?,
    isCurrentSongPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    onAddAlbumToQueue: (Album) -> Unit,
    onSongSelected: (Song, List<Song>) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onAddAlbumToPlaylist: (Long, Album) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    playlistSongsById: Map<Long, Song>,
    onSetAlbumFavorite: (List<Long>, Boolean) -> Unit,
    onDeleteAlbumFromDevice: (Album) -> Unit,
    onAlbumCollectionLayoutModeChanged: (AlbumLayoutMode) -> Unit,
    onSongCollectionLayoutModeChanged: (AlbumLayoutMode) -> Unit,
    onAlbumSortModeChanged: (AlbumSortMode) -> Unit,
    onSongSortModeChanged: (SongSortMode) -> Unit,
    onGenreSelected: (String) -> Unit,
    onArtistSelected: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val common = remember(language) { commonUiCopy(language) }
    val musicSongs = if (kind == LibraryCollectionKind.Albums) emptyList() else {
        remember(libraryState.songs) {
            libraryState.songs.filter { it.mediaKind == AudioMediaKind.Music }
        }
    }
    when (kind) {
        LibraryCollectionKind.Songs -> SongCollectionScreen(
            songs = musicSongs,
            removingSongIds = libraryState.removingSongIds,
            favoriteSongIds = favoriteSongIds,
            sortMode = songSortMode,
            currentSongId = currentSongId,
            isCurrentSongPlaying = isCurrentSongPlaying,
            bottomPadding = bottomPadding,
            onBack = onBack,
            onSortModeChanged = onSongSortModeChanged,
            onSongSelected = onSongSelected,
            onToggleFavorite = onToggleFavorite,
        )

        LibraryCollectionKind.Albums -> Box(modifier = Modifier.fillMaxSize()) {
            AlbumCollectionContent(
                albums = libraryState.albums,
                removingAlbumIds = libraryState.removingAlbumIds,
                openedAlbumId = openedAlbumId,
                playlists = playlists,
                layoutMode = albumCollectionLayoutMode,
                sortMode = albumSortMode,
                topPadding = detailTopBarOccupiedHeight(),
                bottomPadding = bottomPadding,
                title = common.albums,
                subtitle = rootUiCopy(language).allAlbumsSubtitle,
                            onLayoutModeChanged = onAlbumCollectionLayoutModeChanged,
                            onSortModeChanged = onAlbumSortModeChanged,
                            onAlbumSelected = onAlbumSelected,
                            onAddAlbumToQueue = onAddAlbumToQueue,
                            onAddAlbumToPlaylist = onAddAlbumToPlaylist,
                onCreatePlaylist = onCreatePlaylist,
                playlistSongsById = playlistSongsById,
                favoriteSongIds = favoriteSongIds,
                onSetAlbumFavorite = onSetAlbumFavorite,
                onDeleteAlbumFromDevice = onDeleteAlbumFromDevice,
            )
            DetailListTopBar(
                title = common.albums,
                subtitle = localizedCountLabel(libraryState.albums.size, "album", language),
                onBack = onBack,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        LibraryCollectionKind.Artists -> ArtistCollectionScreen(
            songs = musicSongs,
            openedArtist = openedArtist,
            artistImageRepository = artistImageRepository,
            bottomPadding = bottomPadding,
            onBack = onBack,
            onArtistSelected = onArtistSelected,
        )

        LibraryCollectionKind.Genres -> GenreCollectionScreen(
            songs = musicSongs,
            bottomPadding = bottomPadding,
            onBack = onBack,
            onGenreSelected = onGenreSelected,
        )
    }
}

@Composable
private fun SongCollectionScreen(
    songs: List<Song>,
    removingSongIds: Set<Long>,
    favoriteSongIds: Set<Long>,
    sortMode: SongSortMode,
    currentSongId: Long?,
    isCurrentSongPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSortModeChanged: (SongSortMode) -> Unit,
    onSongSelected: (Song, List<Song>) -> Unit,
    onToggleFavorite: (Long) -> Unit,
) {
    val revealRegistry = rememberMotionRevealRegistry()
    val motionSpecs = rememberMotionSpecs()
    val language = LocalAppLanguage.current
    val common = remember(language) { commonUiCopy(language) }
    var showSortOptions by rememberSaveable { mutableStateOf(false) }
    val listState = rememberElovaireLazyListState("song_collection_list")
    val songSortEntries = remember(songs) { songCollectionSortEntries(songs) }
    val sortedSongs = remember(songSortEntries, sortMode) {
        sortSongCollection(songSortEntries, sortMode)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = detailTopBarOccupiedHeight() + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item {
                SongSortControl(
                    selected = sortMode,
                    expanded = showSortOptions,
                    onToggleExpanded = { showSortOptions = !showSortOptions },
                    onSelect = { selectedMode ->
                        onSortModeChanged(selectedMode)
                        showSortOptions = false
                    },
                )
            }
            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
            itemsIndexed(
                items = sortedSongs,
                key = { _, song -> song.id },
                contentType = { _, _ -> "song_row" },
            ) { index, song ->
                HomeRecentSongRow(
                    song = song,
                    isFavorite = song.id in favoriteSongIds,
                    isCurrentSong = song.id == currentSongId,
                    isPlaybackActive = isCurrentSongPlaying,
                    onClick = { onSongSelected(song, sortedSongs) },
                    onToggleFavorite = { onToggleFavorite(song.id) },
                    showDivider = index != sortedSongs.lastIndex,
                    modifier = Modifier
                        .animateItem(
                            placementSpec = motionSpecs.listPlacement(),
                        )
                        .elovaireListReveal(
                            itemKey = song.id,
                            index = index,
                            registry = revealRegistry,
                        )
                        .libraryRemovalAnimation(song.id in removingSongIds),
                )
            }
        }

        DetailListTopBar(
            title = common.songs,
            subtitle = localizedCountLabel(sortedSongs.size, "song", language),
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        FastScrollbar(
            state = listState,
            topInset = detailTopBarOccupiedHeight() + ElovaireSpacing.detailCompactTopGap,
            bottomInset = bottomPadding + 16.dp,
        )
    }
}

@Composable
private fun SongSortControl(
    selected: SongSortMode,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelect: (SongSortMode) -> Unit,
) {
    val language = LocalAppLanguage.current
    val motionSpecs = rememberMotionSpecs()
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motionSpecs.mediaRelease(),
        label = "song_sort_chevron",
    )
    val interactionSource = rememberElovaireInteractionSource()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box {
            Surface(
                modifier = Modifier.elovaireActionBump(
                    interactionSource = interactionSource,
                    label = "song_sort_bump",
                ),
                onClick = onToggleExpanded,
                interactionSource = interactionSource,
                shape = RoundedCornerShape(ElovaireRadii.pill),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_arrow_down_up),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = songSortLabel(language, selected),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_chevron_down),
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = chevronRotation.value },
                    )
                }
            }

            SortOptionsPopup(
                expanded = expanded,
                onDismissRequest = { if (expanded) onToggleExpanded() },
            ) {
                Surface(
                    shape = RoundedCornerShape(ElovaireRadii.card),
                    color = Color.Transparent,
                ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    SongSortMode.entries.forEachIndexed { index, mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .elovaireClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    onClick = { onSelect(mode) },
                                )
                                .padding(horizontal = ElovaireSpacing.moduleInset, vertical = ElovaireSpacing.itemGap),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = songSortLabel(language, mode),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (mode == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                            )
                            if (mode == selected) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_lucide_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (index != SongSortMode.entries.lastIndex) {
                            DividerLine()
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ArtistCollectionScreen(
    songs: List<Song>,
    openedArtist: String?,
    artistImageRepository: ArtistImageReader,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onArtistSelected: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val common = remember(language) { commonUiCopy(language) }
    val listState = rememberElovaireLazyListState("artist_collection")
    val artists = remember(songs) { artistEntriesFor(songs) }
    LaunchedEffect(openedArtist, artists) {
        if (openedArtist == null) return@LaunchedEffect
        val index = artists.indexOfFirst { it.name == openedArtist }
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.scrollToItem(index)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = detailTopBarOccupiedHeight() + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            itemsIndexed(
                items = artists,
                key = { _, artist -> artist.name },
                contentType = { _, _ -> "artist-row" },
            ) { index, artist ->
                ArtistRow(
                    artist = artist,
                    opened = artist.name == openedArtist,
                    artistImageRepository = artistImageRepository,
                    onClick = { onArtistSelected(artist.name) },
                )
                if (index != artists.lastIndex) DividerLine()
            }
        }
        FastScrollbar(
            state = listState,
            topInset = detailTopBarOccupiedHeight() + ElovaireSpacing.detailCompactTopGap,
            bottomInset = bottomPadding + 16.dp,
        )

        DetailListTopBar(
            title = common.artists,
            subtitle = localizedCountLabel(artists.size, "artist", language),
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun GenreCollectionScreen(
    songs: List<Song>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onGenreSelected: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val common = remember(language) { commonUiCopy(language) }
    val listState = rememberElovaireLazyListState("genre_collection_list")
    val genres = remember(songs) { genreEntriesFor(songs) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = detailTopBarOccupiedHeight() + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding,
            ),
        ) {
            itemsIndexed(
                items = genres,
                key = { _, genre -> genre.name },
                contentType = { _, _ -> "genre_row" },
            ) { index, genre ->
                GenreRow(
                    genre = genre,
                    onClick = { onGenreSelected(genre.name) },
                )
                if (index != genres.lastIndex) {
                    DividerLine()
                }
            }
        }
        FastScrollbar(
            state = listState,
            topInset = detailTopBarOccupiedHeight() + ElovaireSpacing.detailCompactTopGap,
            bottomInset = bottomPadding + 16.dp,
        )

        DetailListTopBar(
            title = common.genres,
            subtitle = localizedCountLabel(genres.size, "genre", language),
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
internal fun GenreAlbumsScreen(
    genre: String,
    libraryState: LibraryUiState,
    playlists: List<Playlist>,
    layoutMode: AlbumLayoutMode,
    sortMode: AlbumSortMode,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onLayoutModeChanged: (AlbumLayoutMode) -> Unit,
    onSortModeChanged: (AlbumSortMode) -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    onAddAlbumToQueue: (Album) -> Unit,
    onAddAlbumToPlaylist: (Long, Album) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    playlistSongsById: Map<Long, Song>,
    favoriteSongIds: Set<Long>,
    onSetAlbumFavorite: (List<Long>, Boolean) -> Unit,
    onDeleteAlbumFromDevice: (Album) -> Unit,
) {
    val language = LocalAppLanguage.current
    val filteredAlbums = remember(genre, libraryState.albums) {
        libraryState.albums.filter { album ->
            album.songs.any { song ->
                song.genre.equals(genre, ignoreCase = true)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AlbumCollectionContent(
            albums = filteredAlbums,
            removingAlbumIds = libraryState.removingAlbumIds,
            playlists = playlists,
            layoutMode = layoutMode,
            sortMode = sortMode,
            topPadding = detailTopBarOccupiedHeight(),
            bottomPadding = bottomPadding,
            title = localizedGenreName(genre, language),
            subtitle = localizedCountLabel(filteredAlbums.size, "album", language),
            onLayoutModeChanged = onLayoutModeChanged,
            onSortModeChanged = onSortModeChanged,
            onAlbumSelected = onAlbumSelected,
            onAddAlbumToQueue = onAddAlbumToQueue,
            onAddAlbumToPlaylist = onAddAlbumToPlaylist,
            onCreatePlaylist = onCreatePlaylist,
            playlistSongsById = playlistSongsById,
            favoriteSongIds = favoriteSongIds,
            onSetAlbumFavorite = onSetAlbumFavorite,
            onDeleteAlbumFromDevice = onDeleteAlbumFromDevice,
        )
        DetailListTopBar(
            title = localizedGenreName(genre, language),
            subtitle = localizedCountLabel(filteredAlbums.size, "album", LocalAppLanguage.current),
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
internal fun ArtistDetailScreen(
    artistName: String,
    paired: Boolean = false,
    artistSongs: List<Song>,
    artistAlbums: List<Album>,
    artistBackdropState: ArtistBackdropState,
    onOpenArtistInfo: (String) -> Unit,
    songPlayCounts: Map<Long, Int>,
    favoriteSongIds: Set<Long>,
    currentSongId: Long?,
    isCurrentSongPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSongSelected: (Song, List<Song>) -> Unit,
    onPlayArtist: (List<Song>) -> Unit,
    onShuffleArtist: (List<Song>) -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    onToggleFavorite: (Long) -> Unit,
) {
    val normalizedArtist = artistName.ifBlank { "Unknown Artist" }
    val language = LocalAppLanguage.current
    val artistInfoCopy = artistInfoCopy(language)
    val topSongs = remember(artistSongs, songPlayCounts) {
        topArtistSongs(artistSongs, songPlayCounts)
    }
    val artistArtworkCandidates = remember(artistAlbums, artistSongs) {
        (artistAlbums.map { it.artUri } + artistSongs.map { it.artUri }).filterNotNull().distinct()
    }
    val localArtwork = rememberAvailableArtworkUri(artistArtworkCandidates)
    val artistHero: @Composable () -> Unit = {
        ArtistHeroHeader(
            artistName = normalizedArtist,
            subtitle = buildArtistScreenSubtitle(artistSongs.size, artistAlbums.size, language),
            backdropState = artistBackdropState,
            localArtworkUri = localArtwork,
            enabled = artistSongs.isNotEmpty(),
            onPlay = { onPlayArtist(artistSongs) },
            onShuffle = { onShuffleArtist(artistSongs) },
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val listState = rememberElovaireLazyListState("artist_detail", normalizedArtist)
        val summaryScrollState = rememberScrollState()
        val density = LocalDensity.current
        val hinges = LocalRootWindowHinges.current
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        var contentBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { contentBounds = it.boundsInWindow() }) {
        val paneLayout = detailPaneLayout(maxWidth, maxHeight, contentBounds, hinges?.book,
            hinges?.bookSeparating == true, rtl, density)
        val artistSections: @Composable (Boolean) -> Unit = { includeHero ->
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .testTag("artist_detail_list")
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                top = if (includeHero) 0.dp else topBarOccupiedHeight() + 20.dp,
                bottom = bottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
        ) {
            if (includeHero) item("artist_hero") { artistHero() }
            if (topSongs.isNotEmpty()) {
                item(key = "artist_top_songs") {
                    Column(
                        modifier = Modifier.padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ArtistSectionTitleRow(
                            title = rootUiCopy(LocalAppLanguage.current).mostPlayedSongs,
                            subtitle = artistTopTracksSubtitle(topSongs.size, LocalAppLanguage.current),
                            iconResId = R.drawable.ic_lucide_music,
                        )
                        Column {
                            topSongs.forEachIndexed { index, song ->
                                HomeRecentSongRow(
                                    song = song,
                                    isFavorite = song.id in favoriteSongIds,
                                    isCurrentSong = song.id == currentSongId,
                                    isPlaybackActive = isCurrentSongPlaying,
                                    onClick = { onSongSelected(song, artistSongs) },
                                    onToggleFavorite = { onToggleFavorite(song.id) },
                                    showDivider = index != topSongs.lastIndex,
                                )
                            }
                        }
                    }
                }
            }

            if (artistAlbums.isNotEmpty()) {
                item(key = "artist_albums") {
                    Column(
                        modifier = Modifier.padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        DividerLine()
                        ArtistSectionTitleRow(
                            title = commonUiCopy(LocalAppLanguage.current).albums,
                            subtitle = availableReleasesLabel(artistAlbums.size, LocalAppLanguage.current),
                            iconResId = R.drawable.ic_lucide_disc_album,
                        )
                        ArtistAlbumGallery(
                            albums = artistAlbums,
                            onAlbumSelected = onAlbumSelected,
                        )
                    }
                }
            }
            item(key = "artist_information") {
                Column(modifier = Modifier.padding(horizontal = ElovaireSpacing.screenHorizontalPadding)) {
                    DividerLine()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .elovaireClickable(onClick = { onOpenArtistInfo(normalizedArtist) })
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_info),
                            contentDescription = null,
                            tint = readableMutedIconColor(),
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = artistInfoCopy.buttonDescription,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
                            contentDescription = null,
                            tint = readableMutedIconColor(),
                            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = 180f },
                        )
                    }
                }
            }
        }
        }
        if (paneLayout != null) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.width(paneLayout.summaryWidth).fillMaxHeight()
                        .verticalScroll(summaryScrollState).padding(bottom = bottomPadding),
                ) { artistHero() }
                Spacer(Modifier.width(paneLayout.gap))
                Box(Modifier.weight(1f).fillMaxHeight()) { artistSections(false) }
            }
        } else {
            artistSections(true)
        }
        }

        DetailListTopBar(
            title = commonUiCopy(language).artists,
            showBack = !paired,
            subtitle = null,
            onBack = onBack,
            actions = listOf(
                TopBarActionSpec(
                    iconResId = R.drawable.ic_lucide_info,
                    contentDescription = artistInfoCopy.buttonDescription,
                    onClick = { onOpenArtistInfo(normalizedArtist) },
                ),
            ),
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
internal fun ArtistDiscographyPopup(
    artistName: String,
    reader: elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyReader,
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    val copy = artistInfoCopy(LocalAppLanguage.current)
    val commonCopy = commonUiCopy(LocalAppLanguage.current)
    val transitions = rememberMotionTransitions()
    val listState = rememberLazyListState()
    val uriHandler = LocalUriHandler.current
    var result by remember(artistName) { mutableStateOf<ArtistDiscographyResult?>(null) }
    var discographyExpanded by remember(artistName) { mutableStateOf(false) }
    val motionSpecs = rememberMotionSpecs()
    val chevronRotation = animateFloatAsState(
        targetValue = if (discographyExpanded) 180f else 0f,
        animationSpec = motionSpecs.mediaRelease(),
        label = "artist_discography_chevron",
    )
    LaunchedEffect(visible, artistName, reader) {
        if (!visible) return@LaunchedEffect
        if (result == null || result == ArtistDiscographyResult.Unavailable) {
            result = null
            result = reader.discography(artistName)
        }
    }
    ElovaireAnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = transitions.overlayFadeEnter(initialAlpha = 0.86f),
        exit = transitions.overlayFadeExit(targetAlpha = 0.94f),
        label = "artist_discography_overlay",
    ) {
        val popupPlacement = rememberFoldSafePopupPlacement(maxWidth = 560.dp)
        Box(modifier = Modifier.fillMaxSize().then(popupPlacement.containerModifier)) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.46f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            if (popupPlacement.ready) PopupCardMotionHost(
                surfaceId = "artist.discography",
                visible = visible,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(popupPlacement.cardModifier)
                    .fillMaxHeight(0.72f)
                    .testTag("artist_discography_card"),
            ) {
                FrostedSheet(
                    onDismiss = onDismiss,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = ElovaireSpacing.screenHorizontalPadding,
                                top = 18.dp,
                                end = 16.dp,
                                bottom = navigationBarInsetDp() + 20.dp,
                            ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                            ) {
                                Text(
                                    text = copy.buttonDescription,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = localizedArtistName(artistName, LocalAppLanguage.current),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = readableSecondaryTextColor(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                                    contentDescription = closeArtistInfoLabel(LocalAppLanguage.current),
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        DividerLine(modifier = Modifier.padding(horizontal = 0.dp))
                        Spacer(modifier = Modifier.height(20.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            when (val discography = result) {
                                is ArtistDiscographyResult.Found -> {
                                    LazyColumn(
                                        state = listState,
                                        overscrollEffect = null,
                                        modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(listState),
                                        verticalArrangement = Arrangement.spacedBy(0.dp),
                                    ) {
                                        if (discography.description != null) {
                                            item(key = "artist_description") {
                                                Text(
                                                    text = discography.description,
                                                    modifier = Modifier.padding(bottom = 18.dp),
                                                    style = MaterialTheme.typography.bodyLarge.copy(
                                                        fontWeight = FontWeight.Medium,
                                                        lineHeight = elovaireScaledSp(24f),
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                                )
                                            }
                                        }
                                        if (discography.genres.isNotEmpty()) {
                                            item(key = "artist_genres") {
                                                Column(
                                                    modifier = Modifier.padding(bottom = 18.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = commonCopy.genres,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = readableSecondaryTextColor(),
                                                    )
                                                    Text(
                                                        text = discography.genres.joinToString(" · "),
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                            }
                                        }
                                        item(key = "artist_discography_toggle") {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(ElovaireRadii.module))
                                                    .elovaireClickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        onClick = { discographyExpanded = !discographyExpanded },
                                                    )
                                                    .padding(vertical = 14.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = copy.discography,
                                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Icon(
                                                    painter = painterResource(
                                                        id = R.drawable.ic_lucide_chevron_down,
                                                    ),
                                                    contentDescription = null,
                                                    tint = readableMutedIconColor(),
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .graphicsLayer { rotationZ = chevronRotation.value },
                                                )
                                            }
                                        }
                                        if (discographyExpanded && discography.albums.isEmpty()) {
                                            item(key = "artist_discography_unavailable") {
                                                Text(
                                                    text = copy.unavailable,
                                                    modifier = Modifier.padding(vertical = 14.dp),
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = readableSecondaryTextColor(),
                                                )
                                            }
                                        }
                                        if (discographyExpanded) itemsIndexed(
                                            items = discography.albums,
                                            key = { index, album -> "${album.title}_${album.firstReleaseDate}_$index" },
                                            contentType = { _, _ -> "artist_discography_album" },
                                        ) { index, album ->
                                            Column(modifier = Modifier.animateItem(
                                                fadeInSpec = motionSpecs.fadeIn(),
                                                placementSpec = motionSpecs.listPlacement(),
                                                fadeOutSpec = motionSpecs.fadeOut(),
                                            )) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 14.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = localizedAlbumTitle(album.title, LocalAppLanguage.current),
                                                        modifier = Modifier.weight(1f),
                                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                    Column(
                                                        horizontalAlignment = Alignment.End,
                                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                                    ) {
                                                        Text(
                                                            text = copy.releaseDate,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                                            color = readableSecondaryTextColor(),
                                                        )
                                                        Text(
                                                            text = album.firstReleaseDate ?: "—",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                        )
                                                    }
                                                }
                                                if (index != discography.albums.lastIndex) DividerLine()
                                            }
                                        }
                                    }
                                    FastScrollbar(
                                        state = listState,
                                        topInset = 0.dp,
                                        bottomInset = 0.dp,
                                        trackGesturesEnabled = false,
                                    )
                                }

                                ArtistDiscographyResult.NotFound,
                                ArtistDiscographyResult.Unavailable -> Text(
                                    text = copy.unavailable,
                                    modifier = Modifier.align(Alignment.Center),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = readableSecondaryTextColor(),
                                    textAlign = TextAlign.Center,
                                )

                                null -> Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = copy.loading,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = readableSecondaryTextColor(),
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = when {
                                (result as? ArtistDiscographyResult.Found)?.let {
                                    it.descriptionSourceUrl != null &&
                                        (it.albums.isNotEmpty() || it.genres.isNotEmpty())
                                } == true -> "Wikipedia · MusicBrainz"
                                (result as? ArtistDiscographyResult.Found)?.descriptionSourceUrl != null -> "Wikipedia"
                                else -> "MusicBrainz"
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .elovaireClickable(
                                    enabled = (result as? ArtistDiscographyResult.Found)?.descriptionSourceUrl != null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ) {
                                    (result as? ArtistDiscographyResult.Found)?.descriptionSourceUrl?.let(uriHandler::openUri)
                                },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = readableSecondaryTextColor(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

internal fun topArtistSongs(
    songs: List<Song>,
    playCounts: Map<Long, Int>,
): List<Song> {
    val comparator = compareByDescending<Song> { playCounts[it.id] ?: 0 }
        .thenBy { it.title.lowercase() }
    if (songs.size <= ARTIST_TOP_SONG_LIMIT) return songs.sortedWith(comparator)

    val topSongs = ArrayList<Song>(ARTIST_TOP_SONG_LIMIT)
    songs.forEach { candidate ->
        val insertionIndex = topSongs.indexOfFirst { comparator.compare(candidate, it) < 0 }
        if (insertionIndex >= 0) {
            topSongs.add(insertionIndex, candidate)
            if (topSongs.size > ARTIST_TOP_SONG_LIMIT) topSongs.removeAt(topSongs.lastIndex)
        } else if (topSongs.size < ARTIST_TOP_SONG_LIMIT) {
            topSongs += candidate
        }
    }
    return topSongs
}

private const val ARTIST_TOP_SONG_LIMIT = 5

@Composable
private fun ArtistHeroHeader(
    artistName: String,
    subtitle: String,
    backdropState: ArtistBackdropState,
    localArtworkUri: Uri?,
    enabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    val sourceUri = when (backdropState) {
        is ArtistBackdropState.Fallback -> backdropState.remoteArtworkUri ?: localArtworkUri ?: backdropState.localArtworkUri
        ArtistBackdropState.Loading -> localArtworkUri
    } ?: localArtworkUri
    val backdropImage = rememberArtworkBitmap(sourceUri, size = 1024).value
    val gradient = rememberArtworkGradient(sourceUri).value
    val paletteAccent = rememberAnimatedArtistPaletteAccent(sourceUri)
    val heroHazeState = rememberHazeState()
    var displayedBackdropImage by remember(artistName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(artistName, backdropImage, sourceUri) {
        when {
            backdropImage != null -> displayedBackdropImage = backdropImage
            sourceUri == null -> displayedBackdropImage = null
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 304.dp)
            .testTag("artist_detail_hero")
            .clip(
                RoundedCornerShape(
                    bottomStart = ElovaireRadii.dialog,
                    bottomEnd = ElovaireRadii.dialog,
                ),
            )
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .hazeSource(heroHazeState, zIndex = -1f),
        ) {
            ArtistHeroBackdrop(
                image = displayedBackdropImage,
                gradient = gradient,
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.48f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.84f),
                            ),
                        ),
                    ),
            )
            ArtistHeroAccentGradient(accent = paletteAccent)
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = ElovaireSpacing.screenHorizontalPadding, end = ElovaireSpacing.screenHorizontalPadding, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = localizedArtistName(artistName, LocalAppLanguage.current),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumHeaderPlayButton(
                    tint = Color.White,
                    backgroundColor = RoseAccent,
                    onClick = onPlay,
                )
                ArtistShuffleButton(
                    enabled = enabled,
                    hazeState = heroHazeState,
                    onClick = onShuffle,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ArtistHeroBackdrop(
    image: ImageBitmap?,
    gradient: List<Color>,
) {
    val motionSpecs = rememberMotionSpecs()
    AnimatedContent(
        targetState = image,
        transitionSpec = {
            fadeIn(animationSpec = motionSpecs.fadeIn()) togetherWith
                fadeOut(animationSpec = motionSpecs.fadeOut())
        },
        label = "artist_splash_artwork",
    ) { backdrop ->
        if (backdrop != null) {
            Image(
                bitmap = backdrop,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.92f,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                gradient.first().copy(alpha = 0.96f),
                                MaterialTheme.colorScheme.background,
                                gradient.last().copy(alpha = 0.84f),
                            ),
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun rememberAnimatedArtistPaletteAccent(uri: Uri?): Color {
    val paletteAccent = rememberArtworkPaletteAccent(uri).value ?: MaterialTheme.colorScheme.primary
    val motionSpecs = rememberMotionSpecs()
    return animateColorAsState(
        targetValue = paletteAccent,
        animationSpec = motionSpecs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.SoftOut,
        ),
        label = "artist_splash_palette_accent",
    ).value
}

@Composable
internal fun BoxScope.ArtistHeroAccentGradient(accent: Color) {
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(100.dp)
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.56f to accent.copy(alpha = 0.18f),
                        1f to accent.copy(alpha = 0.8f),
                    ),
                ),
            ),
    )
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun ArtistShuffleButton(
    enabled: Boolean,
    hazeState: HazeState,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .hazeBlur(
                        input = HazeInput.Sources(hazeState),
                        style = HazeBlurStyle {
                            blurRadius(20.dp)
                        },
                        performanceMode = HazePerformanceMode.Quality,
                    ),
            )
        }
        AlbumHeaderActionButton(
            iconResId = R.drawable.ic_lucide_shuffle,
            contentDescription = shuffleAccessibilityCopy(LocalAppLanguage.current).artist,
            tint = Color.White,
            backgroundColor = Color.White.copy(alpha = if (enabled) 0.18f else 0.08f),
            iconSize = 18.dp,
            onClick = onClick,
        )
    }
}

@Composable
private fun ArtistSectionTitleRow(
    title: String,
    subtitle: String,
    @DrawableRes iconResId: Int,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = null,
            tint = readableMutedIconColor(),
            modifier = Modifier.size(18.dp),
        )
        SectionTitleRow(
            title = title,
            subtitle = subtitle,
            compact = true,
        )
    }
}

private fun buildArtistScreenSubtitle(
    songCount: Int,
    albumCount: Int,
    language: AppLanguage,
): String {
    return "${localizedCountLabel(albumCount, "album", language)} • ${localizedCountLabel(songCount, "song", language)}"
}

internal fun Song.libraryArtistName(): String {
    return albumArtist?.takeIf { it.isNotBlank() } ?: artist.ifBlank { "Unknown Artist" }
}

@Composable
internal fun ArtistAlbumGallery(
    albums: List<Album>,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
) {
    val scrollState = rememberScrollState()
    val itemWidth = 136.dp
    val itemGap = ElovaireSpacing.itemGap
    val selection = LocalSearchSelection.current
    val itemStep = with(LocalDensity.current) { (itemWidth + itemGap).roundToPx() }
    LaunchedEffect(selection, albums, itemStep) {
        if (selection == null) return@LaunchedEffect
        val index = albums.indexOfFirst { Routes.album(it.id) == selection }
        if (index >= 0) scrollState.scrollTo(index * itemStep)
    }
    val contentWidth = remember(albums.size) {
        if (albums.isEmpty()) {
            0.dp
        } else {
            (itemWidth * albums.size) + (itemGap * (albums.size - 1).coerceAtLeast(0))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalGestureSafe()
                .ensureHorizontalRubberBand(scrollState)
                .horizontalScroll(scrollState, overscrollEffect = null),
            horizontalArrangement = Arrangement.spacedBy(itemGap),
        ) {
            albums.forEach { album ->
                AlbumGridCard(
                    album = album,
                    modifier = Modifier.width(itemWidth),
                    opened = selection != null && selection == Routes.album(album.id),
                    onOpen = { origin -> onAlbumSelected(album, origin) },
                )
            }
        }
        if (scrollState.canScrollForward || scrollState.canScrollBackward) {
            EqHorizontalScrollbar(scrollState = scrollState, contentWidth = contentWidth)
        }
    }
}

@Composable
internal fun FavoriteAlbumsModule(
    albums: List<Album>,
    title: String,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    iconResId: Int = R.drawable.ic_lucide_star,
) {
    if (albums.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(ElovaireRadii.module)
    val cover = rememberArtworkBitmap(rememberAlbumArtworkUri(albums.first()), size = 192)
    Box(
        Modifier.fillMaxWidth()
            .testTag("album_shortcuts")
            .clip(shape)
            .border(Dp.Hairline, colors.onSurface.copy(alpha = 0.08f), shape),
    ) {
        // Keep the artwork tint subtle under small type, even for pure white covers.
        FrostedArtwork(cover.value, muted = true)
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                Modifier.padding(top = 2.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(iconResId), null, Modifier.size(17.dp), tint = colors.onSurface)
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columnWidth = 138.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val columns = ((maxWidth + 12.dp) / (columnWidth + 12.dp)).toInt()
                    .coerceIn(1, minOf(3, albums.size))
                Column {
                    albums.take(6).chunked(columns).forEachIndexed { index, group ->
                        if (index != 0) {
                            Box(
                                Modifier.fillMaxWidth()
                                    .height(with(LocalDensity.current) { 1.toDp() })
                                    .background(colors.onSurface.copy(alpha = 0.07f)),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            group.forEach { album ->
                                key(album.id) {
                                    AlbumShortcut(
                                        album = album,
                                        modifier = Modifier.weight(1f).openedCollectionRow(
                                            LocalSearchSelection.current == Routes.album(album.id),
                                        ),
                                        onOpen = { origin -> onAlbumSelected(album, origin) },
                                    )
                                }
                            }
                            repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumShortcut(album: Album, modifier: Modifier, onOpen: (ExpandOrigin) -> Unit) {
    val size = screenContainerSizePx()
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val token = remember { AlbumSharedTransitionToken.next() }
    val transition = LocalAlbumSharedTransitionController.current
    val language = LocalAppLanguage.current
    val title = localizedAlbumTitle(album.title, language)
    Row(
        modifier = modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .elovaireClickable {
                transition?.select(album.id, token)
                onOpen(bounds.toExpandOrigin(size.width.toFloat(), size.height.toFloat()))
            }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(
            uri = rememberAlbumArtworkUri(album),
            title = title,
            modifier = Modifier.size(40.dp).albumSharedArtwork(albumId = album.id, sourceToken = token),
            requestedSizePx = 192,
            cornerRadius = ElovaireRadii.artworkSmall,
            placeholderIconSize = SmallArtworkPlaceholderIconSize,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                localizedArtistName(album.artist, language), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ArtistRow(
    artist: ArtistEntry,
    artistImageRepository: ArtistImageReader? = null,
    opened: Boolean = false,
    onClick: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val resolvedArtworkUri = rememberArtistArtworkUri(artist, artistImageRepository)
    val resolvedArtworkLoaded = rememberArtworkBitmap(resolvedArtworkUri, size = 256).value != null
    val artworkUri = if (resolvedArtworkLoaded) resolvedArtworkUri else artist.artUri
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .openedCollectionRow(opened)
            .elovaireClickable(onClick = onClick)
            .padding(vertical = ElovaireSpacing.mediaRowInset),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = artworkUri,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "artist_artwork",
        ) { uri ->
            ArtworkImage(
                uri = uri,
                title = localizedArtistName(artist.name, language),
                modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
                cornerRadius = ElovaireRadii.pill,
                requestedSizePx = 256,
                placeholderIconSize = SmallArtworkPlaceholderIconSize,
                placeholderIconResId = R.drawable.ic_lucide_mic_vocal,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = localizedArtistName(artist.name, LocalAppLanguage.current),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${localizedCountLabel(artist.albumCount, "album", language)}  •  ${localizedCountLabel(artist.songCount, "song", language)}",
                style = MaterialTheme.typography.labelLarge,
                color = readableSecondaryTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
            contentDescription = null,
            tint = readableMutedIconColor().copy(alpha = 0.5f),
            modifier = Modifier
                .size(18.dp)
                .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
        )
    }
}

@Composable
private fun rememberArtistArtworkUri(
    artist: ArtistEntry,
    artistImageRepository: ArtistImageReader?,
): Uri? {
    val candidates = remember(artist.artUri, artist.artworkCandidates) {
        (listOfNotNull(artist.artUri) + artist.artworkCandidates).distinct()
    }
    val localArtwork = rememberAvailableArtworkUri(candidates)
    if (artistImageRepository == null) return localArtwork
    val state by remember(artist.name, artist.artUri, artistImageRepository) {
        artistImageRepository.imageState(artist.name, artist.artUri)
    }.collectAsStateWithLifecycle(
        initialValue = ArtistBackdropState.Fallback(
            localArtworkUri = artist.artUri,
            artistKey = artist.name,
        ),
    )
    return (state as? ArtistBackdropState.Fallback)?.remoteArtworkUri ?: localArtwork
}

@Composable
private fun GenreRow(
    genre: GenreEntry,
    onClick: () -> Unit,
) {
    val language = LocalAppLanguage.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .elovaireClickable(onClick = onClick)
            .padding(vertical = ElovaireSpacing.mediaRowInset),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
            },
            modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_lucide_gallery_vertical_end),
                    contentDescription = null,
                    tint = readableMutedIconColor().copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = localizedGenreName(genre.name, language),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizedCountLabel(genre.albumCount, "album", language),
                style = MaterialTheme.typography.labelLarge,
                color = readableSecondaryTextColor(),
                maxLines = 1,
            )
        }
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
            contentDescription = null,
            tint = readableMutedIconColor().copy(alpha = 0.5f),
            modifier = Modifier
                .size(18.dp)
                .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
        )
    }
}

@Composable
internal fun ExplicitTitleText(
    title: String,
    isExplicit: Boolean,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val badgeFontSize = remember(style.fontSize) {
        if (style.fontSize == androidx.compose.ui.unit.TextUnit.Unspecified) 10.sp else (style.fontSize.value * 0.56f).sp
    }
    val titleText = remember(title, isExplicit) {
        buildAnnotatedString {
            append(title)
            if (isExplicit) {
                append(" ")
                pushStyle(
                    SpanStyle(
                        fontSize = badgeFontSize,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                append("🅴")
                pop()
            }
        }
    }
    Text(
        text = titleText,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier,
    )
}

@Composable
internal fun HomeRecentSongRow(
    song: Song,
    isFavorite: Boolean,
    isCurrentSong: Boolean = false,
    isPlaybackActive: Boolean = false,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    val motionSpecs = rememberMotionSpecs()
    val menu = remember(song.id) { mutableStateOf(false) }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .mediaContextClick { menu.value = true }
                .elovaireClickable(onClick = onClick)
                .padding(vertical = ElovaireSpacing.mediaRowInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        ) {
            Box(
                modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
                contentAlignment = Alignment.Center,
            ) {
                ArtworkImage(
                    uri = song.artUri,
                    title = song.title,
                    modifier = Modifier.matchParentSize(),
                    cornerRadius = ElovaireRadii.artworkSmall,
                    placeholderIconSize = SmallArtworkPlaceholderIconSize,
                    showArtworkGlow = false,
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = isCurrentSong && isPlaybackActive,
                    enter = fadeIn(animationSpec = motionSpecs.tween(60)),
                    exit = fadeOut(animationSpec = motionSpecs.tween(60)),
                ) {
                    PlaybackActiveArtworkOverlay(
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExplicitTitleText(
                        title = song.title,
                        isExplicit = song.isExplicit,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = localizedArtistName(song.artist, LocalAppLanguage.current),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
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
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
                InlineFavoriteSongButton(
                    isFavorite = isFavorite,
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = onToggleFavorite,
                )
                SongOverflowMenuButton(
                    menuOpen = menu,
                    song = song,
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (showDivider) {
            DividerLine(Modifier.padding(start = ElovaireSpacing.mediaRowArtwork + ElovaireSpacing.itemGap))
        }
    }
}

@Composable
internal fun SelectionIndicatorIcon(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = MaterialTheme.colorScheme.onSurface
    ElovaireCrossfade(
        targetState = selected,
        modifier = modifier.size(20.dp),
        label = "selection_indicator",
    ) { checked ->
        if (checked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(tint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_lucide_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.background,
                    modifier = Modifier.size(12.dp),
                )
            }
        } else {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_circle),
                contentDescription = null,
                tint = tint.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun AlbumGridCard(
    album: Album,
    modifier: Modifier = Modifier,
    opened: Boolean = false,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    showText: Boolean = true,
    artworkCornerRadius: Dp = ElovaireRadii.artwork,
    showArtworkGlow: Boolean = false,
    enableSharedTransition: Boolean = true,
    onOpen: (ExpandOrigin) -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    val screenSizePx = screenContainerSizePx()
    val screenWidthPx = screenSizePx.width.toFloat()
    val screenHeightPx = screenSizePx.height.toFloat()
    val language = LocalAppLanguage.current
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val sharedSourceToken = remember { AlbumSharedTransitionToken.next() }
    val sharedTransitionController = LocalAlbumSharedTransitionController.current

    Column(
        modifier = modifier
            .then(if (opened) Modifier.semantics { this.selected = true } else Modifier)
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .mediaContextClick(onLongPress != null) { onLongPress?.invoke() }
            .elovaireCombinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                onClick = {
                    if (enableSharedTransition) {
                        sharedTransitionController?.select(album.id, sharedSourceToken)
                    }
                    onOpen(bounds.toExpandOrigin(screenWidthPx, screenHeightPx))
                },
                onLongClick = { onLongPress?.invoke() },
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .then(if (opened) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(artworkCornerRadius)) else Modifier),
        ) {
            ArtworkImage(
                uri = rememberAlbumArtworkUri(album),
                title = localizedAlbumTitle(album.title, LocalAppLanguage.current),
                modifier = Modifier
                    .matchParentSize()
                    .albumSharedArtwork(
                        albumId = album.id,
                        sourceToken = sharedSourceToken,
                        enabled = enableSharedTransition,
                    ),
                cornerRadius = artworkCornerRadius,
                showArtworkGlow = showArtworkGlow,
            )
            if (selectionMode) {
                SelectionIndicatorIcon(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )
            }
        }
        if (showText) {
            Column(
                modifier = Modifier.padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = localizedAlbumTitle(album.title, LocalAppLanguage.current),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localizedArtistName(album.artist, LocalAppLanguage.current),
                    style = MaterialTheme.typography.labelLarge,
                    color = readableSecondaryTextColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
@Suppress("LongMethod")
internal fun CompactAlbumRow(
    album: Album,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    isFavorite: Boolean = false,
    showFavoriteButton: Boolean = false,
    playlists: List<Playlist> = emptyList(),
    playlistSongsById: Map<Long, Song> = emptyMap(),
    onOpen: (ExpandOrigin) -> Unit,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: ((Long) -> PlaylistMutationRequest)? = null,
    onCreatePlaylist: PlaylistCreateAction? = null,
    onDeleteAlbum: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val screenSizePx = screenContainerSizePx()
    val motionSpecs = rememberMotionSpecs()
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val sharedSourceToken = remember { AlbumSharedTransitionToken.next() }
    val sharedTransitionController = LocalAlbumSharedTransitionController.current
    val canOpenMenu = !selectionMode && showFavoriteButton && onToggleFavorite != null &&
        onAddToQueue != null && onAddToPlaylist != null && onDeleteAlbum != null
    val menu = remember(album.id, canOpenMenu) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .mediaContextClick(canOpenMenu || onLongPress != null) {
                if (canOpenMenu) menu.value = true else onLongPress?.invoke()
            }
            .elovaireCombinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                onClick = {
                    sharedTransitionController?.takeIf { !selectionMode }?.select(album.id, sharedSourceToken)
                    onOpen(bounds.toExpandOrigin(screenSizePx.width.toFloat(), screenSizePx.height.toFloat()))
                },
                onLongClick = { onLongPress?.invoke() },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center)
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                uri = rememberAlbumArtworkUri(album),
                title = localizedAlbumTitle(album.title, LocalAppLanguage.current),
                modifier = Modifier
                    .size(56.dp)
                    .albumSharedArtwork(
                        albumId = album.id,
                        sourceToken = sharedSourceToken,
                    ),
                cornerRadius = ElovaireRadii.artworkSmall,
                placeholderIconSize = 20.dp,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = localizedAlbumTitle(album.title, LocalAppLanguage.current),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localizedArtistName(album.artist, LocalAppLanguage.current),
                    style = MaterialTheme.typography.labelLarge,
                    color = readableSecondaryTextColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 1f),
                            ),
                        ) {
                            append(localizedCountLabel(album.songCount, "track", LocalAppLanguage.current))
                        }
                        append("  •  ")
                        withStyle(
                            SpanStyle(
                                color = readableSecondaryTextColor(),
                                fontWeight = FontWeight.Medium,
                            ),
                        ) {
                            append(formatDuration(album.durationMs))
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (selectionMode) {
                Box(
                    modifier = Modifier.padding(end = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SelectionIndicatorIcon(selected = selected)
                }
            } else if (showFavoriteButton && onToggleFavorite != null) {
                AnimatedVisibility(
                    visible = !selectionMode,
                    enter = fadeIn(animationSpec = motionSpecs.fadeIn()),
                    exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        InlineFavoriteSongButton(
                            isFavorite = isFavorite,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onToggleFavorite,
                        )
                        if (onAddToQueue != null && onAddToPlaylist != null && onDeleteAlbum != null) {
                            AlbumOverflowMenuButton(
                                menuOpen = menu,
                                album = album,
                                playlists = playlists,
                                playlistSongsById = playlistSongsById,
                                tint = MaterialTheme.colorScheme.onSurface,
                                onAddToQueue = onAddToQueue,
                                onAddToPlaylist = onAddToPlaylist,
                                onCreatePlaylist = onCreatePlaylist,
                                onDeleteAlbum = onDeleteAlbum,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    message: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ElovaireRadii.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = FrostOpacity),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(ElovaireSpacing.moduleInset),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = readableSecondaryTextColor(),
            )
        }
    }
}
