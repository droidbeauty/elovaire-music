package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WebDavMultiStatusTest {
    @Test
    fun malformedIdentitiesAndConflictingMetadataCannotBecomeAuthoritative() {
        fun properties(type: String, status: String = "HTTP/1.1 200 OK") =
            "<propstat><prop><resourcetype>$type</resourcetype></prop><status>$status</status></propstat>"
        val valid = properties("")
        for (fields in listOf(
            "<href>one</href>" + properties("", "failure 200"),
            "<href>one<other/>two</href>$valid",
            "<href>one</href>$valid" + properties("<collection/>"),
            "<href></href>$valid",
        )) {
            val xml = "<multistatus><response>$fields</response></multistatus>"
            assertThrows(java.io.IOException::class.java) {
                WebDavMultistatusReader("") { it }.read(xml.byteInputStream())
            }
        }
    }

    @Test
    fun strictUtf8PathsCannotAliasAnExistingReplacementCharacter() {
        assertNull(NetworkPathPolicy.decodeUriPath("music/%FF.mp3"))
        assertNull(NetworkPathPolicy.decodeUriPath("music/%C3.mp3"))
        assertEquals("music/�.mp3", NetworkPathPolicy.decodeUriPath("music/%EF%BF%BD.mp3"))
        assertEquals("a+b", NetworkPathPolicy.decodeUriPath("a%2Bb"))
    }


    @Test
    fun unrelatedNestedElementsCannotSupplyPropertiesOrStatus() {
        val body = """
            <multistatus>
              <other><response><href>ignored</href></response></other>
              <response>
                <href>song.mp3</href>
                <other><status>HTTP/1.1 403 Forbidden</status></other>
                <propstat>
                  <prop><resourcetype/><getcontentlength>10</getcontentlength></prop>
                  <other><resourcetype><collection/></resourcetype><getcontentlength>1</getcontentlength></other>
                  <status>HTTP/1.1 200 OK</status>
                </propstat>
              </response>
            </multistatus>
        """
        val entry = WebDavMultistatusReader("") { it }.read(body.byteInputStream()).single()
        assertEquals(NetworkFileEntry("song.mp3", false, 10L), entry)
    }

    @Test
    fun truncatedOrUnrelatedXmlCannotBecomeAnAuthoritativeEmptyListing() {
        val source = NetworkLibrarySource("dav", "Library", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        val filesystem = WebDavNetworkFileSystem()
        listOf(
            "<multistatus><response><href>/track.mp3</href></response>",
            "<html></html>",
            "<!DOCTYPE multistatus [<!ENTITY x 'bad'>]><multistatus/>",
        ).forEach { body ->
            assertThrows(java.io.IOException::class.java) {
                filesystem.parseMultiStatus(body.byteInputStream(), source, "")
            }
        }
    }

    @Test
    fun authoritativeListingRejectsDuplicateAndOutOfScopeResponses() {
        val source = NetworkLibrarySource("dav", "Library", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        val fs = WebDavNetworkFileSystem()
        fun response(path: String) = "<response><href>$path</href><propstat><prop><resourcetype/></prop><status>HTTP/1.1 200 OK</status></propstat></response>"
        listOf(
            response("/music/song.mp3") + response("/music/song.mp3"),
            response("/other/song.mp3"),
            response("/music/deep/song.mp3"),
            response("/music/song.mp3").replace("<href>/music/song.mp3</href>", "<href>/music/song.mp3</href><href>/music/other.mp3</href>"),
            response("/music/song.mp3").replace("</response>", "<status>invalid</status></response>"),
        ).forEach { responses ->
            assertThrows(java.io.IOException::class.java) {
                fs.parseMultiStatus("<multistatus>$responses</multistatus>".byteInputStream(), source, "music")
            }
        }
        assertEquals(true, isWebDavDirectChildOrSelf("music", "music/song.mp3"))
        assertEquals(true, isWebDavDirectChildOrSelf("", "song.mp3"))
        assertNull(fs.hrefToPath("https://user@nas.example/music/song.mp3", source, "music"))
        assertNull(fs.hrefToPath("/music/song.mp3?token=secret", source, "music"))
        assertNull(fs.hrefToPath("/music/song.mp3#fragment", source, "music"))
    }

    @Test
    fun largeDirectoryIsParsedWithoutTheFormerSmallResponseLimit() {
        val source = NetworkLibrarySource("dav", "Library", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "key")
        val body = buildString {
            append("<multistatus>")
            repeat(4000) { index ->
                append("<response><href>/music/track-$index.mp3</href><propstat><prop><resourcetype/><getcontentlength>100</getcontentlength></prop><status>HTTP/1.1 200 OK</status></propstat></response>")
            }
            append("</multistatus>")
        }.toByteArray()
        assertEquals(true, body.size > 512 * 1024)
        assertEquals(4000, WebDavNetworkFileSystem().parseMultiStatus(body.inputStream(), source, "music").size)
    }

    @Test
    fun failedPropstatDoesNotSupplyMetadata() {
        val source = NetworkLibrarySource(
            id = "dav",
            name = "Library",
            protocol = NetworkLibraryProtocol.WebDav,
            server = "https://nas.example",
            shareOrPath = "",
            username = "user",
            credentialKey = "key",
        )
        val body = """
            <multistatus>
              <response>
                <href>https://nas.example/song.mp3</href>
                <propstat>
                  <prop><resourcetype/><getcontentlength>10</getcontentlength></prop>
                  <status>HTTP/1.1 200 OK</status>
                </propstat>
                <propstat>
                  <prop><getetag>\"private\"</getetag></prop>
                  <status>HTTP/1.1 404 Not Found</status>
                </propstat>
              </response>
            </multistatus>
        """.trimIndent().toByteArray()

        val filesystem = WebDavNetworkFileSystem()
        assertEquals("song.mp3", filesystem.hrefToPath("https://nas.example/song.mp3", source, ""))
        val entries = filesystem.parseMultiStatus(body.inputStream(), source, "")

        assertEquals(1, entries.size)
        assertEquals("song.mp3", entries.single().path)
        assertEquals(10L, entries.single().sizeBytes)
        assertNull(entries.single().etag)
    }

    @Test
    fun resourceWithOnlyFailedPropstatsInvalidatesTheListing() {
        val source = NetworkLibrarySource(
            id = "dav",
            name = "Library",
            protocol = NetworkLibraryProtocol.WebDav,
            server = "https://nas.example",
            shareOrPath = "",
            username = "user",
            credentialKey = "key",
        )
        val body = """
            <multistatus>
              <response>
                <href>https://nas.example/locked.mp3</href>
                <propstat>
                  <prop><resourcetype/></prop>
                  <status>HTTP/1.1 403 Forbidden</status>
                </propstat>
              </response>
            </multistatus>
        """.trimIndent().toByteArray()

        assertThrows(java.io.IOException::class.java) {
            WebDavNetworkFileSystem().parseMultiStatus(body.inputStream(), source, "")
        }
    }

    @Test
    fun zeroLengthReadDoesNotExposeResponseBody() {
        val input = limitWebDavRead(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 0L)

        assertEquals(-1, input.read())
        assertEquals(0, input.read(ByteArray(1), 0, 0))
        assertThrows(IndexOutOfBoundsException::class.java) {
            input.read(ByteArray(1), -1, 1)
        }
    }

    @Test
    fun boundedReadStopsAtRequestedLength() {
        val input = limitWebDavRead(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 2L)

        assertArrayEquals(byteArrayOf(1, 2), input.readBytes())
    }
}
