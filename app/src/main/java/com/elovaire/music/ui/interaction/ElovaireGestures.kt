package elovaire.music.droidbeauty.app.ui.interaction

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs

@Immutable
data class CompactBarGestureActions(
    val onTap: () -> Unit,
    val onSwipePrevious: () -> Unit,
    val onSwipeNext: () -> Unit,
    val onDragStarted: () -> Unit = {},
    val onDragDelta: (Float) -> Unit = {},
    val onGestureFinished: (velocityX: Float) -> Unit = {},
    val onPressChanged: (Boolean) -> Unit = {},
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
            var releaseVelocity = 0f
            val onPressChanged = latestActions.onPressChanged
            try {
                onPressChanged(true)
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val distance = change.position - down.position
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!dragging && distance.getDistance() > slop) {
                        if (abs(distance.y) >= abs(distance.x)) break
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
                        val direction = compactSwipeDirection(
                            distance.x, releaseVelocity, slop, viewConfiguration.minimumFlingVelocity,
                        )
                        if (direction > 0f) latestActions.onSwipePrevious()
                        if (direction < 0f) latestActions.onSwipeNext()
                    }
                    break
                }
            } finally {
                if (dragging) latestActions.onGestureFinished(releaseVelocity) else onPressChanged(false)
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
