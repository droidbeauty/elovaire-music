package elovaire.music.droidbeauty.app.ui.screens
import androidx.compose.ui.unit.Dp
import elovaire.music.droidbeauty.app.ui.components.FrostedArtwork
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.pauseLabel
import elovaire.music.droidbeauty.app.ui.i18n.playLabel
import elovaire.music.droidbeauty.app.ui.i18n.localizedArtistName

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressConsumer
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle
import elovaire.music.droidbeauty.app.ui.components.SmallArtworkPlaceholderIconSize
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkBitmap
import elovaire.music.droidbeauty.app.ui.interaction.CompactBarGestureActions
import elovaire.music.droidbeauty.app.ui.interaction.CompactBarPull
import elovaire.music.droidbeauty.app.ui.interaction.compactBarGestures
import elovaire.music.droidbeauty.app.ui.interaction.elovairePressScale
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedVisibility
import elovaire.music.droidbeauty.app.ui.motion.LocalMotionRuntime
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.InkText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private data class PlayerArtworkFrame(
    val songId: Long,
    val bitmap: ImageBitmap?,
)

internal fun dockFallbackContentColor(surface: Color): Color {
    val luminance = surface.luminance() + 0.05f
    val darkContrast = luminance / (InkText.luminance() + 0.05f)
    val lightContrast = 1.05f / luminance
    return if (darkContrast > lightContrast) InkText else Color.White
}

@Composable
internal fun CompactNowPlayingDockHost(
    viewModel: NowPlayingViewModel,
    song: Song,
    style: NowPlayingBarStyle,
    transportShowsPause: Boolean,
    chromeVisibility: RootChromeVisibility,
    onOpenPlayer: (NowPlayingTransitionSnapshot?) -> Unit,
    modifier: Modifier = Modifier,
) {
    StandaloneNowPlayingDock(
        song = song,
        style = style,
        isPlaying = transportShowsPause,
        viewModel = viewModel,
        visible = chromeVisibility.showGlobalNowPlaying,
        suppressEnterAnimation = chromeVisibility.reenteringFromPlayer,
        onOpenPlayer = onOpenPlayer,
        onTogglePlayback = viewModel::togglePlayback,
        onSkipPrevious = viewModel::skipPrevious,
        onSkipNext = viewModel::skipNext,
        modifier = modifier,
    )
}

// Called inside the visibility content so a reversed exit keeps the same subscription.
@Composable
private fun rememberDockProgress(viewModel: NowPlayingViewModel, songId: Long): FloatState {
    val progress = remember(songId) { mutableFloatStateOf(0f) }
    PlaybackProgressEffect(PlaybackProgressConsumer.CompactDock, viewModel::setProgressConsumerActive)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, viewModel, songId) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.progressState().collect { playback ->
                progress.floatValue = if (playback.durationMs > 0L) {
                    (playback.displayPositionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
                } else 0f
            }
        }
    }
    return progress
}

private fun dockSnapshot(
    songId: Long,
    bar: androidx.compose.ui.geometry.Rect?,
    artwork: androidx.compose.ui.geometry.Rect?,
    pull: CompactBarPull?,
): NowPlayingTransitionSnapshot? {
    if (bar == null || artwork == null || !bar.isValidTransitionBounds || !artwork.isValidTransitionBounds) return null
    return NowPlayingTransitionSnapshot(songId, bar, artwork, pull)
}

@Composable
private fun StandaloneNowPlayingDock(
    song: Song,
    style: NowPlayingBarStyle,
    isPlaying: Boolean,
    viewModel: NowPlayingViewModel,
    visible: Boolean,
    suppressEnterAnimation: Boolean,
    onOpenPlayer: (NowPlayingTransitionSnapshot?) -> Unit,
    onTogglePlayback: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Keep the original pointer node mounted even after the player covers the dock.
    var pull by remember(song.id, style) { mutableStateOf<CompactBarPull?>(null) }
    val retainDock = visible || (pull != null && pull?.releaseVelocity == null)
    val dockModifier = modifier.graphicsLayer { alpha = if (!visible && pull != null) 0f else 1f }
    val open: (NowPlayingTransitionSnapshot?) -> Unit = { snapshot ->
        pull = snapshot?.pull
        onOpenPlayer(snapshot)
    }
    if (style == NowPlayingBarStyle.Compact) {
        CompactNowPlayingBar(
            song = song,
            isPlaying = isPlaying,
            viewModel = viewModel,
            visible = retainDock,
            suppressEnterAnimation = suppressEnterAnimation,
            onOpenPlayer = open,
            onTogglePlayback = onTogglePlayback,
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            modifier = dockModifier,
        )
        return
    }
    val motionTransitions = rememberMotionTransitions()
    val artwork = rememberArtworkBitmap(song.artUri, size = 256)
    ElovaireAnimatedVisibility(
        visible = retainDock,
        modifier = dockModifier,
        enter = motionTransitions.compactBarEnter(suppressEnterAnimation),
        exit = motionTransitions.compactBarExit(),
        label = "CompactNowPlayingDockVisibility",
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ElovaireRadii.card))
                .border(Dp.Hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(ElovaireRadii.card)),
        ) {
            val artworkBitmap = artwork.value
            FrostedArtwork(artworkBitmap)
            NowPlayingBar(
                song = song,
                artwork = artworkBitmap,
                isPlaying = isPlaying,
                progressState = rememberDockProgress(viewModel, song.id),
                visible = retainDock,
                onOpenPlayer = open,
                onTogglePlayback = onTogglePlayback,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
            )
        }
    }
}

