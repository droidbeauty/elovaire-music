package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerOriginalReadLifecycleInstrumentedTest {
    private class TrackingBody : ResponseBody() {
        val closed = AtomicBoolean(false)
        private val data = object : ForwardingSource(Buffer().writeUtf8("RIFFtest")) {
            override fun close() {
                closed.set(true)
                super.close()
            }
        }.buffer()
        override fun contentType(): MediaType = "audio/wav".toMediaType()
        override fun contentLength(): Long = 8L
        override fun source(): BufferedSource = data
    }

    @Test
    fun successfulReadOwnsTheResponseUntilClosed() {
        val body = TrackingBody()
        val result = openServerOriginal(client(body, 200), Request.Builder().url("https://example.test/media"), 0, -1, null)
        assertFalse(body.closed.get())
        assertArrayEquals("RIFFtest".toByteArray(), result.input.readBytes())
        result.close()
        assertTrue(body.closed.get())
    }

    @Test
    fun rejectedResponseClosesItsBody() {
        val body = TrackingBody()
        assertThrows(IOException::class.java) {
            openServerOriginal(client(body, 403), Request.Builder().url("https://example.test/media"), 0, -1, null)
        }
        assertTrue(body.closed.get())
    }

    @Test
    fun closingJellyfinSessionClosesItsActiveResponse() {
        val body = TrackingBody()
        val client = JellyfinClient("https://example.test", "device", client(body, 200))
        val read = client.openOriginal(JellyfinSession("user", "token"), "track", 0, -1)
        assertFalse(body.closed.get())
        client.close()
        assertTrue(body.closed.get())
        read.close()
        assertThrows(IOException::class.java) { client.openOriginal(JellyfinSession("user", "token"), "track", 0, -1) }
    }

    @Test
    fun trackerClosesReadsArrivingAfterSessionShutdown() {
        val body = TrackingBody()
        val read = openServerOriginal(client(body, 200), Request.Builder().url("https://example.test/media"), 0, -1, null)
        val tracker = ServerReadTracker()
        tracker.close()
        assertThrows(IOException::class.java) { tracker.track(read) }
        assertTrue(body.closed.get())
    }

    @Test
    fun trackerClosesRemainingResponsesWhenOneCloseFails() {
        val tracker = ServerReadTracker()
        val closed = AtomicBoolean(false)
        tracker.trackResource(Closeable { throw IOException("fixture close failure") })
        tracker.trackResource(Closeable { closed.set(true) })
        assertThrows(IOException::class.java) { tracker.close() }
        assertTrue(closed.get())
        tracker.close()
    }

    private fun client(body: ResponseBody, status: Int): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(status).message("fixture").body(body).build()
        }.build()
}
