package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkProbeResult

internal fun canContinueNetworkSource(name: String, server: String, path: String, protocol: NetworkLibraryProtocol): Boolean =
    name.isNotBlank() && server.isNotBlank() && (protocol != NetworkLibraryProtocol.Smb || path.isNotBlank())

internal fun canReuseNetworkCredentials(
    source: NetworkLibrarySource?, protocol: NetworkLibraryProtocol, server: String, username: String,
): Boolean = source != null && protocol in setOf(NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.OpenSubsonic,
    NetworkLibraryProtocol.Jellyfin) && source.protocol == protocol && source.server == server && source.username == username

internal fun networkSourceForEdit(
    previous: NetworkLibrarySource?,
    id: String,
    name: String,
    protocol: NetworkLibraryProtocol,
    server: String,
    shareOrPath: String,
    username: String,
    credentialKey: String,
): NetworkLibrarySource {
    val sameEndpoint = previous != null && previous.protocol == protocol && previous.server == server
    val sameAccount = sameEndpoint && previous.username == username
    return NetworkLibrarySource(
        id = id, name = name, protocol = protocol, server = server, shareOrPath = shareOrPath,
        username = username, credentialKey = credentialKey, enabled = previous?.enabled ?: true,
        sftpHostKeyFingerprint = previous?.sftpHostKeyFingerprint.takeIf { sameEndpoint && protocol == NetworkLibraryProtocol.Sftp },
        sftpTrustEndpoint = previous?.sftpTrustEndpoint.takeIf { sameEndpoint && protocol == NetworkLibraryProtocol.Sftp },
        serverLibraryId = previous?.serverLibraryId.takeIf { sameAccount && protocol == NetworkLibraryProtocol.Jellyfin },
    )
}

internal fun canConfirmNetworkSource(canContinue: Boolean, hasPassword: Boolean, isChecking: Boolean, saveRequested: Boolean): Boolean =
    canContinue && hasPassword && !isChecking && !saveRequested

internal fun visibleNetworkProbeResult(
    result: NetworkProbeResult?,
    isPasswordStep: Boolean,
    attemptedSave: Boolean,
    observedCheckingAfterSubmit: Boolean,
    saveRequested: Boolean,
): NetworkProbeResult? = result.takeIf {
    isPasswordStep && attemptedSave && (observedCheckingAfterSubmit || !saveRequested)
}
