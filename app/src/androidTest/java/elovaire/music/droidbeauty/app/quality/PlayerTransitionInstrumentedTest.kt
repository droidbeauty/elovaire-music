package elovaire.music.droidbeauty.app.quality

import androidx.activity.OnBackPressedCallback
import android.net.Uri
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressState
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.interaction.CompactBarPull
import elovaire.music.droidbeauty.app.ui.motion.MotionRuntime
import elovaire.music.droidbeauty.app.ui.motion.MotionRuntimeProvider
import elovaire.music.droidbeauty.app.ui.screens.LyricsEditorUiState
import elovaire.music.droidbeauty.app.ui.screens.LyricsUiState
import elovaire.music.droidbeauty.app.ui.screens.NowPlayingScreen
import elovaire.music.droidbeauty.app.ui.screens.NowPlayingTransitionSnapshot
import elovaire.music.droidbeauty.app.ui.screens.PlayerUiState
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerTransitionInstrumentedTest {
    @get:Rule val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun playerWithoutDockSnapshotDismissesImmediately() {
        val song = motionSong()
        val playback = motionPlayback()
        val chapters = motionChapters()
        var dismissals = 0
        var reopenImmediately = false
        var underlyingBacks = 0
        val underlyingBack = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { underlyingBacks++ }
        }
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.addCallback(composeRule.activity, underlyingBack)
        }
        val visible = mutableStateOf(true)
        val generation = mutableLongStateOf(0L)
        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    NowPlayingScreen(
                        playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = visible.value,
                        playerUiState = PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0),
                        enrichedSongsById = mapOf(song.id to song), audiobookSettings = AudiobookSettings(),
                        isFavorite = false, playlists = emptyList(), lyricsUiState = LyricsUiState.Loading,
                        lyricsEditorUiState = LyricsEditorUiState(), activeLyricsLineIndex = remember { mutableIntStateOf(-1) },
                        onLyricsVisibilityChanged = {}, onSaveLyrics = {}, onClearLyricsEditorError = {},
                        onBack = {
                            dismissals++
                            visible.value = false
                            generation.longValue++
                            if (reopenImmediately) {
                                visible.value = true
                                generation.longValue++
                            }
                        }, onOpenCurrentAlbum = {}, onTogglePlayback = {}, onSkipPrevious = {},
                        onSkipNext = {}, onCycleRepeatMode = {}, onToggleShuffle = {}, onToggleFavorite = {},
                        onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                        onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = null,
                        presentationGeneration = generation.longValue,
                    )
                }
            }
        }
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.mainClock.advanceTimeBy(600)
            val expanded = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
                down(center)
                moveBy(Offset(0f, 150f))
            }
            composeRule.mainClock.advanceTimeByFrame()
            val dragged = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            assertEquals((expanded.right - expanded.left).value, (dragged.right - dragged.left).value, 1f)
            composeRule.onNodeWithTag("player_queue_artwork").performTouchInput { cancel() }
            composeRule.mainClock.advanceTimeBy(600)
            composeRule.onNodeWithContentDescription("Minimize").performClick()
            composeRule.onNodeWithContentDescription("Minimize").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle { assertEquals(1, dismissals) }
            composeRule.runOnIdle {
                composeRule.activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(1, underlyingBacks)
            }
            composeRule.runOnIdle { visible.value = true; generation.longValue++ }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithContentDescription("Lyrics").performClick()
            composeRule.mainClock.advanceTimeBy(600)
            composeRule.runOnIdle { visible.value = false; generation.longValue++ }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle {
                composeRule.activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(2, underlyingBacks)
            }
            composeRule.runOnIdle { visible.value = true; generation.longValue++ }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithContentDescription("Hide lyrics").performClick()
            composeRule.mainClock.advanceTimeBy(600)
            composeRule.onNodeWithContentDescription("Minimize").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle { assertEquals(2, dismissals) }
            composeRule.runOnIdle {
                visible.value = true
                generation.longValue++
                reopenImmediately = true
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithContentDescription("Minimize").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithContentDescription("Minimize").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle { assertEquals(4, dismissals) }
        } finally {
            composeRule.mainClock.autoAdvance = true
            composeRule.runOnUiThread { underlyingBack.remove() }
        }
    }

    @Test
    fun firstEntryAndQueueArtworkMoveContinuously() = exercisePlayerEntry(null)

    @Test
    fun openingPullTracksReversalsUntilRelease() = exercisePlayerEntry(CompactBarPull())

    private fun verifyOpeningPull(pull: CompactBarPull) {
        fun dragTo(dp: Float): Float {
            composeRule.runOnUiThread { pull.distancePx = dp * composeRule.density.density }
            composeRule.mainClock.advanceTimeBy(400)
            return composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot().top.value
        }
        val low = dragTo(60f)
        val high = dragTo(170f)
        assertTrue(high < low)
        assertEquals(low, dragTo(60f), 1f)
        assertEquals(high, dragTo(170f), 1f)
        composeRule.runOnUiThread { pull.finish(0f) }
        composeRule.mainClock.advanceTimeBy(600)
        assertTrue(composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot().top.value < high)
    }

    private fun exercisePlayerEntry(pull: CompactBarPull?) {
        val song = motionSong()
        val playback = motionPlayback()
        val chapters = motionChapters()
        val playerState = mutableStateOf(PlayerUiState())
        val visible = mutableStateOf(true)
        val generation = mutableLongStateOf(0L)
        var dismissals = 0
        val runtime = mutableStateOf(MotionRuntime(1f))
        val snapshot = dockSnapshot(song.id).copy(pull = pull)
        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                MotionRuntimeProvider(runtime.value) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        NowPlayingScreen(
                            playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = visible.value,
                            playerUiState = playerState.value, enrichedSongsById = mapOf(song.id to song),
                            audiobookSettings = AudiobookSettings(), isFavorite = false, playlists = emptyList(),
                            lyricsUiState = LyricsUiState.Loading, lyricsEditorUiState = LyricsEditorUiState(),
                            activeLyricsLineIndex = remember { mutableIntStateOf(-1) }, onLyricsVisibilityChanged = {},
                            onSaveLyrics = {}, onClearLyricsEditorError = {}, onBack = {
                                dismissals++
                                visible.value = false
                                generation.longValue++
                            }, onOpenCurrentAlbum = {},
                            onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {}, onCycleRepeatMode = {},
                            onToggleShuffle = {}, onToggleFavorite = {},
                            onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                            onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = snapshot,
                            presentationGeneration = generation.longValue,
                        )
                    }
                }
            }
        }
        composeRule.mainClock.autoAdvance = false
        try {
            // The route may mount one frame before its playback state is collected.
            composeRule.onNodeWithTag("player_transition_surface").assertDoesNotExist()
            composeRule.runOnUiThread { playerState.value = PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0) }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            val initial = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("playback_progress_slider", useUnmergedTree = true).assertExists()
            if (pull != null) {
                verifyOpeningPull(pull)
                composeRule.runOnIdle { assertEquals(0, dismissals) }
                return
            }
            composeRule.mainClock.advanceTimeBy(600)
            val expanded = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            assertTrue("First entry should expand from the compact player", initial.right - initial.left < expanded.right - expanded.left)
            capturePhoneLayout("player")
            composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Queue").assertIsDisplayed()
            val startsInTwoPanes = prepareQueueMotionTest()
            val before = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
            composeRule.onNodeWithContentDescription("Queue").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            val start = composeRule.onNodeWithTag("player_queue_artwork", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("Artwork should not jump at queue entry", kotlin.math.abs(start.left.value - before.left.value) < 20f)
            composeRule.mainClock.advanceTimeBy(600)
            val compact = composeRule.onNodeWithTag("player_queue_artwork", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertQueueArtworkWidth(startsInTwoPanes, (before.right - before.left).value, (compact.right - compact.left).value)
            composeRule.onNodeWithTag("now_playing_queue_list").assertIsDisplayed()
            capturePhoneLayout("queue")
            if (!startsInTwoPanes && composeRule.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
                composeRule.onNodeWithContentDescription("Play").assertDoesNotExist()
                var closeQueueFocused = false
                repeat(12) {
                    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_TAB)
                    composeRule.onNode(hasAnyDescendant(hasContentDescription("Play")) and hasClickAction(), useUnmergedTree = true).assertIsNotFocused()
                    closeQueueFocused = closeQueueFocused || composeRule.onAllNodes(
                        hasContentDescription("Close queue") and isFocused(),
                    ).fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue("Keyboard navigation should reach the queue close action", closeQueueFocused)
                composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
                composeRule.mainClock.advanceTimeBy(600)
                composeRule.onNodeWithTag("now_playing_queue_list").assertDoesNotExist()
                composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
                composeRule.onNodeWithContentDescription("Play").performSemanticsAction(SemanticsActions.RequestFocus)
                composeRule.onNodeWithContentDescription("Play").assertIsFocused()
                composeRule.onNodeWithContentDescription("Queue").performClick()
                composeRule.mainClock.advanceTimeBy(600)
                composeRule.onNode(hasAnyDescendant(hasContentDescription("Play")) and hasClickAction(), useUnmergedTree = true).assertIsNotFocused()
            }
            composeRule.onNodeWithContentDescription("Close queue").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            val closing = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
            assertTrue("Artwork should not jump at queue exit", kotlin.math.abs(closing.left.value - compact.left.value) < 20f)
            composeRule.mainClock.advanceTimeBy(600)
            exerciseInterruptedReentryAndGestures(visible, generation) { dismissals }
            verifyReducedMotionDismissal(runtime, visible, generation) { dismissals }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    private fun capturePhoneLayout(screen: String) {
        val directory = requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null))
        directory.resolve("adaptive-phone-$screen.png").outputStream().use {
            composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun dockSnapshot(songId: Long): NowPlayingTransitionSnapshot {
        val display = composeRule.activity.resources.displayMetrics
        val bottom = display.heightPixels.toFloat() - 20f
        return NowPlayingTransitionSnapshot(
            songId,
            Rect(20f, bottom - 80f, display.widthPixels.toFloat() - 20f, bottom),
            Rect(30f, bottom - 70f, 90f, bottom - 10f),
        )
    }

    private fun verifyReducedMotionDismissal(
        runtime: androidx.compose.runtime.MutableState<MotionRuntime>,
        visible: androidx.compose.runtime.MutableState<Boolean>,
        generation: androidx.compose.runtime.MutableLongState,
        dismissals: () -> Int,
    ) {
        composeRule.runOnIdle {
            runtime.value = MotionRuntime(0f)
            visible.value = true
            generation.longValue++
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Minimize").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.runOnIdle { assertEquals(4, dismissals()) }
    }

    private fun exerciseInterruptedReentryAndGestures(
        visible: androidx.compose.runtime.MutableState<Boolean>,
        generation: androidx.compose.runtime.MutableLongState,
        dismissals: () -> Int,
    ) {
        composeRule.onNodeWithContentDescription("Minimize").performClick()
        composeRule.mainClock.advanceTimeBy(100)
        val interrupted = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
        composeRule.runOnIdle { visible.value = false; generation.longValue++ }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.runOnIdle { visible.value = true; generation.longValue++ }
        composeRule.mainClock.advanceTimeByFrame()
        val resumed = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
        assertTrue("Reopening should continue from the interrupted surface", kotlin.math.abs(resumed.left.value - interrupted.left.value) < 20f)
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
            down(center)
        }
        val beforeDrag = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
            moveTo(center + Offset(0f, 30f * composeRule.density.density))
        }
        composeRule.mainClock.advanceTimeByFrame()
        val dragged = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
        assertTrue("Dragging down during reopening should not jump toward the expanded surface: before=$beforeDrag after=$dragged", (dragged.right - dragged.left).value <= (beforeDrag.right - beforeDrag.left).value + 10f)
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput { cancel() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(0, dismissals()) }
        composeRule.onNodeWithContentDescription("Minimize").performClick()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(1, dismissals()) }
        composeRule.onNodeWithTag("playback_progress_slider", useUnmergedTree = true).assertDoesNotExist()
        composeRule.runOnIdle { visible.value = true; generation.longValue++ }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithContentDescription("Minimize").performClick()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(2, dismissals()) }
        composeRule.runOnIdle { visible.value = true; generation.longValue++ }
        composeRule.mainClock.advanceTimeBy(600)
        val swipeDistance = 80f * composeRule.density.density
        // A short pull with a little downward momentum is not a deliberate flick.
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
            swipe(start = center, end = center + Offset(0f, swipeDistance / 2), durationMillis = 220)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(2, dismissals()) }
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
            swipe(start = center, end = center + Offset(0f, swipeDistance), durationMillis = 2500)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(2, dismissals()) }
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
            val origin = center
            down(origin)
            advanceEventTime(400)
            moveTo(origin + Offset(0f, 200f * composeRule.density.density))
            advanceEventTime(20)
            moveTo(origin + Offset(0f, 185f * composeRule.density.density))
            advanceEventTime(20)
            moveTo(origin + Offset(0f, 170f * composeRule.density.density))
            up()
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(2, dismissals()) }
        composeRule.onNodeWithTag("player_queue_artwork").performTouchInput {
            swipe(start = center, end = center + Offset(0f, swipeDistance), durationMillis = 80)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.runOnIdle { assertEquals(3, dismissals()) }
    }

    private fun motionSong() = Song(
        id = 1L, title = "Motion track", isExplicit = false, artist = "Artist", album = "Album",
        releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
        fileName = "motion.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
        discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/motion"), artUri = null,
    )

    private fun motionPlayback(): NowPlayingPlayback {
        val progress = MutableStateFlow(PlaybackProgressState())
        return Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Player motion fixture"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
    }

    private fun motionChapters() = object : AudiobookChapterReader {
        override suspend fun chapters(song: Song): List<AudiobookChapter> = emptyList()
    }

    private fun prepareQueueMotionTest(): Boolean {
        val startsInTwoPanes = composeRule.onAllNodesWithTag("now_playing_queue_list").fetchSemanticsNodes().isNotEmpty()
        if (startsInTwoPanes) {
            composeRule.onNodeWithContentDescription("Close queue").performClick()
            composeRule.mainClock.advanceTimeBy(600)
        }
        return startsInTwoPanes
    }

    private fun assertQueueArtworkWidth(startsInTwoPanes: Boolean, before: Float, after: Float) {
        if (startsInTwoPanes) {
            assertTrue("Artwork should retain its size in two panes", kotlin.math.abs(after - before) < 1f)
        } else {
            assertTrue(after < before)
        }
    }

}
