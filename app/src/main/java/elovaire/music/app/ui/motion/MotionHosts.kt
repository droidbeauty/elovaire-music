package elovaire.music.droidbeauty.app.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.performance.MotionDiagnosticRecorder

@Composable
fun MotionVisibilityHost(
    visible: Boolean,
    surfaceId: String,
    enter: EnterTransition,
    exit: ExitTransition,
    modifier: Modifier = Modifier,
    initialVisible: Boolean = false,
    label: String = surfaceId,
    onExitFinished: (() -> Unit)? = null,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(initialVisible) }
    val exitCallbackGate = remember { MotionExitCallbackGate() }
    // Keep an interrupted exit alive until it settles or the surface reopens.
    if (!visible && !state.currentState && !state.targetState && !exitCallbackGate.hasEntered) return
    val motionObservation = remember(surfaceId) {
        if (BuildConfig.DEBUG) MotionVisibilityObservation(surfaceId) else null
    }
    val current = state.currentState
    val target = state.targetState
    val idle = state.isIdle
    SideEffect {
        exitCallbackGate.onCurrentStateChanged(current)
        exitCallbackGate.onVisibilityTargetChanged(visible)
        motionObservation?.onTargetChanged(visible)
        state.targetState = visible
        if (idle && target == visible && current == visible) {
            motionObservation?.onSettled(current)
            if (!visible && exitCallbackGate.consumeFinishedExit()) onExitFinished?.invoke()
        }
    }
    AnimatedVisibility(
        visibleState = state,
        modifier = modifier,
        enter = enter,
        exit = exit,
        label = label,
        content = content,
    )
}

/**
 * Hosts a card-style popup for its full visual lifetime. The logical [visible] target changes
 * immediately, while the content remains mounted until the exit transition completes. This
 * keeps popup dismissal reversible and prevents an exiting card from receiving input or focus.
 */
@Composable
fun PopupCardMotionHost(
    visible: Boolean,
    surfaceId: String,
    modifier: Modifier = Modifier,
    onExitFinished: (() -> Unit)? = null,
    edge: Alignment.Vertical? = null,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val transitions = rememberMotionTransitions()
    MotionVisibilityHost(
        visible = visible,
        surfaceId = surfaceId,
        enter = if (edge == null) transitions.popupCardEnter() else transitions.edgeCardEnter(edge == Alignment.Top),
        exit = if (edge == null) transitions.popupCardExit() else transitions.edgeCardExit(edge == Alignment.Top),
        modifier = modifier.suppressExitInput(visible),
        onExitFinished = onExitFinished,
        content = content,
    )
}

private fun Modifier.suppressExitInput(visible: Boolean): Modifier {
    if (visible) return this
    return focusProperties { canFocus = false }
        .semantics { hideFromAccessibility() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
}

internal class MotionExitCallbackGate {
    var hasEntered = false
        private set
    private var lastVisibilityTarget: Boolean? = null
    private var visibilityGeneration = 0L
    private var pendingExitGeneration: Long? = null

    fun onVisibilityTargetChanged(visible: Boolean) {
        if (lastVisibilityTarget == visible) return
        lastVisibilityTarget = visible
        visibilityGeneration += 1L
        if (visible) {
            // The content is mounted as soon as the target becomes visible. Track that
            // lifetime even when a zero-duration enter never publishes currentState=true.
            hasEntered = true
            pendingExitGeneration = null
        } else if (hasEntered) {
            pendingExitGeneration = visibilityGeneration
        }
    }

    fun onCurrentStateChanged(visible: Boolean) {
        if (visible) hasEntered = true
    }

    fun consumeFinishedExit(): Boolean {
        if (pendingExitGeneration != visibilityGeneration) return false
        pendingExitGeneration = null
        hasEntered = false
        return true
    }
}

@Composable
fun PlayerOverlayMotionHost(
    visible: Boolean,
    surfaceId: String,
    onExitFinished: () -> Unit,
    modifier: Modifier = Modifier,
    expandingFromDock: Boolean = false,
    returnedToDock: Boolean = false,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val transitions = rememberMotionTransitions()
    MotionVisibilityHost(
        visible = visible,
        surfaceId = surfaceId,
        enter = if (expandingFromDock) EnterTransition.None else transitions.playerOverlayEnter(),
        exit = if (returnedToDock) ExitTransition.None else transitions.playerOverlayExit(),
        label = surfaceId,
        modifier = modifier.suppressExitInput(visible),
        onExitFinished = onExitFinished,
        content = content,
    )
}

@Composable
fun ElovaireAnimatedVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition,
    exit: ExitTransition,
    initialVisible: Boolean = false,
    label: String,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    MotionVisibilityHost(
        visible = visible,
        modifier = modifier,
        enter = enter,
        exit = exit,
        initialVisible = initialVisible,
        surfaceId = label,
        label = label,
        content = content,
    )
}

@Composable
fun InlineActionMotionHost(
    visible: Boolean,
    surfaceId: String,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val transitions = rememberMotionTransitions()
    MotionVisibilityHost(
        visible = visible,
        surfaceId = surfaceId,
        enter = transitions.inlineActionEnter(),
        exit = transitions.inlineActionExit(),
        modifier = modifier,
        content = content,
    )
}

internal class MotionVisibilityObservation(private val surfaceId: String) {
    private var lastTarget: Boolean? = null
    private var settledTarget: Boolean? = null
    private var motionPending = false

    fun onTargetChanged(visible: Boolean) {
        if (lastTarget == visible) return
        val previous = lastTarget
        if (previous == null && !visible) {
            lastTarget = false
            settledTarget = false
            return
        }
        val reversed = previous != null && settledTarget != previous
        MotionDiagnosticRecorder.recordMotion(
            surfaceId = surfaceId,
            phase = if (reversed) "motion_reversed" else if (visible) "motion_enter" else "motion_exit",
            visible = visible,
        )
        lastTarget = visible
        motionPending = true
    }

    fun onSettled(currentState: Boolean) {
        if (!motionPending) return
        motionPending = false
        settledTarget = currentState
        MotionDiagnosticRecorder.recordMotion(surfaceId, "motion_settled", currentState)
    }
}

@Composable
fun <S> ElovaireAnimatedContent(
    targetState: S,
    modifier: Modifier = Modifier,
    transitionSpec: AnimatedContentTransitionScope<S>.() -> ContentTransform,
    contentAlignment: Alignment = Alignment.TopStart,
    contentKey: (targetState: S) -> Any? = { it },
    label: String,
    content: @Composable AnimatedContentScope.(targetState: S) -> Unit,
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = transitionSpec,
        contentAlignment = contentAlignment,
        contentKey = contentKey,
        label = label,
        content = content,
    )
}

@Composable
fun <S> ElovaireAnimatedContent(
    targetState: S,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    contentKey: (targetState: S) -> Any? = { it },
    label: String,
    content: @Composable AnimatedContentScope.(targetState: S) -> Unit,
) {
    val transitions = rememberMotionTransitions()
    ElovaireAnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = { transitions.softContentTransform() },
        contentAlignment = contentAlignment,
        contentKey = contentKey,
        label = label,
        content = content,
    )
}

@Composable
fun <S> ElovaireCrossfade(
    targetState: S,
    modifier: Modifier = Modifier,
    animationSpec: FiniteAnimationSpec<Float>? = null,
    label: String,
    content: @Composable (targetState: S) -> Unit,
) {
    val specs = rememberMotionSpecs()
    androidx.compose.animation.Crossfade(
        targetState = targetState,
        modifier = modifier,
        animationSpec = animationSpec ?: specs.fadeIn(),
        label = label,
        content = content,
    )
}
