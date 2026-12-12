package elovaire.music.droidbeauty.app.ui.interaction

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import elovaire.music.droidbeauty.app.ui.motion.MotionScale
import elovaire.music.droidbeauty.app.ui.motion.elovairePressScaleMotion
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs

enum class ElovaireInteractionRole {
    ChromeAction,
    CompactAction,
    MediaAction,
    PrimaryAction,
    SelectionAction,
    ToggleAction,
    DestructiveAction,
}

@Immutable
data class ElovaireInteractionSpecs(
    val chromePressScale: Float = MotionScale.ChromePressed,
    val compactPressScale: Float = MotionScale.CompactPressed,
    val mediaPressScale: Float = MotionScale.MediaPressed,
    val primaryPressScale: Float = MotionScale.PrimaryPressed,
    val selectionPressScale: Float = MotionScale.SelectionPressed,
    val togglePressScale: Float = MotionScale.TogglePressed,
    val destructivePressScale: Float = MotionScale.DestructivePressed,
) {
    fun pressedScale(role: ElovaireInteractionRole): Float = when (role) {
        ElovaireInteractionRole.ChromeAction -> chromePressScale
        ElovaireInteractionRole.CompactAction -> compactPressScale
        ElovaireInteractionRole.MediaAction -> mediaPressScale
        ElovaireInteractionRole.PrimaryAction -> primaryPressScale
        ElovaireInteractionRole.SelectionAction -> selectionPressScale
        ElovaireInteractionRole.ToggleAction -> togglePressScale
        ElovaireInteractionRole.DestructiveAction -> destructivePressScale
    }
}

object ElovaireInteraction {
    val specs = ElovaireInteractionSpecs()
}

@Composable
fun Modifier.elovaireClickable(
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier {
    val source = interactionSource ?: rememberElovaireInteractionSource()
    return elovairePressScale(
        enabled = enabled,
        pressedScale = MotionScale.SelectionPressed,
        interactionSource = source,
    ).inputFeedback(source, enabled).clickable(
        enabled = enabled,
        interactionSource = source,
        indication = null,
        onClickLabel = onClickLabel,
        role = role,
        onClick = onClick,
    )
}

@Composable
fun Modifier.elovaireCombinedClickable(
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val source = interactionSource ?: rememberElovaireInteractionSource()
    return elovairePressScale(
        enabled = enabled,
        pressedScale = MotionScale.SelectionPressed,
        interactionSource = source,
    ).inputFeedback(source, enabled).combinedClickable(
        enabled = enabled,
        interactionSource = source,
        indication = null,
        onClickLabel = onClickLabel,
        role = role,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

// Consume only a secondary press, before the row or nested primary actions can start.
@Composable
internal fun Modifier.mediaContextClick(enabled: Boolean = true, onOpen: () -> Unit): Modifier {
    if (!enabled) return this
    val open by rememberUpdatedState(onOpen)
    return onKeyEvent { event ->
        val key = event.nativeKeyEvent
        val context = key.keyCode == android.view.KeyEvent.KEYCODE_MENU ||
            (key.keyCode == android.view.KeyEvent.KEYCODE_F10 && key.isShiftPressed)
        if (context && key.action == android.view.KeyEvent.ACTION_DOWN && key.repeatCount == 0) open()
        context
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed &&
                    !event.buttons.isPrimaryPressed && event.changes.none { it.isConsumed }
                ) {
                    event.changes.forEach { it.consume() }
                    open()
                }
            }
        }
    }
}

// Keep keyboard and mouse feedback inside the existing clip and out of layout.
@Composable
private fun Modifier.inputFeedback(source: MutableInteractionSource, enabled: Boolean): Modifier {
    if (!enabled) return this
    val focused = source.collectIsFocusedAsState()
    val hovered = source.collectIsHoveredAsState()
    val ink = MaterialTheme.colorScheme.onSurface
    return drawWithContent {
        drawContent()
        if (!focused.value && !hovered.value) return@drawWithContent
        val radius = CornerRadius(minOf(size.minDimension / 2f, 10.dp.toPx()))
        if (hovered.value) drawRoundRect(ink.copy(alpha = 0.09f), cornerRadius = radius)
        val stroke = 2.dp.toPx()
        if (focused.value && size.minDimension > stroke) {
            drawRoundRect(
                color = ink, topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = radius, style = Stroke(stroke),
            )
        }
    }
}

internal fun pillActionTargetScale(
    pressed: Boolean,
    confirmation: Boolean,
    pressedScale: Float,
    confirmationScale: Float,
): Float = when {
    pressed -> pressedScale
    confirmation -> confirmationScale
    else -> 1f
}

/** Shared press/release response for discrete pill and circular actions. */
fun Modifier.elovaireActionBump(
    enabled: Boolean = true,
    pressedScale: Float = ElovaireInteraction.specs.pressedScale(
        ElovaireInteractionRole.CompactAction,
    ),
    interactionSource: MutableInteractionSource? = null,
    label: String = "elovaireActionBump",
): Modifier = if (!enabled) this else elovairePillActionMotion(
        pressedScale = pressedScale,
        interactionSource = interactionSource,
        label = label,
    )

/**
 * Canonical tactile response for interactive capsules and compact discrete actions.
 * The transform is draw-only, so the visual response never changes the hit target or layout.
 */
fun Modifier.elovairePillActionMotion(
    enabled: Boolean = true,
    pressedScale: Float = ElovaireInteraction.specs.pressedScale(
        ElovaireInteractionRole.CompactAction,
    ),
    confirmation: Boolean = false,
    confirmationScale: Float = 1.035f,
    interactionSource: MutableInteractionSource? = null,
    label: String = "elovairePillActionMotion",
): Modifier = composed {
    if (!enabled) return@composed this
    val motionSpecs = rememberMotionSpecs()
    val resolvedInteractionSource = interactionSource ?: rememberElovaireInteractionSource()
    val pressed by resolvedInteractionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = pillActionTargetScale(
            pressed = pressed,
            confirmation = confirmation,
            pressedScale = pressedScale,
            confirmationScale = confirmationScale,
        ),
        animationSpec = if (pressed) motionSpecs.pressDown() else motionSpecs.mediaRelease(),
        label = label,
    )
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

@Composable
fun rememberElovaireInteractionSource(): MutableInteractionSource {
    return remember { MutableInteractionSource() }
}

fun Modifier.elovairePressScale(
    enabled: Boolean = true,
    pressedScale: Float = ElovaireInteraction.specs.chromePressScale,
    animationSpec: FiniteAnimationSpec<Float>? = null,
    interactionSource: MutableInteractionSource? = null,
    label: String = "elovairePressScale",
): Modifier = composed {
    if (!enabled) return@composed this
    val motionSpecs = rememberMotionSpecs()
    val resolvedInteractionSource = interactionSource ?: rememberElovaireInteractionSource()
    val pressed by resolvedInteractionSource.collectIsPressedAsState()
    elovairePressScaleMotion(
        pressed = pressed,
        pressedScale = pressedScale,
        pressSpec = motionSpecs.pressDown(),
        releaseSpec = animationSpec ?: motionSpecs.chromeRelease(),
        label = label,
    )
}

fun Modifier.consumePointersWithoutSemantics(): Modifier {
    // A pointer-only barrier must not clear the semantics of controls inside it.
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                event.changes.forEach { change ->
                    if (!change.isConsumed) change.consume()
                }
            }
        }
    }
}
