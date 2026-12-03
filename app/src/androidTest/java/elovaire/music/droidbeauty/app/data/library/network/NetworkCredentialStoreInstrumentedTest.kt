package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkCredentialStoreInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val sourceId = "instrumented-source"
    private val key = "instrumented-credential-test-${UUID.randomUUID()}"
    private val store = NetworkCredentialStore(context)

    @After
    fun tearDown() {
        store.remove(key)
    }

    @Test
    fun keystoreRoundTripReturnsDurableCredentials() {
        val expected = NetworkCredentials(
            username = "user",
            password = "password",
            domain = "domain",
        )

        store.put(sourceId, key, expected)

        assertEquals(NetworkCredentialReadResult.Available(expected), store.read(sourceId, key))
        assertTrue(store.read("different-source", key) is NetworkCredentialReadResult.Corrupt)
    }

    @Test
    fun privateKeyAndPassphraseRemainInTheEncryptedEnvelope() {
        val expected = NetworkCredentials("user", "", privateKey = "synthetic-private-key", privateKeyPassphrase = "synthetic-passphrase")
        store.put(sourceId, key, expected)
        assertEquals(expected, (store.read(sourceId, key) as NetworkCredentialReadResult.Available).credentials)
        val raw = context.getSharedPreferences("network_credentials_v1", android.content.Context.MODE_PRIVATE).getString(key, "").orEmpty()
        assertTrue(!raw.contains("synthetic-private-key") && !raw.contains("synthetic-passphrase"))
        assertEquals("NetworkCredentials(<redacted>)", expected.toString())
    }

    @Test
    fun malformedStoredValueIsTypedAsCorrupt() {
        context.getSharedPreferences("network_credentials_v1", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(key, "not-base64")
            .commit()

        val result = store.read(sourceId, key)

        assertTrue(result is NetworkCredentialReadResult.Corrupt)
        assertEquals(NetworkCredentialCorruption.InvalidBase64, (result as NetworkCredentialReadResult.Corrupt).reason)
    }

    @Test
    fun removeAndReinsertAdvanceCredentialGeneration() {
        val initial = store.generation(key)
        store.put(sourceId, key, NetworkCredentials("user", "first"))
        val stored = store.generation(key)

        store.remove(key)
        val removed = store.generation(key)
        store.put(sourceId, key, NetworkCredentials("user", "second"))
        val restored = store.generation(key)

        assertNotEquals(initial, stored)
        assertNotEquals(stored, removed)
        assertNotEquals(removed, restored)
    }

    @Test
    fun versionTwoAadMigrationIsOneWayAndVersionThreeNeverFallsBackToKeyOnlyBinding() {
        val expected = NetworkCredentials("user", "synthetic-password", "domain")
        store.put(sourceId, key, expected)
        writeEncryptedVersion(version = 2, sourceBoundAad = false, includeSourceId = false)

        val legacy = store.read(sourceId, key) as NetworkCredentialReadResult.Available
        assertEquals(expected, legacy.credentials)
        assertTrue(legacy.needsMigration)
        assertTrue(store.migrateIfNeeded(sourceId, key, legacy))
        assertEquals(expected, (store.read(sourceId, key) as NetworkCredentialReadResult.Available).credentials)
        assertTrue(store.read("another-source", key) is NetworkCredentialReadResult.Corrupt)

        writeEncryptedVersion(version = 3, sourceBoundAad = false, includeSourceId = false)
        val current = store.read(sourceId, key) as NetworkCredentialReadResult.Corrupt
        assertEquals(NetworkCredentialCorruption.AuthenticationFailed, current.reason)
    }

    private fun writeEncryptedVersion(version: Int, sourceBoundAad: Boolean, includeSourceId: Boolean) {
        val secretKey = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey("elovaire-network-credentials-v1", null) as SecretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        cipher.updateAAD(
            if (sourceBoundAad) "$sourceId\u0000$key".toByteArray(Charsets.UTF_8)
            else key.toByteArray(Charsets.UTF_8),
        )
        val json = JSONObject()
            .put("username", "user")
            .put("password", "synthetic-password")
            .put("domain", "domain")
        if (includeSourceId) json.put("sourceId", sourceId)
        val ciphertext = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val bytes = ByteBuffer.allocate(4 + 2 + cipher.iv.size + ciphertext.size)
            .putInt(0x454C5652)
            .put(version.toByte())
            .put(cipher.iv.size.toByte())
            .put(cipher.iv)
            .put(ciphertext)
            .array()
        val saved = context.getSharedPreferences("network_credentials_v1", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(key, Base64.encodeToString(bytes, Base64.NO_WRAP))
            .commit()
        assertTrue(saved)
    }
}
