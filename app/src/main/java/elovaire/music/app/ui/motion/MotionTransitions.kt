package elovaire.music.droidbeauty.app.ui.motion

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

internal fun edgeCardTravel(height: Int, limit: Int, top: Boolean): Int {
    val distance = (height / 16).coerceAtMost(limit)
    return if (top) -distance else distance
}

internal fun pageTravel(width: Int, limit: Int, forward: Boolean, isRtl: Boolean): Int {
    val distance = (width / 24).coerceAtMost(limit)
    return if (forward != isRtl) distance else -distance
}

@Stable
class MotionTransitions internal constructor(
    private val specs: MotionSpecs,
    private val isRtl: Boolean = false,
    private val travelLimit: Int = 16,
) {
    private val cachedTransitions = mutableMapOf<StaticMotionTransition, Any>()

    @Suppress("UNCHECKED_CAST")
    private inline fun <T : Any> cached(
        key: StaticMotionTransition,
        create: () -> T,
    ): T {
        return cachedTransitions.getOrPut(key) {
            create()
        } as T
    }

    private fun fadeSlideVerticalEnter(
        fadeDuration: Int,
        slideDuration: Int,
        initialAlpha: Float,
        initialOffsetY: (Int) -> Int,
        fadeEasing: Easing = MotionEasing.FadeIn,
        slideEasing: Easing = MotionEasing.RefinedDecelerate,
    ): EnterTransition = fadeIn(
        animationSpec = specs.tween(fadeDuration, easing = fadeEasing),
        initialAlpha = initialAlpha,
    ) + slideInVertically(
        animationSpec = specs.tween(slideDuration, easing = slideEasing),
        initialOffsetY = initialOffsetY,
    )

    private fun fadeSlideVerticalExit(
        fadeDuration: Int,
        slideDuration: Int,
        targetAlpha: Float = 0f,
        targetOffsetY: (Int) -> Int,
        fadeEasing: Easing = MotionEasing.FadeOut,
        slideEasing: Easing = MotionEasing.RefinedAccelerate,
    ): ExitTransition = fadeOut(
        animationSpec = specs.tween(fadeDuration, easing = fadeEasing),
        targetAlpha = targetAlpha,
    ) + slideOutVertically(
        animationSpec = specs.tween(slideDuration, easing = slideEasing),
        targetOffsetY = targetOffsetY,
    )

    fun scrimEnter(): EnterTransition = cached(StaticMotionTransition.ScrimEnter) {
        fadeIn(animationSpec = specs.fadeIn(MotionDuration.Standard))
    }

    fun scrimExit(): ExitTransition = cached(StaticMotionTransition.ScrimExit) {
        fadeOut(animationSpec = specs.refinedExit(MotionDuration.PopupExit))
    }

    fun overlayFadeEnter(initialAlpha: Float = 0.78f): EnterTransition {
        if (initialAlpha != DEFAULT_OVERLAY_ENTER_ALPHA) return buildOverlayFadeEnter(initialAlpha)
        return cached(StaticMotionTransition.OverlayFadeEnter) {
            buildOverlayFadeEnter(initialAlpha)
        }
    }

    fun overlayFadeExit(targetAlpha: Float = 0.92f): ExitTransition {
        if (targetAlpha != DEFAULT_OVERLAY_EXIT_ALPHA) return buildOverlayFadeExit(targetAlpha)
        return cached(StaticMotionTransition.OverlayFadeExit) {
            buildOverlayFadeExit(targetAlpha)
        }
    }

    private fun buildOverlayFadeEnter(initialAlpha: Float): EnterTransition {
        return fadeIn(
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Standard,
                easing = MotionEasing.FadeIn,
            ),
            initialAlpha = initialAlpha,
        )
    }

    private fun buildOverlayFadeExit(targetAlpha: Float): ExitTransition {
        return fadeOut(
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Fast,
                easing = MotionEasing.FadeOut,
            ),
            targetAlpha = targetAlpha,
        )
    }

    // Keep an edge sheet flush with the window throughout its travel.
    internal fun edgeCardEnter(top: Boolean): EnterTransition =
        cached(if (top) StaticMotionTransition.TopCardEnter else StaticMotionTransition.BottomCardEnter) {
            fadeSlideVerticalEnter(
                fadeDuration = MotionDuration.Fast,
                slideDuration = MotionDuration.PopupEnter,
                initialAlpha = 0f,
                initialOffsetY = { height -> edgeCardTravel(height, travelLimit, top) },
            )
        }

    internal fun edgeCardExit(top: Boolean): ExitTransition =
        cached(if (top) StaticMotionTransition.TopCardExit else StaticMotionTransition.BottomCardExit) {
            fadeSlideVerticalExit(
                fadeDuration = MotionDuration.PopupExit,
                slideDuration = MotionDuration.PopupExit,
                targetOffsetY = { height -> edgeCardTravel(height, travelLimit, top) },
            )
        }

    /**
     * Card-backed popups float from their bottom edge without remeasuring their content.
     *
     * Keep this transition on the card itself. Any dimming layer belongs to the parent overlay
     * and should only fade, so the popup never inherits a second geometry animation.
     */
    fun popupCardEnter(): EnterTransition = cached(StaticMotionTransition.PopupCardEnter) {
        fadeIn(animationSpec = specs.fadeIn(MotionDuration.Fast)) +
            scaleIn(
                initialScale = 0.978f,
                transformOrigin = TransformOrigin(0.5f, 1f),
                animationSpec = specs.refinedEnter(MotionDuration.PopupEnter),
            ) + slideInVertically(
                initialOffsetY = { (it / 18).coerceAtMost(travelLimit) },
                animationSpec = specs.refinedEnter(MotionDuration.PopupEnter),
            )
    }

    fun popupCardExit(): ExitTransition = cached(StaticMotionTransition.PopupCardExit) {
        fadeOut(animationSpec = specs.refinedExit(MotionDuration.PopupExit)) +
            scaleOut(
                targetScale = 0.985f,
                transformOrigin = TransformOrigin(0.5f, 1f),
                animationSpec = specs.refinedExit(MotionDuration.PopupExit),
            ) + slideOutVertically(
                targetOffsetY = { (it / 24).coerceAtMost(travelLimit) },
                animationSpec = specs.refinedExit(MotionDuration.PopupExit),
            )
    }

    /** A compact fade and scale for small controls that appear inside existing layouts. */
    fun inlineActionEnter(): EnterTransition = cached(StaticMotionTransition.InlineActionEnter) {
        fadeIn(
            animationSpec = specs.fadeIn(MotionDuration.Fast),
        ) + scaleIn(
            initialScale = 0.98f,
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Fast,
                easing = MotionEasing.RefinedDecelerate,
            ),
        )
    }

    fun inlineActionExit(): ExitTransition = cached(StaticMotionTransition.InlineActionExit) {
        fadeOut(
            animationSpec = specs.fadeOut(MotionDuration.Quick),
        ) + scaleOut(
            targetScale = 0.98f,
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Quick,
                easing = MotionEasing.RefinedAccelerate,
            ),
        )
    }

    fun bottomBarEnter(): EnterTransition = cached(StaticMotionTransition.BottomBarEnter) {
        fadeSlideVerticalEnter(
            fadeDuration = MotionDuration.Standard,
            slideDuration = MotionDuration.Standard,
            initialAlpha = 0f,
            initialOffsetY = { it / 5 },
        )
    }

    fun bottomBarExit(): ExitTransition = cached(StaticMotionTransition.BottomBarExit) {
        fadeSlideVerticalExit(
            fadeDuration = MotionDuration.Fast,
            slideDuration = MotionDuration.Fast,
            targetAlpha = 0f,
            targetOffsetY = { it / 5 },
        )
    }

    fun verticalRevealEnter(): EnterTransition = cached(StaticMotionTransition.VerticalRevealEnter) {
        fadeIn(
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Fast,
                easing = MotionEasing.FadeIn,
            ),
        ) + slideInVertically(
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Standard,
                easing = MotionEasing.RefinedDecelerate,
            ),
            initialOffsetY = { -it / 10 },
        )
    }

    fun verticalRevealExit(): ExitTransition = cached(StaticMotionTransition.VerticalRevealExit) {
        fadeOut(
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Quick,
                easing = MotionEasing.FadeOut,
            ),
        ) + slideOutVertically(
            animationSpec = specs.tween(
                durationMillis = MotionDuration.Component,
                easing = MotionEasing.RefinedAccelerate,
            ),
            targetOffsetY = { -it / 12 },
        )
    }

    fun contextMenuEnter(
        origin: TransformOrigin = DEFAULT_CONTEXT_MENU_ORIGIN,
    ): EnterTransition {
        if (origin != DEFAULT_CONTEXT_MENU_ORIGIN) return buildContextMenuEnter(origin)
        return cached(StaticMotionTransition.ContextMenuEnter) { buildContextMenuEnter(origin) }
    }

    private fun buildContextMenuEnter(origin: TransformOrigin): EnterTransition = fadeIn(
        animationSpec = specs.tween(
            durationMillis = MotionDuration.Component,
            easing = MotionEasing.FadeIn,
        ),
        initialAlpha = 0f,
    ) + scaleIn(
        initialScale = 0.955f,
        transformOrigin = origin,
        animationSpec = specs.tween(
            durationMillis = MotionDuration.Standard,
            easing = MotionEasing.RefinedDecelerate,
        ),
    )

    fun contextMenuExit(
        origin: TransformOrigin = DEFAULT_CONTEXT_MENU_ORIGIN,
    ): ExitTransition {
        if (origin != DEFAULT_CONTEXT_MENU_ORIGIN) return buildContextMenuExit(origin)
        return cached(StaticMotionTransition.ContextMenuExit) { buildContextMenuExit(origin) }
    }

    private fun buildContextMenuExit(origin: TransformOrigin): ExitTransition = fadeOut(
        animationSpec = specs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.FadeOut,
        ),
        targetAlpha = 0f,
    ) + scaleOut(
        targetScale = 0.97f,
        transformOrigin = origin,
        animationSpec = specs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.RefinedAccelerate,
        ),
    )

    fun standardEnter(): EnterTransition = cached(StaticMotionTransition.StandardEnter) { fadeSlideVerticalEnter(
        fadeDuration = MotionDuration.ScreenFade,
        slideDuration = MotionDuration.ScreenSlide,
        initialAlpha = 0f,
        initialOffsetY = { it / 18 },
        slideEasing = MotionEasing.SoftOut,
    ) }

    fun standardExit(): ExitTransition = cached(StaticMotionTransition.StandardExit) { fadeSlideVerticalExit(
        fadeDuration = MotionDuration.Quick,
        slideDuration = MotionDuration.Fast,
        targetOffsetY = { it / 10 },
        slideEasing = MotionEasing.SoftOut,
    ) }

    fun playerOverlayEnter(): EnterTransition = cached(StaticMotionTransition.PlayerOverlayEnter) { fadeIn(
        animationSpec = specs.tween(
            durationMillis = MotionDuration.PlayerFade,
            easing = MotionEasing.FadeIn,
        ),
    ) + scaleIn(
        initialScale = MotionScale.PlayerOverlayEnter,
        animationSpec = specs.tween(
            durationMillis = MotionDuration.Player,
            easing = MotionEasing.RefinedDecelerate,
        ),
    ) }

    fun playerOverlayExit(): ExitTransition = cached(StaticMotionTransition.PlayerOverlayExit) { fadeOut(
        animationSpec = specs.tween(
            durationMillis = MotionDuration.PlayerFade,
            easing = MotionEasing.FadeOut,
        ),
    ) }

    fun compactBarEnter(returningFromPlayer: Boolean): EnterTransition {
        if (returningFromPlayer) {
            return EnterTransition.None
        }
        return cached(StaticMotionTransition.CompactBarEnter) {
            fadeSlideVerticalEnter(
                fadeDuration = MotionDuration.Emphasized,
                slideDuration = MotionDuration.Emphasized,
                initialAlpha = 0.52f,
                initialOffsetY = { it / 10 },
            )
        }
    }

    fun compactBarExit(): ExitTransition = cached(StaticMotionTransition.CompactBarExit) { fadeSlideVerticalExit(
        fadeDuration = MotionDuration.Standard,
        slideDuration = MotionDuration.Standard,
        targetAlpha = 0.92f,
        targetOffsetY = { it / 12 },
    ) }

    fun titleSwapTransform(): ContentTransform =
        cached(StaticMotionTransition.TitleSwapTransform) {
            fadeIn(animationSpec = specs.fadeIn(MotionDuration.Fast, MotionDuration.TopLevelExit)) togetherWith topLevelExit()
        }

    fun sharedTopBarForwardTransform(): ContentTransform = titleSwapTransform()

    fun sharedTopBarBackTransform(): ContentTransform = titleSwapTransform()

    fun topBarTextForwardTransform(): ContentTransform =
        cached(StaticMotionTransition.TopBarTextForwardTransform) {
            (fadeIn(animationSpec = specs.fadeIn(MotionDuration.Fast, MotionDuration.TopLevelExit)) +
                slideInHorizontally(
                    animationSpec = specs.refinedEnter(MotionDuration.TopLevelEnter, MotionDuration.TopLevelExit),
                    initialOffsetX = { pageTravel(it, travelLimit, true, isRtl) },
                )) togetherWith topLevelExit()
        }

    fun topBarActionSwapTransform(): ContentTransform =
        cached(StaticMotionTransition.TopBarActionSwapTransform) {
            fadeIn(
                animationSpec = specs.tween(
                    durationMillis = 110,
                    easing = MotionEasing.FadeIn,
                ),
                initialAlpha = 0f,
            ) togetherWith fadeOut(
                animationSpec = specs.tween(
                    durationMillis = 75,
                    easing = MotionEasing.FadeOut,
                ),
                targetAlpha = 0f,
            )
        }

    fun softContentTransform(): ContentTransform =
        cached(StaticMotionTransition.SoftContentTransform) { (fadeIn(animationSpec = specs.fadeIn(MotionDuration.Standard)) +
            slideInVertically(
                animationSpec = specs.refinedEnter(MotionDuration.Standard),
                initialOffsetY = { -it / 10 },
            )) togetherWith fadeOut(animationSpec = specs.fadeOut(MotionDuration.Quick)) }

    fun quickContentSwapTransform(): ContentTransform =
        cached(StaticMotionTransition.QuickContentSwapTransform) {
            fadeIn(animationSpec = specs.fadeIn(MotionDuration.Component)) togetherWith
                fadeOut(animationSpec = specs.fadeOut(MotionDuration.Fast))
        }

    // Hand off the surface before revealing the next title or list. Back mirrors forward,
    // including on wide screens where a percentage-only slide would travel too far.
    private fun pageEnter(forward: Boolean, duration: Int): EnterTransition =
        fadeIn(animationSpec = specs.fadeIn(MotionDuration.Fast, MotionDuration.TopLevelExit)) +
            slideInHorizontally(
                animationSpec = specs.refinedEnter(duration, MotionDuration.TopLevelExit),
                initialOffsetX = { pageTravel(it, travelLimit, forward, isRtl) },
            )

    fun fullScreenForwardEnter(): EnterTransition = cached(StaticMotionTransition.FullScreenForwardEnter) {
        pageEnter(forward = true, duration = MotionDuration.FullScreenEnter - MotionDuration.TopLevelExit)
    }

    fun fullScreenForwardExit(): ExitTransition = topLevelExit()

    fun fullScreenBackEnter(): EnterTransition = cached(StaticMotionTransition.FullScreenBackEnter) {
        pageEnter(forward = false, duration = MotionDuration.FullScreenEnter - MotionDuration.TopLevelExit)
    }

    fun fullScreenBackExit(): ExitTransition = topLevelExit()

    fun topLevelEnter(forward: Boolean = true): EnterTransition =
        cached(if (forward) StaticMotionTransition.TopLevelEnter else StaticMotionTransition.TopLevelBackEnter) {
            pageEnter(forward, MotionDuration.TopLevelEnter)
        }

    fun topLevelExit(): ExitTransition = cached(StaticMotionTransition.TopLevelExit) {
        fadeOut(animationSpec = specs.fadeOut(MotionDuration.TopLevelExit))
    }

    fun detailForwardEnter(): EnterTransition = topLevelEnter()

    fun detailForwardExit(): ExitTransition = topLevelExit()

    fun detailBackEnter(): EnterTransition = topLevelEnter(forward = false)

    fun detailBackExit(): ExitTransition = topLevelExit()

    fun albumDetailForwardEnter(
        transformOrigin: TransformOrigin = TransformOrigin.Center,
    ): EnterTransition = fadeIn(
        animationSpec = specs.tween(MotionDuration.DetailEnter, easing = MotionEasing.FadeIn),
        initialAlpha = 0f,
    ) + slideInHorizontally(
        animationSpec = specs.spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        initialOffsetX = { fullWidth ->
            ((transformOrigin.pivotFractionX - 0.5f) * fullWidth * 0.08f).roundToInt()
        },
    ) + slideInVertically(
        animationSpec = specs.spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        initialOffsetY = { fullHeight ->
            ((transformOrigin.pivotFractionY - 0.5f) * fullHeight * 0.08f).roundToInt()
        },
    )

    fun albumDetailForwardExit(): ExitTransition = cached(StaticMotionTransition.AlbumDetailForwardExit) { fadeOut(
        animationSpec = specs.tween(MotionDuration.DetailExit, easing = MotionEasing.FadeOut),
    ) + scaleOut(
        animationSpec = specs.tween(MotionDuration.DetailExit, easing = MotionEasing.RefinedAccelerate),
        targetScale = 0.994f,
    ) }

    fun albumDetailBackEnter(): EnterTransition = cached(StaticMotionTransition.AlbumDetailBackEnter) { fadeIn(
        animationSpec = specs.tween(MotionDuration.DetailExit, easing = MotionEasing.FadeIn),
        initialAlpha = 0f,
    ) + scaleIn(
        animationSpec = specs.tween(MotionDuration.DetailExit, easing = MotionEasing.RefinedDecelerate),
        initialScale = 0.994f,
    ) }

    fun albumDetailBackExit(
        transformOrigin: TransformOrigin = TransformOrigin.Center,
    ): ExitTransition = fadeOut(
        animationSpec = specs.tween(MotionDuration.DetailExit, easing = MotionEasing.FadeOut),
    ) + slideOutHorizontally(
        animationSpec = specs.spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        targetOffsetX = { fullWidth ->
            ((transformOrigin.pivotFractionX - 0.5f) * fullWidth * 0.08f).roundToInt()
        },
    ) + slideOutVertically(
        animationSpec = specs.spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        targetOffsetY = { fullHeight ->
            ((transformOrigin.pivotFractionY - 0.5f) * fullHeight * 0.08f).roundToInt()
        },
    )

    private companion object {
        const val DEFAULT_OVERLAY_ENTER_ALPHA = 0.78f
        const val DEFAULT_OVERLAY_EXIT_ALPHA = 0.92f
        val DEFAULT_CONTEXT_MENU_ORIGIN = TransformOrigin(1f, 0f)
    }
}

