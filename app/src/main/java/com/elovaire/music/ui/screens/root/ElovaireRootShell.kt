package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage

internal val LocalPlayerOverlayVisible = compositionLocalOf<() -> Boolean> { { false } }

internal data class RootChromeLayout(
    val topBarHeight: Dp,
    val sharedTopBarHeight: Dp,
    val bottomNavHeight: Dp,
    val navigationRailWidth: Dp,
    val showNavigationRail: Boolean,
    val showBottomNavigation: Boolean,
    val contentPaneStart: Dp,
    val contentPaneWidth: Dp,
    val routePadding: RootRoutePadding,
)

@Composable
internal fun ElovaireRootShell(
    supportsBookPanes: Boolean = false,
    overscrollFactory: OverscrollFactory,
    songMenuActions: SongMenuActions,
    chromeHazeState: HazeState,
    sharedBackIconPainter: Painter,
    sharedTopMenuIconPainter: Painter,
    appLanguage: AppLanguage,
    chromeVisibility: RootChromeVisibility,
    sharedTopBarController: SharedTopBarController,
    navHostBlur: Dp,
    navHostScrimAlpha: Float,
    routeHost: @Composable (RootRoutePadding, Modifier) -> Unit,
    chromeHost: @Composable BoxScope.(RootChromeLayout) -> Unit,
    overlayHost: @Composable BoxScope.(RootChromeLayout) -> Unit,
    playerLayerHost: @Composable BoxScope.() -> Unit,
) {
    val windows = remember { PopupBackdrop() }
    val sheets = remember { PopupBackdrop() }
    val hinges = LocalRootWindowHinges.current ?: rememberWindowHinges()
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var rootBounds by remember { mutableStateOf<Rect?>(null) }
    CompositionLocalProvider(
        LocalPopupBackdrop provides windows,
        LocalOverscrollFactory provides overscrollFactory,
        LocalSongMenuActions provides songMenuActions,
        LocalChromeHazeState provides chromeHazeState,
        LocalSharedBackIconPainter provides sharedBackIconPainter,
        LocalSharedTopMenuIconPainter provides sharedTopMenuIconPainter,
        LocalAppLanguage provides appLanguage,
        LocalRootWindowHinges provides hinges,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .popupBackdrop(windows)
                .onGloballyPositioned { rootBounds = it.boundsInWindow() }
                .clipToBounds(),
        ) {
            val fullWindowSizeClass = rootWindowSizeClass(maxWidth, maxHeight)
            val safeHeight = tabletopContentBounds(rootBounds, hinges.tabletop, density)
            val railWidth = if (useNavigationRail(chromeVisibility.showBottomNavigation, maxWidth, fullWindowSizeClass)) 80.dp else 0.dp
            val singleFoldPane = narrowSeparatingFoldPane(
                bounds = rootBounds,
                hinge = hinges.book,
                separating = hinges.bookSeparating,
                minimumPaneWidthPx = with(density) { 300.dp.toPx() },
                isRtl = isRtl,
                leadingInsetPx = with(density) { railWidth.toPx() },
            )
            CompositionLocalProvider(LocalRootWindowSizeClass provides fullWindowSizeClass) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().then(safeHeight).singleFoldWidth(singleFoldPane),
            ) {
            val windowSizeClass = rootWindowSizeClass(maxWidth, maxHeight)
            val windowHeight = maxHeight
            CompositionLocalProvider(LocalRootWindowSizeClass provides windowSizeClass) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
            ) { innerPadding ->
                val fullLayout = rootChromeLayout(
                    chromeVisibility = chromeVisibility,
                    innerTopPadding = innerPadding.calculateTopPadding(),
                    windowSizeClass = windowSizeClass,
                    windowWidth = maxWidth,
                )
                // A paired destination spans the fold, but the dock and shared chrome never do.
                val layout = if (singleFoldPane == null && hinges.bookSeparating) {
                    fullLayout.leadingBookChrome(rootBounds, hinges.book, isRtl, density)
                } else fullLayout
                val routeWidth = if (supportsBookPanes) fullLayout.contentPaneWidth else layout.contentPaneWidth
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().popupBackdrop(sheets)) {
                    Box(
                        modifier = Modifier
                            .align(androidx.compose.ui.Alignment.TopStart)
                            .width(routeWidth)
                            .fillMaxHeight()
                            .offset(x = layout.contentPaneStart),
                    ) {
                    CompositionLocalProvider(
                        LocalPlayerOverlayVisible provides { chromeVisibility.showPlayerOverlay },
                        LocalUseSharedTopBarBackdrop provides chromeVisibility.showSharedTopBarBackdrop,
                        LocalSharedTopBarController provides sharedTopBarController,
                        LocalRootWindowSizeClass provides rootContentPaneSizeClass(routeWidth, windowHeight),
                    ) {
                        routeHost(
                            layout.routePadding,
                            Modifier
                                .fillMaxSize()
                                .blur(navHostBlur)
                                .hazeSource(chromeHazeState, zIndex = -1f)
                                .background(MaterialTheme.colorScheme.background),
                        )
                        if (navHostScrimAlpha > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background.copy(alpha = navHostScrimAlpha)),
                            )
                        }
                    }
                    }
                    chromeHost(layout)
                    }
                    CompositionLocalProvider(LocalSheetBackdrop provides sheets) { overlayHost(layout) }
                }
            }
            }
            }
            playerLayerHost()
            }
        }
    }
}

