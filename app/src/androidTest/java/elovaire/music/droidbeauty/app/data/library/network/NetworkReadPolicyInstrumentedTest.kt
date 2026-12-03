package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import elovaire.music.droidbeauty.app.data.playback.readNetworkPlayback
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkReadPolicyInstrumentedTest {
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
        val valid = """<D:multistatus xmlns:D="DAV:"><D:response><D:href>/song.mp3</D:href><D:propstat><D:prop><D:getcontentlength>10</D:getcontentlength></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>"""
        assertEquals("song.mp3", filesystem.parseMultiStatus(valid.toByteArray(), source, "").single().path)
        assertThrows(java.io.IOException::class.java) {
            filesystem.parseMultiStatus(valid.removeSuffix("</D:multistatus>").toByteArray(), source, "")
        }
        assertThrows(java.io.IOException::class.java) {
            filesystem.parseMultiStatus("<!DOCTYPE multistatus [<!ENTITY x 'bad'>]><multistatus/>".toByteArray(), source, "")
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
