package elovaire.music.droidbeauty.app.data.library.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadDaoInstrumentedTest {
    @Test
    fun lateIdentityConflictRollsBackEarlierBatches(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.offlineDownloadDao()
            val items = List(501) { id ->
                OfflineCollectionQueueItem(OfflineMediaEntity("k$id", "s", "scope", "$id.flac", id.toLong()), "r$id")
            }
            val existing = items.last().media.copy(sourceScope = "other")
            dao.enqueue(existing, OfflinePinEntity(existing.itemKey, "track", "explicit"), "original")
            val failure = runCatching { dao.enqueueCollection(items, "playlist", "1") }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(null, dao.media("k0"))
            assertEquals("original", dao.download(existing.itemKey)?.requestId)
            assertEquals(1, dao.pinCount(existing.itemKey))
        } finally {
            database.close()
        }
    }

    @Test
    fun duplicateOccurrencesDoNotMultiplyCollectionSql(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val statements = AtomicInteger()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java)
            .setQueryCallback(RoomDatabase.QueryCallback { sql, _ ->
                if (sql.contains("offline_") && (sql.startsWith("INSERT") || sql.startsWith("SELECT") ||
                        sql.startsWith("UPDATE"))) statements.incrementAndGet()
            }, Executor { it.run() }).build()
        try {
            val dao = database.offlineDownloadDao()
            dao.media("warmup")
            val counts = listOf(16, 160, 1_600).map { size ->
                val items = List(size) { index ->
                    val id = index % 16
                    val key = "item-$size-$id"
                    OfflineCollectionQueueItem(
                        OfflineMediaEntity(key, "source", "scope", "$key.flac", id.toLong()),
                        "request-$index",
                    )
                }
                statements.set(0)
                val start = System.nanoTime()
                dao.enqueueCollection(items, "playlist", size.toString())
                val elapsed = System.nanoTime() - start
                val count = statements.get()
                android.util.Log.i("OfflineQueryWork", "occurrences=$size distinct=16 sql=$count ns=$elapsed")
                assertEquals("request-0", dao.download(items.first().media.itemKey)?.requestId)
                assertEquals(16, dao.observeCollection("playlist", size.toString()).first().pinned)
                count
            }
            assertTrue(counts.first() > 0)
            assertEquals(List(counts.size) { counts.first() }, counts)
        } finally {
            database.close()
        }
    }

    @Test
    fun invalidDuplicateRollsBackTheEntireCollection(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.offlineDownloadDao()
            val first = OfflineMediaEntity("first", "source", "scope", "first.flac", 1)
            val second = OfflineMediaEntity("second", "source", "scope", "second.flac", 2)
            val items = listOf(OfflineCollectionQueueItem(first, "a"), OfflineCollectionQueueItem(second, "b"))
            suspend fun reject(duplicate: OfflineCollectionQueueItem): Throwable? {
                val failure = runCatching { dao.enqueueCollection(items + duplicate, "playlist", "42") }.exceptionOrNull()
                assertEquals(null, dao.media(first.itemKey))
                assertEquals(null, dao.media(second.itemKey))
                assertEquals(0, dao.observeCollection("playlist", "42").first().pinned)
                return failure
            }
            assertTrue(reject(OfflineCollectionQueueItem(second.copy(songId = 3), "c")) is IllegalStateException)
            assertTrue(reject(OfflineCollectionQueueItem(second, " ")) is IllegalArgumentException)
        } finally {
            database.close()
        }
    }

    @Test
    fun explicitRetrySurvivesEitherOrderingOfSnapshotInvalidation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.offlineDownloadDao()
            for (invalidateFirst in listOf(false, true)) {
                val key = "item-$invalidateFirst"
                val media = OfflineMediaEntity(key, "source", "scope", "$key.flac", 1)
                val stage = "${java.util.UUID.randomUUID()}.partial"
                val file = stage.removeSuffix(".partial") + ".media"
                val hash = "a".repeat(64)
                dao.enqueue(media, OfflinePinEntity(key, "playlist", "42"), "first")
                assertEquals(1, dao.claim(key, "first"))
                assertEquals(1, dao.attachStage(key, "first", stage, "revision", 1))
                assertEquals(1, dao.checkpoint(key, "first", stage, 1))
                assertTrue(dao.publish(key, "first", stage, "revision", file, 1, hash).published)
                assertFalse(dao.queueTrackRetry(key, "second"))
                dao.enqueue(media, OfflinePinEntity(key, "track", "explicit"), "ignored")
                if (invalidateFirst) {
                    assertEquals(1, dao.markSnapshotUnavailable(key, file, 1, hash, "revision"))
                }
                assertTrue(dao.queueTrackRetry(key, "second"))
                assertEquals(0, dao.markSnapshotUnavailable(key, file, 1, hash, "revision"))
                assertFalse(dao.queueTrackRetry(key, "third"))
                assertEquals("second", dao.download(key)?.requestId)
                assertEquals(file, dao.media(key)?.fileName)
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun collectionEnqueueIsAtomicAndDeduplicatesOverlappingPins(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.offlineDownloadDao()
            assertEquals(OfflineCollectionRecord(0, 0, 0, 0), dao.observeCollection("playlist", "42").first())
            val first = OfflineMediaEntity("first", "source", "scope", "first.flac", 1)
            val second = OfflineMediaEntity("second", "source", "scope", "second.flac", 2)
            dao.enqueue(first, OfflinePinEntity("first", "track", "explicit"), "first-request")
            dao.enqueueCollection(listOf(OfflineCollectionQueueItem(first, "a"), OfflineCollectionQueueItem(first, "b"),
                OfflineCollectionQueueItem(second, "c")), "playlist", "42")
            assertEquals(2, dao.pinCount("first"))
            assertEquals(1, dao.pinCount("second"))
            assertEquals(OfflineCollectionRecord(2, 0, 2, 0), dao.observeCollection("playlist", "42").first())
            assertEquals("first-request", dao.download("first")?.requestId)
            assertEquals(listOf("first"), dao.pendingDownloads("").map { it.itemKey })
            assertEquals(listOf(OfflineCollectionOwner("playlist", "42")), dao.pendingCollectionOwners("", ""))
            assertEquals(listOf("first", "second"),
                dao.pendingCollectionDownloads("playlist", "42", "", retryable = false).map { it.itemKey })
            val third = OfflineMediaEntity("third", "source", "scope", "third.flac", 3)
            val failure = runCatching {
                dao.enqueueCollection(listOf(OfflineCollectionQueueItem(third, "d"),
                    OfflineCollectionQueueItem(second.copy(sourceScope = "other"), "e")), "album", "7")
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(null, dao.media("third"))
            assertEquals(1, dao.pinCount("second"))
            assertEquals(1, dao.claim("second", "c"))
            assertEquals(1, dao.recordFailure("second", "c", "Failed", "test"))
            assertEquals(OfflineCollectionRecord(2, 0, 1, 1), dao.observeCollection("playlist", "42").first())
            assertEquals(1, dao.queueCollectionRetries("playlist", "42", "retry"))
            assertEquals("retry", dao.download("second")?.requestId)
            assertEquals(2, dao.removeCollection("playlist", "42"))
            assertEquals(OfflineCollectionRecord(0, 0, 0, 0), dao.observeCollection("playlist", "42").first())
            assertEquals(1, dao.pinCount("first"))
            assertEquals("Queued", dao.download("first")?.state)
            assertEquals(0, dao.pinCount("second"))
            assertEquals("Removing", dao.download("second")?.state)
            dao.enqueueCollection(listOf(OfflineCollectionQueueItem(second, "new-request")), "album", "7")
            assertEquals("Queued", dao.download("second")?.state)
            assertEquals("new-request", dao.download("second")?.requestId)
        } finally {
            database.close()
        }
    }

    @Test
    fun overlappingPinsAndGenerationChecksProtectPublishedSnapshots(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.offlineDownloadDao()
            val media = OfflineMediaEntity("item", "source", "account-scope", "song.flac", 123)
            val stage1 = "00000000-0000-0000-0000-000000000001.partial"
            val file1 = stage1.removeSuffix(".partial") + ".media"
            val stage2 = "00000000-0000-0000-0000-000000000002.partial"
            val file2 = stage2.removeSuffix(".partial") + ".media"
            val hash1 = "a".repeat(64)
            val hash2 = "b".repeat(64)
            val album = OfflinePinEntity("item", "album", "album-1")
            val playlist = OfflinePinEntity("item", "playlist", "playlist-1")
            dao.enqueue(media, album, "request-1")
            dao.enqueue(media, playlist, "duplicate-request")
            assertEquals(2, dao.pinCount("item"))
            val collision = runCatching {
                dao.enqueue(media.copy(sourceScope = "other-account"), OfflinePinEntity("item", "album", "other"), "request-x")
            }.exceptionOrNull()
            assertTrue(collision is IllegalStateException)
            assertEquals(2, dao.pinCount("item"))
            assertEquals("request-1", dao.download("item")?.requestId)
            assertEquals(0, dao.claim("item", "duplicate-request"))
            assertEquals(1, dao.claim("item", "request-1"))
            assertEquals(1, dao.attachStage("item", "request-1", stage1, "revision-1", 6))
            assertEquals(0, dao.checkpoint("item", "request-1", stage1, 7))
            assertEquals(1, dao.checkpoint("item", "request-1", stage1, 6))
            assertFalse(dao.publish("item", "request-1", stage1, "wrong", file1, 6, hash1).published)
            assertTrue(dao.publish("item", "request-1", stage1, "revision-1", file1, 6, hash1).published)
            assertEquals(OfflinePinRemovalResult(true, null), dao.removePinWithResult("item", "album", "album-1"))
            assertEquals(1, dao.pinCount("item"))

            assertEquals(0, dao.queueRefresh("item", "request-1"))
            assertEquals(1, dao.queueRefresh("item", "request-2"))
            assertEquals(0, dao.markSnapshotUnavailable("item", file1, 6, hash1, "revision-1"))
            assertEquals(1, dao.claim("item", "request-2"))
            assertEquals(1, dao.attachStage("item", "request-2", stage2, "revision-2", 8))
            assertEquals(file1, dao.media("item")?.fileName)
            assertFalse(dao.publish("item", "request-2", stage2, "revision-2", file2, 8, hash2).published)
            assertEquals(1, dao.checkpoint("item", "request-2", stage2, 8))
            val result = dao.publish("item", "request-2", stage2, "revision-2", file2, 8, hash2)
            assertTrue(result.published)
            assertEquals(0, dao.markSnapshotUnavailable("item", file1, 6, hash1, "revision-1"))
            assertEquals(file1, result.previousFileName)
            assertEquals("request-2", dao.removePinWithResult("item", "playlist", "playlist-1").cleanupRequestId)
            assertEquals(OfflineDownloadState.Removing.name, dao.download("item")?.state)
            dao.enqueue(media, album, "request-3")
            assertEquals(OfflineDownloadState.Queued.name, dao.download("item")?.state)
            assertEquals(file2, dao.media("item")?.fileName)
            assertEquals(0, dao.claim("item", "request-2"))

            val other = media.copy(itemKey = "other", relativePath = "other.flac", songId = 124)
            val onlyPin = OfflinePinEntity("other", "track", "explicit")
            dao.enqueue(other, onlyPin, "old-request")
            assertEquals(1, dao.claim("other", "old-request"))
            assertEquals(1, dao.attachStage("other", "old-request", stage1, "revision-1", 6))
            assertEquals(1, dao.checkpoint("other", "old-request", stage1, 6))
            assertEquals("old-request", dao.removePinWithResult("other", "track", "explicit").cleanupRequestId)
            assertFalse(dao.publish("other", "old-request", stage1, "revision-1", file1, 6, hash1).published)
            assertEquals(null, dao.media("other")?.fileName)

            val paused = media.copy(itemKey = "paused", relativePath = "paused.flac", songId = 125)
            dao.enqueue(paused, OfflinePinEntity("paused", "track", "explicit"), "pause-1")
            assertEquals(1, dao.claim("paused", "pause-1"))
            assertEquals(1, dao.attachStage("paused", "pause-1", stage1, "revision-1", 6))
            assertEquals(1, dao.checkpoint("paused", "pause-1", stage1, 3))
            assertEquals(1, dao.pause("paused"))
            assertEquals(0, dao.recordFailure("paused", "pause-1", "Failed", "late"))
            assertEquals(0, dao.queueRetry("paused", "pause-1"))
            assertEquals(1, dao.queueRetry("paused", "pause-2"))
            assertEquals(3L, dao.download("paused")?.downloadedBytes)
            assertEquals(0, dao.claim("paused", "pause-1"))
            assertEquals(1, dao.claim("paused", "pause-2"))
        } finally { database.close() }
    }
}
