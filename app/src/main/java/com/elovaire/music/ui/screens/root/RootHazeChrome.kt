package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.material3.MaterialTheme
import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.InkText
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.sample

private const val SCROLL_POSITION_CACHE_SAMPLE_INTERVAL_MS = 100L

internal val LocalChromeHazeState = compositionLocalOf<HazeState?> { null }
internal val LocalPlayerHazeState = compositionLocalOf<HazeState?> { null }
internal val LocalUseSharedTopBarBackdrop = compositionLocalOf { false }

internal fun shouldApplyDynamicBackdropHaze(
    sdkInt: Int,
    flatOverlay: Boolean,
    hazeStateAvailable: Boolean,
): Boolean = sdkInt >= Build.VERSION_CODES.S && !flatOverlay && hazeStateAvailable

@Composable
internal fun statusBarInsetDp(): Dp {
    val density = LocalDensity.current
    return with(density) { WindowInsets.statusBars.getTop(this).toDp() }
}

@Composable
internal fun navigationBarInsetDp(): Dp {
    val density = LocalDensity.current
    return with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
}

@Composable
internal fun buttonNavigationScrollBoost(): Dp {
    val navigationInset = navigationBarInsetDp()
    return if (navigationInset >= 28.dp) {
        (navigationInset - 16.dp).coerceAtLeast(0.dp)
    } else {
        0.dp
    }
}

@Composable
internal fun screenContainerSizePx(): IntSize = LocalWindowInfo.current.containerSize

@Composable
internal fun topBarOccupiedHeight(): Dp = statusBarInsetDp() + ElovaireSpacing.topBarContentHeight

@Composable
internal fun detailTopBarOccupiedHeight(): Dp = statusBarInsetDp() + ElovaireSpacing.detailTopBarContentHeight

@Composable
internal fun sharedTopBarOccupiedHeight(): Dp =
    statusBarInsetDp() + maxOf(ElovaireSpacing.topBarContentHeight, ElovaireSpacing.detailTopBarContentHeight)

@Composable
internal fun bottomNavigationOccupiedHeight(): Dp =
    navigationBarInsetDp() + ElovaireSpacing.bottomNavigationBodyHeight

@Composable
internal fun blurSurfaceBorderColor(): Color {
    return if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
        Color.White.copy(alpha = 0.085f)
    } else {
        InkText.copy(alpha = 0.08f)
    }
}

@Composable
internal fun Modifier.horizontalGestureSafe(): Modifier = this.systemGestureExclusion()

@Composable
internal fun rememberElovaireLazyListState(
    screen: String,
    vararg inputs: Any?,
    resetAtStart: Boolean = false,
): LazyListState {
    val cacheKey = remember(screen, *inputs) { scrollPositionKey(screen, *inputs) }
    val resetProcessKey = if (resetAtStart) android.os.Process.myPid() else 0
    return key(cacheKey, resetProcessKey) {
        val initial = remember { if (resetAtStart) null else lazyListPositionCache[cacheKey] }
        val state = rememberLazyListState(initial?.first ?: 0, initial?.second ?: 0)
        TrackScrollPosition(lazyListPositionCache, cacheKey) {
            state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        }
        state
    }
}

@Composable
internal fun rememberElovaireLazyGridState(screen: String, vararg inputs: Any?): LazyGridState {
    val cacheKey = remember(screen, *inputs) { scrollPositionKey(screen, *inputs) }
    return key(cacheKey) {
        val initial = remember { lazyGridPositionCache[cacheKey] }
        val state = rememberLazyGridState(initial?.first ?: 0, initial?.second ?: 0)
        TrackScrollPosition(lazyGridPositionCache, cacheKey) {
            state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        }
        state
    }
}

// Saveable state owns recreation. The bounded cache seeds new entries, including overlapping routes.
@OptIn(FlowPreview::class)
@Composable
private fun TrackScrollPosition(
    cache: BoundedStateCache<Pair<Int, Int>>,
    cacheKey: String,
    position: () -> Pair<Int, Int>,
) {
    LaunchedEffect(cacheKey, position) {
        snapshotFlow(position).sample(SCROLL_POSITION_CACHE_SAMPLE_INTERVAL_MS).collect { cache[cacheKey] = it }
    }
    DisposableEffect(cacheKey, position) {
        onDispose { cache[cacheKey] = position() }
    }
}

