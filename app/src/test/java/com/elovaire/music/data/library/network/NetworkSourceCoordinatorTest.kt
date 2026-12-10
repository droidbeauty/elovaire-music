package elovaire.music.droidbeauty.app.data.library.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkSourceCoordinatorTest {
    @Test
    fun blankPasswordRetainsStoredCredentialsWithoutDiscardingExplicitChanges() {
        val previous = NetworkCredentials("old-user", "stored", "old-domain")
        assertEquals(previous, retainedNetworkCredentials(NetworkCredentials("", ""), previous))
        assertEquals(previous.copy(username = "new-user", domain = ""),
            retainedNetworkCredentials(NetworkCredentials("new-user", "", ""), previous))
        val replacement = NetworkCredentials("new-user", "new-password", null)
        assertEquals(replacement, retainedNetworkCredentials(replacement, previous))
        assertEquals(NetworkCredentials("new-user", ""),
            retainedNetworkCredentials(NetworkCredentials("new-user", ""), null))
        val privateKey = NetworkCredentials("user", "", privateKey = "private-key", privateKeyPassphrase = "passphrase")
        val apiKey = NetworkCredentials("user", "", apiKey = "api-key")
        assertEquals(privateKey, retainedNetworkCredentials(NetworkCredentials("user", ""), privateKey))
        assertEquals(apiKey, retainedNetworkCredentials(NetworkCredentials("user", ""), apiKey))
    }

    @Test
    fun structuredSourceCredentialsCannotBeReusedAcrossServersOrAccounts() {
        for (protocol in listOf(NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin)) {
            val previousSource = source("source", "key").copy(protocol = protocol)
            val previous = NetworkCredentials("user", "secret")
            val blank = NetworkCredentials("user", "")
            requireSafeCredentialReuse(previousSource, previousSource.copy(name = "Renamed"), blank, previous)
            for (changed in listOf(previousSource.copy(server = "other"),
                previousSource.copy(protocol = NetworkLibraryProtocol.Smb))) {
                org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                    requireSafeCredentialReuse(previousSource, changed, blank, previous)
                }
                requireSafeCredentialReuse(previousSource, changed, NetworkCredentials("user", "new-secret"), previous)
            }
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                requireSafeCredentialReuse(previousSource, previousSource.copy(username = "other"),
                    NetworkCredentials("other", ""), previous)
            }
        }
    }

    @Test
    fun staleRemovalDoesNotDeleteCredentialsOwnedByAnotherSource() {
        val other = source(id = "other", credentialKey = "reused-key")
        assertEquals(listOf("old-key"), unreferencedCredentialKeys(listOf(other), listOf("reused-key", "old-key", "old-key")))
        assertEquals(listOf("reused-key"), unreferencedCredentialKeys(emptyList(), listOf("reused-key")))
    }

    @Test
    fun credentialKeyConflictIsDetectedBeforeCredentialWrite() {
        val existing = source(id = "existing", credentialKey = "shared-key")
        val candidate = source(id = "new", credentialKey = "shared-key")

        assertTrue(hasCredentialKeyConflict(listOf(existing), candidate))
        assertFalse(hasCredentialKeyConflict(listOf(existing), existing.copy(name = "Renamed")))
        assertFalse(hasCredentialKeyConflict(listOf(existing), source(id = "new", credentialKey = "new-key")))
    }

    @Test
    fun changingStoredCredentialsRotatesTheKeyForCrashSafeRollback() {
        val existing = source(id = "existing", credentialKey = "old-key")
        val oldCredentials = NetworkCredentials("user", "old-password")
        val newCredentials = NetworkCredentials("user", "new-password")

        assertTrue(shouldRotateCredentialKey(existing, "old-key", oldCredentials, newCredentials))
        assertFalse(shouldRotateCredentialKey(existing, "old-key", oldCredentials, oldCredentials))
        assertFalse(shouldRotateCredentialKey(null, "new-key", null, newCredentials))
    }

    private fun source(id: String, credentialKey: String) = NetworkLibrarySource(
        id = id,
        name = id,
        protocol = NetworkLibraryProtocol.Smb,
        server = "server",
        shareOrPath = "share",
        username = "user",
        credentialKey = credentialKey,
    )
}
