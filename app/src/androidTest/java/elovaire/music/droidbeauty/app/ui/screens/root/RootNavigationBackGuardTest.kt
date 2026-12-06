package elovaire.music.droidbeauty.app.ui.screens

import androidx.activity.BackEventCompat
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RootNavigationBackGuardTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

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
    fun predictiveBackShowsPreviousScreenAndCanBeCancelled() {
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
    }
}
