package elovaire.music.droidbeauty.app.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadActionsInstrumentedTest {
    @Test
    fun transferRetainsTheProcessDatabaseUntilItsLastRead(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = withContext(Dispatchers.Main) { AppContainer(context, BackendDiagnosticsRuntime()) }
        val resume = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        try {
            withTimeout(20_000) {
                val transfer = async {
                    owner.withOfflineTransfer { dao, registry ->
                        owner.withOfflineTransfer { otherDao, otherRegistry ->
                            assertSame(dao, otherDao)
                            assertSame(registry, otherRegistry)
                        }
                        entered.complete(Unit)
                        resume.await()
                        dao.pinCount("fixture-" + UUID.randomUUID())
                    }
                }
                entered.await()
                val closing = withContext(Dispatchers.Main) { owner.release() }
                assertSame(closing, owner.release())
                assertFalse(closing.isCompleted)
                val late = runCatching { owner.withOfflineTransfer { _, _ -> Unit } }
                assertTrue(late.exceptionOrNull() is IllegalStateException)
                resume.complete(Unit)
                assertEquals(0, transfer.await())
                val failures = closing.await().failures
                assertTrue(failures.toString(), failures.isEmpty())
            }
        } finally {
            resume.complete(Unit)
            withContext(Dispatchers.Main) { owner.release() }.await()
        }
    }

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
            dao.removePinWithResult(key, "track", "explicit")
            dao.deleteUnpinned(key)
            database.close()
        }
    }
}
