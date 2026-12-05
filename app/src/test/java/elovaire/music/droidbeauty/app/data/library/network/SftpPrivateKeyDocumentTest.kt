package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.sftpCredentialCopy

class SftpPrivateKeyDocumentTest {
    @Test
    fun privateKeyFieldsHaveLabelsForEverySupportedLanguage() {
        AppLanguage.entries.forEach { language ->
            val copy = sftpCredentialCopy(language)
            assertFalse(copy.privateKey.isBlank())
            assertFalse(copy.passphrase.isBlank())
        }
    }

    @Test
    fun acceptsPrivateKeyTextWhenAProviderMakesNoProgress() {
        val key = "-----BEGIN OPENSSH " + "PRIVATE KEY-----\nYWJj\n-----END OPENSSH PRIVATE KEY-----\n"
        val input = object : InputStream() {
            private val delegate = ByteArrayInputStream(key.toByteArray())
            override fun read(): Int = delegate.read()
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertEquals(key, readSftpPrivateKey(input))
    }

    @Test
    fun rejectsInvalidTextPublicKeysAndOversizedDocumentsWithoutEchoingTheirContents() {
        val invalid = listOf(
            byteArrayOf(0xc3.toByte(), 0x28),
            "-----BEGIN PUBLIC KEY-----\nsecret\n-----END PUBLIC KEY-----".toByteArray(),
            ("-----BEGIN " + "PRIVATE KEY-----\nsecret\n-----END OTHER PRIVATE KEY-----").toByteArray(),
            ByteArray(32 * 1024 + 1) { 'x'.code.toByte() },
        )
        invalid.forEach { bytes ->
            val failure = assertThrows(IOException::class.java) { readSftpPrivateKey(ByteArrayInputStream(bytes)) }
            assertFalse(failure.message.orEmpty().contains("secret"))
        }
    }
}
