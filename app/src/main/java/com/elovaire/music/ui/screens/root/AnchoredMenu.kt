package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.math.ceil
import kotlin.math.floor

// PopupPositionProvider learns the anchor only after measurement. Bound the menu to
// fit either usable region; when one is too small, use the larger one exclusively.
internal class AnchoredMenu(
    first: IntRect,
    second: IntRect?,
    minimum: IntSize,
    private val margin: Int,
    private val gap: Int,
    maxWidth: Int,
) : PopupPositionProvider {
    private val regions = listOfNotNull(first, second).let { candidates ->
        candidates.filter { it.width >= minimum.width && it.height >= minimum.height }
            .ifEmpty { listOf(candidates.maxBy { it.width.toLong() * it.height }) }
    }
    val widthPx = minOf(maxWidth, regions.minOf { it.width } - 2 * margin).coerceAtLeast(1)
    val heightPx = regions.minOf { it.height }.coerceAtLeast(1)

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val area = regions.firstOrNull { it.contains(anchorBounds.center) } ?: regions.first()
        val width = popupContentSize.width
        val height = popupContentSize.height
        val rtl = layoutDirection == LayoutDirection.Rtl
        val x = when {
            margin == 0 -> if (rtl) anchorBounds.left else anchorBounds.right - width
            width + 2 * margin >= area.width -> area.left + margin
            rtl -> anchorBounds.right - width
            else -> anchorBounds.left
        }
        val y = when {
            gap == 0 -> anchorBounds.top
            anchorBounds.bottom + gap + height <= area.bottom -> anchorBounds.bottom + gap
            else -> anchorBounds.top - gap - height
        }
        return IntOffset(
            x.coerceIn(area.left, (minOf(area.right, windowSize.width) - width).coerceAtLeast(area.left)),
            y.coerceIn(area.top, (minOf(area.bottom, windowSize.height) - height).coerceAtLeast(area.top)),
        )
    }
}

@Composable
internal fun rememberAnchoredMenu(sort: Boolean): AnchoredMenu {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val size = LocalWindowInfo.current.containerSize
    val bars = WindowInsets.safeDrawing
    val frame = IntRect(
        bars.getLeft(density, direction), bars.getTop(density),
        size.width - bars.getRight(density, direction), size.height - bars.getBottom(density),
    )
    val folds = LocalRootWindowHinges.current
    val book = folds?.book?.takeIf { folds.bookSeparating }
    val table = folds?.tabletop
    return remember(frame, book, table, density, sort) {
        val (first, second) = when {
            book != null && book.left > frame.left && book.right < frame.right ->
                frame.copy(right = floor(book.left).toInt()) to frame.copy(left = ceil(book.right).toInt())
            table != null && table.top > frame.top && table.bottom < frame.bottom ->
                frame.copy(bottom = floor(table.top).toInt()) to frame.copy(top = ceil(table.bottom).toInt())
            else -> frame to null
        }
        with(density) {
            AnchoredMenu(first, second, IntSize(240.dp.roundToPx(), 144.dp.roundToPx()),
                if (sort) 20.dp.roundToPx() else 0, if (sort) 10.dp.roundToPx() else 0, 560.dp.roundToPx())
        }
    }
}
