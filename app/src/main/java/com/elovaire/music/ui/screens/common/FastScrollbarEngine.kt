package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Immutable
import kotlin.math.max

@Immutable
internal data class ScrollbarLayout(
    val trackLengthPx: Float,
    val thumbLengthPx: Float,
    val thumbOffsetPx: Float,
    val scrollFraction: Float,
    val viewportFraction: Float,
) {
    val thumbTravelPx: Float
        get() = (trackLengthPx - thumbLengthPx).coerceAtLeast(0f)
}

internal fun scrollbarLayout(
    trackLengthPx: Float,
    minThumbPx: Float,
    scrollFraction: Float,
    viewportFraction: Float,
): ScrollbarLayout {
    val track = trackLengthPx.coerceAtLeast(0f)
    val thumb = max(minThumbPx.coerceAtLeast(0f), track * viewportFraction.coerceIn(0f, 1f))
        .coerceAtMost(track)
    val fraction = scrollFraction.coerceIn(0f, 1f)
    return ScrollbarLayout(
        trackLengthPx = track,
        thumbLengthPx = thumb,
        thumbOffsetPx = fraction * (track - thumb).coerceAtLeast(0f),
        scrollFraction = fraction,
        viewportFraction = viewportFraction.coerceIn(0f, 1f),
    )
}

internal fun scrollbarFractionForPointer(
    pointerYPx: Float,
    layout: ScrollbarLayout,
    grabOffsetPx: Float = layout.thumbLengthPx / 2f,
): Float {
    if (layout.thumbTravelPx <= 0f) return 0f
    return ((pointerYPx - grabOffsetPx) / layout.thumbTravelPx).coerceIn(0f, 1f)
}

internal data class EstimatedItemPosition(
    val index: Int,
    val offsetPx: Int,
)

internal class LazyItemSizeEstimator {
    private var itemCount = 0
    private var spacingPx = 0
    private var sizes = IntArray(0)
    private var keyHashes = IntArray(0)
    private var firstMeasured = Int.MAX_VALUE
    private var lastMeasured = -1
    private var sizeTree = LongArray(1)
    private var countTree = IntArray(1)
    private var measuredSizeTotal = 0L
    private var measuredCount = 0

    fun prepare(totalItems: Int, itemSpacingPx: Int) {
        val count = totalItems.coerceAtLeast(0)
        if (count != itemCount) reset(count)
        spacingPx = itemSpacingPx.coerceAtLeast(0)
    }

    fun record(index: Int, sizePx: Int, key: Any? = null) {
        if (index !in 0 until itemCount || sizePx <= 0) return
        val keyHash = key?.hashCode() ?: 0
        if (sizes[index] != 0 && key != null && keyHashes[index] != keyHash) {
            reset(itemCount)
        }
        val oldSize = sizes[index]
        if (oldSize == sizePx) return
        if (oldSize == 0) {
            firstMeasured = minOf(firstMeasured, index)
            lastMeasured = maxOf(lastMeasured, index)
            keyHashes[index] = keyHash
            measuredCount++
        }
        sizes[index] = sizePx
        val delta = (sizePx - oldSize).toLong()
        measuredSizeTotal += delta
        var position = index + 1
        while (position < sizeTree.size) {
            sizeTree[position] += delta
            if (oldSize == 0) countTree[position]++
            position += position and -position
        }
    }

    fun estimatedPrefixPx(index: Int): Float {
        val boundedIndex = index.coerceIn(0, itemCount)
        val knownCount = sum(countTree, boundedIndex)
        val knownSize = sum(sizeTree, boundedIndex)
        val unknownCount = boundedIndex - knownCount
        return knownSize + unknownCount * averageSizePx() + boundedIndex * spacingPx
    }

    fun estimatedTotalPx(): Float {
        if (itemCount == 0) return 0f
        val unknownCount = itemCount - measuredCount
        return measuredSizeTotal + unknownCount * averageSizePx() + itemCount * spacingPx - spacingPx
    }

    fun positionForOffset(offsetPx: Float): EstimatedItemPosition {
        if (itemCount == 0) return EstimatedItemPosition(0, 0)
        val target = offsetPx.coerceAtLeast(0f)
        var low = 0
        var high = itemCount
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (estimatedPrefixPx(middle) <= target) low = middle else high = middle - 1
        }
        val index = low.coerceAtMost(itemCount - 1)
        return EstimatedItemPosition(
            index = index,
            offsetPx = (target - estimatedPrefixPx(index)).toInt().coerceAtLeast(0),
        )
    }

    private fun averageSizePx(): Float {
        return if (measuredCount == 0) 1f else measuredSizeTotal.toFloat() / measuredCount
    }

    private fun reset(count: Int) {
        val capacity = sizes.size
        if (count > capacity || count < capacity - capacity / 2) {
            val nextCapacity = if (count > capacity) maxOf(count, capacity + capacity / 4) else count
            sizes = IntArray(nextCapacity)
            keyHashes = IntArray(nextCapacity)
            sizeTree = LongArray(nextCapacity + 1)
            countTree = IntArray(nextCapacity + 1)
        } else if (measuredCount > 0) {
            clearMeasuredRange()
        }
        itemCount = count
        firstMeasured = Int.MAX_VALUE
        lastMeasured = -1
        measuredSizeTotal = 0L
        measuredCount = 0
    }

    private fun clearMeasuredRange() {
        sizes.fill(0, firstMeasured, lastMeasured + 1)
        sizeTree.fill(0L, firstMeasured + 1, lastMeasured + 1)
        countTree.fill(0, firstMeasured + 1, lastMeasured + 1)
        var ancestor = lastMeasured + 1
        while (ancestor < sizeTree.size) {
            sizeTree[ancestor] = 0L
            countTree[ancestor] = 0
            ancestor += ancestor and -ancestor
        }
    }

    private fun sum(tree: LongArray, endExclusive: Int): Long {
        var position = endExclusive
        var result = 0L
        while (position > 0) {
            result += tree[position]
            position -= position and -position
        }
        return result
    }

    private fun sum(tree: IntArray, endExclusive: Int): Int {
        var position = endExclusive
        var result = 0
        while (position > 0) {
            result += tree[position]
            position -= position and -position
        }
        return result
    }
}