@Composable
internal fun FrostedSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    visible: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    var displacement by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    // Keep a committed drag at its release point while the outer card exits.
    // If the owner declines dismissal or reverses it, return to rest instead.
    val motion = rememberMotionSpecs()
    val settled = animateFloatAsState(
        targetValue = if (dragging || (!visible && displacement >= threshold)) displacement else 0f,
        animationSpec = if (dragging) androidx.compose.animation.core.snap() else motion.mediaRelease(),
        label = "sheet_return",
    )
    DynamicBackdropSurface(
        modifier = modifier.graphicsLayer { translationY = if (dragging) displacement else settled.value },
        shape = RoundedCornerShape(topStart = ElovaireRadii.dialog, topEnd = ElovaireRadii.dialog),
        hazeState = hazeState,
    ) {
        content()
        // Only the grip owns this gesture. Lists and text selection keep their own drags.
        Box(
            modifier = Modifier.align(Alignment.TopCenter)
                .size(width = 112.dp, height = 24.dp)
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        displacement = (displacement + delta).coerceIn(0f, threshold * 2f)
                    },
                    onDragStarted = { displacement = settled.value; dragging = true },
                    onDragStopped = {
                        if (displacement >= threshold) onDismiss()
                        dragging = false
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(34.dp, 3.dp).background(
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.48f),
                RoundedCornerShape(ElovaireRadii.pill),
            ))
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun DynamicBackdropSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    overlayAlpha: Float = FrostOpacity,
    flatOverlay: Boolean = false,
    backdropAlreadyBlurred: Boolean = false,
    borderColor: Color? = null,
    showTopEdgeLine: Boolean = false,
    showBottomEdgeLine: Boolean = false,
    hazeState: HazeState? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val effectiveHazeState = hazeState ?: LocalPlayerHazeState.current ?: LocalChromeHazeState.current
    val baseColor = MaterialTheme.colorScheme.background
    val overlayColor = if (showTopEdgeLine || showBottomEdgeLine) baseColor else MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier.clip(shape),
    ) {
        if (effectiveHazeState != null && shouldApplyDynamicBackdropHaze(
                sdkInt = Build.VERSION.SDK_INT,
                flatOverlay = flatOverlay,
                hazeStateAvailable = true,
            )
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .hazeBlur(
                        input = HazeInput.Sources(effectiveHazeState),
                        style = HazeBlurStyle {
                            blurRadius(26.dp)
                            backgroundColor(baseColor)
                            noiseFactor(0f)
                        },
                        performanceMode = HazePerformanceMode.Balanced,
                    ),
            )
        } else if (!backdropAlreadyBlurred && overlayAlpha > 0f) {
            // Without a source, never expose sharp scrolling text behind the foreground.
            Box(Modifier.matchParentSize().background(baseColor))
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(overlayColor.copy(alpha = overlayAlpha)),
        )
        if (borderColor != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(Dp.Hairline, borderColor, shape),
            )
        }
        if (showTopEdgeLine) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(with(LocalDensity.current) { 1.toDp() })
                    .background(blurSurfaceBorderColor()),
            )
        }
        if (showBottomEdgeLine) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(with(LocalDensity.current) { 1.toDp() })
                    .background(blurSurfaceBorderColor()),
            )
        }
        content()
    }
}

@Composable
internal fun ProgressiveChromeBackdrop(
    darkTheme: Boolean,
    edge: ProgressiveChromeEdge,
    modifier: Modifier = Modifier,
    overlayAlpha: Float? = null,
    flatOverlay: Boolean = false,
    showEdgeLine: Boolean = true,
    hazeState: HazeState? = null,
) {
    DynamicBackdropSurface(
        modifier = modifier,
        flatOverlay = flatOverlay,
        overlayAlpha = overlayAlpha ?: FrostOpacity,
        showTopEdgeLine = edge == ProgressiveChromeEdge.Bottom && showEdgeLine,
        showBottomEdgeLine = edge == ProgressiveChromeEdge.Top && showEdgeLine,
        hazeState = hazeState,
    )
}

@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun ChromeHazeLayer(
    darkTheme: Boolean,
    edge: ProgressiveChromeEdge,
    modifier: Modifier = Modifier,
    overlayAlpha: Float? = null,
    flatOverlay: Boolean = false,
    showEdgeLine: Boolean = true,
    hazeState: HazeState? = null,
) {
    ProgressiveChromeBackdrop(
        darkTheme = darkTheme,
        edge = edge,
        overlayAlpha = overlayAlpha,
        flatOverlay = flatOverlay,
        showEdgeLine = showEdgeLine,
        modifier = modifier,
        hazeState = hazeState,
    )
}

@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun FrostedTopBarBackground(
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    edge: ProgressiveChromeEdge = ProgressiveChromeEdge.Top,
    overlayAlpha: Float? = null,
    flatOverlay: Boolean = false,
    showEdgeLine: Boolean = true,
    hazeState: HazeState? = null,
) {
    ChromeHazeLayer(
        darkTheme = darkTheme,
        edge = edge,
        overlayAlpha = overlayAlpha,
        flatOverlay = flatOverlay,
        showEdgeLine = showEdgeLine,
        modifier = modifier,
        hazeState = hazeState,
    )
}
