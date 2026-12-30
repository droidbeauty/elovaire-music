package elovaire.music.droidbeauty.app.data.library.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadObservationInstrumentedTest {
    @Test
    fun workerHandleChangesReachTheAppObserver(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val key = UUID.randomUUID().toString()
        val writer = ElovaireDatabase.create(context)
        val reader = ElovaireDatabase.create(context)
        val dao = writer.offlineDownloadDao()
        val updates = Channel<OfflineTrackRecord?>(Channel.UNLIMITED)
        val observer = launch { reader.offlineDownloadDao().observeTrack(key).collect { updates.send(it) } }
        suspend fun awaitState(predicate: (OfflineTrackRecord?) -> Boolean): OfflineTrackRecord? =
            withTimeout(10_000) {
                while (true) {
                    val value = updates.receive()
                    if (predicate(value)) return@withTimeout value
                }
                @Suppress("UNREACHABLE_CODE") null
            }
        try {
            assertNull(awaitState { it == null })
            dao.enqueue(OfflineMediaEntity(key, id, "scope", "song.flac", 123),
                OfflinePinEntity(key, "track", "test"), "request")
            assertEquals("Queued", awaitState { it?.downloadState == "Queued" }?.downloadState)
            assertEquals(1, dao.claim(key, "request"))
            assertEquals("Downloading", awaitState { it?.downloadState == "Downloading" }?.downloadState)
            assertEquals(1, dao.attachStage(key, "request", "stage", "revision", 100))
            assertEquals(1, dao.checkpoint(key, "request", "stage", 40))
            assertEquals(40L, awaitState { it?.transferBytes == 40L }?.transferBytes)
            assertEquals(1, dao.pause(key))
            assertEquals("Paused", awaitState { it?.downloadState == "Paused" }?.downloadState)
            dao.removePinWithResult(key, "track", "test")
            assertEquals(1, dao.deleteUnpinned(key))
            assertNull(awaitState { it == null })
        } finally {
            observer.cancel()
            dao.removePinWithResult(key, "track", "test")
            dao.deleteUnpinned(key)
            updates.close()
            writer.close()
            reader.close()
        }
    }
}
