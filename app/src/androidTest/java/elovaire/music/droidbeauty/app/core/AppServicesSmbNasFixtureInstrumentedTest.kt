package elovaire.music.droidbeauty.app.core

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceIdentity
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Execute prepare and offline playback separately, stopping only the fixture between them. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class AppServicesSmbNasFixtureInstrumentedTest {
    private val source = NetworkLibrarySource("codex-smb-workflow-fixture", "Fixture SMB", NetworkLibraryProtocol.Smb,
        "127.0.0.1:1445", "NAS/Music", "test", "codex-smb-workflow-credential")
    private val path = "Album/song.wav"

    @Test fun prepare(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexSmbPhase") == "prepare")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        if (!app.hasLocalNetworkPermission()) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                app.packageName,
                AndroidCapabilities.LOCAL_NETWORK_PERMISSION,
            )
        }
        val container = withContext(Dispatchers.Main) { app.container.also { it.start() } }
        val library = container.libraryActionDependencies
        val db = ElovaireDatabase.create(app)
        try {
            withContext(Dispatchers.Main) { library.saveNetworkSource(source, NetworkCredentials("test", "test")) }
            withTimeout(30_000) { library.networkSources.first { values -> values.any { it.id == source.id } } }
            withTimeout(30_000) { library.networkProbeResults.first { it[source.id]?.availability == NetworkAvailability.Available } }
            val saved = library.networkSources.value.single { it.id == source.id }
            val registry = container.offlineNetworkRegistry()
            withTimeout(30_000) { registry.recoveryGeneration.first { it > 0L } }
            assertTrue(registry.listBlocking(saved, NetworkCredentials("test", "test")).entries.any { it.path == path })
            val key = container.queueOfflineDownload(source.id, path, NetworkSourceIdentity.songId(source.id, path), "track", "explicit")
            withTimeout(60_000) { db.offlineDownloadDao().observeTrack(key).first { it?.downloadState == "Complete" } }
            val media = requireNotNull(db.offlineDownloadDao().media(key))
            assertArrayEquals(fixtureWav(), File(app.filesDir, "remote-offline-v1/${requireNotNull(media.fileName)}").readBytes())
        } finally { db.close() }
    }

    @Test fun offlineAfterFixtureStops(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexSmbPhase") == "offline")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        val container = withContext(Dispatchers.Main) { app.container.also { it.start() } }
        val library = container.libraryActionDependencies
        val db = ElovaireDatabase.create(app)
        try {
            val saved = withTimeout(30_000) { library.networkSources.first { values -> values.any { it.id == source.id } } }
                .single { it.id == source.id }
            val key = OfflineMediaIdentity.itemKey(saved, path)
            requireNotNull(db.offlineDownloadDao().playableMedia(key))
            val ready = CompletableDeferred<Unit>()
            withContext(Dispatchers.Main) {
                container.playbackRuntime.playerInstance.apply {
                    playWhenReady = false
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) ready.complete(Unit)
                        }
                        override fun onPlayerError(error: PlaybackException) { ready.completeExceptionally(error) }
                    })
                    setMediaItem(MediaItem.fromUri(NetworkResourceUri.create(source.id, path)))
                    prepare()
                }
            }
            withTimeout(20_000) { ready.await() }
            withContext(Dispatchers.Main) { container.playbackRuntime.playerInstance.seekTo(500) }
            assertEquals(1, db.offlineDownloadDao().pinCount(key))
            container.removeOfflinePin(key, "track", "explicit")
        } finally {
            withContext(Dispatchers.Main) { container.playbackRuntime.playerInstance.stop(); library.removeNetworkSource(source) }
            withTimeout(30_000) { library.networkSources.first { values -> values.none { it.id == source.id } } }
            db.close()
        }
    }

    private fun fixtureWav(): ByteArray {
        val data = ByteArray(1058400) { it.toByte() }
        return ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(data.size + 36).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(data.size).put(data)
        }.array()
    }
}
