package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import elovaire.music.droidbeauty.app.data.playback.readNetworkPlayback
import androidx.media3.common.C
import elovaire.music.droidbeauty.app.data.playback.networkRetryDelay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkReadPolicyInstrumentedTest {
    @Test
    fun smbAcquisitionReportsAuthenticationForProbeAndRead() = kotlinx.coroutines.runBlocking {
        val fs = SmbNetworkFileSystem(this)
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.Smb,
            "nas.example", "Music", "user", "key")
        val missing = NetworkCredentials("", "")
        try {
            assertEquals(NetworkAvailability.AuthenticationRequired, fs.probeBlocking(source, missing).availability)
            val failure = assertThrows(NetworkRemoteIoException::class.java) {
                fs.openBlocking(source, missing, "song.mp3", 0, -1)
            }
            assertEquals(RemoteIoFailureKind.Authentication, failure.kind)
        } finally {
            fs.release()
        }
    }

    @Test
    fun positionalReadsRespectShortReadsAndRejectInvalidCounts() {
        val requests = mutableListOf<Pair<Long, Int>>()
        NetworkRangeInputStream(4, 2) { position, bytes, offset, length ->
            requests += position to length
            bytes[offset] = position.toByte()
            1
        }.use {
            assertThrows(IndexOutOfBoundsException::class.java) { it.read(ByteArray(1), 1, 1) }
            assertArrayEquals(byteArrayOf(4, 5), it.readBytes())
            assertEquals(listOf(4L to 2, 5L to 1), requests)
            assertEquals(0, it.read(ByteArray(0)))
        }
        for (result in listOf(-1, 0, 2)) {
            val stream = NetworkRangeInputStream(0, 1) { _, _, _, _ -> result }
            val failure = assertThrows(NetworkRemoteIoException::class.java) { stream.read() }
            assertEquals(if (result == -1) RemoteIoFailureKind.ConnectionReset else RemoteIoFailureKind.Protocol, failure.kind)
        }
    }

    @Test
    fun invalidationDuringReadCannotResumeAtAnAdvancedOffset() {
        var checks = 0
        NetworkGenerationGuardInputStream(byteArrayOf(1, 2).inputStream()) { ++checks != 2 }.use {
            val failure = assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            assertEquals(failure, assertThrows(NetworkRemoteIoException::class.java) { it.read() })
            assertThrows(NetworkRemoteIoException::class.java) { it.reset() }
            assertThrows(NetworkRemoteIoException::class.java) { it.skip(1) }
        }
    }

    @Test
    fun brokenConnectionCloseDoesNotPreventValidatedResume() {
        val revision = NetworkWebDavRevision("v1", 2)
        val first = NetworkReadHandle(byteArrayOf(1).inputStream(), 2, revision) {
            throw java.net.SocketException("reset")
        }
        NetworkRecoveringInputStream(first, 0, revision, { true },
            reopen = { offset, remaining, version ->
                assertEquals(1L, offset)
                assertEquals(1L, remaining)
                assertEquals(revision, version)
                NetworkReadHandle(byteArrayOf(2).inputStream(), remaining, version) {}
            }, delay = {}).use {
            assertArrayEquals(byteArrayOf(1, 2), it.readBytes())
        }
    }

    @Test
    fun chunkedWebDavRangeCannotLeakExtraBytesOrEndEarly() {
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "key")
        for (body in listOf(byteArrayOf(3, 4, 5), byteArrayOf(3))) {
            val connection = object : HttpURLConnection(URL("https://nas.example/Music/song.mp3")) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getContentLengthLong() = -1L
                override fun getHeaderField(name: String?) = if (name == "Content-Range") "bytes 2-3/6" else null
                override fun getInputStream() = ByteArrayInputStream(body)
            }
            val fs = WebDavNetworkFileSystem(connectionFactory = { connection })
            try {
                fs.openBlocking(source, NetworkCredentials("user", "pass"), "Music/song.mp3", 2, 2).use {
                    if (body.size < 2) assertThrows(java.io.EOFException::class.java) { it.input.readBytes() }
                    else assertArrayEquals(byteArrayOf(3, 4), it.input.readBytes())
                }
            } finally {
                fs.release()
            }
        }
    }

    @Test
    fun playbackAndOfflineReadsAgreeOnPermanentAndTransientErrors() {
        for ((status, expected) in mapOf(
            410 to RemoteIoFailureKind.PathMissing,
            416 to RemoteIoFailureKind.RangeOutOfBounds,
            501 to RemoteIoFailureKind.Protocol,
            505 to RemoteIoFailureKind.Protocol,
        )) {
            assertEquals(expected, WebDavHttpException(status).kind)
            assertEquals(expected, serverHttpFailure(status).kind)
            assertEquals(C.TIME_UNSET, networkRetryDelay(serverHttpFailure(status), 1, 100, 0))
        }
        assertEquals(RemoteIoFailureKind.HostUnreachable, java.net.NoRouteToHostException().remoteIoFailureKind())
        assertEquals(100L, networkRetryDelay(serverHttpFailure(503), 1, 100, 0))
    }

    @Test
    fun invalidatedSmbWindowsCannotBeReusedAndPrematureEndsAreRetryable() {
        var current = true
        var closes = 0
        val source = object : ByteArrayInputStream(byteArrayOf(1, 2)) {
            override fun close() { closes++ }
        }
        val stream = NetworkPlaybackReadAhead(source, 2) { current }
        stream.use {
            assertEquals(1, it.read())
            current = false
            assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            current = true
            assertThrows(NetworkRemoteIoException::class.java) { it.read() }
        }
        stream.close()
        assertEquals(1, closes)
        NetworkPlaybackReadAhead(byteArrayOf().inputStream(), 1).use {
            val failure = assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            assertEquals(RemoteIoFailureKind.ConnectionReset, failure.kind)
        }
    }

    @Test
    fun validatedBodyTruncationAndTimeoutRetryAfterResumeExactlyOnce() {
        val revision = NetworkWebDavRevision("v1", 1)
        for (error in listOf(java.io.EOFException(), java.net.ProtocolException("unexpected end of stream"))) {
            val input = object : java.io.InputStream() {
                override fun read(): Int = throw error
            }
            var attempts = 0
            val waits = mutableListOf<Long>()
            NetworkRecoveringInputStream(NetworkReadHandle(input, 1, revision) {}, 0, revision, { true },
                reopen = { offset, length, version ->
                    assertEquals(0L, offset)
                    if (++attempts == 1) throw WebDavHttpException(408, "3")
                    NetworkReadHandle(byteArrayOf(42).inputStream(), length, version) {}
                }, delay = { waits.add(it) }).use {
                assertEquals(42, it.read())
                assertEquals(-1, it.read())
            }
            assertEquals(3000L, waits.last())
        }
    }

    @Test
    fun malformedPathsAndConflictingValidatorsFailClosed() {
        assertEquals(null, NetworkPathPolicy.decodeUriPath("music/%FF.mp3"))
        assertEquals("music/歌.mp3", NetworkPathPolicy.decodeUriPath("music/%E6%AD%8C.mp3"))
        val fields = "<resourcetype/><getetag>one</getetag><getetag>two</getetag>"
        val xml = "<multistatus><response><href>track</href><propstat><prop>$fields</prop>" +
            "<status>HTTP/1.1 200 OK</status></propstat></response></multistatus>"
        assertThrows(IOException::class.java) {
            WebDavMultistatusReader("") { it }.read(xml.byteInputStream())
        }
    }


    @Test
    fun earlyEndAndThrottledReopenRespectTheSameDelayLimitAsMedia3() {
        val revision = NetworkWebDavRevision("v1", 8L)
        for (header in listOf("5", "6", "invalid")) {
            val delays = mutableListOf<Long>()
            val offsets = mutableListOf<Long>()
            val throttled = WebDavHttpException(503, header)
            val initial = NetworkReadHandle(byteArrayOf(3, 4).inputStream(), 6L, revision) {}
            var closed = 0
            NetworkRecoveringInputStream(
                initial, start = 2L, revision, isCurrent = { true },
                reopen = { offset, remaining, version ->
                    offsets += offset
                    assertEquals(4L, remaining)
                    assertEquals(revision, version)
                    if (offsets.size == 1) throw throttled
                    NetworkReadHandle(byteArrayOf(5, 6, 7, 8).inputStream(), remaining, version) { closed++ }
                },
                delay = { delays += it },
            ).use { stream ->
                val mediaDelay = networkRetryDelay(IOException(throttled), 1, 100, 0)
                if (header == "5") {
                    assertEquals(5_000L, mediaDelay)
                    assertArrayEquals(byteArrayOf(3, 4, 5, 6, 7, 8), stream.readBytes())
                    assertEquals(listOf(4L, 4L), offsets)
                    assertEquals(mediaDelay, delays.last())
                } else {
                    assertEquals(C.TIME_UNSET, mediaDelay)
                    assertEquals(throttled, assertThrows(WebDavHttpException::class.java) { stream.readBytes() })
                    assertEquals(listOf(4L), offsets)
                }
                assertEquals(offsets.size, delays.size)
                assertEquals(C.TIME_UNSET, networkRetryDelay(throttled, 3, 100, 0))
            }
            assertEquals(if (header == "5") 1 else 0, closed)
        }
    }

    @Test
    fun invalidatedBackoffCannotReopenAndChangedRevisionCannotSupplyBytes() {
        val revision = NetworkWebDavRevision("v1", 2L)
        for (invalidate in listOf(true, false)) {
            var current = true
            var opened = 0
            var closed = 0
            NetworkRecoveringInputStream(
                NetworkReadHandle(byteArrayOf(1).inputStream(), 2L, revision) {},
                0L, revision, { current },
                reopen = { offset, remaining, version ->
                    opened++
                    assertEquals(1L, offset)
                    NetworkReadHandle(byteArrayOf(9).inputStream(), remaining, version.copy(etag = "v2")) { closed++ }
                },
                delay = { current = !invalidate },
            ).use { stream ->
                assertEquals(1, stream.read())
                assertThrows(IOException::class.java) { stream.read() }
            }
            assertEquals(if (invalidate) 0 else 1, opened)
            assertEquals(opened, closed)
        }
    }

    @Test
    fun incompletePartialResponseCannotMasqueradeAsACompleteTrack() {
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "key")
        val connection = object : HttpURLConnection(URL("https://nas.example/Music/song.mp3")) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode() = HTTP_PARTIAL
            override fun getContentLengthLong() = 3L
            override fun getHeaderField(name: String?) = if (name == "Content-Range") "bytes 0-2/10" else null
            override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        }
        val filesystem = WebDavNetworkFileSystem(connectionFactory = { connection })
        try {
            assertThrows(IOException::class.java) {
                filesystem.openBlocking(source, NetworkCredentials("user", "pass"), "Music/song.mp3", 0, -1)
            }
        } finally {
            filesystem.release()
        }
    }

    @Test
    fun playbackReportsUnexpectedEndOfKnownLengthStream() {
        val stream = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        val buffer = ByteArray(8)
        assertEquals(3, readNetworkPlayback(stream, buffer, 0, buffer.size, 5))
        assertEquals(0, readNetworkPlayback(stream, buffer, 0, 0, 2))
        val failure = assertThrows(NetworkRemoteIoException::class.java) { readNetworkPlayback(stream, buffer, 0, buffer.size, 2) }
        assertEquals(RemoteIoFailureKind.ConnectionReset, failure.kind)
        assertEquals(-1, readNetworkPlayback(stream, buffer, 0, buffer.size, 0))
        assertEquals(-1, readNetworkPlayback(stream, buffer, 0, buffer.size, null))
    }

    @Test
    fun playbackNeverReadsPastTheDeclaredRange() {
        val input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
        val buffer = ByteArray(8)
        assertEquals(2, readNetworkPlayback(input, buffer, 0, buffer.size, 2))
        assertEquals(2, input.available())
        assertEquals(-1, readNetworkPlayback(input, buffer, 0, buffer.size, 0))
        assertEquals(2, input.available())
    }

    @Test
    fun webDavParserRejectsTruncatedListingsOnDevice() {
        val source = NetworkLibrarySource("id", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        val filesystem = WebDavNetworkFileSystem()
        val valid = """<D:multistatus xmlns:D="DAV:"><D:response><D:href>/song.mp3</D:href><D:propstat><D:prop><D:resourcetype/><D:getcontentlength>10</D:getcontentlength></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>"""
        assertEquals("song.mp3", filesystem.parseMultiStatus(valid.byteInputStream(), source, "").single().path)
        assertThrows(java.io.IOException::class.java) {
            filesystem.parseMultiStatus(valid.removeSuffix("</D:multistatus>").byteInputStream(), source, "")
        }
        assertThrows(java.io.IOException::class.java) {
            filesystem.parseMultiStatus("<!DOCTYPE multistatus [<!ENTITY x 'bad'>]><multistatus/>".byteInputStream(), source, "")
        }
    }

    @Test
    fun networkPathsPreserveWhitespaceThatBelongsToFileNames() {
        assertEquals(" Music / /song.mp3 ", NetworkPathPolicy.normalizeRelativePath(" Music / /song.mp3 "))
        assertEquals("Music/ ", NetworkPathPolicy.join("Music", " "))
        assertEquals("https://nas.example/base/song.mp3%20",
            NetworkPathPolicy.webDavResourceUrl("https://nas.example/base", "song.mp3 ").toString())
        val uri = NetworkResourceUri.create("fixture", "Music/song.mp3 ")
        assertEquals("Music/song.mp3 ", NetworkResourceUri.path(uri))
    }

    @Test
    fun boundedReadsKeepTheirLimitAcrossMarkResetAndAvailable() {
        limitWebDavRead(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), 2L).use { input ->
            assertTrue(input.markSupported())
            input.mark(4)
            assertEquals(1, input.read())
            input.reset()
            assertArrayEquals(byteArrayOf(1, 2), input.readBytes())
            assertEquals(0, input.available())
            assertEquals(-1, input.read())
        }
    }
}
