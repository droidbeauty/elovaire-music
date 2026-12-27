package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii

@Composable
internal fun FoldSafeDialog(
    onDismissRequest: () -> Unit,
    onBackdropClick: () -> Unit = onDismissRequest,
    visible: Boolean = true,
    surfaceId: String = "dialog.actions",
    editor: Boolean = false,
    fullScreen: Boolean = false,
    maxWidth: Dp = 560.dp,
    onExitFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val folds = LocalRootWindowHinges.current
    val partitioned = (folds?.bookSeparating == true && folds.book != null) || folds?.tabletop != null
    val dismiss by rememberUpdatedState(onBackdropClick)
    val backdrop = LocalPopupBackdrop.current
    if (visible) backdrop?.RegisterPopup()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val centered = partitioned || fullScreen
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        DialogSystemBars(light, editor, fullScreen, partitioned)
        val placement = rememberFoldSafePopupPlacement(maxWidth, centerVertically = centered)
        val frame = when {
            centered -> Modifier.systemBarsPadding()
            editor -> Modifier.navigationBarsPadding()
            else -> Modifier.statusBarsPadding()
        }
        val nested = remember { PopupBackdrop() }
        Box(Modifier.fillMaxSize().popupBackdrop(nested)) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            Box(
                Modifier.fillMaxSize().then(frame).imePadding().then(placement.containerModifier),
                contentAlignment = when {
                    centered -> Alignment.Center
                    editor -> Alignment.TopCenter
                    else -> Alignment.BottomCenter
                },
            ) {
                CompositionLocalProvider(LocalPopupBackdrop provides nested) {
                    if (fullScreen) {
                        if (placement.ready) Box(placement.cardModifier) { content() }
                    } else {
                        PopupCardMotionHost(
                            visible = visible && placement.ready,
                            surfaceId = surfaceId,
                            modifier = placement.cardModifier,
                            edge = when {
                                centered -> null
                                editor -> Alignment.Top
                                else -> Alignment.Bottom
                            },
                            onExitFinished = onExitFinished,
                        ) {
                            DialogCard(centered, editor, light, backdrop != null, content)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogCard(
    centered: Boolean,
    editor: Boolean,
    light: Boolean,
    hasBackdrop: Boolean,
    content: @Composable () -> Unit,
) {
    val radius = ElovaireRadii.dialog
    DynamicBackdropSurface(
        modifier = Modifier.fillMaxWidth().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        },
        shape = when {
            centered -> RoundedCornerShape(radius)
            editor -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
            else -> RoundedCornerShape(topStart = radius, topEnd = radius)
        },
        flatOverlay = true,
        // Compensate for the window dim under a light surface.
        overlayAlpha = if (light) 0.94f else elovaire.music.droidbeauty.app.ui.theme.FrostOpacity,
        backdropAlreadyBlurred = hasBackdrop && supportsPopupBlur(),
    ) {
        val inset = when {
            centered -> Modifier
            editor -> Modifier.statusBarsPadding()
            else -> Modifier.navigationBarsPadding()
        }
        Box(inset.fillMaxWidth()) { content() }
    }
}

@Composable
private fun DialogSystemBars(light: Boolean, editor: Boolean, fullScreen: Boolean, partitioned: Boolean) {
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { window ->
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = light && (editor || fullScreen) && !partitioned
            bars.isAppearanceLightNavigationBars = light && (!editor || fullScreen) && !partitioned
        }
    }
}