internal enum class StaticMotionTransition {
    ScrimEnter,
    ScrimExit,
    OverlayFadeEnter,
    OverlayFadeExit,
    BottomBarEnter,
    BottomBarExit,
    VerticalRevealEnter,
    VerticalRevealExit,
    ContextMenuEnter,
    ContextMenuExit,
    StandardEnter,
    StandardExit,
    PlayerOverlayEnter,
    PlayerOverlayExit,
    CompactBarEnter,
    CompactBarExit,
    SoftContentTransform,
    QuickContentSwapTransform,
    FullScreenForwardEnter,
    FullScreenBackEnter,
    TopLevelEnter,
    TopLevelBackEnter,
    TopLevelExit,
    TopCardEnter,
    TopCardExit,
    BottomCardEnter,
    BottomCardExit,
    PopupCardEnter,
    PopupCardExit,
    InlineActionEnter,
    InlineActionExit,
    AlbumDetailForwardExit,
    AlbumDetailBackEnter,
    TitleSwapTransform,
    TopBarTextForwardTransform,
    TopBarActionSwapTransform,
}

@Composable
fun rememberMotionTransitions(): MotionTransitions {
    val specs = rememberMotionSpecs()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val travelLimit = with(LocalDensity.current) { 16.dp.roundToPx() }
    return remember(specs, isRtl, travelLimit) { MotionTransitions(specs, isRtl, travelLimit) }
}
