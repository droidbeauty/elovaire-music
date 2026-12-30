package elovaire.music.droidbeauty.app.core

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaFileStore
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.settings.PortableSettingsBackup
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class OfflinePlaybackAppIntegrationTest {
    @Test
    fun appPlayerPreparesPinnedOriginalWithoutAReachableServer(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext.applicationContext
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://offline.invalid", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val directory = File(context.filesDir, "remote-offline-v1")
        val files = OfflineMediaFileStore(directory)
        val data = silentWav()
        val stage = files.createStage()
        files.append(stage, 0, data.size.toLong(), ByteArrayInputStream(data))
        val stored = files.commit(stage, data.size.toLong())
        val hash = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val path = "album/test.wav"
        val key = OfflineMediaIdentity.itemKey(source, path)
        sources.upsert(source)
        credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
        val setup = ElovaireDatabase.create(context)
        try {
            val dao = setup.offlineDownloadDao()
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), path, 123),
                OfflinePinEntity(key, "track", "explicit"), "request-$id")
            check(dao.claim(key, "request-$id") == 1)
            check(dao.attachStage(key, "request-$id", stage, "revision", stored.sizeBytes) == 1)
            check(dao.checkpoint(key, "request-$id", stage, stored.sizeBytes) == 1)
            check(dao.publish(key, "request-$id", stage, "revision", stored.name, stored.sizeBytes, hash).published)
        } finally { setup.close() }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val diagnostics = BackendDiagnosticsRuntime()
        val ready = CompletableDeferred<Unit>()
        var services: AppServices? = null
        try {
            instrumentation.runOnMainSync {
                val active = AppServices(context, scope, AppDispatchers.production(),
                    AppBackgroundWorkPolicy(MutableStateFlow(false)), PortableSettingsBackup(context, ownerScope = scope), diagnostics)
                services = active
                active.playbackManager.playerInstance.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) ready.complete(Unit)
                    }
                    override fun onPlayerError(error: PlaybackException) { ready.completeExceptionally(error) }
                })
                active.playbackManager.playExternalSong(Song(
                    id = 123, title = "Offline", isExplicit = false, artist = "", album = "", releaseYear = null,
                    genre = "", audioFormat = "WAV", audioQuality = null, fileName = "test.wav", albumId = 1,
                    durationMs = 1_000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                    uri = NetworkResourceUri.create(id, path), artUri = null,
                ))
            }
            withTimeout(30_000) { ready.await() }
        } finally {
            try {
                services?.let { active ->
                    val stopped = CompletableDeferred<kotlinx.coroutines.Deferred<AppServicesShutdownResult>>()
                    instrumentation.runOnMainSync { stopped.complete(active.release()) }
                    assertTrue(withTimeout(20_000) { stopped.await().await() }.failures.isEmpty())
                }
            } finally {
                val cleanup = ElovaireDatabase.create(context)
                try {
                    cleanup.offlineDownloadDao().removePinWithResult(key, "track", "explicit")
                    cleanup.offlineDownloadDao().deleteUnpinned(key)
                } finally { cleanup.close() }
                File(directory, stored.name).delete()
                NetworkLibrarySourceStore(context).remove(id)
                credentials.remove(source.credentialKey)
                scope.cancel()
                diagnostics.close()
            }
        }
    }

    private fun silentWav(): ByteArray {
        val bytes = ByteArray(44 + 44_100 * 2)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(bytes.size - 8).put("WAVEfmt ".toByteArray())
        buffer.putInt(16).putShort(1).putShort(1).putInt(44_100).putInt(88_200).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(bytes.size - 44)
        return bytes
    }
}
