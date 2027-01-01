package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertTextContains
import elovaire.music.droidbeauty.app.ui.screens.common.EditorTextField
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.assertHeightIsEqualTo
import elovaire.music.droidbeauty.app.domain.model.Song
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import elovaire.music.droidbeauty.app.ui.interaction.mediaContextClick
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdaptiveInputTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun favoriteActionNamesTheAlbumAndTracksItsStateThroughReversal() {
        val favorite = androidx.compose.runtime.mutableStateOf(false)
        var calls = 0
        rule.setContent {
            FavoriteButton(favorite.value, Color.White, albumTitle = "Sky") {
                calls++
                favorite.value = !favorite.value
            }
        }
        val action = rule.onNodeWithContentDescription("Sky")
        rule.mainClock.autoAdvance = false
        try {
            action.assertIsOff().performClick()
            rule.mainClock.advanceTimeBy(32)
            action.assertIsOn().performClick()
            rule.mainClock.advanceTimeBy(32)
            action.assertIsOff()
            assertEquals(2, calls)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun wideSongRowOffersSeparateFavoriteAndMenuTargets() {
        val song = Song(
            id = 1L, title = "Night", artist = "Ensemble", album = "Sky", isExplicit = false,
            releaseYear = 2026, genre = "Ambient", audioFormat = "FLAC", audioQuality = null,
            fileName = "night.flac", albumId = 1L, durationMs = 180000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = android.net.Uri.EMPTY, artUri = null,
        )
        var likes = 0
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalRootWindowSizeClass provides rootContentPaneSizeClass(720.dp, 600.dp),
            ) {
                val scroll = rememberScrollState()
                Box(Modifier.height(180.dp)) {
                    Column(Modifier.verticalScroll(scroll).padding(horizontal = 20.dp)) {
                        HomeRecentSongRow(
                            song, false, onClick = { error("Unexpected play") },
                            onToggleFavorite = { likes++ }, showDivider = false,
                        )
                        Box(Modifier.height(400.dp))
                    }
                    FastScrollbar(scroll, topInset = 0.dp, bottomInset = 0.dp)
                }
            }
        }
        val like = rule.onNodeWithContentDescription("Like song")
        val menu = rule.onNodeWithContentDescription("Song options")
        for (target in listOf(like, menu)) {
            target.assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
        }
        assertTrue(like.fetchSemanticsNode().boundsInRoot.right <= menu.fetchSemanticsNode().boundsInRoot.left)
        val rail = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        assertTrue(menu.fetchSemanticsNode().boundsInRoot.right <= rail.fetchSemanticsNode().boundsInRoot.left)
        like.performTouchInput { click() }
        menu.performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, likes) }
    }

    @Test
    fun playerTransitionsInvalidateOnlyObserversOfTheLayer() {
        lateinit var player: RootPlayerLayerController
        var shellCompositions = 0
        rule.setContent {
            val controller = rememberRootPlayerLayerController(1L, true)
            androidx.compose.runtime.SideEffect {
                player = controller
                shellCompositions++
            }
            PlayerStateProbe(controller)
        }
        val initial = rule.runOnIdle { shellCompositions }
        rule.runOnIdle { player.requestOpen(null) }
        rule.onNodeWithTag(PlayerLayerState.Expanded.name).assertExists()
        rule.runOnIdle { player.hide(returnToCompact = true) }
        rule.onNodeWithTag(PlayerLayerState.ReturningToCompact.name).assertExists()
        rule.runOnIdle { player.finishReturnToCompact() }
        rule.onNodeWithTag(PlayerLayerState.Compact.name).assertExists()
        rule.runOnIdle { assertEquals(initial, shellCompositions) }
    }

    @androidx.compose.runtime.Composable
    private fun PlayerStateProbe(controller: RootPlayerLayerController) {
        Box(Modifier.size(20.dp).testTag(controller.state.name))
    }

    @Test
    fun recreationKeepsOpenPlayerButSettlesInterruptedDismissal() {
        val restoration = StateRestorationTester(rule)
        lateinit var player: RootPlayerLayerController
        restoration.setContent {
            val current = rememberRootPlayerLayerController(1L, true)
            androidx.compose.runtime.SideEffect { player = current }
        }
        rule.runOnIdle { player.requestOpen(null) }
        restoration.emulateSavedInstanceStateRestore()
        rule.runOnIdle {
            assertEquals(PlayerLayerState.Expanded, player.state)
            player.hide(returnToCompact = true)
        }
        rule.runOnIdle { assertEquals(PlayerLayerState.ReturningToCompact, player.state) }
        restoration.emulateSavedInstanceStateRestore()
        rule.runOnIdle { assertEquals(PlayerLayerState.Compact, player.state) }
    }

    @Test
    fun secondaryClickOpensOnlyContextWhileMouseAndTouchKeepTheirPrimaryAction() {
        var plays = 0
        var opens = 0
        rule.setContent {
            Box(Modifier.size(80.dp).testTag("media")
                .mediaContextClick { opens++ }
                .elovaireCombinedClickable(onLongClick = { opens++ }, onClick = { plays++ }))
        }
        val row = rule.onNodeWithTag("media")
        row.performMouseInput { rightClick() }
        rule.runOnIdle {
            assertEquals(1, opens)
            assertEquals(0, plays)
        }
        row.performMouseInput { click() }
        row.performTouchInput { click() }
        rule.runOnIdle {
            assertEquals(1, opens)
            assertEquals(2, plays)
        }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_TAB)
        row.assertIsFocused()
        row.performKeyInput {
            keyDown(Key.ShiftLeft)
            pressKey(Key.F10)
            keyUp(Key.ShiftLeft)
        }
        rule.runOnIdle {
            assertEquals(2, opens)
            assertEquals(2, plays)
        }
    }

    @Test
    fun playerWithoutArtworkUsesContrastingControlsInBothThemes() {
        assertTrue(dockFallbackContentColor(Color(0xFFEBF2FC)).luminance() < 0.1f)
        assertEquals(Color.White, dockFallbackContentColor(Color(0xFF141414)))
    }

    @Test
    fun editorHonorsFilteredAndExternalValuesWithoutEchoingChanges() {
        val value = androidx.compose.runtime.mutableStateOf("12")
        val edits = mutableListOf<String>()
        rule.setContent {
            EditorTextField(
                value = value.value,
                onValueChange = { input ->
                    edits.add(input)
                    value.value = input.filter(Char::isDigit)
                },
                label = "Number",
                modifier = Modifier.testTag("editor"),
            )
        }
        val editor = rule.onNodeWithTag("editor")
        editor.performTextReplacement("123a")
        editor.assertTextContains("123")
        editor.performTextReplacement("123b")
        editor.assertTextContains("123")
        rule.runOnIdle { value.value = "42" }
        editor.assertTextContains("42")
        rule.runOnIdle { assertEquals(listOf("123a", "123b"), edits) }
    }

    @Test
    fun spaceInNestedEditorIsNotAParentClick() {
        var clicks = 0
        val text = androidx.compose.runtime.mutableStateOf("Test")
        rule.setContent {
            Box(Modifier.elovaireClickable { clicks++ }) {
                androidx.compose.foundation.text.BasicTextField(
                    value = text.value,
                    onValueChange = { text.value = it },
                    modifier = Modifier.testTag("editor").size(120.dp),
                )
            }
        }
        val editor = rule.onNodeWithTag("editor", useUnmergedTree = true)
        editor.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        editor.assertIsFocused().performKeyInput { pressKey(Key.Spacebar) }
        rule.runOnIdle {
            assertEquals(0, clicks)
            assertEquals("Test", text.value.trim())
            assertEquals(5, text.value.length)
        }
    }

    @Test
    fun hoverAndTabShowFeedbackWithoutActivatingEitherControl() {
        var clicks = 0
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Row {
                    val base = Modifier.size(60.dp).background(Color.Black)
                    Box(base.testTag("first").elovaireClickable { clicks++ })
                    Box(base.testTag("second").elovaireCombinedClickable { clicks++ })
                }
            }
        }
        val first = rule.onNodeWithTag("first")
        val second = rule.onNodeWithTag("second")
        first.performMouseInput { enter(center) }
        val pixels = first.captureToImage().toPixelMap()
        assertTrue(pixels[pixels.width / 2, pixels.height / 2].red > 0f)
        first.performMouseInput { exit() }
        // Dispatch through Android so the window leaves touch mode.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_TAB)
        first.assertIsFocused()
        val outline = first.captureToImage().toPixelMap()
        assertTrue(outline[1, outline.height / 2].red > 0.5f)
        first.performKeyInput { pressKey(Key.Tab) }
        second.assertIsFocused()
        val cleared = first.captureToImage().toPixelMap()
        assertEquals(0f, cleared[1, cleared.height / 2].red, 0.01f)
        rule.runOnIdle { assertEquals(0, clicks) }
        second.performKeyInput { pressKey(Key.Enter) }
        rule.runOnIdle { assertEquals(1, clicks) }
        second.performKeyInput { pressKey(Key.Spacebar) }
        rule.runOnIdle { assertEquals(2, clicks) }
    }
}
