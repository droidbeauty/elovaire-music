package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SftpHostTrustInstrumentedTest {
    @Test
    fun rejectsCredentialsPathsAndInvalidPortsInServerAddresses() {
        assertEquals(SftpEndpoint("nas.example", 22), SftpEndpoint.parse("NAS.Example"))
        assertEquals(SftpEndpoint("nas.example", 2222), SftpEndpoint.parse("nas.example:2222"))
        for (invalid in listOf("user@nas.example", "nas.example/path", "nas.example:0", "nas.example:65536", "nas.example?query=1")) {
            assertThrows(IOException::class.java) { SftpEndpoint.parse(invalid) }
        }
    }

    @Test
    fun unknownHostIsInspectedWithoutTrustAndChangedFingerprintIsRejected() {
        val expected = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", expected != null)
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        assertEquals(expected, SftpHostTrust.inspect(endpoint))
        assertThrows(IOException::class.java) { SftpHostTrust.connectVerified(endpoint, "SHA256:" + "A".repeat(43)) }
        SftpHostTrust.connectVerified(endpoint, checkNotNull(expected)).use { client ->
            client.authPassword("test", "fixture")
            client.newSFTPClient().use { sftp ->
                assertTrue(sftp.ls("/Music/Album").any { it.name == "song.wav" })
            }
        }
    }

    @Test
    fun approvedSftpSourceListsAndReadsOnlyWithinItsRoot() {
        val expected = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", expected != null)
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        val source = NetworkLibrarySource("source", "Fixture", NetworkLibraryProtocol.Sftp,
            "127.0.0.1:22222", "Music", "test", "fixture-key",
            sftpHostKeyFingerprint = expected, sftpTrustEndpoint = endpoint.identity)
        val credentials = NetworkCredentials("test", "fixture")
        val fs = SftpNetworkFileSystem()
        try {
            assertEquals(NetworkAvailability.Available, fs.probeBlocking(source, credentials).availability)
            assertEquals(listOf("Music/Album/song.wav"), fs.listDirectoryBlocking(source, credentials, "Music/Album").map { it.entry.path })
            fs.openBlocking(source, credentials, "Music/Album/song.wav", 100, 16).use { read ->
                assertEquals(16L, read.length)
                assertEquals(null, read.readIdentity)
                assertArrayEquals(ByteArray(16) { (it + 56).toByte() }, read.input.readBytes())
            }
            assertThrows(IOException::class.java) { fs.openBlocking(source, credentials, "Other/song.wav", 0, -1) }
            assertThrows(IOException::class.java) { fs.openBlocking(source, credentials, "Music/Album/escape", 0, -1) }
            assertThrows(IOException::class.java) { fs.openBlocking(source.copy(sftpTrustEndpoint = "different"), credentials, "Music/Album/song.wav", 0, -1) }
            assertTrue(fs.listBlocking(source, credentials, 1, 10) is NetworkListingResult.Incomplete)
        } finally { fs.release() }
    }
}
