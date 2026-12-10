package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.PlaybackException
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRecoveryPolicyTest {
    @Test
    fun transientNetworkFailuresCanRetryButIdentityAndPermissionFailuresCannot() {
        fun retryable(kind: RemoteIoFailureKind, cause: Throwable? = null) = isAutomaticallyRetryablePlaybackFailure(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED, NetworkRemoteIoException(kind, "fixture", cause),
        )
        assertTrue(retryable(RemoteIoFailureKind.Timeout))
        assertTrue(retryable(RemoteIoFailureKind.ConnectionReset))
        assertFalse(retryable(RemoteIoFailureKind.Authentication))
        assertFalse(retryable(RemoteIoFailureKind.Permission))
        assertFalse(retryable(RemoteIoFailureKind.SourceRemoved))
        assertFalse(retryable(RemoteIoFailureKind.Protocol))
        assertFalse(retryable(RemoteIoFailureKind.HostUnreachable, SSLHandshakeException("fixture")))
        assertFalse(isAutomaticallyRetryablePlaybackFailure(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, null))
    }
}
