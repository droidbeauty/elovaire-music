package elovaire.music.droidbeauty.app.ui.screens

import androidx.activity.BackEventCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RootNavigationBackGuardTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun nestedDetailsReturnToTheOriginalArtworkAfterSourceDisposal() {
        lateinit var state: RootNavigationState
        var token = 0L
        var sharedMotionActive: () -> Boolean = { false }
        rule.setContent {
            val current = rememberRootNavigationState(rememberNavController())
            SideEffect { state = current }
            RootNavigationHost(current, rememberMotionTransitions()) {
                composable(HOME_ROUTE) {
                    AlbumTransitionContent(this) {
                        val scope = requireNotNull(LocalAlbumSharedTransitionScope.current)
                        SideEffect { sharedMotionActive = { scope.isTransitionActive } }
                        LazyRow {
                            items(2, key = { it }) { index ->
                                val source = rememberAlbumArtworkToken(7L)
                                if (index == 1) SideEffect { token = source }
                                Box(Modifier.size(48.dp).albumSharedArtwork(7L, source))
                            }
                        }
                    }
                }
                composable(RootRouteRegistry.ALBUM) { entry ->
                    AlbumTransitionContent(this, entry.detailOrigin().artworkToken) {
                        Box(Modifier.size(200.dp).albumSharedArtwork(7L, destination = true))
                    }
                }
                composable(RootRouteRegistry.PLAYLIST) { Text("Playlist") }
            }
        }
        rule.waitForIdle()
        val origin = ExpandOrigin(0.25f, 0.75f, token)
        rule.runOnIdle { state.openTile(Routes.album(7L), origin) }
        rule.runOnIdle { state.openTile(Routes.playlist(2L), ExpandOrigin(0.8f, 0.2f)) }
        rule.runOnIdle { state.navigateUp() }
        rule.runOnIdle {
            assertEquals(origin, state.navController.currentBackStackEntry?.detailOrigin())
        }
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { state.navigateUp() }
            rule.mainClock.advanceTimeBy(96)
            rule.runOnIdle {
                assertEquals(origin.artworkToken, token)
                assertTrue(sharedMotionActive())
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.runOnIdle { assertFalse(sharedMotionActive()) }
    }

    @Test
    fun rapidTabsAndBackSettleAtHome() {
        lateinit var state: RootNavigationState
        rule.setContent {
            val current = rememberRootNavigationState(rememberNavController())
            SideEffect { state = current }
            RootNavigationHost(current, rememberMotionTransitions()) {
                composable(HOME_ROUTE) { Text("Home") }
                composable(ALBUMS_ROUTE) { Text("Library") }
                composable(PLAYLISTS_ROUTE) { Text("Playlists") }
                composable(SEARCH_ROUTE) { Text("Search") }
            }
        }
        rule.mainClock.autoAdvance = false
        try {
            repeat(40) { index ->
                rule.runOnUiThread {
                    state.navigateTo(ALBUMS_ROUTE)
                    state.navigateTo(PLAYLISTS_ROUTE)
                    state.navigateTo(SEARCH_ROUTE)
                    rule.activity.onBackPressedDispatcher.onBackPressed()
                }
                rule.mainClock.advanceTimeBy(if (index % 2 == 0) 16 else 250)
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(HOME_ROUTE, state.navController.currentBackStackEntry?.destination?.route)
        }
    }

    @Test
    fun settledBackReturnsHomeAndReleasesTheHandler() {
        lateinit var state: RootNavigationState
        rule.setContent {
            val current = rememberRootNavigationState(rememberNavController())
            SideEffect { state = current }
            RootNavigationHost(current, rememberMotionTransitions()) {
                composable(HOME_ROUTE) { Text("Home") }
                composable(ALBUMS_ROUTE) { Text("Library") }
            }
        }
        rule.runOnUiThread { state.navigateTo(ALBUMS_ROUTE) }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(ALBUMS_ROUTE, state.navController.currentBackStackEntry?.destination?.route)
        }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(HOME_ROUTE, state.navController.currentBackStackEntry?.destination?.route)
            assertFalse(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
        }
    }

    @Test
    fun systemBackCommitsNavigation() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val navigationMode = android.provider.Settings.Secure.getInt(
            rule.activity.contentResolver, "navigation_mode", -1,
        )
        val samsungGestureType = android.provider.Settings.Global.getInt(
            rule.activity.contentResolver, "navigation_bar_gesture_detail_type", 0,
        )
        lateinit var state: RootNavigationState
        rule.setContent {
            val current = rememberRootNavigationState(rememberNavController())
            SideEffect { state = current }
            RootNavigationHost(current, rememberMotionTransitions()) {
                composable(HOME_ROUTE) { Text("Previous screen") }
                composable(ALBUMS_ROUTE) { Text("Current screen") }
            }
        }
        rule.runOnUiThread { state.navigateTo(ALBUMS_ROUTE) }
        rule.waitForIdle()
        if (navigationMode == 2 || (navigationMode == 3 && samsungGestureType == 1)) {
            val y = device.displayHeight / 2
            assertEquals(true, device.swipe(1, y, device.displayWidth / 2, y, 35))
        } else {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(HOME_ROUTE, state.navController.currentBackStackEntry?.destination?.route)
        }
    }

    @Test
    fun predictiveBackCanBeCancelledThenCommitted() {
        lateinit var state: RootNavigationState
        rule.setContent {
            val current = rememberRootNavigationState(rememberNavController())
            SideEffect { state = current }
            RootNavigationHost(current, rememberMotionTransitions()) {
                composable(HOME_ROUTE) { Text("Previous screen") }
                composable(ALBUMS_ROUTE) { Text("Current screen") }
            }
        }
        rule.runOnUiThread { state.navigateTo(ALBUMS_ROUTE) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        try {
            val dispatcher = rule.activity.onBackPressedDispatcher
            rule.runOnUiThread {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
            }
            rule.mainClock.advanceTimeBy(64)
            rule.onNodeWithText("Previous screen").assertExists()
            rule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
            rule.mainClock.advanceTimeBy(1000)
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(ALBUMS_ROUTE, state.navController.currentBackStackEntry?.destination?.route)
        }
        rule.runOnUiThread {
            val dispatcher = rule.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        rule.waitForIdle()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(HOME_ROUTE, state.navController.currentBackStackEntry?.destination?.route)
        }
    }
}
