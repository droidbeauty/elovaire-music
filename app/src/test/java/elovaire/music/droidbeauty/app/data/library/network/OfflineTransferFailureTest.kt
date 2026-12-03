package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import java.io.IOException
import java.net.SocketException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OfflineTransferFailureTest {
    @Test
    fun bodyEofIsRetryableButOtherProtocolFailuresRemainTerminal() {
        assertEquals(RemoteIoFailureKind.ConnectionReset, offlineBodyReadFailureKind(java.io.EOFException()))
        assertEquals(RemoteIoFailureKind.ConnectionReset,
            offlineBodyReadFailureKind(java.net.ProtocolException("unexpected end of stream")))
        assertEquals(RemoteIoFailureKind.Unknown,
            offlineBodyReadFailureKind(java.net.ProtocolException("malformed chunk")))
    }

    @Test
    fun failuresDistinguishRetryableNetworkConditionsFromAuthorizationAndIntegrity() {
        assertEquals(OfflineDownloadState.RetryableFailure, classifyOfflineTransferFailure(SocketException("reset")).state)
        assertEquals(OfflineDownloadState.WaitingForAuthentication,
            classifyOfflineTransferFailure(NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "secret")).state)
        assertEquals(OfflineDownloadState.WaitingForPermission,
            classifyOfflineTransferFailure(NetworkLocalNetworkPermissionException()).state)
        assertEquals(OfflineDownloadState.WaitingForStorage, classifyOfflineTransferFailure(OfflineStorageReserveException()).state)
        assertEquals(OfflineDownloadState.Failed, classifyOfflineTransferFailure(OfflineRevisionUnavailableException()).state)
        assertEquals(OfflineDownloadState.Failed, classifyOfflineTransferFailure(IOException("unknown")).state)
        assertFalse(classifyOfflineTransferFailure(NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "secret")).kind.contains("secret"))
    }
}