@Composable
@Suppress("LongMethod")
private fun CompactNowPlayingBar(
    song: Song,
    isPlaying: Boolean,
    viewModel: NowPlayingViewModel,
    visible: Boolean,
    suppressEnterAnimation: Boolean,
    onOpenPlayer: (NowPlayingTransitionSnapshot?) -> Unit,
    onTogglePlayback: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var barBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var artworkBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    fun openPlayer(pull: CompactBarPull?) {
        val snapshot = dockSnapshot(song.id, barBounds, artworkBounds, pull)
        if (snapshot != null || pull == null) onOpenPlayer(snapshot)
    }
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val songTitle = elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(song.title, song.id, LocalAppLanguage.current)
    val artwork = rememberArtworkBitmap(song.artUri, size = 192)
    val controlIconTint = MaterialTheme.colorScheme.onSurface
    val contentColor = controlIconTint
    val secondaryContentColor = controlIconTint.copy(alpha = 0.84f)
    val interactionSource = rememberElovaireInteractionSource()

    ElovaireAnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = motionTransitions.compactBarEnter(suppressEnterAnimation),
        exit = motionTransitions.compactBarExit(),
        label = "CompactNowPlayingDockVisibility",
    ) {
        val dockPressed = remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .onGloballyPositioned { barBounds = it.boundsInRoot() },
        ) {
            FrostedArtwork(artwork.value)
            DockPressFeedback(dockPressed, controlIconTint, Modifier.matchParentSize())
            val progress = rememberDockProgress(viewModel, song.id)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .drawBehind {
                        drawRect(controlIconTint.copy(alpha = 0.18f))
                        val width = size.width * progress.floatValue
                        val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                        drawRect(controlIconTint, Offset(start, 0f), Size(width, size.height))
                    },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(start = 12.dp, end = 14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(end = 54.dp)
                        .semantics { if (visible) contentDescription = songTitle }
                        .compactBarGestures(
                            enabled = visible,
                            actions = CompactBarGestureActions(
                                onTap = { openPlayer(null) },
                                onPullUp = ::openPlayer,
                                onPressChanged = { dockPressed.value = it },
                                onSwipePrevious = onSkipPrevious,
                                onSwipeNext = onSkipNext,
                            ),
                        ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .onGloballyPositioned { artworkBounds = it.boundsInRoot() }
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(ElovaireRadii.artworkSmall),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = PlayerArtworkFrame(song.id, artwork.value),
                            contentKey = { it.songId },
                            transitionSpec = {
                                (
                                    (
                                        fadeIn(
                                            animationSpec = motionSpecs.tween(
                                                durationMillis = 300,
                                                delayMillis = 25,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        ) +
                                            scaleIn(
                                                initialScale = 0.96f,
                                                animationSpec = motionSpecs.tween(
                                                    durationMillis = 300,
                                                    easing = FastOutSlowInEasing,
                                                ),
                                            )
                                    ) togetherWith (
                                        fadeOut(
                                            animationSpec = motionSpecs.tween(
                                                durationMillis = 170,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        ) +
                                            scaleOut(
                                                targetScale = 1.015f,
                                                animationSpec = motionSpecs.tween(
                                                    durationMillis = 220,
                                                    easing = FastOutSlowInEasing,
                                                ),
                                            )
                                    )
                                ).using(SizeTransform(clip = false))
                            },
                            label = "compact_player_artwork_transition",
                        ) { frame ->
                            val artworkBitmap = frame.bitmap
                            if (artworkBitmap != null) {
                                Box(Modifier.fillMaxSize()) {
                                    Image(
                                        bitmap = artworkBitmap,
                                        contentDescription = songTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .align(Alignment.Center)
                                            .clip(RoundedCornerShape(ElovaireRadii.artworkSmall)),
                                    )
                                }
                            } else {
                                Icon(
                                    painter = painterResource(id = if (song.mediaKind == AudioMediaKind.Audiobook) R.drawable.ic_lucide_book_headphones else R.drawable.ic_lucide_music),
                                    contentDescription = songTitle,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    modifier = Modifier.size(SmallArtworkPlaceholderIconSize),
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                    ) {
                        Text(
                            text = songTitle,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            color = contentColor,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                animationMode = MarqueeAnimationMode.Immediately,
                                repeatDelayMillis = 2500,
                                initialDelayMillis = 2500,
                                velocity = 24.dp,
                            ),
                        )
                        Text(
                            text = localizedArtistName(song.artist, LocalAppLanguage.current),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryContentColor,
                            maxLines = 1,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .elovairePressScale(
                                enabled = visible,

                                animationSpec = motionSpecs.chromeRelease(),
                                interactionSource = interactionSource,
                                label = "CompactMiniPlayerButtonScale",
                            )
                            .clickable(
                                enabled = visible,
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = onTogglePlayback,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                (
                                    fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.ScreenFade)) +
                                        scaleIn(
                                            initialScale = 0.98f,
                                            animationSpec = motionSpecs.spring(
                                                dampingRatio = 0.82f,
                                                stiffness = 560f,
                                            ),
                                        )
                                    ) togetherWith (
                                    fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick)) +
                                        scaleOut(
                                            targetScale = 1.015f,
                                            animationSpec = motionSpecs.fadeOut(MotionDuration.Quick),
                                        )
                                    )
                            },
                            label = "compact_mini_player_play_pause_icon",
                        ) { playing ->
                            Icon(
                                painter = painterResource(
                                    id = if (playing) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_play,
                                ),
                                contentDescription = if (playing) pauseLabel(LocalAppLanguage.current) else playLabel(LocalAppLanguage.current),
                                tint = contentColor,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockPressFeedback(pressed: State<Boolean>, tint: Color, modifier: Modifier) {
    val specs = rememberMotionSpecs()
    val isPressed = pressed.value
    val opacity = animateFloatAsState(
        targetValue = if (isPressed) 0.08f else 0f,
        animationSpec = if (isPressed) specs.pressDown() else specs.chromeRelease(),
        label = "DockPressFeedback",
    )
    Canvas(modifier) {
        if (opacity.value > 0f) drawRect(tint.copy(alpha = opacity.value))
    }
}

@Composable
private fun NowPlayingBar(
    song: Song,
    artwork: ImageBitmap?,
    isPlaying: Boolean,
    progressState: FloatState,
    visible: Boolean,
    onOpenPlayer: (NowPlayingTransitionSnapshot?) -> Unit,
    onTogglePlayback: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    val songTitle = elovaire.music.droidbeauty.app.ui.i18n.localizedExternalAudioText(song.title, song.id, LocalAppLanguage.current)
    val controlIconTint = MaterialTheme.colorScheme.onSurface
    val resolvedPrimaryTextColor = controlIconTint
    val resolvedSecondaryTextColor = controlIconTint.copy(alpha = 0.84f)
    val compactControlBackground = controlIconTint.copy(alpha = 0.04f)
    val interactionSource = rememberElovaireInteractionSource()
    val dragLimit = with(LocalDensity.current) { 12.dp.toPx() }
    var dragOffsetX by remember(song.id) { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var settle by remember { mutableStateOf<Job?>(null) }
    val reduceMotion = LocalMotionRuntime.current.reduceMotion
    LaunchedEffect(song.id, reduceMotion) {
        settle?.cancel()
        dragOffsetX = 0f
    }
    val dockPressed = remember { mutableStateOf(false) }
    var barBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var artworkBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    fun openPlayer(pull: CompactBarPull?) {
        val snapshot = dockSnapshot(song.id, barBounds, artworkBounds, pull)
        if (snapshot != null || pull == null) onOpenPlayer(snapshot)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ElovaireRadii.card))
            .onGloballyPositioned { barBounds = it.boundsInRoot() },
    ) {
        DockPressFeedback(dockPressed, controlIconTint, Modifier.matchParentSize())
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(end = 66.dp)
                .semantics { if (visible) contentDescription = songTitle }
                .compactBarGestures(
                    enabled = visible,
                    actions = CompactBarGestureActions(
                        onTap = { openPlayer(null) },
                        onPullUp = ::openPlayer,
                        onSwipePrevious = onSkipPrevious,
                        onSwipeNext = onSkipNext,
                        onPressChanged = { dockPressed.value = it },
                        onDragStarted = {
                            settle?.cancel()
                        },
                        onDragDelta = { delta ->
                            dragOffsetX = (dragOffsetX + delta).coerceIn(-dragLimit, dragLimit)
                        },
                        onGestureFinished = { velocity ->
                            if (reduceMotion || dragOffsetX == 0f) {
                                dragOffsetX = 0f
                            } else {
                                val start = dragOffsetX
                                val limit = kotlin.math.abs(start) * 16f
                                settle = scope.launch {
                                    animate(
                                        initialValue = start,
                                        targetValue = 0f,
                                        initialVelocity = velocity.coerceIn(-limit, limit),
                                        animationSpec = motionSpecs.spring(stiffness = 380f),
                                    ) { value, _ -> dragOffsetX = value }
                                }
                            }
                        },
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { translationX = dragOffsetX },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .onGloballyPositioned { artworkBounds = it.boundsInRoot() }
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(ElovaireRadii.artworkSmall),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = PlayerArtworkFrame(song.id, artwork),
                        contentKey = { it.songId },
                        transitionSpec = {
                            (
                                (
                                    fadeIn(
                                        animationSpec = motionSpecs.tween(
                                            durationMillis = 300,
                                            delayMillis = 25,
                                            easing = FastOutSlowInEasing,
                                        ),
                                    ) +
                                        scaleIn(
                                            initialScale = 0.96f,
                                            animationSpec = motionSpecs.tween(
                                                durationMillis = 300,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        )
                                ) togetherWith (
                                    fadeOut(
                                        animationSpec = motionSpecs.tween(
                                            durationMillis = 170,
                                            easing = FastOutSlowInEasing,
                                        ),
                                    ) +
                                        scaleOut(
                                            targetScale = 1.015f,
                                            animationSpec = motionSpecs.tween(
                                                durationMillis = 220,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        )
                                    )
                                ).using(SizeTransform(clip = false))
                        },
                        label = "mini_player_artwork_transition",
                    ) { frame ->
                        val artworkBitmap = frame.bitmap
                        if (artworkBitmap != null) {
                            Box(Modifier.fillMaxSize()) {
                                Image(
                                    bitmap = artworkBitmap,
                                    contentDescription = songTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .align(Alignment.Center)
                                        .clip(RoundedCornerShape(ElovaireRadii.artworkSmall)),
                                )
                            }
                        } else {
                            Icon(
                                painter = painterResource(id = if (song.mediaKind == AudioMediaKind.Audiobook) R.drawable.ic_lucide_book_headphones else R.drawable.ic_lucide_music),
                                contentDescription = songTitle,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                modifier = Modifier.size(SmallArtworkPlaceholderIconSize),
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                ) {
                    Text(
                        text = songTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        color = resolvedPrimaryTextColor,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            animationMode = MarqueeAnimationMode.Immediately,
                            repeatDelayMillis = 2500,
                            initialDelayMillis = 2500,
                            velocity = 24.dp,
                        ),
                    )
                    Text(
                        text = localizedArtistName(song.artist, LocalAppLanguage.current),
                        style = MaterialTheme.typography.bodySmall,
                        color = resolvedSecondaryTextColor,
                        maxLines = 1,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .elovairePressScale(
                        enabled = visible,

                        animationSpec = motionSpecs.chromeRelease(),
                        interactionSource = interactionSource,
                        label = "MiniPlayerPlayButtonScale",
                    )
                    .clip(CircleShape)
                    .background(compactControlBackground)
                    .clickable(
                        enabled = visible,
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onTogglePlayback,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier.matchParentSize(),
                ) {
                    val strokeWidth = 1.5.dp.toPx()
                    val arcInset = strokeWidth / 2f + 3.dp.toPx()
                    val arcStart = -90f
                    val arcSweep = 360f
                    drawArc(
                        color = controlIconTint.copy(alpha = 0.18f),
                        startAngle = arcStart,
                        sweepAngle = arcSweep,
                        useCenter = false,
                        topLeft = Offset(arcInset, arcInset),
                        size = Size(size.width - (arcInset * 2f), size.height - (arcInset * 2f)),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = controlIconTint,
                        startAngle = arcStart,
                        sweepAngle = arcSweep * progressState.floatValue.coerceIn(0f, 1f),
                        useCenter = false,
                        topLeft = Offset(arcInset, arcInset),
                        size = Size(size.width - (arcInset * 2f), size.height - (arcInset * 2f)),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        (
                            fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.ScreenFade)) +
                                scaleIn(
                                    initialScale = 0.98f,
                                    animationSpec = motionSpecs.spring(
                                        dampingRatio = 0.82f,
                                        stiffness = 560f,
                                    ),
                                )
                            ) togetherWith
                            (
                                fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick)) +
                                    scaleOut(
                                        targetScale = 1.015f,
                                        animationSpec = motionSpecs.fadeOut(MotionDuration.Quick),
                                    )
                                )
                    },
                    label = "mini_player_play_pause_icon",
                ) { playing ->
                    Icon(
                        painter = painterResource(
                            id = if (playing) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_play,
                        ),
                        contentDescription = if (playing) pauseLabel(LocalAppLanguage.current) else playLabel(LocalAppLanguage.current),
                        tint = controlIconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
