package elovaire.music.droidbeauty.app.core.security

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import elovaire.music.droidbeauty.app.BuildConfig

/** Compares the complete current signer set against an independently provisioned policy. */
internal object SigningIdentityPolicy {
    internal enum class Result { Authorized, Unauthorized, Inconclusive }

    fun evaluate(encodedCertificates: List<ByteArray>?, verifiedLineage: Boolean = false): Result =
        evaluateAgainst(encodedCertificates, verifiedLineage, BuildConfig.INTEGRITY_CERT_SHA256)

    internal fun evaluateAgainst(
        encodedCertificates: List<ByteArray>?,
        verifiedLineage: Boolean,
        trustedCertificate: String,
    ): Result {
        if (!trustedCertificate.matches(Regex("[0-9a-f]{64}"))) return Result.Inconclusive
        if (encodedCertificates.isNullOrEmpty() || encodedCertificates.any { it.isEmpty() }) {
            return Result.Inconclusive
        }
        try {
            val factory = CertificateFactory.getInstance("X.509")
            for (encoded in encodedCertificates) {
                val input = encoded.inputStream()
                factory.generateCertificate(input)
                if (input.available() != 0) return Result.Inconclusive
            }
        } catch (_: CertificateException) {
            return Result.Inconclusive
        }
        val actual = encodedCertificates.map { certificate ->
            MessageDigest.getInstance("SHA-256").digest(certificate)
                .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        }
        return if ((verifiedLineage && trustedCertificate in actual) ||
            (!verifiedLineage && actual.size == 1 && actual.single() == trustedCertificate)
        ) {
            Result.Authorized
        } else {
            Result.Unauthorized
        }
    }
}
