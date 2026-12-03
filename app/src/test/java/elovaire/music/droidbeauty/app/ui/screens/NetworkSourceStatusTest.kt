package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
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
