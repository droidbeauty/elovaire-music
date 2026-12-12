package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Rect
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class RootChromePolicyTest {
    @Test
    fun anchoredMenusRespectHingesAndInsetsInBothDirections() {
        val window = IntSize(900, 800)
        val minimum = IntSize(240, 144)
        val left = IntRect(0, 40, 440, 760)
        val right = IntRect(460, 40, 900, 760)
        val top = IntRect(0, 40, 900, 380)
        val bottom = IntRect(0, 410, 900, 760)
        for ((first, second) in listOf(left to right, top to bottom)) {
            for (direction in LayoutDirection.entries) {
                for (margin in listOf(0, 20)) {
                    val provider = AnchoredMenu(first, second, minimum, margin, margin / 2, 560)
                    val menu = IntSize(provider.widthPx, provider.heightPx)
                    for (pane in listOf(first, second)) {
                        val anchor = IntRect(pane.right - 60, pane.bottom - 60, pane.right, pane.bottom)
                        val offset = provider.calculatePosition(anchor, window, direction, menu)
                        assertTrue(offset.x >= pane.left && offset.x + menu.width <= pane.right)
                        assertTrue(offset.y >= pane.top && offset.y + menu.height <= pane.bottom)
                    }
                }
            }
        }
        val tiny = IntRect(0, 40, 170, 760)
        val overflow = AnchoredMenu(tiny, right, minimum, 0, 0, 560)
        assertTrue(overflow.calculatePosition(tiny, window, LayoutDirection.Rtl, IntSize(208, 300)).x >= right.left)
    }

    @Test
    fun windowBreakpointsRespondIndependentlyToOneDpResizes() {
        val widths = listOf(600, 840, 1200, 1600)
        val heights = listOf(480, 900)
        for (width in widths.flatMap { listOf(it - 1, it, it + 1) }) {
            for (height in heights.flatMap { listOf(it - 1, it, it + 1) }) {
                val size = rootWindowSizeClass(width.dp, height.dp)
                assertEquals(RootWindowWidthClass.entries[widths.count { width >= it }], size.width)
                assertEquals(RootWindowHeightClass.entries[heights.count { height >= it }], size.height)
                val panes = detailPaneLayout(width.dp, height.dp, null, null, false, false, Density(1f))
                assertEquals(width >= 840 && height >= 480, panes != null)
            }
        }
    }

    @Test
    fun recentAlbumShelfKeepsPhonePairsAndAvoidsSingleTrailingTileOnFold() {
        assertEquals(2, recentAlbumColumnCount(RootWindowWidthClass.Compact, 4))
        assertEquals(3, recentAlbumColumnCount(RootWindowWidthClass.Medium, 3))
        assertEquals(4, recentAlbumColumnCount(RootWindowWidthClass.Medium, 4))
        assertEquals(4, recentAlbumColumnCount(RootWindowWidthClass.Expanded, 5))
    }

    @Test
    fun detailPanesUseWindowRelativeFoldAndExcludeRoundingMargin() {
        val density = Density(2f)
        val bounds = Rect(100f, 50f, 2100f, 1650f)
        val hinge = Rect(900f, 50f, 940f, 1650f)
        val ltr = detailPaneLayout(1000.dp, 800.dp, bounds, hinge, true, false, density)!!
        val rtl = detailPaneLayout(1000.dp, 800.dp, bounds, hinge, true, true, density)!!
        assertEquals(399.dp, ltr.summaryWidth)
        assertEquals(579.dp, rtl.summaryWidth)
        assertEquals(22.dp, ltr.gap)
        assertNull(detailPaneLayout(1000.dp, 800.dp, bounds, Rect(400f, 50f, 440f, 1650f), true, false, density))
        assertNull(detailPaneLayout(839.dp, 800.dp, bounds, hinge, false, false, density))
        assertNull(detailPaneLayout(840.dp, 479.dp, bounds, null, false, false, density))
        assertEquals(352.8f, detailPaneLayout(840.dp, 480.dp, bounds, null, false, false, density)!!.summaryWidth.value, 0.001f)
    }

    @Test
    fun narrowFoldUsesWindowRelativeSafePaneAndRespectsDirection() {
        val bounds = Rect(100f, 50f, 600f, 850f)
        val hinge = Rect(345f, 50f, 355f, 850f)
        assertEquals(0f to 245f, narrowSeparatingFoldPane(bounds, hinge, true, 300f, false))
        assertEquals(255f to 245f, narrowSeparatingFoldPane(bounds, hinge, true, 300f, true))
        assertNull(narrowSeparatingFoldPane(bounds, hinge, false, 300f, false))
        assertNull(narrowSeparatingFoldPane(bounds, hinge, true, 200f, false))
        assertNull(narrowSeparatingFoldPane(bounds, Rect(700f, 50f, 710f, 850f), true, 300f, false))
        val railBounds = Rect(0f, 0f, 700f, 800f)
        val railHinge = Rect(310f, 0f, 320f, 800f)
        assertNull(narrowSeparatingFoldPane(railBounds, railHinge, true, 300f, false))
        assertEquals(320f to 380f, narrowSeparatingFoldPane(railBounds, railHinge, true, 300f, false, 80f))
        val rtlHinge = Rect(380f, 0f, 390f, 800f)
        assertEquals(0f to 380f, narrowSeparatingFoldPane(railBounds, rtlHinge, true, 300f, true, 80f))
    }

    @Test
    fun navigationRailPreservesHeightOnWideEnoughCompactLandscapeWindows() {
        fun rail(width: Int, height: Int, visible: Boolean = true) = useNavigationRail(
            navigationVisible = visible,
            windowWidth = width.dp,
            sizeClass = rootWindowSizeClass(width.dp, height.dp),
        )

        assertTrue(rail(480, 320))
        assertTrue(rail(599, 400))
        assertFalse(rail(479, 320))
        assertFalse(rail(480, 479))
        assertFalse(rail(412, 915))
        assertTrue(rail(600, 900))
        assertFalse(rail(600, 900, visible = false))
    }

    @Test
    fun contentPaneClassUsesAvailableWidthAfterNavigationRatherThanWindowWidth() {
        val window = rootWindowSizeClass(640.dp, 900.dp)
        val pane = rootContentPaneSizeClass(560.dp, 900.dp)

        assertEquals(RootWindowWidthClass.Medium, window.width)
        assertEquals(RootWindowWidthClass.Compact, pane.width)
        assertEquals(2, adaptiveGridColumnCount(2, pane.width))
        assertEquals(RootWindowWidthClass.Medium, rootContentPaneSizeClass(600.dp, 900.dp).width)
        assertEquals(RootWindowWidthClass.Compact, rootContentPaneSizeClass((-1).dp, 900.dp).width)
    }

    @Test
    fun windowSizeClassesKeepPhoneGridsUnchangedAndExpandTabletGrids() {
        val phone = rootWindowSizeClass(412.dp, 915.dp)
        val tablet = rootWindowSizeClass(1280.dp, 800.dp)

        assertEquals(RootWindowWidthClass.Compact, phone.width)
        assertEquals(RootWindowHeightClass.Expanded, phone.height)
        assertEquals(RootWindowWidthClass.Large, tablet.width)
        assertEquals(RootWindowHeightClass.Medium, tablet.height)
        assertTrue(tablet.isLandscape)
        assertFalse(phone.isLandscape)
        assertEquals(2, adaptiveGridColumnCount(2, phone.width))
        assertEquals(5, adaptiveGridColumnCount(2, tablet.width))
        assertEquals(3, adaptiveGridColumnCount(3, phone.width))
        assertEquals(6, adaptiveGridColumnCount(3, tablet.width))
    }

    @Test
    fun libraryNavigationFallbackUsesTheCorrectScreenName() {
        assertEquals("Library", DefaultTopLevelDestinations.single { it.route == ALBUMS_ROUTE }.contentDescription)
    }
    @Test
    fun playlistPickerTabsUseTheSelectedLanguage() {
        assertEquals(listOf("Utwory", "Albumy", "Artyści"), PlaylistPickerTab.entries.map { it.label(AppLanguage.Polish) })
        AppLanguage.entries.forEach { language ->
            PlaylistPickerTab.entries.forEach { assertTrue(it.label(language).isNotBlank()) }
        }
    }
    @Test
    fun upscalerIsRegisteredAsASettingsDetailScreen() {
        assertTrue(UPSCALER_ROUTE in RootRouteRegistry.registeredPatterns)
        assertEquals(1, ElovaireNavigationTransitions.depthOf(UPSCALER_ROUTE))
        assertEquals("upscaler", rootPerformanceRouteLabel(UPSCALER_ROUTE))
        val visibility = rootChromeVisibility(UPSCALER_ROUTE, false, false, true, PlayerLayerState.Compact)
        assertFalse(visibility.showGlobalNowPlaying)
    }

    @Test
    fun serverSettingsIsRegisteredAsASettingsDetailScreen() {
        assertTrue(SERVER_SETTINGS_ROUTE in RootRouteRegistry.registeredPatterns)
        assertEquals(1, ElovaireNavigationTransitions.depthOf(SERVER_SETTINGS_ROUTE))
        assertEquals("server_settings", rootPerformanceRouteLabel(SERVER_SETTINGS_ROUTE))
        val visibility = rootChromeVisibility(SERVER_SETTINGS_ROUTE, false, false, true, PlayerLayerState.Compact)
        assertFalse(visibility.showGlobalNowPlaying)
    }

    @Test
    fun flatOverlaySkipsRuntimeHazeWhileNormalSurfacesKeepIt() {
        assertFalse(shouldApplyDynamicBackdropHaze(31, flatOverlay = true, hazeStateAvailable = true))
        assertTrue(shouldApplyDynamicBackdropHaze(31, flatOverlay = false, hazeStateAvailable = true))
        assertFalse(shouldApplyDynamicBackdropHaze(30, flatOverlay = false, hazeStateAvailable = true))
        assertFalse(shouldApplyDynamicBackdropHaze(31, flatOverlay = false, hazeStateAvailable = false))
    }

    @Test
    fun rootChromeVisibility_showsTopLevelChromeForTopLevelRoutes() {
        val visibility = rootChromeVisibility(
            currentRoute = HOME_ROUTE,
            keyboardVisible = false,
            searchQueryActive = false,
            currentSongPresent = true,
            playerLayerState = PlayerLayerState.Compact,
        )

        assertTrue(visibility.showTopLevelChrome)
        assertTrue(visibility.showBottomNavigation)
        assertTrue(visibility.canHostCompactNowPlaying)
        assertTrue(visibility.showGlobalNowPlaying)
        assertFalse(visibility.showPlayerOverlay)
    }

    @Test
    fun rootChromeVisibility_hidesCompactPlayerForSearchTyping() {
        val visibility = rootChromeVisibility(
            currentRoute = SEARCH_ROUTE,
            keyboardVisible = false,
            searchQueryActive = true,
            currentSongPresent = true,
            playerLayerState = PlayerLayerState.Compact,
        )

        assertTrue(visibility.hideCompactNowPlaying)
        assertFalse(visibility.reserveCompactNowPlayingSpace)
        assertFalse(visibility.showGlobalNowPlaying)
    }

    @Test
    fun rootChromeVisibility_hidesCompactPlayerForArtistInfoOverlay() {
        val visibility = rootChromeVisibility(
            currentRoute = "$ARTIST_ROUTE/{artistName}",
            keyboardVisible = false,
            searchQueryActive = false,
            currentSongPresent = true,
            playerLayerState = PlayerLayerState.Compact,
            artistInfoOverlayVisible = true,
        )

        assertTrue(visibility.showBottomNavigation)
        assertFalse(visibility.showGlobalNowPlaying)
    }

    @Test
    fun rootChromeVisibility_tracksExpandedAndReturningPlayerStates() {
        val expanded = rootChromeVisibility(
            currentRoute = HOME_ROUTE,
            keyboardVisible = false,
            searchQueryActive = false,
            currentSongPresent = true,
            playerLayerState = PlayerLayerState.Expanded,
        )
        val returning = rootChromeVisibility(
            currentRoute = HOME_ROUTE,
            keyboardVisible = false,
            searchQueryActive = false,
            currentSongPresent = true,
            playerLayerState = PlayerLayerState.ReturningToCompact,
        )

        assertTrue(expanded.showPlayerOverlay)
        assertFalse(expanded.showGlobalNowPlaying)
        assertTrue(returning.reenteringFromPlayer)
        assertTrue(returning.showGlobalNowPlaying)
    }

    @Test
    fun rootScaffoldPadding_reservesChromeAndMiniPlayerSpace() {
        val padding = rootScaffoldPadding(
            showTopLevelChrome = true,
            showBottomNavigation = true,
            reserveCompactNowPlayingSpace = true,
            topBarHeight = 64.dp,
            innerTopPadding = 10.dp,
            bottomNavHeight = 72.dp,
        )

        assertEquals(64.dp + ElovaireSpacing.topBarToFirstContentGap, padding.topContent)
        assertEquals(
            72.dp + ElovaireSpacing.miniPlayerReservedHeight + ElovaireSpacing.scrollTailPadding,
            padding.bottomContent,
        )
        assertEquals(padding.bottomContent, padding.detailBottom)
    }

    @Test
    fun rootSharedTopBarSpec_exposesPlaylistCreateActionOnlyOnPlaylistsRoute() {
        val playlistsSpec = rootSharedTopBarSpec(
            currentRoute = PLAYLISTS_ROUTE,
            showTopLevelChrome = true,
            language = AppLanguage.English,
            onRequestCreatePlaylist = {},
            onOpenMenu = {},
        ) as SharedTopBarSpec.Unified
        val homeSpec = rootSharedTopBarSpec(
            currentRoute = HOME_ROUTE,
            showTopLevelChrome = true,
            language = AppLanguage.English,
            onRequestCreatePlaylist = {},
            onOpenMenu = {},
        ) as SharedTopBarSpec.Unified

        assertEquals("Create playlist", playlistsSpec.supplementalActionContentDescription)
        val polishSpec = rootSharedTopBarSpec(PLAYLISTS_ROUTE, true, AppLanguage.Polish, {}, {}) as SharedTopBarSpec.Unified
        assertEquals("Utwórz playlistę", polishSpec.supplementalActionContentDescription)
        AppLanguage.entries.forEach { language ->
            val spec = rootSharedTopBarSpec(PLAYLISTS_ROUTE, true, language, {}, {}) as SharedTopBarSpec.Unified
            assertTrue("Missing playlist action label for $language", !spec.supplementalActionContentDescription.isNullOrBlank())
            if (language != AppLanguage.English) {
                assertTrue("English playlist action label for $language", spec.supplementalActionContentDescription != "Create playlist")
            }
        }
        assertTrue(playlistsSpec.onSupplementalAction != null)
        assertEquals(null, homeSpec.supplementalActionContentDescription)
        assertEquals(null, homeSpec.onSupplementalAction)
        assertEquals(null, rootSharedTopBarSpec(HOME_ROUTE, showTopLevelChrome = false, AppLanguage.English, {}, {}))
    }

    @Test
    fun topBarMotionDirection_tracksSemanticDepth() {
        val unified = SharedTopBarSpec.Unified(
            title = "Home",
            showSettings = true,
            onOpenMenu = {},
        )
        val back = SharedTopBarSpec.Back(
            title = "Settings",
            onBack = {},
        )
        val detail = SharedTopBarSpec.Detail(
            title = "Album",
            subtitle = "Artist",
            onBack = {},
        )

        assertEquals(TopBarMotionDirection.Forward, topBarMotionDirection(unified, back))
        assertEquals(TopBarMotionDirection.Forward, topBarMotionDirection(back, detail))
        assertEquals(TopBarMotionDirection.Back, topBarMotionDirection(detail, back))
        assertEquals(TopBarMotionDirection.Back, topBarMotionDirection(back, unified))
        assertEquals(TopBarMotionDirection.Lateral, topBarMotionDirection(back, back.copy(title = "About")))
    }
}
