package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SftpAuthenticationFailureInstrumentedTest {
    @Test
    fun failedAuthenticationIsClassifiedWithoutExposingCredentials() {
        val fingerprint = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", fingerprint != null)
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        val source = NetworkLibrarySource(
            "source", "Fixture", NetworkLibraryProtocol.Sftp, "127.0.0.1:22222", "Music", "test", "fixture-key",
            sftpHostKeyFingerprint = fingerprint, sftpTrustEndpoint = endpoint.identity,
        )
        val fileSystem = SftpNetworkFileSystem()
        try {
            val failure = assertThrows(NetworkRemoteIoException::class.java) {
                fileSystem.openBlocking(source, NetworkCredentials("test", "synthetic-invalid-password"), "Music/Album/song.wav", 0, -1)
            }
            assertEquals(RemoteIoFailureKind.Authentication, failure.kind)
            assertEquals("SFTP authentication failed", failure.message)
            assertNull(failure.cause)
            assertTrue("Expected the originating SSH authentication stack", failure.stackTrace.any { it.className.startsWith("net.schmizz.sshj") })
        } finally {
            fileSystem.release()
        }
    }
}
