package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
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
    fun rejectsMissingApiKeyOwner() {
        val http = fixtureWithCapabilities { chain ->
            if (chain.request().url.encodedPath.endsWith("getOpenSubsonicExtensions.view")) {
                response(chain, """{"subsonic-response":{"status":"ok","openSubsonicExtensions":[{"name":"apiKeyAuthentication","versions":[1]}]}}""")
            } else response(chain, """{"subsonic-response":{"status":"ok","tokenInfo":{"username":null}}}""")
        }
        OpenSubsonicClient("https://nas.example", "", "", http, apiKey = "synthetic-key").use { client ->
            assertThrows(IOException::class.java) { client.apiKeyAccount() }
        }
    }

    @Test
    fun damagedOptionalGenresDoNotAbortThePage() {
        val http = fixture { response(it, """{"subsonic-response":{"status":"ok","searchResult3":{"song":[
            {"id":"1","title":null,"track":"2","discNumber":4294967297,"genres":[null,{},{"name":"Jazz"}]},
            {"id":"2","genre":"Rock","genres":[{"name":null}]}]}}}""") }
        OpenSubsonicClient("https://nas.example", "user", "secret", http).use { client ->
            val songs = client.allTracks(0, 2)
            assertEquals("", songs.first().title)
            assertEquals(2, songs.first().trackNumber)
            assertEquals(null, songs.first().discNumber)
            assertEquals("Jazz", songs.first().genre)
            assertEquals("Rock", songs.last().genre)
        }
    }

    @Test
    fun rejectsEmptyAudioAndLoginPagesButPreservesBytesAtASeekOffset() {
        for (payload in listOf("", "{ \n \"subsonic-response\":{} }", "  <HTML>Login", "\uFEFF<!DOCTYPE html><html>")) {
            val http = fixture { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                    .body(payload.toResponseBody("application/octet-stream".toMediaType())).build()
            }
            OpenSubsonicClient("https://nas.example", "user", "secret", http).use { client ->
                assertThrows(IOException::class.java) { client.openOriginal("track", 0, -1) }
            }
        }
        val http = fixture { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("fixture")
                .header("Content-Range", "bytes 5-9/10")
                .body("<?xml".toResponseBody("audio/flac".toMediaType())).build()
        }
        OpenSubsonicClient("https://nas.example", "user", "secret", http).use { client ->
            client.openOriginal("track", 5, 5).use { assertEquals("<?xml", it.input.readBytes().decodeToString()) }
        }
    }

    @Test
    fun closedClientCannotStartAnotherRequest() {
        val client = OpenSubsonicClient("https://nas.example", "user", "secret", fixture { chain ->
            response(chain, """{"subsonic-response":{"status":"ok"}}""")
        })
        client.close()
        assertThrows(IOException::class.java) { client.ping() }
    }

    @Test
    fun indexesSongsWithoutAnAlbumUsingOpenSubsonicSearch(): Unit = runBlocking {
        val http = fixture { chain ->
            val url = chain.request().url
            assertEquals("/rest/search3.view", url.encodedPath)
            assertEquals("", url.queryParameter("query"))
            assertEquals("0", url.queryParameter("artistCount"))
            assertEquals("0", url.queryParameter("albumCount"))
            when (url.queryParameter("songOffset")) {
                "0" -> response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"single","title":"Single","genre":"Rock"},{"id":"album-track","title":"Track","album":"Album","albumId":"album-id","year":2021,"genre":"Jazz","genres":[{"name":"Jazz"},{"name":"Soul"}],"artist":"Artist","displayArtist":"Artist featuring Guest","discNumber":2,"suffix":"flac","displayAlbumArtist":"Album Artist"},{"id":"video","title":"Video","isVideo":true}]}}}""")
                "3" -> response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{}}}""")
                else -> throw AssertionError("Unexpected page offset")
            }
        }
        val tracks = mutableListOf<RemoteMusicTrack>()
        OpenSubsonicMusicSource(OpenSubsonicClient("https://nas.example", "user", "secret", http))
            .visitTracks { tracks.addAll(it) }
        assertEquals(listOf("single", "album-track"), tracks.map { it.id })
        assertEquals(null, tracks.first().albumId)
        assertEquals("album-id", tracks.last().albumId)
        assertEquals(2021, tracks.last().releaseYear)
        assertEquals("Rock", tracks.first().genre)
        assertEquals("Jazz, Soul", tracks.last().genre)
        assertEquals("Artist featuring Guest", tracks.last().artist)
        assertEquals(2, tracks.last().discNumber)
        assertEquals("flac", tracks.last().audioFormat)
        assertEquals("Album Artist", tracks.last().albumArtist)
    }

    @Test
    fun continuesAfterAShortServerPageUntilTheServerReportsNoMoreSongs(): Unit = runBlocking {
        val offsets = mutableListOf<String?>()
        val http = fixture { chain ->
            val offset = chain.request().url.queryParameter("songOffset")
            offsets += offset
            val song = when (offset) {
                "0" -> """[{"id":"first","title":"First"}]"""
                "1" -> """[{"id":"second","title":"Second"}]"""
                "2" -> "[]"
                else -> throw AssertionError("Unexpected page offset")
            }
            response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{"song":$song}}}""")
        }
        val tracks = mutableListOf<RemoteMusicTrack>()
        OpenSubsonicMusicSource(OpenSubsonicClient("https://nas.example", "user", "secret", http)).use { source ->
            source.visitTracks { tracks.addAll(it) }
        }
        assertEquals(listOf("first", "second"), tracks.map { it.id })
        assertEquals(listOf("0", "1", "2"), offsets)
    }

    @Test
    fun rejectsAServerThatRepeatsTheSamePageInsteadOfHonoringItsOffset(): Unit = runBlocking {
        val http = fixture { chain ->
            response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"first","title":"First"}]}}}""")
        }
        OpenSubsonicMusicSource(OpenSubsonicClient("https://nas.example", "user", "secret", http)).use { source ->
            val failure = runCatching { source.visitTracks { } }.exceptionOrNull()
            assertTrue(failure is IOException)
        }
    }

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
            assertEquals("/music/rest/search3.view", url.encodedPath)
            assertEquals("3", url.queryParameter("songOffset"))
            response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"track:opaque","title":"Track","artist":"Artist","duration":12,"track":2}]}}}""")
        }
        val client = OpenSubsonicClient("https://nas.example/music", "user", "secret", http)
        assertEquals(OpenSubsonicTrack("track:opaque", "Track", null, "Artist", 12000L, 2, null), client.allTracks(3, 10).single())
        assertEquals(1, requests)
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
    fun unsupportedAuthenticationIsReportedAsAnAuthenticationFailure() {
        for (code in listOf(41, 42)) {
            val http = fixture { chain -> response(chain, """{"subsonic-response":{"status":"failed","error":{"code":$code}}}""") }
            val client = OpenSubsonicClient("https://nas.example", "user", "secret", http)
            val failure = assertThrows(NetworkRemoteIoException::class.java) { client.ping() }
            assertEquals(RemoteIoFailureKind.Authentication, failure.kind)
        }
    }

    @Test
    fun malformedSongPageIsNotTreatedAsAnEmptyLibrary() {
        for (song in listOf("{}", "\"invalid\"", "42", "false")) {
            val http = fixture { chain ->
                response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{"song":$song}}}""")
            }
            OpenSubsonicClient("https://nas.example", "user", "secret", http).use { client ->
                assertThrows(IOException::class.java) { client.allTracks(0, 10) }
            }
        }
        for (fields in listOf("", "\"song\":null", "\"song\":[]")) {
            val http = fixture { chain ->
                response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{$fields}}}""")
            }
            OpenSubsonicClient("https://nas.example", "user", "secret", http).use { client ->
                assertTrue(client.allTracks(0, 10).isEmpty())
            }
        }
    }

    @Test
    fun rejectsDirectoriesAndNonSongItemsInTrackPages() {
        for (fields in listOf("\"isDir\":true", "\"mediaType\":\"album\"")) {
            val http = fixture { chain ->
                response(chain, """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"item",$fields}]}}}""")
            }
            val client = OpenSubsonicClient("https://nas.example", "user", "secret", http)
            assertThrows(IOException::class.java) { client.allTracks(0, 10) }
        }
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

    @Test
    fun downloadUsesTheServerDownloadEndpoint() {
        val http = fixture { chain ->
            assertEquals("/rest/download.view", chain.request().url.encodedPath)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("RIFF".toResponseBody("audio/wav".toMediaType())).build()
        }
        val client = OpenSubsonicClient("https://nas.example", "user", "secret", http)
        client.openOriginal("track", 0, -1, download = true).use { assertEquals("RIFF", it.input.readBytes().decodeToString()) }
    }

    @Test
    fun usesApiKeyAndFormPostOnlyWhenAdvertisedWithoutSendingUsername() {
        var calls = 0
        val http = fixtureWithCapabilities { chain ->
            calls++
            val request = chain.request()
            if (calls == 1) {
                assertEquals("/rest/getOpenSubsonicExtensions.view", request.url.encodedPath)
                assertEquals(null, request.url.queryParameter("u"))
                response(chain, """{"subsonic-response":{"status":"ok","openSubsonicExtensions":[{"name":"apiKeyAuthentication","versions":[1]},{"name":"formPost","versions":[1]}]}}""")
            } else {
                assertEquals("POST", request.method)
                assertEquals(null, request.url.query)
                val body = request.body as okhttp3.FormBody
                val fields = (0 until body.size).associate { body.name(it) to body.value(it) }
                assertEquals("synthetic-key", fields["apiKey"])
                assertFalse(fields.containsKey("u"))
                response(chain, """{"subsonic-response":{"status":"ok"}}""")
            }
        }
        val client = OpenSubsonicClient("https://nas.example", "", "", http, apiKey = "synthetic-key")
        client.ping()
        assertEquals(2, calls)
    }

    @Test
    fun retrievesTheAccountBoundToAnApiKey() {
        val http = fixtureWithCapabilities { chain ->
            if (chain.request().url.encodedPath.endsWith("getOpenSubsonicExtensions.view")) {
                response(chain, """{"subsonic-response":{"status":"ok","openSubsonicExtensions":[{"name":"apiKeyAuthentication","versions":[1]}]}}""")
            } else {
                assertEquals("/rest/tokenInfo.view", chain.request().url.encodedPath)
                assertEquals("synthetic-key", chain.request().url.queryParameter("apiKey"))
                assertEquals(null, chain.request().url.queryParameter("u"))
                response(chain, """{"subsonic-response":{"status":"ok","tokenInfo":{"username":"account"}}}""")
            }
        }
        assertEquals("account", OpenSubsonicClient("https://nas.example", "", "", http,
            apiKey = "synthetic-key").apiKeyAccount())
    }
}

@RunWith(AndroidJUnit4::class)
class OpenSubsonicPlaylistInstrumentedTest {
    @Test
    fun readsServerPlaylistsInOrderIncludingRepeatedAndUnsupportedEntries(): Unit = runBlocking {
        val http = fixture { chain ->
            when (chain.request().url.encodedPath) {
                "/rest/getPlaylists.view" -> response(chain, """{"subsonic-response":{"status":"ok","playlists":{"playlist":[{"id":"list/one","name":"Mix","songCount":3}]}}}""")
                "/rest/getPlaylist.view" -> {
                    assertEquals("list/one", chain.request().url.queryParameter("id"))
                    response(chain, """{"subsonic-response":{"status":"ok","playlist":{"id":"list/one","name":"Mix","songCount":3,"entry":[{"id":"song"},{"id":"video","title":"Concert","isVideo":true},{"id":"song"}]}}}""")
                }
                else -> throw AssertionError("Unexpected playlist request")
            }
        }
        OpenSubsonicMusicSource(OpenSubsonicClient("https://nas.example", "user", "secret", http)).use { source ->
            val summary = source.playlists().single()
            assertEquals(RemotePlaylistSummary("list/one", "Mix", 3), summary)
            assertEquals(RemotePlaylist(summary, listOf(RemotePlaylistEntry("song", true),
                RemotePlaylistEntry("video", false, "Concert"), RemotePlaylistEntry("song", true))), source.playlist(summary.id))
        }
    }

    @Test
    fun playlistEntriesAndTracksUseTheSameOpaqueIds() {
        for (id in listOf("null", "{}", "true", "42")) {
            val http = fixture { chain ->
                val data = if (chain.request().url.encodedPath.endsWith("getPlaylist.view")) {
                    """"playlist":{"id":"list","name":"Mix","songCount":1,"entry":[{"id":$id}]}"""
                } else {
                    """"searchResult3":{"song":[{"id":$id}]}"""
                }
                response(chain, """{"subsonic-response":{"status":"ok",$data}}""")
            }
            OpenSubsonicClient("https://nas.example", "user", "secret", http).use { client ->
                if (id == "42") {
                    assertEquals("42", client.allTracks(0, 1).single().id)
                    assertEquals("42", client.playlist("list").entries.single().itemId)
                } else {
                    assertThrows(IOException::class.java) { client.allTracks(0, 1) }
                    assertThrows(IOException::class.java) { client.playlist("list") }
                }
            }
        }
    }

    @Test
    fun rejectsMalformedOrIncompleteServerPlaylists() {
        for (body in listOf(
            """{"subsonic-response":{"status":"ok","playlist":{"id":"list","name":"Mix","songCount":4294967296}}}""",
            """{"subsonic-response":{"status":"ok","playlist":{"id":"list","name":null,"songCount":0}}}""",
            """{"subsonic-response":{"status":"ok","playlist":{"id":"list","name":"Mix","songCount":1,"entry":[{"id":null}]}}}""",
            """{"subsonic-response":{"status":"ok","playlist":{"id":"list","name":"Mix","songCount":2,"entry":[{"id":"song"}]}}}""",
            """{"subsonic-response":{"status":"ok","playlist":{"id":"other","name":"Mix","songCount":0}}}""",
            """{"subsonic-response":{"status":"ok","playlist":{"id":"list","name":"Mix","songCount":0,"entry":{}}}}""",
        )) {
            OpenSubsonicClient("https://nas.example", "user", "secret", fixture { chain -> response(chain, body) }).use { client ->
                assertThrows(IOException::class.java) { client.playlist("list") }
            }
        }
    }
}

private fun fixture(interceptor: Interceptor): OkHttpClient = fixtureWithCapabilities { chain ->
    if (chain.request().url.encodedPath.endsWith("/getOpenSubsonicExtensions.view")) {
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("fixture")
            .body("{}".toResponseBody("application/json".toMediaType())).build()
    } else interceptor.intercept(chain)
}

private fun fixtureWithCapabilities(interceptor: Interceptor): OkHttpClient = OkHttpClient.Builder()
    .addInterceptor(interceptor).build()

private fun response(chain: Interceptor.Chain, body: String): Response = Response.Builder()
    .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
    .body(body.toResponseBody("application/json".toMediaType())).build()
