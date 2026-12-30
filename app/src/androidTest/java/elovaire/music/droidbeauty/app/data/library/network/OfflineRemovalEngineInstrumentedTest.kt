package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineRemovalEngineInstrumentedTest {
    @Test
    fun overlappingPinsAndOpenReadersProtectTheSnapshotUntilRemovalIsSafe(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-removal-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.offlineDownloadDao()
        val files = OfflineMediaFileStore(directory)
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val bytes = "retained original bytes".toByteArray()
            val stage = files.createStage()
            files.append(stage, 0, bytes.size.toLong(), ByteArrayInputStream(bytes))
            val stored = files.commit(stage, bytes.size.toLong())
            val digest = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val key = OfflineMediaIdentity.itemKey(source, "song.flac")
            val media = OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123)
            val first = OfflinePinEntity(key, "track", "first")
            val second = OfflinePinEntity(key, "playlist", "second")
            dao.enqueue(media, first, "request-1")
            dao.enqueue(media, second, "ignored")
            assertEquals(1, dao.claim(key, "request-1"))
            assertEquals(1, dao.attachStage(key, "request-1", stage, "revision", stored.sizeBytes))
            assertEquals(1, dao.checkpoint(key, "request-1", stage, stored.sizeBytes))
            assertTrue(dao.publish(key, "request-1", stage, "revision", stored.name, stored.sizeBytes, digest).published)
            val resolver = OfflineMediaResolver(sources, credentials, dao, files)
            val active = checkNotNull(resolver.open(id, "song.flac", 0, -1))
            val removal = OfflineRemovalEngine(dao, files)

            val retainedRemoval = dao.removePinWithResult(key, "track", "first")
            assertTrue(retainedRemoval.removed)
            assertNull(retainedRemoval.cleanupRequestId)
            assertNotNull(dao.playableMedia(key))
            assertEquals("request-1", dao.removePinWithResult(key, "playlist", "second").cleanupRequestId)
            assertFalse(removal.remove(key, "request-1"))
            assertTrue(directory.resolve(stored.name).isFile)
            assertArrayEquals(bytes, active.input.readBytes())

            OfflineItemCoordination.withOwnership(key) { dao.enqueue(media, first, "request-2") }
            assertTrue(removal.remove(key, "request-1"))
            assertNotNull(dao.playableMedia(key))
            assertEquals("request-2", dao.removePinWithResult(key, "track", "first").cleanupRequestId)
            assertFalse(removal.remove(key, "request-2"))
            active.close()
            assertTrue(removal.remove(key, "request-2"))
            assertFalse(directory.resolve(stored.name).exists())
            assertNull(dao.media(key))
        } finally {
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun interruptedStageAndItsRenamedFileAreRemovedIdempotently(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-stage-removal-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.offlineDownloadDao()
        val files = OfflineMediaFileStore(directory)
        try {
            val key = OfflineMediaIdentity.itemKey(source, "song.flac")
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "first"), "request-1")
            assertEquals(1, dao.claim(key, "request-1"))
            val stage = files.createStage()
            val bytes = byteArrayOf(1, 2, 3)
            assertEquals(1, dao.attachStage(key, "request-1", stage, "revision", 3))
            files.append(stage, 0, 3, ByteArrayInputStream(bytes))
            assertEquals(1, dao.checkpoint(key, "request-1", stage, 3))
            val renamed = files.commit(stage, 3)
            assertEquals("request-1", dao.removePinWithResult(key, "track", "first").cleanupRequestId)
            val removal = OfflineRemovalEngine(dao, files)
            assertTrue(removal.remove(key, "request-1"))
            assertFalse(directory.resolve(renamed.name).exists())
            assertNull(dao.media(key))
            assertTrue(removal.remove(key, "request-1"))
        } finally {
            database.close()
            directory.deleteRecursively()
        }
    }
    @Test
    fun removalWaitsForAnActiveTransferBeforeDeletingItsStage(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-active-removal-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.offlineDownloadDao()
        val files = OfflineMediaFileStore(directory)
        try {
            val key = OfflineMediaIdentity.itemKey(source, "song.flac")
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "first"), "request-1")
            assertEquals(1, dao.claim(key, "request-1"))
            val stage = files.createStage()
            assertEquals(1, dao.attachStage(key, "request-1", stage, "revision", 3))
            val held = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val transfer = launch(start = CoroutineStart.UNDISPATCHED) {
                OfflineItemCoordination.withItem(key) {
                    held.complete(Unit)
                    release.await()
                }
            }
            held.await()
            assertEquals("request-1", dao.removePinWithResult(key, "track", "first").cleanupRequestId)
            val removal = async(start = CoroutineStart.UNDISPATCHED) { OfflineRemovalEngine(dao, files).remove(key, "request-1") }
            assertFalse(removal.isCompleted)
            assertTrue(directory.resolve(stage).exists())
            release.complete(Unit)
            transfer.join()
            assertTrue(removal.await())
            assertFalse(directory.resolve(stage).exists())
            assertNull(dao.media(key))
        } finally {
            database.close()
            directory.deleteRecursively()
        }
    }

}
