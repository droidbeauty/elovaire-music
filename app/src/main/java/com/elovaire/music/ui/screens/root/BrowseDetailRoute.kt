package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection

// The detail destination owns selection. A resize only changes which panes it presents.
@Composable
internal fun BrowseDetailRoute(
    browser: @Composable () -> Unit,
    detail: @Composable (paired: Boolean) -> Unit,
) {
    val browserState = rememberSaveableStateHolder()
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val hinges = LocalRootWindowHinges.current
    val sharedBackdrop = LocalUseSharedTopBarBackdrop.current
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInWindow() }) {
        val panes = detailPaneLayout(
            maxWidth, maxHeight, bounds, hinges?.book, hinges?.bookSeparating == true,
            LocalLayoutDirection.current == LayoutDirection.Rtl, LocalDensity.current,
        )
        val height = maxHeight
        val detailWidth = if (panes == null) maxWidth else maxWidth - panes.summaryWidth - panes.gap
        CompositionLocalProvider(LocalUseSharedTopBarBackdrop provides (sharedBackdrop && panes == null)) {
            Row(Modifier.fillMaxSize()) {
                if (panes != null) {
                    Box(Modifier.width(panes.summaryWidth).fillMaxHeight().clipToBounds().testTag("browse_pane")) {
                        CompositionLocalProvider(
                            LocalRootWindowSizeClass provides rootContentPaneSizeClass(panes.summaryWidth, height),
                            LocalAlbumSharedTransitionController provides null,
                        ) {
                            browserState.SaveableStateProvider("browser") { browser() }
                        }
                    }
                    Spacer(Modifier.width(panes.gap))
                }
                Box(Modifier.weight(1f).fillMaxHeight().testTag("detail_pane")) {
                    CompositionLocalProvider(
                        LocalRootWindowSizeClass provides rootContentPaneSizeClass(detailWidth, height),
                    ) { detail(panes != null) }
                }
            }
        }
    }
}
