package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.quality.captureParity
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PickerParityInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()
    private val cacheKey = scrollPositionKey("playlist_picker", uiPhrase(AppLanguage.English, UiPhrase.AddToPlaylist), null)
    private val screen = "picker_parity_scroll"
    private val playlists = List(12) { Playlist(it + 1L, "Evening ${it + 1}", emptyList()) }

    @After
    fun clearPositions() {
        lazyListPositionCache.removeIf { it == cacheKey || it == screen }
        lazyGridPositionCache.removeIf { it == screen }
    }

    @Test
    fun selectionSurvivesInterruptedExitAndCommitsOnlyOnce() {
        clearPositions()
        val visible = mutableStateOf(false)
        val pending = CompletableDeferred<PlaylistMutationResult>()
        val actions = mutableListOf<String>()
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(Modifier.fillMaxSize()) {
                        repeat(12) { index ->
                            AddToPlaylistPickerDialog(
                                visible = index == 7 && visible.value,
                                playlists = playlists,
                                playlistSongsById = emptyMap(),
                                onDismiss = {
                                    actions += "dismiss-$index"
                                    visible.value = false
                                },
                                onPlaylistSelected = {
                                    actions += "select-$index-$it"
                                    pending.await()
                                },
                                onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            )
                        }
                    }
                }
            }
        }
        captureParity(rule, "picker-closed")
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { visible.value = true }
        frame("entry", 96)
        frame("open", 1_000)
        fun choice() = rule.onNodeWithText("Evening 2")
        choice().assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        frame("selected", 400)
        choice().assertIsSelected()
        rule.onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick)
        frame("exit", 80)
        rule.runOnIdle { visible.value = true }
        frame("reverse", 80)
        frame("reopened", 1_000)
        choice().assertIsSelected()
        val add = rule.onNode(hasClickAction() and hasText("Add to playlist"))
        add.performSemanticsAction(SemanticsActions.OnClick)
        frame("pending", 400)
        add.assertIsNotEnabled()
        rule.runOnIdle { pending.complete(PlaylistMutationResult.Success(2L)) }
        frame("commit", 1_000)
        choice().assertDoesNotExist()
        rule.runOnIdle { visible.value = true }
        frame("return-entry", 96)
        frame("return", 1_000)
        choice().assertIsSelected()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("New playlist").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.waitForIdle()
        device.pressBack()
        rule.waitForIdle()
        if (rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()) {
            device.waitForIdle()
            device.pressBack()
        }
        choice().assertIsDisplayed()
        rule.onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick)
        choice().assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(listOf("dismiss-7", "select-7-2", "dismiss-7", "dismiss-7"), actions)
        }
        if (InstrumentationRegistry.getArguments().getString("parity") == "true") {
            val files = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
            File(files, "parity/picker-actions.txt").writeText(actions.joinToString("\n"))
        }
    }

    @Test
    fun listAndGridRestoreDeepPositionsAcrossDisposalAndReset() {
        clearPositions()
        val mounted = mutableStateOf(true)
        val reset = mutableStateOf(false)
        lateinit var list: LazyListState
        lateinit var grid: LazyGridState
        rule.setContent {
            if (mounted.value) {
                val listState = rememberElovaireLazyListState(screen, resetAtStart = reset.value)
                val gridState = rememberElovaireLazyGridState(screen)
                SideEffect {
                    list = listState
                    grid = gridState
                }
                Column {
                    LazyColumn(Modifier.size(176.dp, 96.dp), state = listState) {
                        items(100, key = { it }, contentType = { "row" }) { Text("List $it", Modifier.height(32.dp)) }
                    }
                    LazyVerticalGrid(GridCells.Fixed(2), Modifier.size(176.dp, 96.dp), state = gridState) {
                        items(100, key = { it }, contentType = { "cell" }) { Text("Grid $it", Modifier.height(32.dp)) }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize())
            }
        }
        rule.runOnIdle {
            list.requestScrollToItem(40, 7)
            grid.requestScrollToItem(52, 4)
        }
        rule.waitUntil(timeoutMillis = 5_000) {
            lazyListPositionCache[screen] == (40 to 7) && lazyGridPositionCache[screen] == (52 to 4)
        }
        rule.runOnIdle {
            list.requestScrollToItem(43, 3)
            grid.requestScrollToItem(60, 6)
        }
        rule.waitForIdle()
        captureParity(rule, "picker-scroll-before")
        rule.runOnIdle { mounted.value = false }
        rule.runOnIdle {
            assertEquals(43 to 3, lazyListPositionCache[screen])
            assertEquals(60 to 6, lazyGridPositionCache[screen])
            mounted.value = true
        }
        rule.runOnIdle {
            assertEquals(43 to 3, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
            assertEquals(60 to 6, grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset)
        }
        captureParity(rule, "picker-scroll-after")
        rule.runOnIdle { reset.value = true }
        rule.runOnIdle {
            assertEquals(0 to 0, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
            mounted.value = false
        }
        rule.waitForIdle()
    }

    private fun frame(label: String, deltaMs: Long) {
        rule.mainClock.advanceTimeBy(deltaMs)
        rule.waitForIdle()
        captureParity(rule, "picker-$label")
    }
}
