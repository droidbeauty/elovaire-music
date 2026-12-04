package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkProbeResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.networkSourcesCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkSourceStatusTest {
    @Test
    fun editingPreservesScopedServerConfigurationOnlyForTheSameEndpointAndAccount() {
        val source = NetworkLibrarySource("id", "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key", enabled = false, serverLibraryId = "library")
        fun edit(previous: NetworkLibrarySource, server: String = previous.server, username: String = previous.username) =
            networkSourceForEdit(previous, previous.id, "Renamed", previous.protocol, server,
                previous.shareOrPath, username, previous.credentialKey)

        assertEquals(source.copy(name = "Renamed"), edit(source))
        assertNull(edit(source, server = "https://other.example").serverLibraryId)
        assertNull(edit(source, username = "other").serverLibraryId)
        val sftp = source.copy(protocol = NetworkLibraryProtocol.Sftp, server = "server.example", serverLibraryId = null,
            sftpHostKeyFingerprint = "fingerprint", sftpTrustEndpoint = "server.example:22")
        assertEquals(sftp.copy(name = "Renamed"), edit(sftp))
        assertEquals("fingerprint", edit(sftp, username = "other").sftpHostKeyFingerprint)
        assertNull(edit(sftp, server = "other.example").sftpHostKeyFingerprint)
        assertNull(edit(sftp, server = "other.example").sftpTrustEndpoint)
        assertTrue(canReuseNetworkCredentials(source, source.protocol, source.server, source.username))
        assertFalse(canReuseNetworkCredentials(source, source.protocol, "https://other.example", source.username))
        assertFalse(canReuseNetworkCredentials(source, source.protocol, source.server, "other"))
        assertFalse(canReuseNetworkCredentials(null, source.protocol, source.server, source.username))
        assertFalse(canReuseNetworkCredentials(source, NetworkLibraryProtocol.WebDav, source.server, source.username))
    }

    @Test
    fun allAvailabilityStatesUseTheirExistingLabels() {
        val copy = networkSourcesCopy(AppLanguage.English)
        assertEquals(copy.available, networkSourceStatus(NetworkAvailability.Available, copy, "unavailable"))
        assertEquals(copy.checking, networkSourceStatus(NetworkAvailability.Checking, copy, "unavailable"))
        assertEquals(copy.signIn, networkSourceStatus(NetworkAvailability.AuthenticationRequired, copy, "unavailable"))
        assertEquals(copy.allowLocalNetwork, networkSourceStatus(NetworkAvailability.LocalNetworkPermissionRequired, copy, "unavailable"))
        for (state in listOf(NetworkAvailability.Offline, NetworkAvailability.Misconfigured, NetworkAvailability.Unavailable)) {
            assertEquals("unavailable", networkSourceStatus(state, copy, "unavailable"))
        }
        assertNull(networkSourceStatus(null, copy, "unavailable"))
    }

    @Test
    fun sourceValidationRequiresNameAddressAndSmbShare() {
        assertFalse(canContinueNetworkSource(" ", "server", "share", NetworkLibraryProtocol.Smb))
        assertFalse(canContinueNetworkSource("name", " ", "share", NetworkLibraryProtocol.Smb))
        assertFalse(canContinueNetworkSource("name", "server", " ", NetworkLibraryProtocol.Smb))
        assertTrue(canContinueNetworkSource("name", "server", "share", NetworkLibraryProtocol.Smb))
        assertTrue(canContinueNetworkSource("name", "server", "", NetworkLibraryProtocol.WebDav))
        assertTrue(canContinueNetworkSource("name", "server", "", NetworkLibraryProtocol.Sftp))
        assertTrue(canContinueNetworkSource("name", "server", "", NetworkLibraryProtocol.OpenSubsonic))
        assertTrue(canContinueNetworkSource("name", "server", "", NetworkLibraryProtocol.Jellyfin))
    }

    @Test
    fun confirmationAndProbeVisibilityFollowSubmissionState() {
        assertTrue(canConfirmNetworkSource(true, true, false, false))
        assertFalse(canConfirmNetworkSource(false, true, false, false))
        assertFalse(canConfirmNetworkSource(true, false, false, false))
        assertFalse(canConfirmNetworkSource(true, true, true, false))
        assertFalse(canConfirmNetworkSource(true, true, false, true))
        val result = NetworkProbeResult(NetworkAvailability.AuthenticationRequired)
        assertNull(visibleNetworkProbeResult(result, false, true, true, true))
        assertNull(visibleNetworkProbeResult(result, true, false, true, true))
        assertNull(visibleNetworkProbeResult(result, true, true, false, true))
        assertEquals(result, visibleNetworkProbeResult(result, true, true, true, true))
        assertEquals(result, visibleNetworkProbeResult(result, true, true, false, false))
    }
}
