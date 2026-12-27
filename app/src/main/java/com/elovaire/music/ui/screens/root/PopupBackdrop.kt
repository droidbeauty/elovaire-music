package elovaire.music.droidbeauty.app.ui.screens

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs

internal class PopupBackdrop {
    private val windows = mutableIntStateOf(0)
    private val menus = mutableIntStateOf(0)

    @Composable
    fun RegisterPopup(menu: Boolean = false) {
        DisposableEffect(this, menu) {
            windows.intValue++
            if (menu) menus.intValue++
            onDispose {
                windows.intValue--
                if (menu) menus.intValue--
            }
        }
    }

    val covered: Boolean get() = windows.intValue > 0
    val dimMenu: Boolean get() = menus.intValue > 0
}

@Composable
internal fun Modifier.popupBackdrop(backdrop: PopupBackdrop): Modifier =
    popupBackdrop(backdrop.covered, backdrop.dimMenu)

internal val LocalSheetBackdrop = staticCompositionLocalOf<PopupBackdrop?> { null }
internal val LocalPopupBackdrop = staticCompositionLocalOf<PopupBackdrop?> { null }

@Composable
internal fun supportsPopupBlur(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalView.current.isHardwareAccelerated

@Composable
internal fun Modifier.popupBackdrop(covered: Boolean, dimMenu: Boolean = false): Modifier {
    val motion = rememberMotionSpecs()
    val opacity = animateFloatAsState(
        if (covered) 1f else 0f,
        if (covered) motion.fadeIn() else motion.fadeOut(),
        label = "popup_backdrop",
    )
    val supported = supportsPopupBlur()
    if (!supported && !dimMenu) return this
    val active = remember(opacity) { androidx.compose.runtime.derivedStateOf { opacity.value > 0f } }
    if (!covered && !active.value) return this
    val original = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { 8.dp.toPx() }
    val effect = remember(radius, supported) { if (supported) BlurEffect(radius, radius, TileMode.Clamp) else null }
    return drawWithContent {
        val alpha = opacity.value
        if (alpha == 0f || size.isEmpty() || effect == null) {
            drawContent()
        } else {
            // Record once. The filter only processes a quarter of the window pixels.
            original.record { this@drawWithContent.drawContent() }
            if (alpha < 1f) drawLayer(original)
            soft.alpha = alpha
            soft.renderEffect = effect
            val half = IntSize((size.width.toInt() + 1) / 2, (size.height.toInt() + 1) / 2)
            soft.record(size = half) {
                scale(.5f, pivot = Offset.Zero) { drawLayer(original) }
            }
            scale(2f, pivot = Offset.Zero) { drawLayer(soft) }
        }
        if (dimMenu) drawRect(Color.Black, alpha = 0.16f * alpha)
    }
}