private fun Modifier.singleFoldWidth(pane: Pair<Float, Float>?): Modifier {
    if (pane == null) return this
    return layout { measurable, constraints ->
        val width = pane.second.roundToInt().coerceIn(0, constraints.maxWidth)
        val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, child.height) {
            child.place(pane.first.roundToInt().coerceIn(0, constraints.maxWidth - width), 0)
        }
    }
}

// Keep forms above the tabletop crease, away from the keyboard. The player remains full-window.
private fun tabletopContentBounds(area: Rect?, tabletop: Rect?, density: androidx.compose.ui.unit.Density): Modifier {
    if (area == null || tabletop == null) return Modifier
    if (tabletop.left >= area.right || tabletop.right <= area.left ||
        tabletop.top <= area.top || tabletop.bottom >= area.bottom
    ) return Modifier
    val upper = tabletop.top - area.top
    val lower = area.bottom - tabletop.bottom
    return with(density) {
        if (upper >= lower || upper >= 320.dp.toPx()) {
            Modifier.padding(bottom = (area.bottom - tabletop.top).toDp() + 1.dp)
        } else {
            Modifier.padding(top = (tabletop.bottom - area.top).toDp() + 1.dp)
        }
    }.recalculateWindowInsets().clipToBounds()
}

@Composable
internal fun rootChromeLayout(
    chromeVisibility: RootChromeVisibility,
    innerTopPadding: Dp,
    windowWidth: Dp = 400.dp,
    windowSizeClass: RootWindowSizeClass = RootWindowSizeClass(
        RootWindowWidthClass.Compact,
        RootWindowHeightClass.Expanded,
    ),
): RootChromeLayout {
    val topBarHeight = topBarOccupiedHeight()
    val showNavigationRail = useNavigationRail(
        navigationVisible = chromeVisibility.showBottomNavigation,
        windowWidth = windowWidth,
        sizeClass = windowSizeClass,
    )
    val showBottomNavigation = chromeVisibility.showBottomNavigation && !showNavigationRail
    val bottomNavHeight = if (showBottomNavigation) bottomNavigationOccupiedHeight() else 0.dp
    val navigationRailWidth = if (showNavigationRail) 80.dp else 0.dp
    val availableContentWidth = (windowWidth - navigationRailWidth).coerceAtLeast(0.dp)
    val contentPaneWidth = availableContentWidth.coerceAtMost(1200.dp)
    val contentPaneStart = navigationRailWidth + (availableContentWidth - contentPaneWidth) / 2
    return RootChromeLayout(
        topBarHeight = topBarHeight,
        sharedTopBarHeight = sharedTopBarOccupiedHeight(),
        bottomNavHeight = bottomNavHeight,
        navigationRailWidth = navigationRailWidth,
        showNavigationRail = showNavigationRail,
        showBottomNavigation = showBottomNavigation,
        contentPaneStart = contentPaneStart,
        contentPaneWidth = contentPaneWidth,
        routePadding = rootScaffoldPadding(
            showTopLevelChrome = chromeVisibility.showTopLevelChrome,
            showBottomNavigation = showBottomNavigation,
            reserveCompactNowPlayingSpace = chromeVisibility.reserveCompactNowPlayingSpace,
            topBarHeight = topBarHeight,
            innerTopPadding = innerTopPadding,
            bottomNavHeight = bottomNavHeight,
        ),
    )
}
