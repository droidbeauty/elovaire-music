package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.security.MessageDigest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenSubsonicClientInstrumentedTest {
    @Test
    fun serverItemUrisPreserveOpaqueIdsWithoutTreatingThemAsPaths() {
        val uri = NetworkResourceUri.createItem("source-id", "../album/track?name=one")
        assertEquals("source-id", NetworkResourceUri.sourceId(uri))
        assertEquals("../album/track?name=one", NetworkResourceUri.itemId(uri))
        assertEquals(null, NetworkResourceUri.path(uri))
        val ambiguous = uri.buildUpon().appendQueryParameter("path", "track.mp3").build()
        assertEquals(null, NetworkResourceUri.itemId(ambiguous))
        assertEquals(null, NetworkResourceUri.path(ambiguous))
    }

    @Test
    fun usesSaltedAuthenticationAndOpaqueItemIds() {
        var requests = 0
        val http = fixture { chain ->
            requests++
            val url = chain.request().url
            assertEquals("https", url.scheme)
            assertEquals("user", url.queryParameter("u"))
            assertFalse(url.toString().contains("secret"))
            val salt = requireNotNull(url.queryParameter("s"))
            val expected = MessageDigest.getInstance("MD5").digest("secret$salt".toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertEquals(expected, url.queryParameter("t"))
            when (requests) {
                1 -> {
                    assertEquals("/music/rest/getAlbumList2.view", url.encodedPath)
                    assertEquals("3", url.queryParameter("offset"))
                    response(chain, """{"subsonic-response":{"status":"ok","albumList2":{"album":[{"id":"album/opaque","name":"Album"}]}}}""")
                }
                else -> {
                    assertEquals("album/opaque", url.queryParameter("id"))
                    response(chain, """{"subsonic-response":{"status":"ok","album":{"song":[{"id":"track:opaque","title":"Track","artist":"Artist","duration":12,"track":2}]}}}""")
                }
            }
        }
        val client = OpenSubsonicClient("https://nas.example/music", "user", "secret", http)
        val album = client.albums(3, 10).single()
        assertEquals(OpenSubsonicAlbum("album/opaque", "Album"), album)
        assertEquals(OpenSubsonicTrack("track:opaque", "Track", null, "Artist", 12000L, 2, null), client.tracks(album.id).single())
    }

    @Test
    fun rejectsInsecureEndpointsAndProtocolFailures() {
        val http = fixture { chain -> response(chain, """{"subsonic-response":{"status":"failed","error":{"code":40}}}""") }
        assertThrows(IOException::class.java) { OpenSubsonicClient("http://nas.example", "user", "secret", http) }
        assertThrows(IOException::class.java) { OpenSubsonicClient("https://nas.example?token=secret", "user", "secret", http) }
        val client = OpenSubsonicClient("https://nas.example", "user", "secret", http)
        val failure = assertThrows(IOException::class.java) { client.ping() }
        assertFalse(failure.toString().contains("secret"))
        assertTrue(failure.message!!.contains("rejected"))
    }

    @Test
    fun streamsOriginalBytesAndRejectsChangedOrUnhonoredRanges() {
        var responseCode = 206
        var etag = "\"v1\""
        val http = fixture { chain ->
            val request = chain.request()
            assertEquals("/rest/stream.view", request.url.encodedPath)
            assertEquals("track/opaque", request.url.queryParameter("id"))
            assertEquals("raw", request.url.queryParameter("format"))
            assertEquals("0", request.url.queryParameter("maxBitRate"))
            assertEquals("bytes=2-4", request.header("Range"))
            assertEquals("\"v1\"", request.header("If-Match"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(responseCode).message("fixture")
                .header("Content-Range", "bytes 2-4/6").header("ETag", etag)
                .body(byteArrayOf(3, 4, 5).toResponseBody("audio/wav".toMediaType())).build()
        }
        val client = OpenSubsonicClient("https://nas.example", "user", "secret", http)
        val revision = ServerOriginalRevision("\"v1\"", 6L)
        client.openOriginal("track/opaque", 2, 3, revision).use {
            assertEquals(revision, it.revision)
            assertArrayEquals(byteArrayOf(3, 4, 5), it.input.readBytes())
        }
        etag = "\"v2\""
        assertThrows(IOException::class.java) { client.openOriginal("track/opaque", 2, 3, revision) }
        responseCode = 200
        assertThrows(IOException::class.java) { client.openOriginal("track/opaque", 2, 3, revision) }
    }

    @Test
    fun rejectsProtocolErrorsDisguisedAsAudio() {
        val http = fixture { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("<?xml version=\"1.0\"?><subsonic-response status=\"failed\"/>"
                    .toResponseBody("application/octet-stream".toMediaType())).build()
        }
        val client = OpenSubsonicClient("https://nas.example", "user", "secret", http)
        assertThrows(IOException::class.java) { client.openOriginal("track", 0, -1) }
    }

    private fun fixture(interceptor: Interceptor): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(interceptor).build()

    private fun response(chain: Interceptor.Chain, body: String): Response = Response.Builder()
        .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
        .body(body.toResponseBody("application/json".toMediaType())).build()
}
