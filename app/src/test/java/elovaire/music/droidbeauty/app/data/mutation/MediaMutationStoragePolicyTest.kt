package elovaire.music.droidbeauty.app.data.mutation

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMutationStoragePolicyTest {
    @Test
    fun stagingRejectsTruncationGrowthAndUnknownLengthOverflow() {
        val bytes = byteArrayOf(1, 2, 3)
        for (size in listOf(2L, 4L)) {
            assertThrows(IllegalStateException::class.java) {
                copyMutationSource(bytes.inputStream(), ByteArrayOutputStream(), size, 10L)
            }
        }
        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            copyMutationSource(bytes.inputStream(), output, null, 2L)
        }
        assertEquals(0, output.size())
    }

    @Test
    fun stagingMakesProgressWhenBulkReadsReturnZero() {
        val bytes = byteArrayOf(0, 1, 2)
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        }
        val output = ByteArrayOutputStream()
        copyMutationSource(input, output, 3L, 3L)
        assertArrayEquals(bytes, output.toByteArray())
    }

    @Test
    fun requiredSpaceUsesAvailableStorageAndSaturatesSafely() {
        assertTrue(hasSufficientMutationStorage(3_000L, 1_000L))
        assertFalse(hasSufficientMutationStorage(2_999L, 1_000L))
        assertTrue(requiredMutationStagingBytes(Long.MAX_VALUE) > 0L)
        assertTrue(requiredMutationStagingBytes(Long.MAX_VALUE) >= Long.MAX_VALUE - 2L)
    }

    @Test
    fun unknownOrEmptySourceDoesNotInventAStagingRequirement() {
        assertTrue(hasSufficientMutationStorage(0L, 0L))
        assertTrue(hasSufficientMutationStorage(0L, -1L))
    }

    @Test
    fun temporaryFileExtensionCannotAddPathComponentsOrGrowWithoutBound() {
        assertEquals("mp3", mediaMutationTemporaryExtension("track.mp3"))
        assertEquals("tmp", mediaMutationTemporaryExtension("track"))
        assertEquals("mp3", mediaMutationTemporaryExtension("track/../../file.mp3"))
        assertEquals(16, mediaMutationTemporaryExtension("track.${"a".repeat(40)}").length)
    }
}
