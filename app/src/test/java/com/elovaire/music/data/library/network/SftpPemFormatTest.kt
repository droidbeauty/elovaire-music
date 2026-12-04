package elovaire.music.droidbeauty.app.data.library.network

import java.io.StringReader
import java.io.StringWriter
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemReader
import org.bouncycastle.util.io.pem.PemWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SftpPemFormatTest {
    @Test fun recognizesPemTypeWithoutReadingOrDecodingTheBody() {
        fun pem(type: String) = StringWriter().also { output ->
            PemWriter(output).use { it.writeObject(PemObject(type, byteArrayOf(1, 2, 3))) }
        }.toString()
        assertEquals("OPENSSH PRIVATE KEY", sftpPemType(" \n" + pem("OPENSSH PRIVATE KEY")))
        assertEquals("ENCRYPTED PRIVATE KEY", sftpPemType(pem("ENCRYPTED PRIVATE KEY")))
        assertEquals("PRIVATE KEY", sftpPemType(pem("PRIVATE KEY")))
        assertNull(sftpPemType("not a PEM key"))
        val openSshHeader = pem("OPENSSH PRIVATE KEY").substringBefore('\n')
        val encryptedHeader = pem("ENCRYPTED PRIVATE KEY").substringBefore('\n')
        val cases = listOf(
            "  $openSshHeader\ninvalid body", "$openSshHeader trailing text", encryptedHeader,
            "\n$encryptedHeader\r\n", openSshHeader.dropLast(1), "prefix $openSshHeader", "",
        )
        cases.forEach { key ->
            assertEquals(key.trimStart().startsWith(openSshHeader), sftpPemType(key) == "OPENSSH PRIVATE KEY")
            assertEquals(key.trimStart().startsWith(encryptedHeader), sftpPemType(key) == "ENCRYPTED PRIVATE KEY")
        }
    }

    @Test fun formatsPkcs8UsingStandardPemEncoding() {
        val encoded = ByteArray(97) { it.toByte() }
        val pem = sftpPrivateKeyPem(encoded)
        val parsed = PemReader(StringReader(pem)).use { it.readPemObject() }
        assertEquals("PRIVATE KEY", parsed.type)
        assertArrayEquals(encoded, parsed.content)
    }
}
