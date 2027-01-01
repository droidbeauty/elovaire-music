package elovaire.music.droidbeauty.app.ui.screens

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.chrisbanes.haze.HazeState
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import elovaire.music.droidbeauty.app.ui.theme.rememberElovaireOverscrollFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AdaptiveNavigationRailTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun bottomBarMovesTheLargerIconToTheSelectedTab() {
        var route by mutableStateOf(HOME_ROUTE)
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                BottomNavigationBar(
                    currentRoute = route,
                    suppressEnterAnimation = false,
                    destinations = DefaultTopLevelDestinations,
                    onNavigate = { route = it },
                )
            }
        }
        fun checkSizes(active: String) {
            DefaultTopLevelDestinations.forEach { destination ->
                val icon = rule.onNodeWithTag("bottom_nav_${destination.route}", useUnmergedTree = true)
                val bounds = icon.getBoundsInRoot()
                val size = if (destination.route == active) 22f else 20f
                assertEquals(size, (bounds.right - bounds.left).value, 0.5f)
                assertEquals(size, (bounds.bottom - bounds.top).value, 0.5f)
                assertEquals(34f, (bounds.top + bounds.bottom).value / 2f, 0.5f)
            }
        }
        checkSizes(HOME_ROUTE)
        rule.onNodeWithTag("bottom_nav_$SEARCH_ROUTE", useUnmergedTree = true).performClick()
        checkSizes(SEARCH_ROUTE)
    }

    @Test
    fun railSpaceIsConsideredBeforeChoosingFoldPanes() {
        val display = rule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = rule.activity.resources.configuration.fontScale,
        )
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(310.dp.toPx(), 0f, 320.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(LocalDensity provides fixtureDensity, LocalRootWindowHinges provides RootWindowHinges(book = hinge, bookSeparating = true)) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(700.dp).height(800.dp)) {
                        ElovaireRootShell(
                            overscrollFactory = rememberElovaireOverscrollFactory(), songMenuActions = SongMenuActions(),
                            chromeHazeState = remember { HazeState() },
                            sharedBackIconPainter = remember { ColorPainter(Color.Transparent) },
                            sharedTopMenuIconPainter = remember { ColorPainter(Color.Transparent) },
                            appLanguage = AppLanguage.English,
                            chromeVisibility = rootChromeVisibility(HOME_ROUTE, false, false, false, PlayerLayerState.Compact),
                            sharedTopBarController = remember { SharedTopBarController() }, navHostBlur = 0.dp, navHostScrimAlpha = 0f,
                            routeHost = { _, modifier -> Box(modifier.testTag("rail_safe_route")) },
                            chromeHost = {}, overlayHost = {}, playerLayerHost = {},
                        )
                    }
                }
            }
        }
        val bounds = rule.onNodeWithTag("rail_safe_route").getUnclippedBoundsInRoot()
        assertTrue("Content must use the pane clear of the hinge: $bounds", bounds.left.value >= 320f)
    }

    @Test
    fun narrowFoldKeepsRootChromeInSafePaneWithoutLosingDraft() {
        val display = rule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = rule.activity.resources.configuration.fontScale,
        )
        var separating by mutableStateOf(true)
        var wideBook by mutableStateOf(false)
        var paired by mutableStateOf(false)
        var tabletop by mutableStateOf(false)
        rule.setContent {
            val density = fixtureDensity
            val start = if (wideBook) 410.dp else 200.dp
            val hinge = with(density) { Rect(start.toPx(), 0f, (start + 10.dp).toPx(), 10_000.dp.toPx()) }
            val hinges = if (tabletop) with(density) {
                RootWindowHinges(tabletop = Rect(0f, 390.dp.toPx(), 840.dp.toPx(), 410.dp.toPx()))
            } else RootWindowHinges(book = hinge, bookSeparating = separating)
            CompositionLocalProvider(LocalDensity provides fixtureDensity, LocalRootWindowHinges provides hinges) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(840.dp).height(800.dp)) {
                        ElovaireRootShell(
                            supportsBookPanes = paired,
                            overscrollFactory = rememberElovaireOverscrollFactory(), songMenuActions = SongMenuActions(),
                            chromeHazeState = remember { HazeState() },
                            sharedBackIconPainter = remember { ColorPainter(Color.Transparent) },
                            sharedTopMenuIconPainter = remember { ColorPainter(Color.Transparent) },
                            appLanguage = AppLanguage.English,
                            chromeVisibility = rootChromeVisibility(HOME_ROUTE, false, false, false, PlayerLayerState.Compact),
                            sharedTopBarController = remember { SharedTopBarController() }, navHostBlur = 0.dp, navHostScrimAlpha = 0f,
                            routeHost = { _, modifier ->
                                var draft by rememberSaveable { mutableStateOf("") }
                                Box(modifier.testTag("safe_route")) {
                                    BasicTextField(draft, { draft = it }, Modifier.testTag("draft"))
                                }
                            },
                            chromeHost = { layout ->
                                Text("Chrome", Modifier.align(Alignment.TopStart).width(layout.contentPaneWidth).testTag("safe_chrome"))
                            },
                            overlayHost = { Text("Overlay", Modifier.align(Alignment.BottomEnd).testTag("safe_overlay")) },
                            playerLayerHost = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag("draft").performTextInput("Unfinished")
        listOf("safe_route", "safe_chrome", "safe_overlay").forEach { tag ->
            assertTrue("$tag must remain on the safe side", rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value >= 210f)
        }
        rule.runOnIdle { separating = false }
        rule.onNodeWithTag("draft").assertTextContains("Unfinished")
        assertTrue(rule.onNodeWithTag("safe_route").getUnclippedBoundsInRoot().left.value < 210f)
        rule.runOnIdle { separating = true }
        rule.onNodeWithTag("draft").assertTextContains("Unfinished")
        assertTrue(rule.onNodeWithTag("safe_route").getUnclippedBoundsInRoot().left.value >= 210f)
        rule.runOnIdle { wideBook = true }
        assertTrue(rule.onNodeWithTag("safe_route").getUnclippedBoundsInRoot().right.value <= 410f)
        rule.runOnIdle { paired = true }
        assertTrue(rule.onNodeWithTag("safe_route").getUnclippedBoundsInRoot().right.value > 420f)
        assertTrue(rule.onNodeWithTag("safe_chrome").getUnclippedBoundsInRoot().right.value <= 410f)
        rule.runOnIdle { tabletop = true }
        listOf("safe_route", "safe_chrome", "safe_overlay").forEach { tag ->
            assertTrue(rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().bottom.value <= 390f)
        }
        rule.onNodeWithTag("draft").assertTextContains("Unfinished")
    }

    @Test
    fun reportsRealTabletopHingeOnHalfOpenFoldable() {
        assumeTrue(
            InstrumentationRegistry.getArguments().getString("class")
                ?.contains("#reportsRealTabletopHingeOnHalfOpenFoldable") == true,
        )
        val observed = AtomicReference<RootWindowHinges?>(null)
        rule.setContent {
            val hinges = rememberWindowHinges()
            SideEffect { observed.set(hinges) }
            Text(if (hinges.tabletop != null) "tabletop hinge" else "no tabletop hinge")
        }
        rule.waitUntil(15_000L) { observed.get()?.ready == true }
        val sensors = rule.activity.getSystemService(SensorManager::class.java)
        assumeTrue("Requires a real or emulated foldable posture", observed.get()?.tabletop != null || sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) != null)
        rule.waitUntil(15_000L) {
            rule.onAllNodesWithText("tabletop hinge").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("tabletop hinge").assertIsDisplayed()
    }

    @Test
    fun compactLandscapeUsesRailInTheActualRootShell() {
        rule.setContent {
            CompositionLocalProvider(LocalRootWindowHinges provides RootWindowHinges()) {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredWidth(520.dp).height(320.dp)) {
                    ElovaireRootShell(
                        overscrollFactory = rememberElovaireOverscrollFactory(),
                        songMenuActions = SongMenuActions(),
                        chromeHazeState = remember { HazeState() },
                        sharedBackIconPainter = remember { ColorPainter(Color.Transparent) },
                        sharedTopMenuIconPainter = remember { ColorPainter(Color.Transparent) },
                        appLanguage = AppLanguage.English,
                        chromeVisibility = rootChromeVisibility(HOME_ROUTE, false, false, false, PlayerLayerState.Compact),
                        sharedTopBarController = remember { SharedTopBarController() },
                        navHostBlur = 0.dp,
                        navHostScrimAlpha = 0f,
                        routeHost = { _, modifier -> Box(modifier) },
                        chromeHost = { layout -> Text(if (layout.showNavigationRail) "rail" else "bottom") },
                        overlayHost = {},
                        playerLayerHost = {},
                    )
                }
            }
            }
        }

        rule.onNodeWithText("rail").assertIsDisplayed()
    }

    @Test
    fun allDestinationsRemainReachableInShortWindows() {
        var destination: String? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(Modifier.width(80.dp).height(160.dp)) {
                    TabletNavigationRail(
                        currentRoute = HOME_ROUTE,
                        destinations = DefaultTopLevelDestinations,
                        onNavigate = { destination = it },
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }

        listOf(
            "Search" to SEARCH_ROUTE,
            "Playlists" to PLAYLISTS_ROUTE,
            "Library" to ALBUMS_ROUTE,
            "Home" to HOME_ROUTE,
        ).forEach { (label, route) ->
            rule.onNodeWithContentDescription(label).performScrollTo().assertIsDisplayed().performClick()
            rule.runOnIdle { assertEquals(route, destination) }
        }
    }
}
