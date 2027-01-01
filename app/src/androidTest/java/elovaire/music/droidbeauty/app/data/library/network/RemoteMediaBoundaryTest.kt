package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.lyrics.parseLrcOrPlain
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteMediaBoundaryTest {
    private val session = JellyfinSession("user", "token")

    private fun server(
        status: Int = 200,
        headers: List<Pair<String, String>> = emptyList(),
        body: () -> ResponseBody,
    ): OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val extension = chain.request().url.encodedPath.endsWith("getOpenSubsonicExtensions.view")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(if (extension) 404 else status).message("fixture")
            .apply { for ((key, value) in headers) addHeader(key, value) }
            .body(body()).build()
    }).build()

    private fun jellyfin(http: OkHttpClient) = JellyfinClient("https://nas.example", "device", http)
    private fun subsonic(http: OkHttpClient) = OpenSubsonicClient("https://nas.example", "user", "pass", http)

    @Test
    fun randomAccessSkipNeverDownloadsDiscardedDataOrLeavesTheWindow() {
        var calls = 0
        val input = NetworkRangeInputStream(23, 100000) { position, bytes, offset, _ ->
            calls++
            assertEquals(100021L, position)
            bytes[offset] = 17
            1
        }
        assertEquals(0L, input.skip(-1))
        assertEquals(99998L, input.skip(99998))
        assertEquals(17, input.read())
        assertEquals(1L, input.skip(Long.MAX_VALUE))
        assertEquals(-1, input.read())
        assertEquals(1, calls)
    }

    @Test
    fun closedRandomAccessStreamsNeverReuseOrCloseTheRemoteHandleTwice() {
        var closes = 0
        val input = NetworkRangeInputStream(0, 10, { closes++ }) { _, _, _, _ -> 1 }
        input.close()
        input.close()
        assertEquals(1, closes)
        assertThrows(IOException::class.java) { input.read() }
        assertThrows(IOException::class.java) { input.skip(1) }
    }

    @Test
    fun rangesRequireUnsignedAsciiFieldsAndRepresentableLengths() {
        for (range in listOf("+0-2/3", "0-+2/3", "0-2/+3", "0-2/٣", "0-9223372036854775807/*", "0-2/9223372036854775808")) {
            assertNull(range, parseWebDavContentRange("bytes $range"))
        }
        assertEquals(WebDavContentRange(0, 2, null), parseWebDavContentRange("Bytes 0-2/*"))
        assertEquals(Long.MAX_VALUE, parseWebDavContentRange("bytes 0-2/9223372036854775807")?.totalLength)
    }

    private fun webDav(range: String?, length: Long, block: (NetworkReadHandle) -> Unit) {
        val fs = WebDavNetworkFileSystem(connectionFactory = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 200
                override fun getHeaderField(name: String?) = if (name == "Content-Range") range else null
                override fun getContentLengthLong() = length
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2))
            }
        })
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav, "https://nas.example", "", "user", "key")
        try {
            fs.openBlocking(source, NetworkCredentials("user", "pass"), "track", 0, -1).use(block)
        } finally {
            fs.release()
        }
    }

    @Test
    fun webDavCannotPublishPartialOrTruncatedFullFiles() {
        assertThrows(IOException::class.java) { webDav("bytes 1-2/3", 2) { it.input.readBytes() } }
        assertThrows(IOException::class.java) { webDav(null, 3) { it.input.readBytes() } }
        webDav(null, -1) { assertEquals(2, it.input.readBytes().size) }
    }

    @Test
    fun originalReadsRespectDeclaredLengthsInBothDirections() {
        for (status in listOf(200, 206)) {
            val headers = if (status == 206) listOf("Content-Range" to "bytes 0-2/3") else emptyList()
            for (bytes in listOf("ab", "abcd")) {
                jellyfin(server(status, headers) { Buffer().writeUtf8(bytes).asResponseBody(null, 3L) }).use { client ->
                    if (bytes.length == 2) {
                        assertThrows(IOException::class.java) {
                            client.openOriginal(session, "id", 0, -1).use { it.input.readBytes() }
                        }
                    } else client.openOriginal(session, "id", 0, -1).use {
                        assertEquals("abc", it.input.readBytes().decodeToString())
                    }
                }
            }
        }
    }

    @Test
    fun ambiguousRevisionsAndHiddenEncodingsAreRejected() {
        for (headers in listOf(
            listOf("ETag" to "\"one\"", "ETag" to "\"two\""),
            listOf("Content-Encoding" to "gzip", "Content-Encoding" to "identity"),
        )) {
            jellyfin(server(headers = headers) { "abc".toResponseBody() }).use { client ->
                assertThrows(IOException::class.java) { client.openOriginal(session, "id", 0, -1).close() }
            }
        }
    }

    private fun listing(fields: String, extra: String = ""): NetworkFileEntry {
        val xml = """<multistatus xmlns="DAV:" xmlns:x="urn:other"><response><href>track</href>
            <propstat><prop><resourcetype/>$fields</prop><status>HTTP/1.1 200 OK</status></propstat>
            $extra</response></multistatus>"""
        return WebDavMultistatusReader("") { it }.read(xml.byteInputStream()).single()
    }

    @Test
    fun unrelatedNamespacesCannotSetFileProperties() {
        val entry = listing("<x:getcontentlength>99</x:getcontentlength><getcontentlength>2</getcontentlength>")
        assertEquals(2L, entry.sizeBytes)
    }

    @Test
    fun ambiguousDavMetadataDoesNotReplaceAKnownGoodInventory() {
        val date = "Tue, 03 Jan 2023 10:00:00 GMT"
        for (fields in listOf(
            "<getcontentlength>-1</getcontentlength>",
            "<getcontentlength>oops</getcontentlength><getcontentlength>5</getcontentlength>",
            "<getetag/><getetag>new</getetag>",
            "<getcontenttype>text/<x:item/>audio/mpeg</getcontenttype>",
            "<getlastmodified><x:item/>$date</getlastmodified>",
            "<getlastmodified>$date</getlastmodified><getlastmodified>${date.replace("10:", "11:")}</getlastmodified>",
        )) assertThrows(fields, IOException::class.java) { listing(fields) }
        assertThrows(IOException::class.java) {
            listing("", "<propstat><prop><getetag>unknown</getetag></prop></propstat>")
        }
        assertNull(listing("", "<propstat><prop><getcontentlength/></prop><status>HTTP/1.1 404</status></propstat>").sizeBytes)
    }

    @Test
    fun invalidDocumentsNeverPublishPartialLibraryPages() {
        val page = """{"TotalRecordCount":1,"Items":[{"Id":"track"}]}"""
        val envelope = """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"track"}]}}}"""
        for (json in listOf(page, envelope)) {
            val corrupt = json.toByteArray().apply { this[json.indexOf("track")] = 0xff.toByte() }
            for (http in listOf(
                server(206) { json.toResponseBody() },
                server(headers = listOf("Content-Range" to "bytes 0-5/10")) { json.toResponseBody() },
                server { corrupt.toResponseBody() },
                server { (json + "{}").toResponseBody() },
                server { (json + "\u0000{}").toResponseBody() },
                server { Buffer().writeUtf8(json).asResponseBody(null, json.length + 1L) },
            )) {
                assertThrows(IOException::class.java) {
                    if (json == page) jellyfin(http).use { it.listTracks(session, 0, 1) }
                    else subsonic(http).use { it.allTracks(0, 1) }
                }
            }
        }
    }

    @Test
    fun serverTrackPagesCannotImportFoldersOrVideoAsMusic() {
        jellyfin(server { """{"TotalRecordCount":1,"Items":[{"Id":"a","Type":"Movie"}]}""".toResponseBody() }).use { client ->
            assertThrows(IOException::class.java) { client.listTracks(session, 0, 1) }
        }
        for (field in listOf("\"isDir\":1", "\"mediaType\":{}", "\"type\":[]")) {
            subsonic(server {
                """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"a",$field}]}}}""".toResponseBody()
            }).use { client -> assertThrows(IOException::class.java) { client.allTracks(0, 1) } }
        }
    }

    @Test
    fun integralTicksAndTypedMetadataSurviveValidation() {
        jellyfin(server {
            """{"TotalRecordCount":1,"Items":[{"Id":"a","Type":"Audio","RunTimeTicks":15000000.0,"Album":"A"}]}""".toResponseBody()
        }).use { client ->
            val track = client.listTracks(session, 0, 1).items.single()
            assertEquals(1500L, track.durationMs)
            assertEquals("A", track.album)
        }
    }

    @Test
    fun malformedOptionalFieldsCannotInventAlbumIdsArtistsOrDurations() {
        jellyfin(server {
            """{"TotalRecordCount":1,"Items":[{"Id":"a","AlbumId":{},"AlbumArtist":false,"RunTimeTicks":"1e30"}]}""".toResponseBody()
        }).use { client ->
            val song = client.listTracks(session, 0, 1).items.single()
            assertNull(song.albumId)
            assertNull(song.albumArtist)
            assertNull(song.durationMs)
        }
        subsonic(server {
            """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":7,"coverArt":2,"albumId":{},"artist":[],"duration":2.5}]}}}""".toResponseBody()
        }).use { client ->
            val song = client.allTracks(0, 1).single()
            assertEquals("2", song.coverArtId)
            assertNull(song.albumId)
            assertNull(song.artist)
            assertEquals(2500L, song.durationMs)
        }
    }

    @Test
    fun karaokeTimingAndLiteralComparisonsPreserveWords() {
        val raw = "[00:01]some<00:01.50>thing\n[00:02]1 < 2 > 0"
        val payload = requireNotNull(parseLrcOrPlain(raw))
        assertEquals(listOf("something", "1 < 2 > 0"), payload.lines.map { it.text })
        assertEquals(raw, payload.sourceTextForEmbedding)
    }
}
