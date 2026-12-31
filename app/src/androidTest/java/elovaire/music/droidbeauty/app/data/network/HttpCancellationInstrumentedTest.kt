package elovaire.music.droidbeauty.app.data.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HttpCancellationInstrumentedTest {
    private fun transport(status: Int, declaredLength: Long, retryAfter: String? = null) =
        BoundedHttpTransport(openConnection = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = status
                override fun getContentLengthLong() = declaredLength
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2))
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getHeaderField(name: String?) = if (name == "Retry-After") retryAfter else null
            }
        })

    @Test
    fun incompleteBodiesCannotBeReturnedOrCached() {
        val url = "https://artist.test/image"
        val directory = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val target = java.io.File.createTempFile("incomplete", ".tmp", directory)
        try {
            for (length in listOf(1L, 3L)) {
                val http = transport(200, length)
                assertThrows(java.io.IOException::class.java) { runBlocking { http.get(url, maxBytes = 10) } }
                assertThrows(java.io.IOException::class.java) { runBlocking { http.post(url, byteArrayOf(1), maxBytes = 10) } }
                assertThrows(java.io.IOException::class.java) { runBlocking { http.getToFile(url, target, maxBytes = 10) } }
                assertTrue(!target.exists())
            }
            assertEquals(2L, runBlocking { transport(200, 2).getToFile(url, target, maxBytes = 2).bytesWritten })
        } finally {
            target.delete()
        }
    }

    @Test
    fun rateLimitsKeepTheirDeadlinesEvenWithLargeErrorBodies() = runBlocking {
        val url = "https://artist.test/search"
        val http = transport(429, 5000, "Fri, 01 Jan 2100 00:00:00 GMT")
        val response = http.get(url, maxBytes = 10)
        assertEquals(429, response.statusCode)
        assertEquals(86_400_000L, response.retryAfterMs)
        assertEquals(2_000L, transport(503, 5000, "2").post(url, byteArrayOf(1), maxBytes = 10).retryAfterMs)
    }

    @Test
    fun completedAndOversizedResponsesCloseTheirConnectionsAndResourceLeases() = runBlocking {
        val resources = BackendResourceRuntime()
        val disconnected = CountDownLatch(2)
        val transport = BoundedHttpTransport(resourceTracker = resources, openConnection = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 200
                override fun getInputStream() = ByteArrayInputStream("lyrics".toByteArray())
                override fun getHeaderField(name: String?): String? = null
                override fun disconnect() { disconnected.countDown() }
            }
        })
        assertEquals("lyrics", transport.get("https://lyrics.test/ok", maxBytes = 1024).body.toString(Charsets.UTF_8))
        assertThrows(IllegalStateException::class.java) {
            runBlocking { transport.get("https://lyrics.test/large", maxBytes = 2) }
        }
        assertTrue(disconnected.await(2, TimeUnit.SECONDS))
        assertTrue(resources.snapshot().values.all { it == 0 })
    }

    @Test
    fun cancelledLyricsLookupDoesNotBlockTheNextTrackUntilTheSocketTimesOut() {
        val responseStarted = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val connection = object : HttpURLConnection(URL("https://lyrics.test/slow")) {
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode(): Int {
                responseStarted.countDown()
                check(releaseResponse.await(10, TimeUnit.SECONDS))
                return 200
            }
            override fun getInputStream() = ByteArrayInputStream("old lyrics".toByteArray())
            override fun getHeaderField(name: String?): String? = null
            override fun disconnect() {
                releaseResponse.countDown()
                disconnected.countDown()
            }
        }
        val transport = BoundedHttpTransport(openConnection = { connection })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val lookup = scope.launch { transport.get("https://lyrics.test/slow", maxBytes = 1024) }
        try {
            assertTrue(responseStarted.await(3, TimeUnit.SECONDS))
            lookup.cancel()
            runBlocking { withTimeout(2_000L) { lookup.join() } }
            assertTrue("Cancelled socket must close", disconnected.await(2, TimeUnit.SECONDS))
        } finally {
            releaseResponse.countDown()
            runBlocking { lookup.join() }
            scope.cancel()
        }
    }
    @Test
    fun cancelledArtistPostDisconnectsItsSocket() {
        val responseStarted = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val resources = BackendResourceRuntime()
        val connection = object : HttpURLConnection(URL("https://artist.test/search")) {
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getResponseCode(): Int {
                responseStarted.countDown()
                check(releaseResponse.await(10, TimeUnit.SECONDS))
                return 200
            }
            override fun disconnect() {
                releaseResponse.countDown()
                disconnected.countDown()
            }
        }
        val transport = BoundedHttpTransport(resourceTracker = resources, openConnection = { connection })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val request = scope.launch { transport.post("https://artist.test/search", byteArrayOf(1), maxBytes = 1024) }
        try {
            assertTrue(responseStarted.await(3, TimeUnit.SECONDS))
            request.cancel()
            runBlocking { withTimeout(2_000L) { request.join() } }
            assertTrue(disconnected.await(2, TimeUnit.SECONDS))
        } finally {
            releaseResponse.countDown()
            scope.cancel()
        }
    }

}
