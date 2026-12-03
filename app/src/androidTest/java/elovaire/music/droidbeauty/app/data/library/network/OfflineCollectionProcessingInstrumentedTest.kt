package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineCollectionQueueItem
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineCollectionProcessingInstrumentedTest {
    @Test
    fun collectionTransferRetriesInterruptedItemAndPreservesOriginalBytes(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-collection-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val first = ByteArray(170_000) { (it * 31).toByte() }
        val second = ByteArray(90_000) { (it * 17 + 3).toByte() }
        val failOnce = AtomicBoolean(true)
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            val isFirst = url.path.endsWith("first.flac")
            val body = if (isFirst) first else second
            object : HttpURLConnection(url) {
                private val start get() = getRequestProperty("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
                private val end get() = getRequestProperty("Range")?.substringAfter('-')?.takeIf(String::isNotEmpty)?.toInt() ?: body.lastIndex
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (getRequestProperty("Range") == null) HTTP_OK else HTTP_PARTIAL
                override fun getContentLengthLong() = (end - start + 1).toLong()
                override fun getHeaderField(name: String?) = when (name) {
                    "ETag" -> if (isFirst) "\"first\"" else "\"second\""
                    "Content-Range" -> if (getRequestProperty("Range") == null) null else "bytes $start-$end/${body.size}"
                    else -> null
                }
                override fun getInputStream(): ByteArrayInputStream {
                    if (isFirst && failOnce.compareAndSet(true, false)) throw SocketException("fixture interruption")
                    return ByteArrayInputStream(body, start, end - start + 1)
                }
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val dao = db.offlineDownloadDao()
            val paths = listOf("album/first.flac", "album/second.flac")
            val items = paths.mapIndexed { index, path ->
                val key = OfflineMediaIdentity.itemKey(source, path)
                OfflineCollectionQueueItem(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), path,
                    (index + 1).toLong()), "request-$index")
            }
            dao.enqueueCollection(items, "album", "7")
            dao.enqueue(items[1].media, OfflinePinEntity(items[1].media.itemKey, "track", "explicit"), "other-request")
            val engine = OfflineTransferEngine(dao, OfflineMediaFileStore(directory), registry, 0)
            var failures = 0
            assertFalse(processOfflineCollection(dao, "album", "7", { engine.transfer(it.itemKey, it.requestId) }, { failures++ }))
            assertEquals(1, failures)
            assertEquals("RetryableFailure", dao.download(items[0].media.itemKey)?.state)
            assertEquals("Complete", dao.download(items[1].media.itemKey)?.state)
            assertTrue(processOfflineCollection(dao, "album", "7", { engine.transfer(it.itemKey, it.requestId) }, { failures++ }))
            for ((item, expected) in items.zip(listOf(first, second))) {
                val media = checkNotNull(dao.media(item.media.itemKey))
                assertEquals("Complete", dao.download(item.media.itemKey)?.state)
                assertArrayEquals(expected, File(directory, checkNotNull(media.fileName)).readBytes())
            }
            assertEquals(2, dao.removeCollection("album", "7"))
            assertEquals("Removing", dao.download(items[0].media.itemKey)?.state)
            assertEquals("Complete", dao.download(items[1].media.itemKey)?.state)
            assertEquals(1, dao.pinCount(items[1].media.itemKey))
        } finally {
            registry.release()
            NetworkLibrarySourceStore(context).remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun pagesFreshItemsBeforeRetryingAndKeepsFailuresIsolated(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ElovaireDatabase::class.java).build()
        try {
            val dao = db.offlineDownloadDao()
            val items = (0..129).map { number ->
                val key = "%03d".format(number)
                OfflineCollectionQueueItem(OfflineMediaEntity(key, "source", "scope", "$key.flac", number.toLong()), "r$key")
            }
            dao.enqueueCollection(items, "playlist", "42")
            val seen = mutableListOf<String>()
            var failures = 0
            val first = processOfflineCollection(dao, "playlist", "42", transfer = { item ->
                seen += item.itemKey
                assertEquals(1, dao.claim(item.itemKey, item.requestId))
                val state = if (item.itemKey == "000") "RetryableFailure" else "Failed"
                assertEquals(1, dao.recordFailure(item.itemKey, item.requestId, state, "test"))
                throw IllegalStateException("test")
            }, recordFailure = { failures++ })
            assertFalse(first)
            assertEquals(130, seen.size)
            assertEquals(130, seen.distinct().size)
            assertEquals(130, failures)
            seen.clear()
            val second = processOfflineCollection(dao, "playlist", "42", transfer = { item ->
                seen += item.itemKey
                assertEquals(1, dao.claim(item.itemKey, item.requestId))
                assertEquals(1, dao.recordFailure(item.itemKey, item.requestId, "Failed", "test"))
                throw IllegalStateException("test")
            }, recordFailure = {})
            assertTrue(second)
            assertEquals(listOf("000"), seen)
        } finally { db.close() }
    }

    @Test
    fun pendingFailureRequiresRetryAndCancellationPropagates(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ElovaireDatabase::class.java).build()
        try {
            val dao = db.offlineDownloadDao()
            val media = OfflineMediaEntity("item", "source", "scope", "item.flac", 1)
            dao.enqueueCollection(listOf(OfflineCollectionQueueItem(media, "request")), "album", "7")
            assertFalse(processOfflineCollection(dao, "album", "7", transfer = { throw IllegalStateException() }, recordFailure = {}))
            var recorded = false
            val thrown = runCatching {
                processOfflineCollection(dao, "album", "7", transfer = { throw CancellationException() }, recordFailure = { recorded = true })
            }.exceptionOrNull()
            assertTrue(thrown is CancellationException)
            assertFalse(recorded)
            assertEquals("Queued", dao.download("item")?.state)
        } finally { db.close() }
    }
}
