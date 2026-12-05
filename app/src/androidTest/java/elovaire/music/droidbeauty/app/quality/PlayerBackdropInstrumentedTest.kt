package elovaire.music.droidbeauty.app.quality

import android.net.Uri
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.lyrics.LyricsLine
import elovaire.music.droidbeauty.app.data.lyrics.LyricsPayload
import elovaire.music.droidbeauty.app.data.lyrics.toLyricsIdentity
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressState
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.screens.LyricsEditorUiState
import elovaire.music.droidbeauty.app.ui.screens.LyricsOverlay
import elovaire.music.droidbeauty.app.ui.screens.LyricsUiState
import elovaire.music.droidbeauty.app.ui.screens.NowPlayingScreen
import elovaire.music.droidbeauty.app.ui.screens.NowPlayingTransitionSnapshot
import elovaire.music.droidbeauty.app.ui.screens.PlayerUiState
import elovaire.music.droidbeauty.app.ui.screens.rememberTabletopHinge
import elovaire.music.droidbeauty.app.ui.screens.rememberBookHinge
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerBackdropInstrumentedTest {
    @get:Rule val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun unsyncedLyricsKeepScrollPositionAfterRestoration() {
        val song = Song(
            id = 1L, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "track.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/track"), artUri = null,
        )
        val progress = MutableStateFlow(PlaybackProgressState())
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Lyrics restoration fixture"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
        val lyrics = LyricsUiState.Ready(
            LyricsPayload((0..40).map { LyricsLine("Restorable lyric $it", it * 1_000L, index = it) }, false),
            song.toLyricsIdentity().cacheKeys.first(),
        )
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    LyricsOverlay(
                        playbackManager = playback, song = song, lyricsUiState = lyrics,
                        lyricsEditorUiState = LyricsEditorUiState(), activeLyricsLineIndex = remember { mutableIntStateOf(-1) },
                        tintColor = androidx.compose.ui.graphics.Color.Black, contentColor = androidx.compose.ui.graphics.Color.White,
                        secondaryContentColor = androidx.compose.ui.graphics.Color.LightGray, isPlaying = false,
                        onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {}, onSeekTo = {}, onHideLyrics = {},
                        onSaveLyrics = {}, onClearLyricsEditorError = {},
                    )
                }
            }
        }
        composeRule.onNodeWithTag("lyrics_lines_list", useUnmergedTree = true).performScrollToIndex(20)
        composeRule.onNodeWithText("Restorable lyric 20").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Restorable lyric 20").assertIsDisplayed()
    }

    @Test
    fun queueAndLyricsRemainOpenAcrossRestorationAndTrackChanges() {
        val song = Song(
            id = 1L, title = "First track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "first.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/first"), artUri = null,
        )
        val second = song.copy(id = 2L, title = "Second track", uri = Uri.parse("content://backdrop-test/second"))
        val queue = listOf(song, second) + (2..29).map { index ->
            song.copy(id = index + 1L, title = "Queued $index", uri = Uri.parse("content://backdrop-test/$index"))
        }
        val progress = MutableStateFlow(PlaybackProgressState())
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Player restoration fixture"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
        val chapters = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = emptyList()
        }
        val playerState = mutableStateOf(PlayerUiState(currentSong = song, queue = queue, currentIndex = 0))
        val hinge = mutableStateOf<Rect?>(null)
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    NowPlayingScreen(
                        playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = true,
                        playerUiState = playerState.value, enrichedSongsById = mapOf(song.id to song, second.id to second),
                        audiobookSettings = AudiobookSettings(), isFavorite = false, playlists = emptyList(),
                        lyricsUiState = LyricsUiState.Empty, lyricsEditorUiState = LyricsEditorUiState(),
                        activeLyricsLineIndex = remember { mutableIntStateOf(-1) }, onLyricsVisibilityChanged = {},
                        onSaveLyrics = {}, onClearLyricsEditorError = {}, onBack = {}, onOpenCurrentAlbum = {},
                        onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {}, onCycleRepeatMode = {},
                        onToggleShuffle = {}, onToggleFavorite = {},
                        onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                        onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = null,
                        tabletopHinge = hinge.value,
                    )
                }
            }
        }

        if (composeRule.onAllNodesWithTag("now_playing_queue_list").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithContentDescription("Queue").performClick()
        }
        composeRule.onNodeWithTag("now_playing_queue_list").performScrollToIndex(20)
        composeRule.onNodeWithText("Queued 20").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithContentDescription("Close queue").assertIsDisplayed()
        composeRule.onNodeWithText("Queued 20").assertIsDisplayed()
        composeRule.runOnIdle {
            playerState.value = PlayerUiState(currentSong = second, queue = queue, currentIndex = 1)
        }
        composeRule.onNodeWithContentDescription("Close queue").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithContentDescription("Hide lyrics").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add lyrics").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("Unfinished lyrics")
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNode(hasSetTextAction()).assertTextContains("Unfinished lyrics")
        composeRule.runOnIdle {
            playerState.value = PlayerUiState(currentSong = song, queue = queue, currentIndex = 0)
        }
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Add lyrics").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Hide lyrics").performClick()
        val hingeTopDp = minOf(450f, composeRule.onRoot().getUnclippedBoundsInRoot().bottom.value - 320f)
        composeRule.runOnIdle {
            val density = composeRule.density.density
            hinge.value = Rect(0f, hingeTopDp * density, 1000f * density, (hingeTopDp + 10f) * density)
        }
        val artworkBounds = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
        val metadataBounds = composeRule.onNodeWithTag("player_primary_metadata").getUnclippedBoundsInRoot()
        val playBounds = composeRule.onNodeWithContentDescription("Play").getUnclippedBoundsInRoot()
        assertTrue("Artwork should remain above the hinge", artworkBounds.bottom.value <= hingeTopDp + 1f / composeRule.density.density)
        assertTrue("Track metadata should remain above the hinge: $metadataBounds",
            metadataBounds.bottom.value <= hingeTopDp + 1f / composeRule.density.density)
        assertTrue("Playback controls should remain below the hinge", playBounds.top.value >= hingeTopDp - 20f)
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        val lyricsBounds = composeRule.onNodeWithTag("lyrics_content_viewport", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hideBounds = composeRule.onNodeWithContentDescription("Hide lyrics").getUnclippedBoundsInRoot()
        assertTrue("Lyrics should remain above the hinge", lyricsBounds.bottom.value <= hingeTopDp + 1f / composeRule.density.density)
        assertTrue("Lyrics controls should remain below the hinge", hideBounds.top.value >= hingeTopDp - 20f)
        composeRule.onNodeWithContentDescription("Hide lyrics").performClick()
        composeRule.onNodeWithContentDescription("Queue").performClick()
        val summaryBounds = composeRule.onNodeWithTag("queue_progress_summary").getUnclippedBoundsInRoot()
        val queueBounds = composeRule.onNodeWithTag("now_playing_queue_list").getUnclippedBoundsInRoot()
        assertTrue("Queue progress should remain above the hinge", summaryBounds.bottom.value <= hingeTopDp + 1f / composeRule.density.density)
        assertTrue("Queue should remain below the hinge", queueBounds.top.value >= hingeTopDp - 20f)
    }

    @Test
    fun firstEntryAndQueueArtworkMoveContinuously() {
        val song = Song(
            id = 1L, title = "Motion track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "motion.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/motion"), artUri = null,
        )
        val progress = MutableStateFlow(PlaybackProgressState())
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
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
        val chapters = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = emptyList()
        }
        val playerState = mutableStateOf(PlayerUiState())
        val snapshot = NowPlayingTransitionSnapshot(song.id, Rect(20f, 600f, 400f, 680f), Rect(30f, 610f, 90f, 670f))
        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    NowPlayingScreen(
                        playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = true,
                        playerUiState = playerState.value, enrichedSongsById = mapOf(song.id to song),
                        audiobookSettings = AudiobookSettings(), isFavorite = false, playlists = emptyList(),
                        lyricsUiState = LyricsUiState.Loading, lyricsEditorUiState = LyricsEditorUiState(),
                        activeLyricsLineIndex = remember { mutableIntStateOf(-1) }, onLyricsVisibilityChanged = {},
                        onSaveLyrics = {}, onClearLyricsEditorError = {}, onBack = {}, onOpenCurrentAlbum = {},
                        onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {}, onCycleRepeatMode = {},
                        onToggleShuffle = {}, onToggleFavorite = {},
                        onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                        onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = snapshot,
                    )
                }
            }
        }
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnUiThread { playerState.value = PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0) }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            val initial = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            composeRule.mainClock.advanceTimeBy(600)
            val expanded = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            assertTrue("First entry should expand from the compact player", initial.right - initial.left < expanded.right - expanded.left)
            requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)).resolve("adaptive-phone-player.png")
                .outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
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
            requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)).resolve("adaptive-phone-queue.png")
                .outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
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
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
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

    @Test
    fun lyricLineUpdatesRemainResponsiveInFullPlayer() {
        val song = Song(
            id = 1L, title = "Motion track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "motion.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/motion"), artUri = null,
        )
        val progress = MutableStateFlow(PlaybackProgressState())
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Lyrics player fixture"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
        val chapters = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = emptyList()
        }
        val activeLine = mutableIntStateOf(0)
        val forcePlayerRecomposition = mutableStateOf(false)
        val playerState = PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0)
        val lyricsState = LyricsUiState.Ready(
            LyricsPayload((0..40).map { LyricsLine("Motion lyric line $it with words for wrapping", it * 1_000L, index = it) }, true),
            song.toLyricsIdentity().cacheKeys.first(),
        )
        composeRule.setContent {
            val activeState = if (forcePlayerRecomposition.value) {
                val index = activeLine.intValue
                remember(index) { mutableIntStateOf(index) }
            } else activeLine
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    NowPlayingScreen(
                        playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = true,
                        playerUiState = playerState,
                        enrichedSongsById = mapOf(song.id to song), audiobookSettings = AudiobookSettings(),
                        isFavorite = false, playlists = emptyList(),
                        lyricsUiState = lyricsState,
                        lyricsEditorUiState = LyricsEditorUiState(), activeLyricsLineIndex = activeState,
                        onLyricsVisibilityChanged = {}, onSaveLyrics = {}, onClearLyricsEditorError = {},
                        onBack = {}, onOpenCurrentAlbum = {}, onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {},
                        onCycleRepeatMode = {}, onToggleShuffle = {}, onToggleFavorite = {},
                        onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                        onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = null,
                    )
                }
            }
        }
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        composeRule.onNodeWithText("Motion lyric line 0", substring = true).assertIsDisplayed()
        val frames = ConcurrentLinkedQueue<List<Long>>()
        val thread = HandlerThread("full-player-frame-metrics").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frames.add(listOf(
                metrics.getMetric(FrameMetrics.TOTAL_DURATION),
                metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                metrics.getMetric(FrameMetrics.DRAW_DURATION),
                metrics.getMetric(FrameMetrics.SYNC_DURATION),
                metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                if (android.os.Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.GPU_DURATION) else 0L,
                if (android.os.Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else 16_666_667L,
            ))
        }
        try {
            composeRule.runOnUiThread { composeRule.activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
            composeRule.mainClock.autoAdvance = false
            for (forceRecomposition in listOf(true, false)) {
                composeRule.runOnUiThread { forcePlayerRecomposition.value = forceRecomposition }
                composeRule.mainClock.advanceTimeBy(500)
                frames.clear()
                repeat(8) { index ->
                    composeRule.runOnUiThread { activeLine.intValue = if (forceRecomposition) index + 1 else index + 9 }
                    repeat(24) {
                        composeRule.mainClock.advanceTimeByFrame()
                        Thread.sleep(16)
                    }
                }
                val samples = frames.toList()
                if (samples.isNotEmpty()) {
                    val p90 = (0..5).map { column ->
                        val values = samples.map { it[column] }.sorted()
                        values[(values.size * 9 / 10).coerceAtMost(values.lastIndex)] / 1_000_000.0
                    }
                    Log.i("FullPlayerLyricsMotion", "forced=$forceRecomposition frames=${samples.size} p90Ms=$p90 overDeadline=${samples.count { it[6] > 0 && it[0] > it[6] }}")
                }
            }
            composeRule.mainClock.autoAdvance = true
            composeRule.onNodeWithText("Motion lyric line 16", substring = true).assertIsDisplayed()
        } finally {
            composeRule.mainClock.autoAdvance = true
            composeRule.runOnUiThread { composeRule.activity.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
        }
    }

    @Test
    fun audiobookChapterQueueSeeksToSelectedChapter() = verifyAudiobookChapterQueue(wideWindow = false)

    @Test
    fun audiobookControlsAndChaptersRemainUsableAcrossWindowResize() = verifyAudiobookChapterQueue(wideWindow = true)

    private fun verifyAudiobookChapterQueue(wideWindow: Boolean) {
        val song = Song(
            id = 1L, title = "A Book", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
            fileName = "book.m4b", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/book"),
            artUri = null, mediaKind = AudioMediaKind.Audiobook,
        )
        val progress = MutableStateFlow(PlaybackProgressState(positionMs = 65_000, displayPositionMs = 65_000,
            durationMs = 180_000, currentMediaId = song.id))
        var seekPosition: Long? = null
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Audiobook player fixture"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                "seekTo" -> { seekPosition = args?.firstOrNull() as Long; Unit }
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
        val chapters = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = listOf(
                AudiobookChapter("First chapter", 0L, 60_000L),
                AudiobookChapter("Second chapter", 70_000L, 120_000L),
                AudiobookChapter("Third chapter", 130_000L, 180_000L),
            )
        }
        val playerWidth = mutableStateOf<Dp?>(null)
        val display = composeRule.activity.resources.displayMetrics
        val wideWindowDensity = Density(minOf(1f, display.widthPixels / 1050f, display.heightPixels / 738f))
        composeRule.setContent {
            val density = if (wideWindow) wideWindowDensity else LocalDensity.current
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English, LocalDensity provides density) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(if (wideWindow) Modifier.width(1050.dp).height(738.dp) else Modifier.fillMaxSize()) {
                    NowPlayingScreen(
                        playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = true,
                        playerUiState = PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0),
                        enrichedSongsById = mapOf(song.id to song), audiobookSettings = AudiobookSettings(),
                        isFavorite = false, playlists = emptyList(),
                        lyricsUiState = LyricsUiState.Ready(LyricsPayload(emptyList(), false), song.toLyricsIdentity().cacheKeys.first()),
                        lyricsEditorUiState = LyricsEditorUiState(), activeLyricsLineIndex = remember { mutableIntStateOf(-1) },
                        onLyricsVisibilityChanged = {}, onSaveLyrics = {}, onClearLyricsEditorError = {},
                        onBack = {}, onOpenCurrentAlbum = {}, onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {},
                        onCycleRepeatMode = {}, onToggleShuffle = {}, onToggleFavorite = {},
                        onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                        onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = null,
                        modifier = playerWidth.value?.let { Modifier.width(it) } ?: Modifier,
                    )
                    }
                }
            }
        }
        composeRule.onNodeWithContentDescription("Rewind").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Forward").assertIsDisplayed()
        listOf("Rewind", "Forward").forEach { description ->
            val bounds = composeRule.onNodeWithContentDescription(description).getBoundsInRoot()
            assertTrue("$description must retain a usable height", bounds.bottom - bounds.top >= 48.dp)
        }
        val startsInTwoPanes = composeRule.onAllNodes(hasText("Chapters")).fetchSemanticsNodes().isNotEmpty()
        if (wideWindow) assertTrue("The expanded fixture must use two panes", startsInTwoPanes)
        if (!startsInTwoPanes) {
            composeRule.onNodeWithContentDescription("Queue").performClick()
        }
        composeRule.onNodeWithText("Chapters").assertIsDisplayed()
        composeRule.onNodeWithText("Second chapter").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(70_000L, seekPosition) }
        if (startsInTwoPanes) {
            composeRule.onNodeWithContentDescription("Close queue").performClick()
            composeRule.runOnIdle { playerWidth.value = 400.dp }
            composeRule.onNodeWithContentDescription("Rewind").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Forward").assertIsDisplayed()
            composeRule.runOnIdle { playerWidth.value = null }
            composeRule.onNodeWithContentDescription("Rewind").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Queue").performClick()
            composeRule.onNodeWithText("Chapters").assertIsDisplayed()
        }
    }

    @Test
    fun queueTimerAndLyricsCanRenderTheirBackdropsWithoutCapturingThemselves() {
        val songs = (1L..20L).map { id -> Song(
            id = id, title = "Backdrop track $id", isExplicit = false, artist = "Backdrop artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "FLAC", audioQuality = null,
            fileName = "$id.flac", albumId = 1L, durationMs = 180_000L, trackNumber = id.toInt(),
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/$id"), artUri = null,
        ) }
        val progress = MutableStateFlow(PlaybackProgressState(positionMs = 90_000, displayPositionMs = 90_000,
            durationMs = 180_000, currentMediaId = 1L))
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Backdrop fixture playback"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
        val chapters = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = emptyList()
        }
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.fillMaxSize().testTag("full_player_fixture")) {
                        NowPlayingScreen(
                            playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = true,
                            playerUiState = PlayerUiState(currentSong = songs.first(), queue = songs, currentIndex = 0),
                            enrichedSongsById = songs.associateBy(Song::id), audiobookSettings = AudiobookSettings(),
                            isFavorite = false, playlists = emptyList(),
                            lyricsUiState = LyricsUiState.Ready(
                                LyricsPayload((0..40).map { LyricsLine("Backdrop lyric line $it", null, index = it) }, false),
                                songs.first().toLyricsIdentity().cacheKeys.first(),
                            ),
                            lyricsEditorUiState = LyricsEditorUiState(), activeLyricsLineIndex = remember { mutableIntStateOf(-1) },
                            onLyricsVisibilityChanged = {}, onSaveLyrics = {}, onClearLyricsEditorError = {},
                            onBack = {}, onOpenCurrentAlbum = {}, onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {},
                            onCycleRepeatMode = {}, onToggleShuffle = {}, onToggleFavorite = {},
                            onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {},
                            onToggleCrossfade = {}, onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = null,
                        )
                    }
                }
            }
        }
        if (composeRule.onAllNodesWithTag("now_playing_queue_list").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithContentDescription("Queue").performClick()
        }
        composeRule.waitForIdle()
        capture("player-queue-blur.png")
        composeRule.onNodeWithContentDescription("Sleep timer").performClick()
        composeRule.onNodeWithText("min", substring = true).assertIsDisplayed()
        val timerSliderBounds = composeRule.onNodeWithTag("sleep_timer_slider").getUnclippedBoundsInRoot()
        assertTrue("Timer content should remain bounded on wide windows",
            timerSliderBounds.right.value - timerSliderBounds.left.value <= 561f)
        composeRule.onNodeWithTag("sleep_timer_slider")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(45f) }
        composeRule.onNodeWithText("45").assertIsDisplayed()
        composeRule.onNodeWithTag("sleep_timer_slider")
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithText("50").assertIsDisplayed()
        capture("player-timer-focus.png")
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("min", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("50").assertIsDisplayed()
        capture("player-timer-blur.png")
        composeRule.onNodeWithContentDescription("Close sleep timer").performClick()
        composeRule.onNodeWithContentDescription("Close queue").performClick()
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Backdrop lyric line 0").assertIsDisplayed()
        capture("player-lyrics-blur.png")
        composeRule.onNodeWithContentDescription("Hide lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Queue").assertIsDisplayed()
    }

    private fun capture(name: String) {
        composeRule.waitForIdle()
        val bitmap = composeRule.onNodeWithTag("full_player_fixture").captureToImage().asAndroidBitmap()
        composeRule.activity.cacheDir.resolve(name).outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
