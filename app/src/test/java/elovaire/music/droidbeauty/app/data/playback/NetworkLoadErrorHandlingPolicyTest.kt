package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import elovaire.music.droidbeauty.app.data.library.network.WebDavHttpException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkLoadErrorHandlingPolicyTest {
    @Test
    fun nonNetworkErrorsKeepMedia3Policy() {
        assertEquals(123L, networkRetryDelay(IOException("local"), 4, 123, 0))
    }

    @Test
    fun securityAndProtocolFailuresNeverRetry() {
        listOf(RemoteIoFailureKind.Authentication, RemoteIoFailureKind.Permission,
            RemoteIoFailureKind.Protocol, RemoteIoFailureKind.SourceRemoved,
            RemoteIoFailureKind.RangeUnsupported).forEach { kind ->
            val wrapped = IOException("outer", NetworkRemoteIoException(kind, "failed"))
            assertEquals(C.TIME_UNSET, networkRetryDelay(wrapped, 1, 0, 0))
        }
    }

    @Test
    fun transientRetriesAreBoundedAndHonorServerDelay() {
        val transient = NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "reset")
        assertEquals(100L, networkRetryDelay(transient, 1, 100, 0))
        assertEquals(C.TIME_UNSET, networkRetryDelay(transient, 3, 100, 0))
        assertEquals(2_000L, networkRetryDelay(WebDavHttpException(503, "2"), 1, 100, 0))
        assertEquals(C.TIME_UNSET, networkRetryDelay(WebDavHttpException(503, "6"), 1, 100, 0))
        assertEquals(C.TIME_UNSET, networkRetryDelay(WebDavHttpException(503, "invalid"), 1, 100, 0))
    }
}
