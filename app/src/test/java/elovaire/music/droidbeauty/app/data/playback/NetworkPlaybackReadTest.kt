package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkPlaybackReadTest {
    @Test
    fun boundedReadDoesNotConsumeBeyondRequestedRange() {
        val input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
        val buffer = ByteArray(8)
        assertEquals(2, readNetworkPlayback(input, buffer, 0, 8, 2))
        assertEquals(-1, readNetworkPlayback(input, buffer, 0, 8, 0))
        assertEquals(2, input.available())
    }

    @Test
    fun rejectsZeroProgressAndDetectsPrematureEnd() {
        val zero = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int = 0
        }
        assertThrows(NetworkRemoteIoException::class.java) { readNetworkPlayback(zero, ByteArray(1), 0, 1, 1) }
        assertThrows(NetworkRemoteIoException::class.java) {
            readNetworkPlayback(ByteArrayInputStream(byteArrayOf()), ByteArray(1), 0, 1, 1)
        }
        assertEquals(0, readNetworkPlayback(zero, ByteArray(1), 0, 0, 0))
    }
}
