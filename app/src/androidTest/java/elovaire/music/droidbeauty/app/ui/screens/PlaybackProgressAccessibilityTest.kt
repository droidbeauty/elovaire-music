package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.up
import androidx.compose.ui.test.cancel
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.data.playback.PlaybackProgressState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackProgressAccessibilityTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun queueObservesOnlyChapterChanges() {
        val progress = MutableStateFlow(PlaybackProgressState())
        val chapters = mutableStateOf(emptyList<AudiobookChapter>())
        val compositions = AtomicInteger()
        val active = AtomicInteger()
        rule.setContent {
            val index = rememberQueueChapterIndex(chapters.value, progress)
            SideEffect {
                active.set(index)
                compositions.incrementAndGet()
            }
        }
        rule.runOnIdle {
            assertEquals(0, progress.subscriptionCount.value)
            chapters.value = listOf(AudiobookChapter("A", 0, 1000), AudiobookChapter("B", 1000, 2000))
        }
        rule.waitUntil { progress.subscriptionCount.value == 1 }
        val before = rule.runOnIdle { compositions.get() }
        progress.value = PlaybackProgressState(displayPositionMs = 900)
        rule.waitForIdle()
        assertEquals(before, compositions.get())
        progress.value = PlaybackProgressState(displayPositionMs = 1000)
        rule.waitUntil { active.get() == 1 }
        rule.runOnIdle { chapters.value = chapters.value.take(1) }
        rule.waitUntil { progress.subscriptionCount.value == 0 }
        assertEquals(0, active.get())
    }

    @Test
    fun chapterPopupTracksTheSelectedChapterDuringScrubbing() {
        val chapter = mutableStateOf<Int?>(1)
        rule.setContent {
            PlaybackProgressBar(
                progress = 0.4f, songTitle = "Book", durationMs = 100_000L,
                chapters = listOf(AudiobookChapter("One", 0, 50_000), AudiobookChapter("Two", 50_000, 100_000)),
                isInteracting = true, chapterPopupNumber = chapter.value, contentColor = Color.White,
                onScrubStarted = {}, onScrubCancelled = {}, onScrubFractionChanged = {}, onScrubFinished = {},
            )
        }
        rule.onNodeWithText("1").assertExists()
        rule.runOnIdle { chapter.value = 2 }
        rule.waitForIdle()
        rule.onNodeWithText("2").assertExists()
        rule.runOnIdle { chapter.value = null }
        rule.waitForIdle()
        rule.onNodeWithText("2").assertDoesNotExist()
    }

    @Test
    fun chapterProgressDrawsFilledUnfilledAndSeparatedSegments() {
        rule.setContent {
            Box(Modifier.width(300.dp).background(Color.Black)) {
                PlaybackProgressBar(
                    progress = 0.25f, songTitle = "Book", durationMs = 100_000L,
                    chapters = listOf(AudiobookChapter("One", 0, 50_000), AudiobookChapter("Two", 50_000, 100_000)),
                    isInteracting = false, chapterPopupNumber = null, contentColor = Color.Red,
                    onScrubStarted = {}, onScrubCancelled = {}, onScrubFractionChanged = {}, onScrubFinished = {},
                )
            }
        }
        val pixels = rule.onNodeWithTag("playback_progress_slider").captureToImage().toPixelMap()
        val y = pixels.height / 2
        val filled = pixels[pixels.width / 8, y].red
        val unfilled = pixels[pixels.width * 3 / 4, y].red
        val gap = pixels[pixels.width / 2, y].red
        assertTrue("Filled chapter must be brighter than the unfilled track", filled > unfilled + 0.5f)
        assertTrue("Adjacent chapters must retain a visible gap", gap < unfilled)
    }

    @Test
    fun accessibleAndKeyboardSeeksCommitThroughTheScrubCallbacks() {
        var progress by mutableFloatStateOf(0.5f)
        val committed = mutableListOf<Float>()
        var starts = 0
        rule.setContent {
            PlaybackProgressBar(
                progress = progress, songTitle = "Track", chapters = emptyList(),
                durationMs = 100_000L, isInteracting = false, chapterPopupNumber = null,
                contentColor = Color.White, onScrubStarted = { starts++ }, onScrubCancelled = {},
                onScrubFractionChanged = { progress = it },
                onScrubFinished = { committed.add(it) },
            )
        }
        val slider = rule.onNodeWithTag("playback_progress_slider")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.75f) }
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        slider.assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        rule.runOnIdle {
            assertEquals(2, starts)
            assertEquals(0.75f, committed[0], 0.001f)
            assertEquals(0.70f, committed[1], 0.001f)
        }
    }

    @Test
    fun volumeFillFollowsAnimatedLevelAndLayoutDirection() {
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var volume by mutableFloatStateOf(0f)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.width(300.dp).background(Color.Black)) {
                    VolumeControlBar(volume = volume, contentColor = Color.White, onVolumeChanged = {})
                }
            }
        }
        fun checkFill(left: Boolean, right: Boolean) {
            val pixels = rule.onNodeWithTag("player_volume_control").captureToImage().toPixelMap()
            val y = pixels.height / 2
            assertEquals(left, pixels[pixels.width / 4, y].red > 0.6f)
            assertEquals(right, pixels[pixels.width * 3 / 4, y].red > 0.6f)
        }
        checkFill(false, false)
        rule.runOnIdle { volume = 0.5f }
        checkFill(true, false)
        rule.runOnIdle { direction = LayoutDirection.Rtl }
        checkFill(false, true)
        rule.runOnIdle { volume = 1f }
        checkFill(true, true)
    }

    @Test
    fun volumeDragExpandsTrackResistsMotionAndReachesBothEnds() {
        var volume by mutableFloatStateOf(0.25f)
        rule.setContent {
            Box(Modifier.width(300.dp).background(Color.Black)) {
                VolumeControlBar(volume = volume, contentColor = Color.White, onVolumeChanged = { volume = it })
            }
        }
        val slider = rule.onNodeWithTag("player_volume_control")
        fun fillHeight(): Int {
            val pixels = slider.captureToImage().toPixelMap()
            return (0 until pixels.height).count { pixels[pixels.width / 8, it].red > 0.6f }
        }
        val rest = fillHeight()
        slider.performTouchInput { down(Offset(width * 0.25f, center.y)) }
        assertTrue(fillHeight() > rest)
        slider.performTouchInput { moveTo(Offset(width * 0.75f, center.y)) }
        rule.runOnIdle { assertEquals(0.25f + 0.5f / 1.05f, volume, 0.002f) }
        slider.performTouchInput { moveTo(Offset(width.toFloat(), center.y)) }
        rule.runOnIdle { assertEquals(1f, volume, 0.001f) }
        slider.performTouchInput { moveTo(Offset(0f, center.y)) }
        rule.runOnIdle { assertEquals(0f, volume, 0.001f) }
        slider.performTouchInput { moveTo(center); up() }
        assertEquals(rest, fillHeight())
    }

    @Test
    fun rightToLeftVolumeMatchesItsFillForTouchAndKeyboard() {
        var volume by mutableFloatStateOf(0.5f)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                VolumeControlBar(volume = volume, contentColor = Color.White, onVolumeChanged = { volume = it })
            }
        }
        val slider = rule.onNodeWithTag("player_volume_control")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        slider.assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        rule.runOnIdle { assertEquals(0.55f, volume, 0.001f) }
        slider.performTouchInput { click(Offset(center.x * 1.8f, center.y)) }
        rule.runOnIdle { assertEquals(0.1f, volume, 0.02f) }
    }

    @Test
    fun leftToRightVolumeMatchesItsFillForTouchAndKeyboard() {
        var volume by mutableFloatStateOf(0.5f)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                VolumeControlBar(volume = volume, contentColor = Color.White, onVolumeChanged = { volume = it })
            }
        }
        val slider = rule.onNodeWithTag("player_volume_control")
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        slider.assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        rule.runOnIdle { assertEquals(0.45f, volume, 0.001f) }
        slider.performTouchInput { click(Offset(center.x * 1.8f, center.y)) }
        rule.runOnIdle { assertEquals(0.9f, volume, 0.02f) }
    }

    @Test
    fun resizingDuringSeekCancelsInsteadOfCommitting() {
        var width by mutableStateOf(280.dp)
        var started = 0
        var cancelled = 0
        var committed = 0
        rule.setContent {
            Box(Modifier.width(width)) {
                PlaybackProgressBar(
                    progress = 0.5f, songTitle = "Track", chapters = emptyList(),
                    durationMs = 100_000L, isInteracting = false, chapterPopupNumber = null,
                    contentColor = Color.White, onScrubStarted = { started++ },
                    onScrubCancelled = { cancelled++ }, onScrubFractionChanged = {},
                    onScrubFinished = { committed++ },
                )
            }
        }
        rule.onNodeWithTag("playback_progress_slider").performTouchInput { down(center) }
        rule.runOnIdle { width = 220.dp }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(1, started)
            assertEquals(1, cancelled)
            assertEquals(0, committed)
        }
    }

    @Test
    fun ordinarySeekCommitsOnce() {
        var started = 0
        var cancelled = 0
        var committed = 0
        rule.setContent {
            PlaybackProgressBar(
                progress = 0.1f, songTitle = "Track", chapters = emptyList(),
                durationMs = 100_000L, isInteracting = false, chapterPopupNumber = null,
                contentColor = Color.White, onScrubStarted = { started++ },
                onScrubCancelled = { cancelled++ }, onScrubFractionChanged = {},
                onScrubFinished = { committed++ },
            )
        }
        rule.onNodeWithTag("playback_progress_slider").performTouchInput { click(center) }
        rule.runOnIdle {
            assertEquals(1, started)
            assertEquals(0, cancelled)
            assertEquals(1, committed)
        }
    }

    @Test
    fun cancelledTouchDoesNotCommitSeek() {
        var cancelled = 0
        var committed = 0
        rule.setContent {
            PlaybackProgressBar(
                progress = 0.1f, songTitle = "Track", chapters = emptyList(),
                durationMs = 100_000L, isInteracting = false, chapterPopupNumber = null,
                contentColor = Color.White, onScrubStarted = {}, onScrubCancelled = { cancelled++ },
                onScrubFractionChanged = {}, onScrubFinished = { committed++ },
            )
        }
        rule.onNodeWithTag("playback_progress_slider").performTouchInput { down(center); cancel() }
        rule.runOnIdle {
            assertEquals(1, cancelled)
            assertEquals(0, committed)
        }
    }
}
