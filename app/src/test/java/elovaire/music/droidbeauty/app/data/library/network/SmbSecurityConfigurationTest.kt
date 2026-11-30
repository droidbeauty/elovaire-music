package elovaire.music.droidbeauty.app.data.library.network

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class SmbSecurityConfigurationTest {
    @Test
    fun smbRequiresSigningAndKeepsSmb2AndSmb3Compatibility() {
        val config = SmbSecurityConfiguration.config

        assertTrue(config.isSigningEnabled)
        assertTrue(config.isSigningRequired)
        assertTrue(config.isEncryptData)
        assertTrue(SmbSecurityConfiguration.dialects.any { it.name.startsWith("SMB_2_") })
        assertTrue(SmbSecurityConfiguration.dialects.any { it.name.startsWith("SMB_3_") })
    }

    @Test
    fun smbRejectsAnonymousAndGuestAuthentication() {
        assertFalse(hasSmbAuthenticationCredentials("", ""))
        assertTrue(hasSmbAuthenticationCredentials("library", ""))
        assertTrue(isAcceptedSmbSession(isAnonymous = false, isGuest = false))
        assertFalse(isAcceptedSmbSession(isAnonymous = true, isGuest = false))
        assertFalse(isAcceptedSmbSession(isAnonymous = false, isGuest = true))
    }
}
