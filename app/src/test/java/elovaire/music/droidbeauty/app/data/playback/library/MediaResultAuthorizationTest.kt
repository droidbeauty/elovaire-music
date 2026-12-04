package elovaire.music.droidbeauty.app.data.playback.library

import com.google.common.util.concurrent.SettableFuture
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaResultAuthorizationTest {
    @Test fun resultIsDeliveredWhileAuthorizationRemainsCurrent() {
        var generation: Long? = 1
        val source = SettableFuture.create<String>()
        val result = guardMediaResult(source, 1, { generation }, { "denied" })
        source.set("library item")
        assertEquals("library item", result.get())
    }

    @Test fun inFlightResultIsDeniedAfterRevocationAndRecovery() {
        var generation: Long? = 1
        val source = SettableFuture.create<String>()
        val result = guardMediaResult(source, 1, { generation }, { "denied" })
        generation = null
        generation = 2
        source.set("library item")
        assertEquals("denied", result.get())
    }
}
