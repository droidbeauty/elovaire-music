package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.isNetworkCacheFailure
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NetworkPlaybackCacheInstrumentedTest {
    @Test
    fun validatedWarmCacheAndCorruptSpanFallbackPreserveOriginalBytes(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.cacheDir.resolve("network-cache-test-$id")
        val digestDirectory = context.cacheDir.resolve("${directory.name}-digests")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val body = ByteArray(2 * 1024 * 1024 + 32 * 1024) { (it * 31).toByte() }
        val transferred = AtomicInteger()
        val rejectReopen = AtomicBoolean(false)
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                private val rangeStart: Int get() = getRequestProperty("Range")?.substringAfter("bytes=")
                    ?.substringBefore('-')?.toInt() ?: 0
                private val rangeEnd: Int get() = getRequestProperty("Range")?.substringAfter('-')
                    ?.takeIf(String::isNotEmpty)?.toInt() ?: (body.size - 1)
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = when {
                    rejectReopen.get() && getRequestProperty("If-Match") != null -> HTTP_UNAVAILABLE
                    getRequestProperty("Range") == null -> HTTP_OK
                    else -> HTTP_PARTIAL
                }
                override fun getContentLengthLong() = (rangeEnd - rangeStart + 1).toLong()
                override fun getHeaderField(name: String?) = when (name) {
                    "ETag" -> "\"stable\""
                    "Content-Range" -> if (getRequestProperty("Range") == null) null else "bytes $rangeStart-$rangeEnd/${body.size}"
                    else -> null
                }
                override fun getInputStream() = object : ByteArrayInputStream(body, rangeStart, rangeEnd - rangeStart + 1) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
                        if (it > 0) transferred.addAndGet(it)
                    }
                }
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val enabled = AtomicBoolean(true)
        val cache = NetworkPlaybackCache(context, 8L * 1024 * 1024, 0, directory, cacheEnabled = enabled::get)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache }) { registry }
        fun readAll(dataSource: DataSource): ByteArray {
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = dataSource.read(buffer, 0, buffer.size)
                if (count < 0) return result.toByteArray()
                result.write(buffer, 0, count)
            }
        }
        fun play(): ByteArray {
            val dataSource = factory.createDataSource()
            try {
                dataSource.open(DataSpec(NetworkResourceUri.create(id, "song.mp3")))
                return readAll(dataSource)
            } finally { dataSource.close() }
        }
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            assertArrayEquals(body, play())
            assertEquals(body.size, transferred.get())
            val spans = directory.walkTopDown().filter { it.isFile && it.extension == "exo" }.toList()
            assertTrue("expected fragmented cache spans", spans.size >= 2)
            val span = spans.first()
            transferred.set(0)
            assertArrayEquals(body, play())
            assertEquals(0, transferred.get())
            RandomAccessFile(span, "rw").use { file -> file.seek(10); file.write(0) }
            rejectReopen.set(true)
            val reopenFailure = assertThrows(DataSourceException::class.java) { play() }
            assertTrue("Cache failure should be retained when reopening fails",
                generateSequence(reopenFailure as Throwable?) { it.cause }
                    .flatMap { it.suppressed.asSequence() }.any(::isNetworkCacheFailure))
            rejectReopen.set(false)
            transferred.set(0)
            assertArrayEquals(body, play())
            assertTrue("corrupt cache must read from the server", transferred.get() > 0)

            cache.clearWhenIdle()
            assertArrayEquals(body, play())
            val digest = digestDirectory.listFiles()?.firstOrNull { it.extension == "sha256" }
            assertTrue("expected a cache digest", digest != null)
            assertTrue("could not remove cache digest", checkNotNull(digest).delete())
            transferred.set(0)
            assertArrayEquals(body, play())
            assertTrue("missing cache digest must read from the server", transferred.get() > 0)

            cache.clearWhenIdle()
            assertArrayEquals(body, play())
            val truncated = directory.walkTopDown().first { it.isFile && it.extension == "exo" }
            RandomAccessFile(truncated, "rw").use { it.setLength(1) }
            transferred.set(0)
            assertArrayEquals(body, play())
            assertTrue("truncated cache must read from the server", transferred.get() > 0)

            cache.clearWhenIdle()
            assertArrayEquals(body, play())
            enabled.set(false)
            transferred.set(0)
            assertArrayEquals(body, play())
            assertEquals("disabled cache must stream from the server", body.size, transferred.get())
            enabled.set(true)
            transferred.set(0)
            assertArrayEquals(body, play())
            assertEquals("re-enabled cache should retain its verified spans", 0, transferred.get())

            cache.clearWhenIdle()
            val active = factory.createDataSource()
            var beforeDisable = 0
            try {
                active.open(DataSpec(NetworkResourceUri.create(id, "song.mp3")))
                val output = ByteArrayOutputStream()
                val first = ByteArray(4096)
                val count = active.read(first, 0, first.size)
                assertTrue(count > 0)
                beforeDisable = count
                output.write(first, 0, count)
                enabled.set(false)
                output.write(readAll(active))
                assertArrayEquals(body, output.toByteArray())
            } finally { active.close() }
            enabled.set(true)
            val afterDisable = checkNotNull(cache.acquire(id))
            try {
                assertTrue("disabled cache must stop accumulating bytes", afterDisable.cache.cacheSpace <= beforeDisable.toLong())
            } finally { afterDisable.close() }
        } finally {
            registry.release()
            cache.closeWhenIdle()
            val database = StandaloneDatabaseProvider(context)
            try { SimpleCache.delete(directory, database) } finally { database.close() }
            digestDirectory.deleteRecursively()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }
}
