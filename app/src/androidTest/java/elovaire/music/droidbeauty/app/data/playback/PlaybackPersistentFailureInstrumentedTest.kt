package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackPersistentFailureInstrumentedTest {
    @Test
    fun persistentTransientFailureStopsAfterBoundedAttempts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        requireAdmission(context)
        val foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val errors = AtomicInteger()
        val opens = AtomicInteger()
        val fourthError = CountDownLatch(4)
        val fifthError = CountDownLatch(5)
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                val playback = PlaybackManager(context, scope, playbackDataSourceFactory = DataSource.Factory {
                    object : BaseDataSource(true) {
                        override fun open(dataSpec: DataSpec): Long {
                            opens.incrementAndGet()
                            throw NetworkRemoteIoException(RemoteIoFailureKind.Timeout, "Synthetic timeout")
                        }
                        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1
                        override fun getUri(): Uri? = null
                        override fun close() = Unit
                    }
                })
                manager = playback
                playback.playerInstance.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        errors.incrementAndGet()
                        fourthError.countDown()
                        fifthError.countDown()
                    }
                })
                val uri = Uri.parse("https://example.invalid/recovery-fixture.wav")
                val song = Song(id = 99103, title = "Timeout fixture", isExplicit = false,
                    artist = "Test", album = "Test", releaseYear = null, genre = "", audioFormat = "WAV",
                    audioQuality = null, fileName = "recovery-fixture.wav", albumId = 99104, durationMs = 5_000,
                    trackNumber = 1, discNumber = 1, dateAddedSeconds = 0, uri = uri, artUri = null)
                playback.playSongAtIndex(listOf(song), 0, null, null)
            }
            assertTrue("Expected the initial error and three retries", fourthError.await(30, TimeUnit.SECONDS))
            Thread.sleep(2500)
            assertTrue("Retries exceeded the limit: ${errors.get()}", errors.get() <= 4)
            assertTrue("Transport opens exceeded the nested retry limit: ${opens.get()}", opens.get() <= 12)
            instrumentation.runOnMainSync {
                assertFalse("Player continued after recovery was exhausted", manager!!.playerInstance.playWhenReady)
                assertTrue("The queue must remain available for an explicit retry", manager!!.state.value.queue.isNotEmpty())
                manager!!.dispatchPlaybackCommand(PlaybackCommand.Play)
            }
            assertTrue("Explicit play did not start a fresh attempt", fifthError.await(10, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            foreground.close()
        }
    }

    @Test
    fun persistentUnavailableFileDoesNotCauseUnboundedRecovery() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        requireAdmission(context)
        val foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val firstFailure = CountDownLatch(1)
        val excessiveFailures = CountDownLatch(5)
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                val playback = PlaybackManager(context, scope)
                manager = playback
                playback.playerInstance.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        firstFailure.countDown()
                        excessiveFailures.countDown()
                    }
                })
                val missing = File(context.cacheDir, "recovery-missing-${System.nanoTime()}.wav")
                val song = Song(id = 99101, title = "Failure fixture", isExplicit = false,
                    artist = "Test", album = "Test", releaseYear = null, genre = "", audioFormat = "WAV",
                    audioQuality = null, fileName = missing.name, albumId = 99102, durationMs = 5_000,
                    trackNumber = 1, discNumber = 1, dateAddedSeconds = 0, uri = Uri.fromFile(missing), artUri = null)
                playback.playSongAtIndex(listOf(song), 0, null, null)
            }
            assertTrue("Fixture did not trigger a player error", firstFailure.await(10, TimeUnit.SECONDS))
            assertFalse("Persistent failure caused more than three automatic retries", excessiveFailures.await(10, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            foreground.close()
        }
    }

    private fun requireAdmission(context: android.content.Context) = runBlocking {
        val integrity = (context as ElovaireApp).integrityCoordinator
        assertEquals(IntegrityDecision.Allowed, integrity.ensureEvaluated())
        assertTrue(integrity.allowsAccess())
    }
}
