package elovaire.music.droidbeauty.app.ui.interaction

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs

// One pointer stream, shared with the player until it takes over on release.
class CompactBarPull {
    var distancePx by mutableFloatStateOf(0f)
        internal set
    var releaseVelocity by mutableStateOf<Float?>(null)
        private set
    var cancelled = false
        private set

    internal fun finish(velocity: Float?) {
        if (releaseVelocity != null) return
        cancelled = velocity == null
        releaseVelocity = velocity ?: 0f
    }
}

@Immutable
data class CompactBarGestureActions(
    val onTap: () -> Unit,
    val onSwipePrevious: () -> Unit,
    val onSwipeNext: () -> Unit,
    val onDragStarted: () -> Unit = {},
    val onDragDelta: (Float) -> Unit = {},
    val onGestureFinished: (velocityX: Float) -> Unit = {},
    val onPressChanged: (Boolean) -> Unit = {},
    val onPullUp: ((CompactBarPull) -> Unit)? = null,
)

fun Modifier.compactBarGestures(
    enabled: Boolean,
    actions: CompactBarGestureActions,
): Modifier = composed {
    val latestActions by rememberUpdatedState(actions)
    if (!enabled) return@composed this
    semantics {
        onClick {
            latestActions.onTap()
            true
        }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val slop = viewConfiguration.touchSlop
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var dragging = false
            var pull: CompactBarPull? = null
            var releaseVelocity = 0f
            val onPressChanged = latestActions.onPressChanged
            try {
                onPressChanged(true)
                while (true) {
                    val change = awaitSinglePointerChange(down) ?: break
                    val distance = change.position - down.position
                    tracker.addPosition(change.uptimeMillis, change.position)
                    val start = dragAxis(dragging, pull, distance, slop)
                    if (start == DragAxis.Vertical) {
                        val begin = latestActions.onPullUp ?: break
                        if (distance.y >= 0f) break
                        onPressChanged(false)
                        pull = CompactBarPull()
                        pull.distancePx = -distance.y - slop
                        begin(pull)
                    }
                    if (pull != null) {
                        change.consume()
                        pull.distancePx = (-distance.y - slop).coerceAtLeast(0f)
                        if (change.pressed) continue
                        val maximum = viewConfiguration.maximumFlingVelocity
                        pull.finish((-tracker.calculateVelocity().y).coerceIn(-maximum, maximum))
                        break
                    }
                    if (start == DragAxis.Horizontal) {
                        dragging = true
                        onPressChanged(false)
                        latestActions.onDragStarted()
                        latestActions.onDragDelta(distance.x - kotlin.math.sign(distance.x) * slop)
                    } else if (dragging) {
                        latestActions.onDragDelta(change.positionChange().x)
                    }
                    if (dragging) change.consume()
                    if (change.pressed) continue
                    if (!dragging) {
                        change.consume()
                        latestActions.onTap()
                    } else {
                        val maximum = viewConfiguration.maximumFlingVelocity
                        releaseVelocity = tracker.calculateVelocity().x.coerceIn(-maximum, maximum)
                        latestActions.dispatchSwipe(distance.x, releaseVelocity, slop, viewConfiguration.minimumFlingVelocity)
                    }
                    break
                }
            } finally {
                when {
                    pull != null -> pull.finish(null)
                    dragging -> latestActions.onGestureFinished(releaseVelocity)
                    else -> onPressChanged(false)
                }
            }
        }
    }
}

private fun compactSwipeDirection(distance: Float, velocity: Float, slop: Float, minimumFlingVelocity: Float): Float {
    val fling = abs(velocity) >= minimumFlingVelocity
    return when {
        fling && velocity * distance < 0f -> 0f
        abs(distance) >= 3f * slop -> distance
        fling && abs(distance) >= 2f * slop -> velocity
        else -> 0f
    }
}

private enum class DragAxis { Horizontal, Vertical }

private fun dragAxis(dragging: Boolean, pull: CompactBarPull?, distance: Offset, slop: Float): DragAxis? = when {
    dragging || pull != null -> null
    distance.getDistance() <= slop -> null
    abs(distance.y) >= abs(distance.x) -> DragAxis.Vertical
    else -> DragAxis.Horizontal
}

private fun CompactBarGestureActions.dispatchSwipe(distance: Float, velocity: Float, slop: Float, minimum: Float) {
    val direction = compactSwipeDirection(distance, velocity, slop, minimum)
    if (direction > 0f) onSwipePrevious()
    if (direction < 0f) onSwipeNext()
}

private suspend fun AwaitPointerEventScope.awaitSinglePointerChange(down: PointerInputChange): PointerInputChange? =
    awaitPointerEvent().changes.singleOrNull()?.takeIf { it.id == down.id && !it.isConsumed }
