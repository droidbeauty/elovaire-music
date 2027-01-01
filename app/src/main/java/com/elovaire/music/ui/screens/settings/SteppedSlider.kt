package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.theme.InkText
import kotlin.math.roundToInt

@Composable
internal fun SteppedSlider(
    selectedIndex: Int,
    stepCount: Int,
    onSelectedIndexChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val motionSpecs = rememberMotionSpecs()
    val currentOnSelectedIndexChanged by rememberUpdatedState(onSelectedIndexChanged)
    val currentSelectedIndex = rememberUpdatedState(selectedIndex)
    val safeStepCount = stepCount.coerceAtLeast(2)
    val maxIndex = safeStepCount - 1
    val reverseTouch = LocalLayoutDirection.current == LayoutDirection.Rtl
    val safeSelectedIndex = selectedIndex.coerceIn(0, maxIndex)
    val knobSize = 16.dp
    val lineColor = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        InkText.copy(alpha = 0.18f)
    } else {
        Color.White.copy(alpha = 0.2f)
    }
    val knobColor = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        InkText
    } else {
        Color.White
    }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val knobScale = animateFloatAsState(
        targetValue = if (isDragging) 1.12f else 1f,
        animationSpec = motionSpecs.mediaRelease(),
        label = "stepped_slider_knob_scale",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .horizontalGestureSafe(),
    ) {
        val maxWidthPx = constraints.maxWidth.toFloat()
        val fraction = animateFloatAsState(
            targetValue = if (isDragging) dragFraction else safeSelectedIndex / maxIndex.toFloat(),
            animationSpec = if (isDragging) snap() else motionSpecs.mediaRelease(),
            label = "stepped_slider_position",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(maxWidthPx, maxIndex, reverseTouch, enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var lastReportedIndex = currentSelectedIndex.value
                        fun updateFromPointer(xPosition: Float) {
                            val x = if (reverseTouch) maxWidthPx - xPosition else xPosition
                            dragFraction = (x / maxWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val targetIndex = (dragFraction * maxIndex).roundToInt()
                            if (targetIndex != lastReportedIndex) {
                                lastReportedIndex = targetIndex
                                currentOnSelectedIndexChanged(targetIndex)
                            }
                        }
                        updateFromPointer(down.position.x)
                        isDragging = true
                        try {
                            drag(down.id) { change ->
                                change.consume()
                                updateFromPointer(change.position.x)
                            }
                        } finally {
                            isDragging = false
                        }
                    }
                }
                .drawWithCache {
                    val centerY = size.height / 2f
                    val lineHeight = 2.dp.toPx()
                    val width = lineHeight
                    val height = 8.dp.toPx()
                    val shape = Path().apply {
                        addRoundRect(RoundRect(0f, centerY - lineHeight / 2f, size.width,
                            centerY + lineHeight / 2f, CornerRadius(lineHeight / 2f)))
                    }
                    repeat(safeStepCount) { index ->
                        val margin = (width / 2f).coerceAtMost(size.width / 2f)
                        val x = (size.width * index / maxIndex).coerceIn(margin, size.width - margin)
                        shape.addRoundRect(RoundRect(x - width / 2f, centerY - height / 2f,
                            x + width / 2f, centerY + height / 2f, CornerRadius(width / 2f)))
                    }
                    onDrawBehind {
                        drawPath(shape, lineColor)
                        val radius = (knobSize.toPx() / 2f * knobScale.value).coerceIn(0f, size.width / 2f)
                        val position = size.width * fraction.value
                        val x = if (reverseTouch) size.width - position else position
                        drawCircle(knobColor, radius, Offset(x.coerceIn(radius, size.width - radius), centerY))
                    }
                },
        )
    }
}
