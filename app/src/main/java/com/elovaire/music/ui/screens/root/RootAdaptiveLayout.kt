package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import kotlin.math.roundToInt

internal enum class RootWindowWidthClass {
    Compact,
    Medium,
    Expanded,
    Large,
    ExtraLarge,
}

internal enum class RootWindowHeightClass {
    Compact,
    Medium,
    Expanded,
}

internal data class RootWindowSizeClass(
    val width: RootWindowWidthClass,
    val height: RootWindowHeightClass,
    val isLandscape: Boolean = false,
)

internal val LocalRootWindowSizeClass = compositionLocalOf {
    RootWindowSizeClass(RootWindowWidthClass.Compact, RootWindowHeightClass.Expanded)
}

internal data class FoldSafePopupPlacement(
    val containerModifier: Modifier,
    val cardModifier: Modifier,
    val ready: Boolean,
)

@Composable
internal fun rememberFoldSafePopupPlacement(maxWidth: Dp): FoldSafePopupPlacement {
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val density = LocalDensity.current
    val hinges = LocalRootWindowHinges.current
    val book = hinges?.book?.takeIf { hinges.bookSeparating }
    val tabletop = hinges?.tabletop
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val safeHorizontal = horizontalPopupPane(bounds, book, isRtl, density)
    val safeVertical = verticalPopupPane(bounds, tabletop, density)
    val horizontalOffset = safeHorizontal?.let { pane ->
        bounds?.let { ((pane.first + pane.second) / 2f - it.center.x).roundToInt() }
    } ?: 0
    val verticalOffset = safeVertical?.let { pane ->
        bounds?.let { (pane.second - it.bottom).roundToInt() }
    } ?: 0
    val widthModifier = safeHorizontal?.let { pane ->
        val widthPx = (pane.second - pane.first - with(density) { 2.dp.toPx() }).coerceAtLeast(0f)
        Modifier.width(with(density) { minOf(widthPx, maxWidth.toPx()).toDp() })
    } ?: Modifier.widthIn(max = maxWidth).fillMaxWidth()
    val heightModifier = safeVertical?.let { pane ->
        Modifier.heightIn(max = with(density) { (pane.second - pane.first - 2.dp.toPx()).coerceAtLeast(0f).toDp() })
    } ?: Modifier
    return FoldSafePopupPlacement(
        containerModifier = Modifier.onGloballyPositioned { bounds = it.boundsInWindow() },
        cardModifier = Modifier.absoluteOffset { IntOffset(horizontalOffset, verticalOffset) }
            .then(widthModifier).then(heightModifier),
        ready = (book == null && tabletop == null) || bounds != null,
    )
}

private fun horizontalPopupPane(bounds: Rect?, book: Rect?, isRtl: Boolean, density: Density): Pair<Float, Float>? {
    return book?.let { fold ->
        bounds?.takeIf { fold.top < it.bottom && fold.bottom > it.top && fold.left > it.left && fold.right < it.right }
            ?.let { area ->
                val left = area.left to fold.left
                val right = fold.right to area.right
                val preferred = if (isRtl) right else left
                val other = if (isRtl) left else right
                if (preferred.second - preferred.first >= with(density) { 300.dp.toPx() } ||
                    preferred.second - preferred.first >= other.second - other.first
                ) preferred else other
            }
    }
}

private fun verticalPopupPane(bounds: Rect?, tabletop: Rect?, density: Density): Pair<Float, Float>? {
    return tabletop?.let { fold ->
        bounds?.takeIf { fold.left < it.right && fold.right > it.left && fold.top > it.top && fold.bottom < it.bottom }
            ?.let { area ->
                val top = area.top to fold.top
                val bottom = fold.bottom to area.bottom
                if (bottom.second - bottom.first >= with(density) { 200.dp.toPx() } ||
                    bottom.second - bottom.first >= top.second - top.first
                ) bottom else top
            }
    }
}

internal fun narrowSeparatingFoldPane(
    bounds: Rect?,
    hinge: Rect?,
    separating: Boolean,
    minimumPaneWidthPx: Float,
    isRtl: Boolean,
): Pair<Float, Float>? {
    if (!separating || bounds == null || hinge == null) return null
    if (hinge.top >= bounds.bottom || hinge.bottom <= bounds.top) return null
    if (hinge.left <= bounds.left || hinge.right >= bounds.right) return null
    val leftWidth = hinge.left - bounds.left
    val rightWidth = bounds.right - hinge.right
    if (leftWidth >= minimumPaneWidthPx && rightWidth >= minimumPaneWidthPx) return null
    return if (leftWidth > rightWidth || (leftWidth == rightWidth && !isRtl)) {
        0f to leftWidth
    } else {
        (hinge.right - bounds.left) to rightWidth
    }
}

internal fun rootWindowSizeClass(width: Dp, height: Dp): RootWindowSizeClass = RootWindowSizeClass(
    width = when {
        width < 600.dp -> RootWindowWidthClass.Compact
        width < 840.dp -> RootWindowWidthClass.Medium
        width < 1200.dp -> RootWindowWidthClass.Expanded
        width < 1600.dp -> RootWindowWidthClass.Large
        else -> RootWindowWidthClass.ExtraLarge
    },
    height = when {
        height < 480.dp -> RootWindowHeightClass.Compact
        height < 900.dp -> RootWindowHeightClass.Medium
        else -> RootWindowHeightClass.Expanded
    },
    isLandscape = width > height * 1.15f,
)

internal fun rootContentPaneSizeClass(contentWidth: Dp, windowHeight: Dp): RootWindowSizeClass =
    rootWindowSizeClass(contentWidth.coerceAtLeast(0.dp), windowHeight.coerceAtLeast(0.dp))

internal fun useNavigationRail(
    navigationVisible: Boolean,
    windowWidth: Dp,
    sizeClass: RootWindowSizeClass,
): Boolean = navigationVisible && (
    sizeClass.width >= RootWindowWidthClass.Medium ||
        (sizeClass.height == RootWindowHeightClass.Compact &&
            sizeClass.isLandscape && windowWidth >= 480.dp)
    )

internal fun adaptiveGridColumnCount(
    phoneColumns: Int,
    widthClass: RootWindowWidthClass,
): Int = phoneColumns + when (widthClass) {
    RootWindowWidthClass.Compact -> 0
    RootWindowWidthClass.Medium -> 1
    RootWindowWidthClass.Expanded -> 2
    RootWindowWidthClass.Large -> 3
    RootWindowWidthClass.ExtraLarge -> 4
}
