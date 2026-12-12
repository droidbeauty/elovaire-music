package elovaire.music.droidbeauty.app.quality

import android.net.Uri
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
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
import androidx.compose.ui.test.performScrollTo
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
import elovaire.music.droidbeauty.app.ui.screens.RootWindowHinges
import elovaire.music.droidbeauty.app.ui.screens.rememberWindowHinges
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private fun fixtureWindow(short: Boolean, mediumFlat: Boolean) = when {
    short -> Modifier.width(700.dp).height(300.dp)
    mediumFlat -> Modifier.width(700.dp)
    else -> Modifier
}

@RunWith(AndroidJUnit4::class)
class PlayerFoldLayoutInstrumentedTest {
    @get:Rule val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun realTabletopPostureKeepsPlayerAndQueueOutsideHinge() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#realTabletopPostureKeepsPlayerAndQueueOutsideHinge") == true)
        verifyRealFoldPlayer(book = false)
    }

    @Test
    fun realBookPostureShowsPlayerAndQueueSideBySide() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#realBookPostureShowsPlayerAndQueueSideBySide") == true)
        verifyRealFoldPlayer(book = true)
    }

    @Test
    fun realBookPostureKeepsRightToLeftPlayerAndQueueOutsideHinge() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#realBookPostureKeepsRightToLeftPlayerAndQueueOutsideHinge") == true)
        verifyRealFoldPlayer(book = true, rtl = true)
    }

    @Test
    fun expandedWindowShowsPlayerAndQueueSideBySideWithoutHinge() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#expandedWindowShowsPlayerAndQueueSideBySideWithoutHinge") == true)
        verifyRealFoldPlayer(book = true, wide = true)
    }

    @Test
    fun narrowSeparatingFoldKeepsPlayerAndQueueInSafePane() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#narrowSeparatingFoldKeepsPlayerAndQueueInSafePane") == true)
        verifyRealFoldPlayer(book = true, narrow = true)
    }

    @Test
    fun narrowFoldTransitionStartsAtDockPosition() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#narrowFoldTransitionStartsAtDockPosition") == true)
        verifyRealFoldPlayer(book = true, narrow = true, transitionCheck = true)
    }

    @Test
    fun narrowNonSeparatingFoldKeepsExpandedPlayerLayout() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#narrowNonSeparatingFoldKeepsExpandedPlayerLayout") == true)
        verifyRealFoldPlayer(book = true, wide = true, narrow = true, nonSeparating = true)
    }

    @Test
    fun mediumNonSeparatingFoldKeepsCompactPlayerUntilQueueRequested() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("class")
            ?.contains("#mediumNonSeparatingFoldKeepsCompactPlayerUntilQueueRequested") == true)
        verifyRealFoldPlayer(book = true, nonSeparating = true, mediumFlat = true)
    }

    @Test
    fun shortSplitWindowKeepsTransportAndQueueReachable() {
        verifyRealFoldPlayer(book = true, nonSeparating = true, mediumFlat = true, short = true, nativeDensity = true)
    }

    @Test
    fun oversizedInsetsAllowScrollingToTransport() {
        verifyRealFoldPlayer(book = true, nonSeparating = true, mediumFlat = true, short = true)
    }

    private fun verifyRealFoldPlayer(book: Boolean, rtl: Boolean = false, wide: Boolean = false, narrow: Boolean = false, nonSeparating: Boolean = false, transitionCheck: Boolean = false, mediumFlat: Boolean = false, short: Boolean = false, nativeDensity: Boolean = false) {
        val song = Song(
            id = 1L, title = "Tabletop track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "tabletop.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://backdrop-test/tabletop"), artUri = null,
        )
        val progress = MutableStateFlow(PlaybackProgressState())
        val playback = Proxy.newProxyInstance(NowPlayingPlayback::class.java.classLoader,
            arrayOf(NowPlayingPlayback::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Tabletop fixture"
                "getProgressState" -> progress
                "setProgressConsumerActive", "cancelScrub" -> Unit
                else -> error("Unexpected playback call: ${method.name}")
            }
        } as NowPlayingPlayback
        val chapters = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = emptyList()
        }
        val observedHinge = AtomicReference<Rect?>(null)
        val observedLayoutReady = AtomicBoolean(false)
        val currentState = mutableStateOf(if (transitionCheck) PlayerUiState() else PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0))
        val fixtureDensity = if (nativeDensity) null else syntheticWindowDensity(wide, narrow, mediumFlat)
        if (transitionCheck) composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val density = fixtureDensity ?: LocalDensity.current
            val windowHinges = rememberWindowHinges()
            val hinge = fixtureHinge(mediumFlat, narrow, book, windowHinges, density)
            SideEffect {
                observedHinge.set(hinge)
                observedLayoutReady.set(windowHinges.ready)
            }
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    NowPlayingScreen(
                        playbackManager = playback, audiobookChapterReader = chapters, isPlayerVisible = true,
                        playerUiState = currentState.value,
                        enrichedSongsById = mapOf(song.id to song), audiobookSettings = AudiobookSettings(),
                        isFavorite = false, playlists = emptyList(), lyricsUiState = LyricsUiState.Empty,
                        lyricsEditorUiState = LyricsEditorUiState(), activeLyricsLineIndex = remember { mutableIntStateOf(-1) },
                        onLyricsVisibilityChanged = {}, onSaveLyrics = {}, onClearLyricsEditorError = {}, onBack = {},
                        onOpenCurrentAlbum = {}, onTogglePlayback = {}, onSkipPrevious = {}, onSkipNext = {},
                        onCycleRepeatMode = {}, onToggleShuffle = {}, onToggleFavorite = {},
                        onAddCurrentSongToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onQueueItemSelected = {}, onQueueItemRemoved = {}, onOpenEqualizer = {}, onToggleCrossfade = {},
                        onSleepTimerSelected = {}, onVolumeChanged = {}, transitionSnapshot = if (transitionCheck) with(density) {
                            NowPlayingTransitionSnapshot(song.id, Rect(250.dp.toPx(), 500.dp.toPx(), 450.dp.toPx(), 570.dp.toPx()), Rect(260.dp.toPx(), 510.dp.toPx(), 310.dp.toPx(), 560.dp.toPx()))
                        } else null,
                        tabletopHinge = if (book) null else hinge, bookHinge = if (book && (!wide || narrow)) hinge else null,
                        bookHingeSeparating = !nonSeparating,
                        windowLayoutReady = windowHinges.ready,
                        modifier = fixtureWindow(short, mediumFlat),
                    )
                }
            }
        }
        if (mediumFlat) return verifyMediumFlat(short, nativeDensity)
        if (transitionCheck) {
            verifyTransition(currentState, song)
            return
        }
        if (narrow && !nonSeparating) {
            verifyNarrowFold()
            return
        }
        if (wide) {
            verifyWideLayout()
            return
        }
        composeRule.waitUntil(15_000L) { observedLayoutReady.get() }
        assumeFoldHardwareOrObservedHinge(observedHinge.get())
        composeRule.waitUntil(15_000L) { observedHinge.get() != null }
        if (book) {
            verifyBookHinge(observedHinge, rtl)
            return
        }
        verifyTabletopHinge(observedHinge)
    }

    private fun syntheticWindowDensity(wide: Boolean, narrow: Boolean, mediumFlat: Boolean): Density? {
        if (!wide && !narrow && !mediumFlat) return null
        val display = composeRule.activity.resources.displayMetrics
        return Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = composeRule.activity.resources.configuration.fontScale,
        )
    }

    private fun assumeFoldHardwareOrObservedHinge(hinge: Rect?) {
        val sensors = composeRule.activity.getSystemService(SensorManager::class.java)
        assumeTrue("Requires a real or emulated foldable posture", hinge != null || sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) != null)
    }


    private fun fixtureHinge(mediumFlat: Boolean, narrow: Boolean, book: Boolean, windowHinges: RootWindowHinges, density: Density): Rect? {
        return if (mediumFlat) with(density) {
            Rect(350.dp.toPx(), 0f, 360.dp.toPx(), 10_000.dp.toPx())
        } else if (narrow) with(density) {
            Rect(200.dp.toPx(), 0f, 210.dp.toPx(), 10_000.dp.toPx())
        } else if (book) windowHinges.book else windowHinges.tabletop
    }


    private fun verifyMediumFlat(short: Boolean, nativeDensity: Boolean) {
        composeRule.waitForIdle()
        if (short && !nativeDensity) {
            composeRule.onNodeWithContentDescription("Play").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Queue").performScrollTo().assertIsDisplayed()
            return
        }
        if (short) {
            composeRule.activity.cacheDir.resolve("adaptive-short-player.png").outputStream().use {
                assertTrue(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            composeRule.onNodeWithText("MP3", substring = true).assertIsDisplayed()
        }
        composeRule.onNodeWithTag("now_playing_queue_list").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        val queue = composeRule.onNodeWithContentDescription("Queue")
        if (short) queue.performScrollTo()
        queue.assertIsDisplayed().performClick()
        composeRule.activity.cacheDir.resolve("adaptive-medium-flat-queue.png").outputStream().use {
            assertTrue(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        composeRule.onNodeWithTag("now_playing_queue_list").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close queue").performClick()
        composeRule.onNodeWithTag("now_playing_queue_list").assertDoesNotExist()
    }

    private fun verifyTransition(currentState: androidx.compose.runtime.MutableState<PlayerUiState>, song: Song) {
        try {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnUiThread { currentState.value = PlayerUiState(currentSong = song, queue = listOf(song), currentIndex = 0) }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            val initial = composeRule.onNodeWithTag("player_transition_surface").getUnclippedBoundsInRoot()
            assertTrue("Transition must start at the dock in the right pane: $initial", kotlin.math.abs(initial.left.value - 250f) < 30f)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    private fun verifyNarrowFold() {
        composeRule.waitUntil(15_000L) {
            composeRule.onAllNodesWithTag("player_queue_artwork").fetchSemanticsNodes().isNotEmpty()
        }
        val artwork = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
        assertTrue("Player should stay to the right of the fold", artwork.left.value >= 210f)
        composeRule.activity.cacheDir.resolve("adaptive-narrow-fold.png").outputStream().use {
            assertTrue(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Queue").performClick()
        val queue = composeRule.onNodeWithTag("now_playing_queue_list").getUnclippedBoundsInRoot()
        assertTrue("Queue should stay to the right of the fold", queue.left.value >= 210f)
        composeRule.onNodeWithContentDescription("Close queue").performClick()
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        val lyrics = composeRule.onNodeWithTag("lyrics_content_viewport", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Lyrics should stay to the right of the fold", lyrics.left.value >= 210f)
        composeRule.onNodeWithContentDescription("Hide lyrics").assertIsDisplayed()
    }

    private fun verifyWideLayout() {
        composeRule.waitUntil(15_000L) {
            composeRule.onAllNodesWithTag("now_playing_queue_list").fetchSemanticsNodes().isNotEmpty()
        }
        val artwork = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
        val queue = composeRule.onNodeWithTag("now_playing_queue_list").getUnclippedBoundsInRoot()
        assertTrue("Player and queue should not overlap", artwork.right < queue.left)
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        composeRule.activity.cacheDir.resolve("adaptive-expanded-player.png").outputStream().use {
            assertTrue(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        composeRule.onNodeWithContentDescription("Close queue").performClick()
        val solo = composeRule.onNodeWithTag("player_queue_artwork").fetchSemanticsNode().boundsInRoot
        val window = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("Closed queue left an empty half", kotlin.math.abs(solo.center.x - window.center.x) <= 2f)
        composeRule.onNodeWithContentDescription("Queue").performClick()
        composeRule.onNodeWithTag("now_playing_queue_list").assertIsDisplayed()
    }

    private fun verifyBookHinge(observedHinge: AtomicReference<Rect?>, rtl: Boolean) {
        val hingeLeft = observedHinge.get()!!.left / composeRule.density.density
        val hingeRight = observedHinge.get()!!.right / composeRule.density.density
        composeRule.onNodeWithTag("now_playing_queue_list").assertIsDisplayed()
        val artwork = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
        val queue = composeRule.onNodeWithTag("now_playing_queue_list").getUnclippedBoundsInRoot()
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        if (rtl) {
            assertTrue("Player should be right of the hinge", artwork.left.value >= hingeRight - 1f)
            assertTrue("Queue should be left of the hinge", queue.right.value <= hingeLeft + 1f)
            composeRule.onNodeWithContentDescription("Sleep timer").performClick()
            val timer = composeRule.onNodeWithTag("sleep_timer_slider").getUnclippedBoundsInRoot()
            assertTrue("Timer should remain left of the hinge", timer.right.value <= hingeLeft + 1f)
            return
        }
        assertTrue("Player should be left of the hinge", artwork.right.value <= hingeLeft + 1f)
        assertTrue("Queue should be right of the hinge", queue.left.value >= hingeRight - 1f)
        composeRule.onNodeWithContentDescription("Sleep timer").performClick()
        val timer = composeRule.onNodeWithTag("sleep_timer_slider").getUnclippedBoundsInRoot()
        assertTrue("Timer should remain right of the hinge", timer.left.value >= hingeRight - 1f)
        composeRule.onNodeWithContentDescription("Close sleep timer").performClick()
        requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)).resolve("adaptive-book-player.png")
            .outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithContentDescription("Close queue").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Queue").performClick()
        composeRule.onNodeWithContentDescription("Close queue").performClick()
        val closedArtwork = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
        assertTrue("Player should remain clear of the hinge after closing the queue", closedArtwork.right.value <= hingeLeft + 1f)
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        val lyrics = composeRule.onNodeWithTag("lyrics_content_viewport", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Lyrics should remain clear of the hinge", lyrics.left.value >= hingeRight - 1f)
        composeRule.onNodeWithContentDescription("Hide lyrics").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)).resolve("adaptive-book-lyrics.png")
            .outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        composeRule.onNodeWithContentDescription("Add lyrics").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("Draft")
        composeRule.onNode(hasSetTextAction()).assertTextContains("Draft")
        composeRule.onNodeWithContentDescription("Queue").performClick()
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        composeRule.onNode(hasSetTextAction()).assertTextContains("Draft")
    }

    private fun verifyTabletopHinge(observedHinge: AtomicReference<Rect?>) {
        val hingeTopDp = observedHinge.get()!!.top / composeRule.density.density
        val hingeBottomDp = observedHinge.get()!!.bottom / composeRule.density.density
        val artwork = composeRule.onNodeWithTag("player_queue_artwork").getUnclippedBoundsInRoot()
        val metadata = composeRule.onNodeWithTag("player_primary_metadata").getUnclippedBoundsInRoot()
        val play = composeRule.onNodeWithContentDescription("Play").getUnclippedBoundsInRoot()
        assertTrue("Artwork should be above the real hinge", artwork.bottom.value <= hingeTopDp)
        assertTrue("Metadata should be above the real hinge", metadata.bottom.value <= hingeTopDp)
        assertTrue("Controls should be below the real hinge", play.top.value >= hingeBottomDp - 30f)
        requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)).resolve("adaptive-tabletop-player.png")
            .outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        composeRule.onNodeWithContentDescription("Queue").performClick()
        val queue = composeRule.onNodeWithTag("now_playing_queue_list").getUnclippedBoundsInRoot()
        assertTrue("Queue should be below the real hinge", queue.top.value >= hingeBottomDp - 30f)
        requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)).resolve("adaptive-tabletop-queue.png")
            .outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
