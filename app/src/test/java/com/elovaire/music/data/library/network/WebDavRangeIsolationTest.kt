package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WebDavRangeIsolationTest {
    @Test
    fun directReadsCannotLeaveTheConfiguredDirectory() {
        val fs = WebDavNetworkFileSystem(connectionFactory = { error("Unexpected connection") })
        try {
            for (path in listOf("outside/song", "music2/song", "music/../song")) {
                assertThrows(IOException::class.java) {
                    fs.openBlocking(source.copy(shareOrPath = "music"), credentials, path, 0, -1)
                }
            }
        } finally {
            fs.release()
        }
    }

    private val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
        "https://nas.example", "", "user", "key")
    private val credentials = NetworkCredentials("user", "pass")

    @Test
    fun unsatisfiedRangeDistinguishesEndOfFileFromInvalidOrChangedReads() {
        val fs = WebDavNetworkFileSystem(connectionFactory = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 416
                override fun getHeaderField(name: String?) = if (name == "Content-Range") "bytes */6" else null
            }
        })
        try {
            fs.openBlocking(source, credentials, "song", 6, -1).use {
                assertEquals(0L, it.length)
                assertEquals(-1, it.input.read())
            }
            assertThrows(NetworkRangeException::class.java) { fs.openBlocking(source, credentials, "song", 7, -1) }
            val expected = NetworkWebDavRevision("\"v1\"", 6, "https://nas.example/song")
            assertThrows(NetworkRemoteIoException::class.java) {
                fs.openWithRevision(source, credentials, "song", 6, -1, expected)
            }
        } finally { fs.release() }
    }

    @Test
    fun ignoredRangeOnOneFileDoesNotPreventRangesOnAnother() {
        val requests = mutableListOf<HttpURLConnection>()
        val fs = WebDavNetworkFileSystem(connectionFactory = { url ->
            val partial = url.path.endsWith("second")
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (partial) HTTP_PARTIAL else HTTP_OK
                override fun getContentLengthLong() = if (partial) 2L else 4L
                override fun getHeaderField(name: String?) = if (partial && name == "Content-Range") "bytes 2-3/4" else null
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(3, 4))
            }.also(requests::add)
        })
        try {
            assertThrows(NetworkRangeUnsupportedException::class.java) {
                fs.openBlocking(source, credentials, "first", 2, 2)
            }
            fs.openBlocking(source, credentials, "second", 2, 2).use {
                assertEquals(2L, it.length)
                assertEquals(3, it.input.read())
            }
            assertEquals(2, requests.size)
            assertEquals("identity", requests.last().getRequestProperty("Accept-Encoding"))
        } finally { fs.release() }
    }

    @Test
    fun interruptedWebDavTransferResumesWithTheSameValidator() {
        var calls = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url ->
            val attempt = calls++
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (attempt == 0) HTTP_OK else HTTP_PARTIAL
                override fun getContentLengthLong() = if (attempt == 0) 6L else 3L
                override fun getHeaderField(name: String?) = when (name) {
                    "Content-Range" -> if (attempt == 0) null else "bytes 3-5/6"
                    "ETag" -> "\"v1\""
                    else -> null
                }
                override fun getInputStream(): java.io.InputStream = if (attempt != 0) {
                    ByteArrayInputStream(byteArrayOf(4, 5, 6))
                } else object : java.io.InputStream() {
                    var first = true
                    override fun read(): Int = throw UnsupportedOperationException()
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (!first) throw java.net.SocketException("reset")
                        first = false
                        byteArrayOf(1, 2, 3).copyInto(b, off)
                        return 3
                    }
                }
            }
        })
        try {
            val initial = fs.openBlocking(source, credentials, "song", 0, -1)
            val revision = requireNotNull(initial.webDavRevision)
            NetworkRecoveringInputStream(initial, 0, revision, { true },
                reopen = { offset, length, expected -> fs.openWithRevision(source, credentials, "song", offset, length, expected) },
                delay = {}).use { input ->
                    org.junit.Assert.assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), input.readBytes())
                }
            assertEquals(2, calls)
        } finally { fs.release() }
    }

    @Test
    fun conditionalReopenChecksStrongValidatorAndTotalLength() {
        var responseTag = "\"v1\""
        var responseTotal = 6
        var last: HttpURLConnection? = null
        val fs = WebDavNetworkFileSystem(connectionFactory = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getContentLengthLong() = 3L
                override fun getHeaderField(name: String?) = when (name) {
                    "Content-Range" -> "bytes 3-5/$responseTotal"
                    "ETag" -> responseTag
                    else -> null
                }
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(4, 5, 6))
            }.also { last = it }
        })
        val expected = NetworkWebDavRevision("\"v1\"", 6, "https://nas.example/song")
        try {
            fs.openWithRevision(source, credentials, "song", 3, 3, expected).use {
                assertEquals(expected, it.webDavRevision)
                assertEquals(4, it.input.read())
            }
            assertEquals("\"v1\"", last?.getRequestProperty("If-Match"))
            assertEquals("bytes=3-5", last?.getRequestProperty("Range"))
            assertThrows(IOException::class.java) {
                fs.openWithRevision(source, credentials, "song", 3, 3, expected.copy(resourceUrl = "https://nas.example/other"))
            }
            responseTag = "\"v2\""
            assertThrows(IOException::class.java) { fs.openWithRevision(source, credentials, "song", 3, 3, expected) }
            responseTag = "\"v1\""
            responseTotal = 7
            assertThrows(IOException::class.java) { fs.openWithRevision(source, credentials, "song", 3, 3, expected) }
        } finally { fs.release() }
    }

    @Test
    fun rejectsEncodedMediaEvenIfServerIgnoresIdentityRequest() {
        val fs = WebDavNetworkFileSystem(connectionFactory = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getHeaderField(name: String?) = if (name == "Content-Encoding") "gzip" else null
            }
        })
        try {
            assertThrows(IOException::class.java) { fs.openBlocking(source, credentials, "song", 0, -1) }
        } finally { fs.release() }
    }
}
