package elovaire.music.droidbeauty.app.core

import android.os.FileObserver
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaFileStore
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.OfflineRemovalEngine
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.networkCacheSourcePrefix
import elovaire.music.droidbeauty.app.data.settings.PortableSettingsBackup
import java.util.UUID
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NetworkCacheAppIntegrationTest {
    @Test
    fun sourceRemovalPurgesItsAppOwnedCache(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext.applicationContext
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val cache = NetworkPlaybackCache(context, 512L * 1024 * 1024, 0)
        val lease = checkNotNull(cache.acquire(id))
        val key = networkCacheSourcePrefix(id) + "integration"
        val hole = lease.cache.startReadWrite(key, 0, 3)
        val file = try {
            lease.cache.startFile(key, 0, 3).also {
                it.writeBytes(byteArrayOf(1, 2, 3))
                lease.cache.commitFile(it, 3)
            }
        } finally { lease.cache.releaseHoleSpan(hole) }
        lease.close()
        cache.closeWhenIdle()
        sources.upsert(source)
        credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
        val database = ElovaireDatabase.create(context)
        val dao = database.offlineDownloadDao()
        val offlineFiles = OfflineMediaFileStore(context.filesDir.resolve("remote-offline-v1"))
        val offlineKey = OfflineMediaIdentity.itemKey(source, "song.flac")
        val offlineRequest = UUID.randomUUID().toString()
        dao.enqueue(OfflineMediaEntity(offlineKey, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
            OfflinePinEntity(offlineKey, "track", "test"), offlineRequest)
        val stage = offlineFiles.createStage()
        offlineFiles.append(stage, 0, 3, ByteArrayInputStream(byteArrayOf(1, 2, 3)))
        val snapshot = offlineFiles.commit(stage, 3)
        val hash = snapshot.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(1, dao.claim(offlineKey, offlineRequest))
        assertEquals(1, dao.attachStage(offlineKey, offlineRequest, stage, "revision", 3))
        assertEquals(1, dao.checkpoint(offlineKey, offlineRequest, stage, 3))
        assertTrue(dao.publish(offlineKey, offlineRequest, stage, "revision", snapshot.name, 3, hash).published)

        val deleted = CompletableDeferred<Unit>()
        val observer = object : FileObserver(checkNotNull(file.parentFile), DELETE or MOVED_FROM) {
            override fun onEvent(event: Int, path: String?) {
                if (path == file.name) deleted.complete(Unit)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val diagnostics = BackendDiagnosticsRuntime()
        var services: AppServices? = null
        observer.startWatching()
        try {
            instrumentation.runOnMainSync {
                services = AppServices(
                    applicationContext = context,
                    appScope = scope,
                    appDispatchers = AppDispatchers.production(),
                    backgroundWorkPolicy = AppBackgroundWorkPolicy(MutableStateFlow(false)),
                    portableSettingsBackup = PortableSettingsBackup(context, ownerScope = scope),
                    backendDiagnostics = diagnostics,
                )
                checkNotNull(services).removeNetworkSource(source)
            }
            withTimeout(20_000) { checkNotNull(services).networkSources.first { list -> list.none { it.id == id } } }
            if (file.exists()) withTimeout(20_000) { deleted.await() }
            assertFalse(file.exists())
            withTimeout(20_000) { while (dao.media(offlineKey) != null) delay(100) }
            assertFalse(context.filesDir.resolve("remote-offline-v1").resolve(snapshot.name).exists())
        } finally {
            observer.stopWatching()
            try {
                services?.let { active ->
                    val stopped = CompletableDeferred<kotlinx.coroutines.Deferred<AppServicesShutdownResult>>()
                    instrumentation.runOnMainSync { stopped.complete(active.release()) }
                    val result = withTimeout(20_000) { stopped.await().await() }
                    assertTrue("app services shutdown must complete without failures", result.failures.isEmpty())
                }
            } finally {
                NetworkLibrarySourceStore(context).remove(id)
                credentials.remove(source.credentialKey)
                dao.removePinWithResult(offlineKey, "track", "test")
                OfflineRemovalEngine(dao, offlineFiles).remove(offlineKey, offlineRequest)
                database.close()
                scope.cancel()
                diagnostics.close()
            }
        }
    }
}
