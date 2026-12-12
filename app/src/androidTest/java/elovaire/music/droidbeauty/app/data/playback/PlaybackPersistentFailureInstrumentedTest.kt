package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
        val pcmBytes = 44_100 * 2 * 5
        val silence = ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + pcmBytes)
            put("WAVEfmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(44_100).putInt(88_200).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(pcmBytes)
        }.array()
        var playerVersion = 0L
        var manager: PlaybackManager? = null
        try {
            instrumentation.runOnMainSync {
                val playback = PlaybackManager(context, scope, playbackDataSourceFactory = DataSource.Factory {
                    val upstream = ByteArrayDataSource(silence)
                    object : DataSource by upstream {
                        override fun open(dataSpec: DataSpec): Long {
                            opens.incrementAndGet()
                            // The explicit retry encounters one more failure before the source recovers.
                            if (errors.get() >= 5) return upstream.open(dataSpec)
                            throw NetworkRemoteIoException(RemoteIoFailureKind.Timeout, "Synthetic timeout")
                        }
                    }
                })
                manager = playback
                playerVersion = playback.playerInstanceVersion.value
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
            assertFalse("Unexpected automatic retry", fifthError.await(2500, TimeUnit.MILLISECONDS))
            assertEquals(4, errors.get())
            assertTrue("Transport opens exceeded the nested retry limit: ${opens.get()}", opens.get() <= 12)
            val playback = checkNotNull(manager)
            instrumentation.runOnMainSync {
                assertEquals(playerVersion, playback.playerInstanceVersion.value)
                assertFalse("Player continued after recovery was exhausted", playback.playerInstance.playWhenReady)
                assertTrue("The queue must remain available for an explicit retry", playback.state.value.queue.isNotEmpty())
                playback.dispatchPlaybackCommand(PlaybackCommand.Play)
            }
            assertTrue("Explicit play did not start a fresh attempt", fifthError.await(10, TimeUnit.SECONDS))
            val recovered = runBlocking {
                withTimeout(10_000) { playback.state.first { it.isPlaying } }
            }
            assertEquals(99103L, recovered.queue.single().id)
            assertEquals(0, recovered.currentIndex)
            assertEquals(5, errors.get())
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
