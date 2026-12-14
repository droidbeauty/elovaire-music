package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkPlaybackReadAheadTest {
    @Test
    fun failedRefillDoesNotExposeThePreviousWindowAgain() {
        val source = object : ByteArrayInputStream(byteArrayOf(1, 2)) {
            var failNext = false
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (failNext) throw IOException("Interrupted before delivery")
                return super.read(b, off, minOf(len, 1))
            }
        }
        NetworkPlaybackReadAhead(source, 2).use { input ->
            assertEquals(1, input.read())
            source.failNext = true
            assertThrows(IOException::class.java) { input.read() }
            source.failNext = false
            assertEquals(2, input.read())
            assertEquals(-1, input.read())
        }
    }

    @Test
    fun sequentialReadsPreserveBytesAndReduceRemoteCalls() {
        val data = ByteArray(1024 * 1024) { (it * 31).toByte() }
        var calls = 0
        val source = object : FilterInputStream(ByteArrayInputStream(data)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                calls++
                return super.read(b, off, len)
            }
        }
        val result = ByteArray(data.size)
        NetworkPlaybackReadAhead(source, data.size.toLong()).use { input ->
            var pos = 0
            while (pos < result.size) {
                val count = input.read(result, pos, minOf(4096, result.size - pos))
                assertTrue(count > 0)
                pos += count
            }
            assertEquals(-1, input.read(result, 0, 1))
            assertEquals(0, input.read(result, 0, 0))
        }
        assertArrayEquals(data, result)
        assertTrue("expected fewer than 256 unbuffered calls, got $calls", calls < 16)
    }

    @Test
    fun bufferedBytesAreNotExposedAfterSourceChanges() {
        var current = true
        NetworkPlaybackReadAhead(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3) { current }.use { input ->
            assertEquals(1, input.read())
            current = false
            assertThrows(NetworkRemoteIoException::class.java) { input.read() }
        }
    }

    @Test
    fun shortReadsAndLengthLimitRemainCorrect() {
        val source = object : ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 1))
        }
        NetworkPlaybackReadAhead(source, 3).use { input ->
            assertArrayEquals(byteArrayOf(1, 2, 3), input.readBytes())
            assertEquals(1, source.available())
        }
    }
}
