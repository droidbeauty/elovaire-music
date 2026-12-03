package elovaire.music.droidbeauty.app.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadActionsInstrumentedTest {
    @Test
    fun pauseAndRetryPersistAReplacementRequest(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://missing.invalid", "", "user", "test-$id")
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        val originalRequest = UUID.randomUUID().toString()
        val database = ElovaireDatabase.create(context)
        val dao = database.offlineDownloadDao()
        try {
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "explicit"), originalRequest)
            val container = withContext(Dispatchers.Main) { context.container }
            assertTrue(container.pauseOfflineDownload(key))
            assertEquals("Paused", dao.download(key)?.state)
            assertFalse(container.pauseOfflineDownload(key))
            assertTrue(container.retryOfflineDownload(key))
            val replacement = checkNotNull(dao.download(key))
            assertNotEquals(originalRequest, replacement.requestId)
            withTimeout(20_000) { while (dao.download(key)?.state != "Failed") delay(100) }
            assertEquals("SourceRemoved", dao.download(key)?.failureKind)
        } finally {
            dao.removePin(key, "track", "explicit")
            dao.deleteUnpinned(key)
            database.close()
        }
    }
}
