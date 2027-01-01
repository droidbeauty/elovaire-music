package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTransferEngineInstrumentedTest {
    @Test
    fun interruptedTransferResumesAtTheLastVerifiedCheckpoint(): Unit = runBlocking { scenario(replaceRevision = false) }

    @Test
    fun truncatedHttpBodyIsRetryableAndResumesAtTheVerifiedCheckpoint(): Unit = runBlocking {
        scenario(replaceRevision = false, protocolFailure = true)
    }

    @Test
    fun changedRevisionDiscardsTheOldPartialBeforeRestarting(): Unit = runBlocking { scenario(replaceRevision = true) }

    @Test
    fun weakValidatorCannotPublishAnOfflineSnapshot(): Unit = runBlocking { scenario(replaceRevision = false, weakValidator = true) }

    @Test
    fun changedAccountCannotTransferThePreviousAccountsItem(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-scope-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "old-user", "old-$id")
        val replacement = source.copy(username = "new-user", credentialKey = "new-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        try {
            sources.upsert(replacement)
            credentials.put(id, replacement.credentialKey, NetworkCredentials("new-user", "secret"))
            val dao = database.offlineDownloadDao()
            val key = OfflineMediaIdentity.itemKey(source, "song.flac")
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "explicit"), "request")
            val engine = OfflineTransferEngine(dao, OfflineMediaFileStore(directory), registry, 0)
            assertTrue(runCatching { engine.transfer(key, "request") }.exceptionOrNull() is NetworkRemoteIoException)
            assertEquals("Failed", dao.download(key)?.state)
            assertEquals(null, dao.download(key)?.stageName)
            assertFalse(directory.exists())
        } finally {
            registry.release()
            NetworkLibrarySourceStore(context).remove(id)
            credentials.remove(replacement.credentialKey)
            database.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun resumedCopyReusesOneBufferAcrossDurableCheckpoints(): Unit = runBlocking {
        for (chunks in listOf(1, 8, 64)) {
            scenario(replaceRevision = false, resumedChunks = chunks)
        }
    }

    @Test
    fun interruptedBodyRemainsRetryableWhenCloseAlsoFails(): Unit = runBlocking {
        scenario(replaceRevision = false, closeFailure = true)
    }

    private suspend fun scenario(
        replaceRevision: Boolean,
        weakValidator: Boolean = false,
        protocolFailure: Boolean = false,
        closeFailure: Boolean = false,
        resumedChunks: Int? = null,
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-transfer-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val size = resumedChunks?.let { (it + 1) * 512 * 1024 - 1 } ?: 1_200_000
        val firstBody = ByteArray(size) { (it * 31).toByte() }
        val secondBody = if (replaceRevision) ByteArray(size) { (it * 17 + 3).toByte() } else firstBody
        var previousBuffer: ByteArray? = null
        var bufferCount = 0
        var currentBody = firstBody
        var currentEtag = if (weakValidator) "W/\"weak\"" else "\"first\""
        val failFirst = AtomicBoolean(true)
        val starts = mutableListOf<Int>()
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            val body = currentBody
            val etag = currentEtag
            object : HttpURLConnection(url) {
                private val rangeStart: Int get() = getRequestProperty("Range")?.substringAfter("bytes=")
                    ?.substringBefore('-')?.toInt() ?: 0
                private val rangeEnd: Int get() = getRequestProperty("Range")?.substringAfter('-')
                    ?.takeIf(String::isNotEmpty)?.toInt() ?: (body.size - 1)
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (getRequestProperty("Range") == null) HTTP_OK else HTTP_PARTIAL
                override fun getContentLengthLong() = (rangeEnd - rangeStart + 1).toLong()
                override fun getHeaderField(name: String?) = when (name) {
                    "ETag" -> etag
                    "Content-Range" -> if (getRequestProperty("Range") == null) null else "bytes $rangeStart-$rangeEnd/${body.size}"
                    else -> null
                }
                override fun getInputStream(): ByteArrayInputStream {
                    starts += rangeStart
                    val fail = failFirst.compareAndSet(true, false)
                    return object : ByteArrayInputStream(body, rangeStart, rangeEnd - rangeStart + 1) {
                        private var delivered = 0
                        override fun close() {
                            if (closeFailure && fail) throw IOException("fixture close failure")
                            super.close()
                        }
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (fail && delivered >= 512 * 1024) {
                                if (protocolFailure) throw java.net.ProtocolException("unexpected end of stream")
                                throw java.net.SocketException("fixture interruption")
                            }
                            if (!fail && resumedChunks != null && previousBuffer !== b) {
                                previousBuffer = b
                                bufferCount++
                            }
                            return super.read(b, off, len).also { if (it > 0) delivered += it }
                        }
                    }
                }
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val dao = database.offlineDownloadDao()
            val path = "album/song.flac"
            val itemKey = OfflineMediaIdentity.itemKey(source, path)
            dao.enqueue(OfflineMediaEntity(itemKey, id, OfflineMediaIdentity.sourceScope(source), path, 123),
                OfflinePinEntity(itemKey, "track", "explicit"), "request")
            val engine = OfflineTransferEngine(dao, OfflineMediaFileStore(directory), registry, 0)
            assertTrue(runCatching { engine.transfer(itemKey, "request") }.exceptionOrNull() is IOException)
            val interrupted = checkNotNull(dao.download(itemKey))
            assertEquals(if (weakValidator) "Failed" else "RetryableFailure", interrupted.state)
            if (weakValidator) {
                assertEquals(0L, interrupted.downloadedBytes)
                assertEquals(null, interrupted.stageName)
                assertEquals(null, dao.media(itemKey)?.fileName)
                return
            }
            assertEquals(512L * 1024, interrupted.downloadedBytes)
            val oldStage = checkNotNull(interrupted.stageName)
            // Simulate process death after a worker claimed the persisted request.
            assertEquals(1, dao.claim(itemKey, "request"))
            if (replaceRevision) {
                currentBody = secondBody
                currentEtag = "\"second\""
            } else {
                // Simulate bytes reaching the staging file after the last committed checkpoint.
                File(directory, oldStage).appendBytes(byteArrayOf(9, 8, 7))
            }
            val restarted = OfflineTransferEngine(dao, OfflineMediaFileStore(directory), registry, 0)
            val results = coroutineScope {
                listOf(async { engine.transfer(itemKey, "request") }, async { restarted.transfer(itemKey, "request") }).awaitAll()
            }
            val result = results.filterIsInstance<OfflineTransferResult.Published>().single()
            assertEquals(1, results.count { it == OfflineTransferResult.Superseded })
            assertArrayEquals(if (replaceRevision) secondBody else firstBody, File(directory, result.fileName).readBytes())
            assertEquals("Complete", dao.download(itemKey)?.state)
            if (resumedChunks != null) {
                android.util.Log.i("TransferBuffers", "chunks=$resumedChunks buffers=$bufferCount bytes=${previousBuffer?.size}")
                assertEquals(1, bufferCount)
            }
            if (replaceRevision) {
                assertFalse(File(directory, oldStage).exists())
                assertFalse(starts.contains(512 * 1024))
            } else {
                assertTrue(starts.contains(512 * 1024))
            }
        } finally {
            registry.release()
            NetworkLibrarySourceStore(context).remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            directory.deleteRecursively()
        }
    }
}
