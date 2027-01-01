package elovaire.music.droidbeauty.app.data.network

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class BoundedHttpTransportTest {
    @Test
    fun notModifiedIsNotARedirectAndMissingStatusIsAnIoFailure() {
        fun request(status: Int) = BoundedHttpTransport(
            trafficStatsTagger = NoOpTrafficStatsTagger,
            openConnection = { TestHttpConnection(it, status) },
        ).getBlocking("https://images.test/image", maxBytes = 32)
        assertEquals(304, request(304).statusCode)
        assertThrows(java.io.IOException::class.java) { request(-1) }
    }

    @Test
    fun defaultPolicyRejectsEmbeddedCredentialsAndInvalidAuthorities() {
        assertTrue(isHttpsUrl(URL("https://example.test/resource")))
        assertTrue(isHttpsUrl(URL("https://example.test:8443/resource")))
        assertFalse(isHttpsUrl(URL("http://example.test/resource")))
        assertFalse(isHttpsUrl(URL("https://user:password@example.test/resource")))
        assertFalse(isHttpsUrl(URL("https:/resource")))
        assertFalse(isHttpsUrl(URL("https://example.test:0/resource")))
        assertFalse(isHttpsUrl(URL("https://example.test:65536/resource")))
    }

    @Test
    fun rejectsUnboundedTransportConfiguration() {
        assertThrows(IllegalArgumentException::class.java) {
            BoundedHttpTransport(connectTimeoutMs = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BoundedHttpTransport(readTimeoutMs = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BoundedHttpTransport(maxRedirects = 9)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BoundedHttpTransport(totalTimeoutMs = 0)
        }
    }

    @Test
    fun crossOriginRedirectDropsCredentialsAndHostHeaders() {
        val headers = mapOf(
            "Authorization" to "Bearer secret",
            "Cookie" to "session=secret",
            "Proxy-Authorization" to "Basic secret",
            "Host" to "origin.test",
            "X-Request-Id" to "request-1",
        )

        assertEquals(
            mapOf("X-Request-Id" to "request-1"),
            headersForHttpRedirect(
                headers,
                URL("https://origin.test/resource"),
                URL("https://cdn.test/resource"),
            ),
        )
    }

    @Test
    fun sameOriginRedirectKeepsRequestHeaders() {
        val headers = mapOf("Authorization" to "Bearer token")

        assertEquals(
            headers,
            headersForHttpRedirect(
                headers,
                URL("https://origin.test/resource"),
                URL("https://ORIGIN.test:443/next"),
            ),
        )
    }

    @Test
    fun crossOriginRedirectIsRejectedBeforeOpeningTheNextHostByDefault() {
        val openedHosts = mutableListOf<String>()
        val transport = BoundedHttpTransport(
            trafficStatsTagger = NoOpTrafficStatsTagger,
            openConnection = { url ->
                openedHosts += url.host
                TestHttpConnection(url, statusCode = 302, redirectLocation = "https://cdn.test/image")
            },
        )

        assertThrows(IllegalStateException::class.java) {
            transport.getBlocking(
                rawUrl = "https://images.test/image",
                maxBytes = 32,
                urlPolicy = { true },
            )
        }
        assertEquals(listOf("images.test"), openedHosts)
    }

    @Test
    fun explicitlyAllowedCrossOriginRedirectUsesTheDestinationPolicy() {
        val openedHosts = mutableListOf<String>()
        val transport = BoundedHttpTransport(
            trafficStatsTagger = NoOpTrafficStatsTagger,
            openConnection = { url ->
                openedHosts += url.host
                if (url.host == "images.test") {
                    TestHttpConnection(url, statusCode = 302, redirectLocation = "https://cdn.test/image")
                } else {
                    TestHttpConnection(url, statusCode = 200, body = "ok".toByteArray())
                }
            },
        )

        val response = transport.getBlocking(
            rawUrl = "https://images.test/image",
            maxBytes = 32,
            allowCrossOriginRedirect = true,
            urlPolicy = { it.host in setOf("images.test", "cdn.test") },
        )

        assertEquals(listOf("images.test", "cdn.test"), openedHosts)
        assertEquals("ok", response.body.toString(Charsets.UTF_8))
        assertEquals("cdn.test", response.finalUrl.host)
    }

    @Test
    fun operationDeadlineDisconnectsAResponseThatStopsMakingProgress() = runBlocking {
        val readStarted = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val transport = BoundedHttpTransport(
            totalTimeoutMs = 500,
            trafficStatsTagger = NoOpTrafficStatsTagger,
            openConnection = { url -> BlockingHttpConnection(url, readStarted, disconnected) },
        )

        val request = async {
            transport.get("https://images.test/image", maxBytes = 32, urlPolicy = { true })
        }
        assertTrue(withContext(Dispatchers.IO) { readStarted.await(2, TimeUnit.SECONDS) })
        val failure = runCatching { request.await() }.exceptionOrNull()

        assertTrue(failure is TimeoutCancellationException)
        assertTrue(withContext(Dispatchers.IO) { disconnected.await(2, TimeUnit.SECONDS) })
    }

    private class TestHttpConnection(
        url: URL,
        private val statusCode: Int,
        private val redirectLocation: String? = null,
        private val body: ByteArray = ByteArray(0),
    ) : HttpURLConnection(url) {
        override fun disconnect() = Unit

        override fun usingProxy(): Boolean = false

        override fun connect() {
            connected = true
        }

        override fun getResponseCode(): Int = statusCode

        override fun getHeaderField(name: String?): String? = when (name) {
            "Location" -> redirectLocation
            "Retry-After" -> null
            else -> null
        }

        override fun getContentLengthLong(): Long = body.size.toLong()

        override fun getInputStream() = ByteArrayInputStream(body)
    }

    private object NoOpTrafficStatsTagger : TrafficStatsTagger {
        override fun getThreadStatsTag(): Int = 0

        override fun setThreadStatsTag(tag: Int) = Unit
    }

    private class BlockingHttpConnection(
        url: URL,
        private val readStarted: CountDownLatch,
        private val disconnected: CountDownLatch,
    ) : HttpURLConnection(url) {
        override fun disconnect() {
            disconnected.countDown()
        }

        override fun usingProxy(): Boolean = false

        override fun connect() {
            connected = true
        }

        override fun getResponseCode(): Int = 200

        override fun getContentLengthLong(): Long = -1L

        override fun getInputStream(): InputStream = object : InputStream() {
            override fun read(): Int {
                readStarted.countDown()
                disconnected.await()
                return -1
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                readStarted.countDown()
                disconnected.await()
                return -1
            }
        }
    }
}
