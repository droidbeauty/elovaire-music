package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkGenerationGuardInputStreamTest {
    @Test
    fun refusesBytesWhenGenerationChangesDuringRead() {
        var current = true
        val source = object : ByteArrayInputStream(byteArrayOf(1, 2)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val result = super.read(b, off, len)
                current = false
                return result
            }
        }
        NetworkGenerationGuardInputStream(source) { current }.use { input ->
            val failure = assertThrows(NetworkRemoteIoException::class.java) { input.read(ByteArray(2)) }
            assertEquals(RemoteIoFailureKind.SourceRemoved, failure.kind)
        }
    }

    @Test
    fun preservesMarkAndResetWhileGenerationIsCurrent() {
        NetworkGenerationGuardInputStream(ByteArrayInputStream(byteArrayOf(1, 2))) { true }.use { input ->
            input.mark(2)
            assertEquals(1, input.read())
            input.reset()
            assertEquals(1, input.read())
            assertEquals(1L, input.skip(1))
        }
    }
}
