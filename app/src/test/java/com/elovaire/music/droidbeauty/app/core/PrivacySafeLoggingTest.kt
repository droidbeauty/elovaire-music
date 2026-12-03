package elovaire.music.droidbeauty.app.core

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PrivacySafeLoggingTest {
    @Test
    fun failureMessageOmitsSensitiveExceptionTextAndNestedCauses() {
        val cause = IOException("/storage/emulated/0/Music/private-track.flac")
        val failure = IllegalStateException("nas.example:445 username=dave", cause)

        val message = safePrivacyFailureMessage("Network operation failed", failure)

        assertEquals("Network operation failed (error_type=IllegalStateException)", message)
        assertFalse(message.contains("nas.example"))
        assertFalse(message.contains("username"))
        assertFalse(message.contains("private-track"))
    }

    @Test
    fun emptyOrNonIdentifierExceptionNameUsesGenericType() {
        val failure = object : RuntimeException("private message") {}

        assertEquals("Operation failed (error_type=Exception)", safePrivacyFailureMessage("Operation failed", failure))
    }
}
