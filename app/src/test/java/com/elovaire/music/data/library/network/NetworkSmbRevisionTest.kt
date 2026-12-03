package elovaire.music.droidbeauty.app.data.library.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkSmbRevisionTest {
    @Test
    fun requiresStableIdentityAndAllChangeEvidence() {
        val valid = safeSmbRevision(1, 2, 3, 4, 5, false, false)
        assertEquals(NetworkSmbRevision(1, 2, 3, 4, 5), valid)
        assertNull(safeSmbRevision(0, 2, 3, 4, 5, false, false))
        assertNull(safeSmbRevision(1, 0, 3, 4, 5, false, false))
        assertNull(safeSmbRevision(1, 2, 0, 4, 5, false, false))
        assertNull(safeSmbRevision(1, 2, 3, 0, 5, false, false))
        assertNull(safeSmbRevision(1, 2, 3, 4, -1, false, false))
        assertNull(safeSmbRevision(1, 2, 3, 4, 5, true, false))
        assertNull(safeSmbRevision(1, 2, 3, 4, 5, false, true))
        assertNotEquals(valid, safeSmbRevision(1, 2, 3, 6, 5, false, false))
        assertNotEquals(valid, safeSmbRevision(7, 2, 3, 4, 5, false, false))
    }
}
