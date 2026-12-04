package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockedPlaybackCommandsDeviceTest {
    @Test fun fixtureBlocksDirectQueueAndScrubCommands() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals(IntegrityDecision.DisallowedTool, (context.applicationContext as ElovaireApp).integrityCoordinator.ensureEvaluated())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        instrumentation.runOnMainSync {
            val playback = PlaybackManager(context, scope)
            try {
                val before = playback.state.value
                val progress = playback.progressState.value
                val song = Song(
                    id = 1L, title = "Fixture", isExplicit = false, artist = "Artist", album = "Album",
                    releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
                    fileName = "fixture.mp3", albumId = 1L, durationMs = 1_000L, trackNumber = 1,
                    discNumber = 1, dateAddedSeconds = 0L, uri = Uri.parse("content://elovaire.test/media/1"),
                    artUri = null,
                )
                playback.enqueueSong(song)
                playback.cycleRepeatMode()
                playback.toggleShuffle()
                playback.beginScrub()
                playback.updateScrubPosition(500L)
                playback.finishScrub(500L)
                assertEquals(before.queue, playback.state.value.queue)
                assertEquals(before.repeatMode, playback.state.value.repeatMode)
                assertEquals(before.shuffleEnabled, playback.state.value.shuffleEnabled)
                assertEquals(progress, playback.progressState.value)
                assertFalse(playback.state.value.transportShowsPause)
            } finally {
                playback.release()
                scope.cancel()
            }
        }
    }
}
