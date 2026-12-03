package elovaire.music.droidbeauty.app.core.security

import org.junit.Assert.assertEquals
import org.junit.Test

class SigningIdentityPolicyTest {
    private val officialCertificate: ByteArray = requireNotNull(
        javaClass.getResourceAsStream("/security/official-certificate.der"),
    ).use { it.readBytes() }
    private val officialDigest = "81c10f8f0c040d623fd62aaf35a1d9f9ab509901d1e9796766168201623b669a"
    private fun evaluate(certificates: List<ByteArray>?, verifiedLineage: Boolean = false) =
        SigningIdentityPolicy.evaluateAgainst(certificates, verifiedLineage, officialDigest)

    @Test
    fun officialCertificateIsAuthorized() {
        assertEquals(SigningIdentityPolicy.Result.Authorized, evaluate(listOf(officialCertificate)))
    }

    @Test
    fun unexpectedAndMultipleSignersAreRejected() {
        val otherCertificate = officialCertificate.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        assertEquals(SigningIdentityPolicy.Result.Unauthorized, evaluate(listOf(otherCertificate)))
        assertEquals(SigningIdentityPolicy.Result.Unauthorized, evaluate(listOf(officialCertificate, otherCertificate)))
    }

    @Test
    fun platformVerifiedRotationCanContinueFromOfficialCertificate() {
        val laterCertificate = officialCertificate.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        assertEquals(
            SigningIdentityPolicy.Result.Authorized,
            evaluate(listOf(officialCertificate, laterCertificate), verifiedLineage = true),
        )
        assertEquals(
            SigningIdentityPolicy.Result.Unauthorized,
            evaluate(listOf(laterCertificate), verifiedLineage = true),
        )
    }

    @Test
    fun unavailableOrMalformedSigningDataIsInconclusive() {
        assertEquals(SigningIdentityPolicy.Result.Inconclusive, evaluate(null))
        assertEquals(SigningIdentityPolicy.Result.Inconclusive, evaluate(emptyList()))
        assertEquals(SigningIdentityPolicy.Result.Inconclusive, evaluate(listOf(byteArrayOf())))
        assertEquals(SigningIdentityPolicy.Result.Inconclusive, evaluate(listOf(byteArrayOf(1, 2, 3))))
        assertEquals(SigningIdentityPolicy.Result.Inconclusive, evaluate(listOf(officialCertificate + byteArrayOf(1))))
        assertEquals(
            SigningIdentityPolicy.Result.Inconclusive,
            SigningIdentityPolicy.evaluateAgainst(listOf(officialCertificate), false, ""),
        )
    }
}
