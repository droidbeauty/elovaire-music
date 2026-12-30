package elovaire.music.droidbeauty.app.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.network.OfflineItemCoordination
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackStatus
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackTransferState
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineQueueAppIntegrationTest {
    @Test
    fun configuredSourceCanQueuePauseAndRemoveATrack(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://missing.invalid", "", "user", "test-$id")
        val container = withContext(Dispatchers.Main) { context.container }
        val library = container.libraryActionDependencies
        val database = ElovaireDatabase.create(context)
        val dao = database.offlineDownloadDao()
        var key: String? = null
        val statuses = Channel<OfflineTrackStatus?>(Channel.UNLIMITED)
        var observer: kotlinx.coroutines.Job? = null
        suspend fun awaitStatus(predicate: (OfflineTrackStatus) -> Boolean): OfflineTrackStatus = withTimeout(20_000) {
            while (true) {
                val status = statuses.receive()
                if (status != null && predicate(status)) return@withTimeout status
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }
        try {
            library.saveNetworkSource(source, NetworkCredentials("user", "test-secret"))
            withTimeout(20_000) { library.networkSources.first { values -> values.any { it.id == id } } }
            observer = launch { container.observeOfflineTrack(NetworkResourceUri.create(id, "song.flac"))
                .collect { statuses.send(it) } }
            awaitStatus { !it.explicitlyPinned }
            key = container.queueOfflineDownload(id, "song.flac", 123, "track", "explicit")
            assertEquals(1, dao.pinCount(key))
            assertTrue(awaitStatus { it.explicitlyPinned }.pinCount > 0)
            assertTrue(container.pauseOfflineDownload(key))
            assertEquals("Paused", dao.download(key)?.state)
            assertEquals(OfflineTrackTransferState.Paused, awaitStatus { it.downloadState == OfflineTrackTransferState.Paused }.downloadState)
            val completedRequest = UUID.randomUUID().toString()
            val stage = "${UUID.randomUUID()}.partial"
            val mediaName = stage.removeSuffix(".partial") + ".media"
            assertEquals(1, dao.queueRetry(key, completedRequest))
            assertEquals(1, dao.claim(key, completedRequest))
            assertEquals(1, dao.attachStage(key, completedRequest, stage, "revision", 1))
            assertEquals(1, dao.checkpoint(key, completedRequest, stage, 1))
            assertTrue(dao.publish(key, completedRequest, stage, "revision", mediaName, 1, "a".repeat(64)).published)
            assertTrue(container.retryOfflineDownload(key))
            assertTrue(dao.download(key)?.requestId != completedRequest)
            assertEquals(mediaName, dao.media(key)?.fileName)
            OfflineItemCoordination.withOwnership(key) {
                dao.enqueue(checkNotNull(dao.media(key)).copy(fileName = null, sizeBytes = null, sha256 = null, revisionKey = null),
                    OfflinePinEntity(key, "playlist", "fixture"), UUID.randomUUID().toString())
            }
            assertTrue(container.removeOfflinePin(key, "track", "explicit"))
            assertEquals(1, dao.pinCount(key))
            assertTrue(container.removeOfflinePin(key, "playlist", "fixture"))
            withTimeout(20_000) { while (dao.media(key) != null) delay(100) }
        } finally {
            observer?.cancel()
            statuses.close()
            key?.let { item ->
                dao.removePinWithResult(item, "track", "explicit")
                dao.removePinWithResult(item, "playlist", "fixture")
                dao.deleteUnpinned(item)
            }
            library.removeNetworkSource(source)
            withTimeout(20_000) { library.networkSources.first { values -> values.none { it.id == id } } }
            database.close()
        }
    }
}
