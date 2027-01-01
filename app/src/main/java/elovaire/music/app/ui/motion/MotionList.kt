package elovaire.music.droidbeauty.app.ui.motion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.util.HashSet

private const val MaxAnimatedRevealIndex = 8

@Stable
class MotionRevealRegistry {
    private val revealedKeys = HashSet<Any>()
    private var revealBudgetExhausted = false

    @Synchronized
    fun isRevealed(key: Any): Boolean = revealBudgetExhausted || key in revealedKeys

    @Synchronized
    fun markRevealed(key: Any) {
        if (revealBudgetExhausted || !revealedKeys.add(key)) return
        if (revealedKeys.size >= MAX_REVEALED_KEYS) {
            revealBudgetExhausted = true
            revealedKeys.clear()
        }
    }

    internal val retainedKeyCount: Int
        @Synchronized get() = revealedKeys.size

    // Restore only the bounded set of IDs, never a partially animated frame.
    internal companion object {
        val Saver = listSaver<MotionRevealRegistry, Any>(
            save = { registry ->
                synchronized(registry) {
                    buildList {
                        add(registry.revealBudgetExhausted)
                        registry.revealedKeys.filterTo(this) { canBeSaved(it) }
                    }
                }
            },
            restore = { saved ->
                MotionRevealRegistry().apply {
                    revealBudgetExhausted = saved.first() as Boolean
                    revealedKeys.addAll(saved.drop(1))
                }
            },
        )
    }
}

@Composable
fun rememberMotionRevealRegistry(): MotionRevealRegistry =
    rememberSaveable(saver = MotionRevealRegistry.Saver) { MotionRevealRegistry() }

@Composable
fun Modifier.elovaireListReveal(
    itemKey: Any,
    index: Int,
    registry: MotionRevealRegistry,
    enabled: Boolean = true,
): Modifier {
    if (!enabled || index !in 0..MaxAnimatedRevealIndex || LocalMotionRuntime.current.reduceMotion) return this
    val previouslyRevealed = remember(itemKey, registry) { registry.isRevealed(itemKey) }
    if (previouslyRevealed) return this
    val specs = rememberMotionSpecs()
    val density = LocalDensity.current
    val hiddenOffsetPx = with(density) { -8.dp.toPx() }
    var progress by remember(itemKey, registry) { mutableFloatStateOf(0f) }
    LaunchedEffect(itemKey, registry) {
        withFrameNanos { }
        registry.markRevealed(itemKey)
        animate(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = specs.tween(
                durationMillis = MotionDuration.ListReveal,
                delayMillis = specs.listRevealDelay(index),
                easing = LinearEasing,
            ),
        ) { value, _ -> progress = value }
    }
    return graphicsLayer {
        alpha = MotionEasing.FadeIn.transform(progress)
        translationY = hiddenOffsetPx * (1f - MotionEasing.RefinedDecelerate.transform(progress))
    }
}

private const val MAX_REVEALED_KEYS = 128
