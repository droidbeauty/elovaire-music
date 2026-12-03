package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkInvalidationFailureTest {
    @Test
    fun routeChangesAreRetryableButSourceAndPermissionChangesAreNot() {
        fun kind(released: Boolean = false, permission: Boolean = true, source: Boolean = true,
            credentials: Boolean = true, network: Boolean = true) =
            networkHandleInvalidation(released, permission, source, credentials, network)?.kind
        assertNull(kind())
        assertEquals(RemoteIoFailureKind.ConnectionReset, kind(network = false))
        assertEquals(RemoteIoFailureKind.SourceRemoved, kind(source = false, network = false))
        assertEquals(RemoteIoFailureKind.SourceRemoved, kind(credentials = false, network = false))
        assertEquals(RemoteIoFailureKind.Permission, kind(permission = false, network = false))
        assertEquals(RemoteIoFailureKind.SourceRemoved, kind(released = true))
    }

    @Test
    fun readAheadReportsTheActualInvalidationReason() {
        val input = NetworkPlaybackReadAhead(ByteArrayInputStream(byteArrayOf(1)), 1,
            failure = { NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "route changed") },
            isCurrent = { false })
        input.use {
            val failure = assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            assertEquals(RemoteIoFailureKind.ConnectionReset, failure.kind)
        }
    }
}
