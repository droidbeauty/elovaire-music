package elovaire.music.droidbeauty.app.data.playback

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LivePlaybackRevocationDeviceTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test fun revocationStopsSyntheticPlaybackAndDisconnectsControllers() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as ElovaireApp
        assertFalse("Another app is playing audio", context.getSystemService(AudioManager::class.java).isMusicActive)
        composeRule.waitUntil(20_000) { app.integrityCoordinator.allowsAccess() && app.existingContainer() != null }
        val file = File.createTempFile("integrity-silence-", ".wav", context.cacheDir)
        file.writeBytes(silentWave())
        val song = Song(
            id = -8_000_000_000_123L, title = "Synthetic silence", isExplicit = false,
            artist = "Fixture", album = "Fixture", releaseYear = null, genre = "", audioFormat = "WAV",
            audioQuality = null, fileName = file.name, albumId = 1, durationMs = 20_000,
            trackNumber = 1, discNumber = 1, dateAddedSeconds = 0, uri = Uri.fromFile(file), artUri = null,
        )
        val playing = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val token = SessionToken(context, ComponentName(context, ElovaireMediaLibraryService::class.java))
        val controllerFuture = MediaController.Builder(context, token).setListener(object : MediaController.Listener {
            override fun onDisconnected(controller: MediaController) { disconnected.countDown() }
        }).buildAsync()
        var fixtureInstalled = false
        try {
            val controller = controllerFuture.get(10, TimeUnit.SECONDS)
            lateinit var player: Player
            instrumentation.runOnMainSync {
                val container = app.container
                container.startPlayback()
                player = container.playbackPlayer
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) playing.countDown() }
                })
                container.playbackRuntime.playExternalSong(song)
            }
            assertTrue("Synthetic playback did not start", playing.await(15, TimeUnit.SECONDS))
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            composeRule.waitUntil(10_000) {
                notificationManager.activeNotifications.any { it.id == PlaybackNotificationController.NOTIFICATION_ID }
            }
            assertTrue(shell("pm install --user 0 /data/local/tmp/elovaire-security-fixture.apk").contains("Success"))
            fixtureInstalled = true
            assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.evaluate())
            assertTrue("Controller remained connected", disconnected.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertFalse(controller.isConnected)
                assertFalse(player.isPlaying)
            }
            composeRule.waitUntil(10_000) {
                notificationManager.activeNotifications.none { it.id == PlaybackNotificationController.NOTIFICATION_ID }
            }
        } finally {
            if (fixtureInstalled) shell("pm uninstall --user 0 elovaire.music.securityfixture.tool")
            instrumentation.runOnMainSync { MediaController.releaseFuture(controllerFuture) }
            file.delete()
        }
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }

    private fun silentWave(): ByteArray {
        val sampleRate = 16_000
        val pcmBytes = sampleRate * 20 * 2
        return ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcmBytes); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(sampleRate); putInt(sampleRate * 2)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(pcmBytes)
        }.array()
    }
}
