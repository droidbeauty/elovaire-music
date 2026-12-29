package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScrollOwnerInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun disposingHiddenPickerRowsCannotOverwriteTheActivePickerPosition() {
        val title = uiPhrase(AppLanguage.English, UiPhrase.AddToPlaylist)
        val cacheKey = scrollPositionKey("playlist_picker", title, null)
        val rows = mutableStateOf(true)
        val original = lazyListPositionCache[cacheKey]
        try {
            lazyListPositionCache[cacheKey] = 0 to 0
            rule.setContent {
                Spacer(Modifier.fillMaxSize())
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    if (rows.value) {
                        repeat(12) {
                            AddToPlaylistPickerDialog(
                                visible = false,
                                playlists = emptyList(),
                                playlistSongsById = emptyMap(),
                                onDismiss = {},
                                onPlaylistSelected = { PlaylistMutationResult.InvalidInput },
                            )
                        }
                    }
                }
            }
            rule.runOnIdle {
                lazyListPositionCache[cacheKey] = 8 to 5
                rows.value = false
            }
            rule.runOnIdle { assertEquals(8 to 5, lazyListPositionCache[cacheKey]) }
        } finally {
            if (original == null) lazyListPositionCache.removeIf { it == cacheKey }
            else lazyListPositionCache[cacheKey] = original
        }
    }

    @Test
    fun overlappingListsHandOffPositionAndIgnoreAStaleWriterAndItsDisposal() {
        val screen = "overlap_position_fixture"
        val firstVisible = mutableStateOf(true)
        val secondVisible = mutableStateOf(false)
        lateinit var first: LazyListState
        lateinit var second: LazyListState
        try {
            rule.setContent {
                Column(Modifier.fillMaxSize()) {
                    if (firstVisible.value) {
                        val state = rememberElovaireLazyListState(screen)
                        SideEffect { first = state }
                        FixtureList(state)
                    }
                    if (secondVisible.value) {
                        val state = rememberElovaireLazyListState(screen)
                        SideEffect { second = state }
                        FixtureList(state)
                    }
                }
            }
            rule.runOnIdle { first.requestScrollToItem(12, 4) }
            rule.waitUntil(timeoutMillis = 5_000) { lazyListPositionCache[screen] == (12 to 4) }
            rule.runOnIdle { secondVisible.value = true }
            rule.runOnIdle {
                assertEquals(12 to 4, second.firstVisibleItemIndex to second.firstVisibleItemScrollOffset)
                second.requestScrollToItem(37, 5)
            }
            rule.waitUntil(timeoutMillis = 5_000) { lazyListPositionCache[screen] == (37 to 5) }
            rule.runOnIdle { first.requestScrollToItem(50, 1) }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(300)
            rule.runOnIdle {
                assertEquals(37 to 5, lazyListPositionCache[screen])
                firstVisible.value = false
            }
            rule.runOnIdle {
                assertEquals(37 to 5, lazyListPositionCache[screen])
                lazyListPositionCache.removeIf { it == screen }
                secondVisible.value = false
            }
            rule.runOnIdle { assertNull(lazyListPositionCache[screen]) }
        } finally {
            lazyListPositionCache.removeIf { it == screen }
        }
    }

    @Test
    fun newerListDisposalAndResetCannotBeUndoneByOlderList() {
        val screen = "reverse_disposal_fixture"
        val showSecond = mutableStateOf(false)
        lateinit var first: LazyListState
        lateinit var second: LazyListState
        try {
            rule.setContent {
                Column {
                    val original = rememberElovaireLazyListState(screen)
                    SideEffect { first = original }
                    FixtureList(original)
                    if (showSecond.value) {
                        val replacement = rememberElovaireLazyListState(screen)
                        SideEffect { second = replacement }
                        FixtureList(replacement)
                    }
                }
            }
            rule.runOnIdle {
                first.requestScrollToItem(12, 4)
                showSecond.value = true
            }
            rule.runOnIdle {
                assertEquals(12 to 4, second.firstVisibleItemIndex to second.firstVisibleItemScrollOffset)
                second.requestScrollToItem(37, 5)
            }
            rule.runOnIdle { showSecond.value = false }
            rule.runOnIdle { first.requestScrollToItem(44, 2) }
            rule.mainClock.advanceTimeBy(300)
            rule.runOnIdle {
                assertEquals(37 to 5, lazyListPositionCache[screen])
                lazyListPositionCache.removeIf { it == screen }
                first.requestScrollToItem(48, 3)
            }
            rule.mainClock.advanceTimeBy(300)
            rule.runOnIdle { assertNull(lazyListPositionCache[screen]) }
        } finally {
            lazyListPositionCache.removeIf { it == screen }
        }
    }

    @Test
    fun reselectingTabKeepsCurrentListAvailableForLaterHandoff() {
        val screen = "reselect_fixture"
        val version = mutableStateOf(0L)
        val overlap = mutableStateOf(false)
        lateinit var active: LazyListState
        lateinit var incoming: LazyListState
        try {
            rule.setContent {
                Column {
                    val current = rememberElovaireLazyListState(screen, scrollRequestVersion = version.value)
                    SideEffect { active = current }
                    FixtureList(current)
                    if (overlap.value) {
                        val next = rememberElovaireLazyListState(screen)
                        SideEffect { incoming = next }
                        FixtureList(next)
                    }
                }
            }
            rule.runOnIdle { active.requestScrollToItem(18, 3) }
            rule.runOnIdle {
                lazyListPositionCache.removeIf { it == screen }
                version.value++
                active.requestScrollToItem(0)
            }
            rule.runOnIdle {
                assertEquals(0 to 0, lazyListPositionCache[screen])
                active.requestScrollToItem(27, 6)
                overlap.value = true
            }
            rule.runOnIdle {
                assertEquals(27 to 6, incoming.firstVisibleItemIndex to incoming.firstVisibleItemScrollOffset)
            }
        } finally {
            lazyListPositionCache.removeIf { it == screen }
        }
    }

    @androidx.compose.runtime.Composable
    private fun FixtureList(state: LazyListState) {
        LazyColumn(Modifier.size(176.dp, 96.dp), state = state) {
            items(100, key = { it }, contentType = { "row" }) { Spacer(Modifier.height(32.dp)) }
        }
    }
}
