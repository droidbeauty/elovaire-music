package elovaire.music.droidbeauty.app.data.library

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceDeletePendingStateTest {
    @Test
    fun failedOrUnavailableLaunchClearsThePreparedOperation() = runBlocking {
        var aborts = 0
        launchPreparedDelete(createRequest = { null as String? }, launch = {}, onAborted = { aborts++ })
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            runBlocking {
                launchPreparedDelete(createRequest = { "request" }, launch = { error("launcher failed") }, onAborted = { aborts++ })
            }
        }
        launchPreparedDelete(createRequest = { "request" }, launch = {}, onAborted = { aborts++ })
        assertEquals(2, aborts)
    }
}
