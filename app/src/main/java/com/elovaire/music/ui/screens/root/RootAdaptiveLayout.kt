package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect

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
