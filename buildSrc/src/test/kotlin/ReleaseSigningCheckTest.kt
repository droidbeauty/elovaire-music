import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseSigningCheckTest {
    private val authorized = "a".repeat(64)
    private val other = "b".repeat(64)

    @Test
    fun acceptsOneSignerAcrossMultipleVerifiedSchemes() {
        val report = "Number of signers: 1\nV2 Signer: certificate SHA-256 digest: $authorized\n" +
            "V3 Signer: certificate SHA-256 digest: $authorized\n"
        assertTrue(releaseSignerMatches(report, authorized))
    }

    @Test
    fun rejectsMissingUnexpectedAndMultipleSigners() {
        assertFalse(releaseSignerMatches("", authorized))
        assertFalse(releaseSignerMatches("Number of signers: 1\nV2 Signer: certificate SHA-256 digest: $other\n", authorized))
        assertFalse(releaseSignerMatches("Number of signers: 2\nV2 Signer: certificate SHA-256 digest: $authorized\n", authorized))
    }
}
