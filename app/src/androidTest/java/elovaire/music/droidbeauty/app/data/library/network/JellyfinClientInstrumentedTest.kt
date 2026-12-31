package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JellyfinClientInstrumentedTest {
    @Test
    fun rejectsMisdirectedPagesAndLossyRecordCounts() {
        val session = JellyfinSession("user", "token")
        for (page in listOf(
            """{"TotalRecordCount":4,"StartIndex":0,"Items":[{"Id":"other"}]}""",
            """{"TotalRecordCount":4294967296,"Items":[]}""",
            """{"TotalRecordCount":3.5,"Items":[]}""",
            """{"TotalRecordCount":3,"StartIndex":2,"Items":[{"Id":null}]}""",
        )) {
            JellyfinClient("https://nas.example", "device", fixture { response(it, page) }).use { client ->
                assertThrows(IOException::class.java) { client.listTracks(session, 2, 1) }
            }
        }
    }

    @Test
    fun probeRejectsASelectedMusicLibraryThatIsNotAvailableToTheAccount() {
        val http = fixture { chain ->
            response(chain, """{"Items":[{"Id":"music-id","Name":"Music","CollectionType":"music"},{"Id":"books-id","Name":"Books","CollectionType":"books"}]}""")
        }
        val session = JellyfinSession("user-id", "token")
        JellyfinMusicSource(JellyfinClient("https://nas.example", "device", http), session, "music-id").use { it.probe() }
        JellyfinMusicSource(JellyfinClient("https://nas.example", "device", http), session, "books-id").use {
            assertThrows(IOException::class.java) { it.probe() }
        }
        JellyfinMusicSource(JellyfinClient("https://nas.example", "device", http), session, "missing-id").use {
            assertThrows(IOException::class.java) { it.probe() }
        }
    }

    @Test
    fun closedClientCannotAuthenticateAgain() {
        val client = JellyfinClient("https://nas.example", "device", fixture { chain ->
            response(chain, """{"AccessToken":"token","User":{"Id":"user"}}""")
        })
        client.close()
        assertThrows(IOException::class.java) { client.authenticate("user", "secret") }
    }

    @Test
    fun authenticatesAndReadsAnAccountScopedPage() {
        var requests = 0
        val http = fixture { chain ->
            val request = chain.request()
            requests++
            assertEquals("https", request.url.scheme)
            assertFalse(request.url.toString().contains("secret"))
            assertFalse(request.url.toString().contains("token"))
            when (requests) {
                1 -> {
                    assertEquals("/jellyfin/Users/AuthenticateByName", request.url.encodedPath)
                    assertEquals("POST", request.method)
                    val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                    assertTrue(body.contains("secret"))
                    response(chain, """{"AccessToken":"token-value","User":{"Id":"user-id"}}""")
                }
                else -> {
                    assertEquals("/jellyfin/Items", request.url.encodedPath)
                    assertEquals("user-id", request.url.queryParameter("UserId"))
                    assertEquals("Audio", request.url.queryParameter("IncludeItemTypes"))
                    assertEquals("Genres", request.url.queryParameter("Fields"))
                    assertEquals("5", request.url.queryParameter("StartIndex"))
                    assertTrue(request.header("Authorization")!!.contains("Token=\"token-value\""))
                    response(chain, """{"TotalRecordCount":6,"Items":[{"Id":"track-id","Name":"Song","Album":"Album","Artists":["Artist"],"RunTimeTicks":120000000,"IndexNumber":2,"AlbumId":"album-id","ProductionYear":2021,"Genres":["Jazz","Soul"],"ParentIndexNumber":2,"Container":"flac","AlbumArtist":"Album Artist","ImageTags":{"Primary":"tag"}}]}""")
                }
            }
        }
        val client = JellyfinClient("https://nas.example/jellyfin", "device-id", http)
        val session = client.authenticate("user", "secret")
        assertFalse(session.toString().contains("token-value"))
        val page = client.listTracks(session, 5, 10)
        assertEquals(6, page.totalCount)
        assertEquals(JellyfinTrack("track-id", "Song", "Album", listOf("Artist"), 12000L, 2, "album-id",
            2021, "Jazz, Soul", 2, "flac", "Album Artist", "track-id"), page.items.single())
        assertEquals(2, requests)
    }

    @Test
    fun artworkUsesTheItemThenItsImageParentOrAlbum() {
        val http = fixture { chain ->
            response(chain, """{"TotalRecordCount":3,"Items":[{"Id":"track","AlbumId":"album","ImageTags":{"Primary":"tag"}},{"Id":"inherited","AlbumId":"album","ParentPrimaryImageItemId":"parent"},{"Id":"album-track","AlbumId":"album"}]}""")
        }
        JellyfinClient("https://nas.example", "device", http).use { client ->
            val tracks = client.listTracks(JellyfinSession("user", "token"), 0, 3).items
            assertEquals(listOf("track", "parent", "album"), tracks.map { it.artworkId })
        }
    }

    @Test
    fun refusesUnsafeEndpointsRedirectsAndInvalidResponses() {
        val http = fixture { chain -> response(chain, "{}", 302) }
        assertThrows(IOException::class.java) { JellyfinClient("http://nas.example", "device", http) }
        assertThrows(IOException::class.java) { JellyfinClient("https://user:pass@nas.example", "device", http) }
        assertThrows(IOException::class.java) { JellyfinClient("https://nas.example?token=secret", "device", http) }
        val client = JellyfinClient("https://nas.example", "device", http)
        assertThrows(IOException::class.java) { client.authenticate("user", "secret") }
        val malformed = JellyfinClient("https://nas.example", "device", fixture { chain ->
            response(chain, """{"AccessToken":"bad\\\"token","User":{"Id":"user"}}""")
        })
        assertThrows(IOException::class.java) { malformed.authenticate("user", "secret") }
    }

    @Test
    fun originalReadsUseAuthenticatedRangesAndRejectChangedRevisions() {
        var changed = false
        val http = fixture { chain ->
            val request = chain.request()
            assertEquals("/Audio/track-id/stream", request.url.encodedPath)
            assertEquals("true", request.url.queryParameter("static"))
            assertEquals("bytes=2-4", request.header("Range"))
            assertEquals("\"v1\"", request.header("If-Match"))
            assertTrue(request.header("Authorization")!!.contains("Token=\"token-value\""))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206).message("fixture")
                .header("Content-Range", "bytes 2-4/6")
                .header("ETag", if (changed) "\"v2\"" else "\"v1\"")
                .body(byteArrayOf(3, 4, 5).toResponseBody("audio/wav".toMediaType())).build()
        }
        val client = JellyfinClient("https://nas.example", "device", http)
        val session = JellyfinSession("user-id", "token-value")
        val revision = ServerOriginalRevision("\"v1\"", 6L)
        assertThrows(IllegalArgumentException::class.java) { client.openOriginal(session, "..", 0, -1) }
        assertThrows(IllegalArgumentException::class.java) { client.openOriginal(session, "other/track", 0, -1) }
        client.openOriginal(session, "track-id", 2, 3, revision).use {
            assertEquals(revision, it.revision)
            assertEquals(3L, it.length)
            assertArrayEquals(byteArrayOf(3, 4, 5), it.input.readBytes())
        }
        changed = true
        assertThrows(IOException::class.java) { client.openOriginal(session, "track-id", 2, 3, revision) }
    }

    @Test
    fun downloadUsesThePermissionCheckedDownloadEndpoint() {
        val http = fixture { chain ->
            assertEquals("/Items/track-id/Download", chain.request().url.encodedPath)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("RIFF".toResponseBody("audio/wav".toMediaType())).build()
        }
        val client = JellyfinClient("https://nas.example", "device", http)
        client.openOriginal(JellyfinSession("user-id", "token"), "track-id", 0, -1, download = true).use {
            assertEquals("RIFF", it.input.readBytes().decodeToString())
        }
    }

    @Test
    fun scansOnlyAccessibleMusicLibraries(): Unit = runBlocking {
        val requests = mutableListOf<String>()
        val http = fixture { chain ->
            val request = chain.request()
            requests += request.url.encodedPath
            when (request.url.encodedPath) {
                "/UserViews" -> response(chain, """{"Items":[{"Id":"music-id","Name":"Music","CollectionType":"music"},{"Id":"books-id","Name":"Books","CollectionType":"books"}]}""")
                "/Items" -> {
                    assertEquals("music-id", request.url.queryParameter("ParentId"))
                    response(chain, """{"TotalRecordCount":1,"Items":[{"Id":"track-id","Name":"Track"}]}""")
                }
                else -> throw AssertionError("Unexpected fixture request")
            }
        }
        val client = JellyfinClient("https://nas.example", "device", http)
        val session = JellyfinSession("user-id", "token")
        val tracks = mutableListOf<RemoteMusicTrack>()
        JellyfinMusicSource(client, session).visitTracks { tracks += it }
        assertEquals(listOf("track-id"), tracks.map { it.id })
        assertEquals(listOf("/UserViews", "/Items"), requests)
        assertThrows(IOException::class.java) { runBlocking { JellyfinMusicSource(client, session, "books-id").visitTracks { } } }
    }

    private fun fixture(interceptor: Interceptor): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(interceptor).build()

    private fun response(chain: Interceptor.Chain, body: String, status: Int = 200): Response = Response.Builder()
        .request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
        .body(body.toResponseBody("application/json".toMediaType())).build()
}
