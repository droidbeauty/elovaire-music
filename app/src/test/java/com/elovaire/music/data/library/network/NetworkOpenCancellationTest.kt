package elovaire.music.droidbeauty.app.data.library.network

import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkOpenCancellationTest {
    @Test
    fun sourceInvalidationDoesNotDisconnectOtherSources() {
        val disconnected = mutableSetOf<String>()
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() { disconnected.add(url.host) }
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = 2L
                override fun getInputStream() = java.io.ByteArrayInputStream(byteArrayOf(1, 2))
            }
        })
        val first = NetworkLibrarySource("first", "NAS", NetworkLibraryProtocol.WebDav,
            "https://first.example", "", "user", "key1")
        val second = first.copy(id = "second", server = "https://second.example", credentialKey = "key2")
        val credentials = NetworkCredentials("user", "pass")
        try {
            fs.openBlocking(first, credentials, "song", 0, -1).use {
                fs.openBlocking(second, credentials, "song", 0, -1).use {
                    fs.invalidate("first")
                    assertEquals(setOf("first.example"), disconnected)
                }
            }
        } finally { fs.release() }
    }

    @Test
    fun networkInvalidationDisconnectsActiveWebDavReads() {
        var disconnected = false
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() { disconnected = true }
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = 2L
                override fun getInputStream() = java.io.ByteArrayInputStream(byteArrayOf(1, 2))
            }
        })
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        try {
            fs.openBlocking(source, NetworkCredentials("user", "pass"), "song", 0, -1).use {
                assertEquals(false, disconnected)
                fs.invalidateAll()
                assertEquals(true, disconnected)
            }
        } finally { fs.release() }
    }

    @Test
    fun closingRecoveryCancelsAReconnectInProgress() {
        val started = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val cancellation = NetworkOpenCancellation()
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() {
                    started.countDown()
                    if (!disconnected.await(2, TimeUnit.SECONDS)) throw java.io.IOException("not cancelled")
                    throw java.io.IOException("disconnected")
                }
                override fun disconnect() { disconnected.countDown() }
                override fun usingProxy() = false
            }
        })
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        val revision = NetworkWebDavRevision("\"v1\"", 2)
        val failing = object : java.io.InputStream() {
            override fun read(): Int = throw java.net.SocketException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        val stream = NetworkRecoveringInputStream(NetworkReadHandle(failing, 2, revision) {}, 0, revision, { true },
            reopen = { offset, length, expected ->
                fs.openWithRevision(source, NetworkCredentials("user", "pass"), "song", offset, length, expected, cancellation)
            }, delay = {}, cancelOpen = cancellation::cancel)
        val thread = Thread {
            try { stream.read() } catch (_: java.io.IOException) { } finally { finished.countDown() }
        }
        try {
            thread.start()
            assertEquals(true, started.await(2, TimeUnit.SECONDS))
            stream.close()
            assertEquals(true, finished.await(2, TimeUnit.SECONDS))
        } finally {
            stream.close()
            fs.release()
        }
    }

    @Test
    fun cancellationDisconnectsAConnectionBlockedWhileOpening() {
        val started = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val cancellation = NetworkOpenCancellation()
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() {
                    started.countDown()
                    if (!disconnected.await(2, TimeUnit.SECONDS)) throw java.io.IOException("not cancelled")
                    throw java.io.IOException("disconnected")
                }
                override fun disconnect() { disconnected.countDown() }
                override fun usingProxy() = false
            }
        })
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        val thread = Thread {
            try {
                fs.openWithRevision(source, NetworkCredentials("user", "pass"), "song", 1, 1,
                    NetworkWebDavRevision("\"v1\"", 2), cancellation)
            } catch (_: java.io.IOException) { } finally { finished.countDown() }
        }
        try {
            thread.start()
            assertEquals(true, started.await(2, TimeUnit.SECONDS))
            cancellation.cancel()
            assertEquals(true, finished.await(2, TimeUnit.SECONDS))
            assertThrows(InterruptedIOException::class.java) { cancellation.attach {} }
        } finally {
            cancellation.cancel()
            fs.release()
        }
    }
}
