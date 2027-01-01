package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import java.io.IOException

internal class OfflineRevisionUnavailableException : IOException("Offline source revision is unavailable")
internal class OfflineStorageReserveException : IOException("Offline storage reserve reached")

internal data class OfflineTransferFailure(val state: OfflineDownloadState, val kind: String)

/** Persist only a bounded failure category; exception messages may contain private server details. */
internal fun classifyOfflineTransferFailure(failure: Throwable): OfflineTransferFailure {
    if (failure is OfflineRevisionUnavailableException) return OfflineTransferFailure(OfflineDownloadState.Failed, "RevisionUnavailable")
    if (failure.isStorageFull()) return OfflineTransferFailure(OfflineDownloadState.WaitingForStorage, "StorageReserve")
    if (failure is SecurityException) return OfflineTransferFailure(OfflineDownloadState.WaitingForPermission, "Permission")
    val kind = failure.remoteIoFailureKind()
    val state = when (kind) {
        RemoteIoFailureKind.Authentication -> OfflineDownloadState.WaitingForAuthentication
        RemoteIoFailureKind.Permission -> OfflineDownloadState.WaitingForPermission
        RemoteIoFailureKind.HostUnreachable, RemoteIoFailureKind.Timeout, RemoteIoFailureKind.ConnectionReset,
        RemoteIoFailureKind.SessionInvalid, RemoteIoFailureKind.TransientServer, RemoteIoFailureKind.Interrupted ->
            OfflineDownloadState.RetryableFailure
        RemoteIoFailureKind.SourceRemoved, RemoteIoFailureKind.ShareMissing, RemoteIoFailureKind.PathMissing,
        RemoteIoFailureKind.RangeOutOfBounds, RemoteIoFailureKind.RangeUnsupported, RemoteIoFailureKind.Protocol,
        RemoteIoFailureKind.Unknown -> OfflineDownloadState.Failed
    }
    return OfflineTransferFailure(state, kind.name)
}

private fun Throwable.isStorageFull(): Boolean = when (this) {
    is OfflineStorageReserveException, is android.database.sqlite.SQLiteFullException -> true
    is android.system.ErrnoException -> errno == android.system.OsConstants.ENOSPC
    is IOException -> (cause as? android.system.ErrnoException)?.errno == android.system.OsConstants.ENOSPC
    else -> false
}
