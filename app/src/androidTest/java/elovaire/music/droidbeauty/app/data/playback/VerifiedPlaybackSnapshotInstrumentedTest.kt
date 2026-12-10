package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadHandle
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaFileStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VerifiedPlaybackSnapshotInstrumentedTest {
    @Test
    fun matchingIndependentReadsProduceOriginalBytesAndSupportRanges() {
        withStore { directory, files ->
            val data = ByteArray(150_000) { (it % 251).toByte() }
            var firstClosed = false
            val first = handle(data) { firstClosed = true }
            val builder = VerifiedPlaybackSnapshotBuilder(files, {}, {
                assertTrue("First transport must close before acquiring the next", firstClosed)
                handle(data)
            })
            val snapshot = builder.build(first, data.size.toLong())
            files.openVerified(snapshot.name, snapshot.sizeBytes, snapshot.sha256, 91_000, 1_000).use {
                assertArrayEquals(data.copyOfRange(91_000, 92_000), it.input.readBytes())
            }
            files.openVerified(snapshot.name, snapshot.sizeBytes, snapshot.sha256, 0, 100).use {
                assertArrayEquals(data.copyOfRange(0, 100), it.input.readBytes())
            }
            assertEquals(1, directory.listFiles()!!.size)
        }
    }

    @Test
    fun sameLengthMutationNeverPublishesAFile() {
        withStore { directory, files ->
            val builder = VerifiedPlaybackSnapshotBuilder(files, {}, { handle(byteArrayOf(1, 2, 8, 4)) })
            assertThrows(IOException::class.java) { builder.build(handle(byteArrayOf(1, 2, 3, 4)), 4) }
            assertTrue(directory.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun shortVerificationAndInvalidatedSourceDiscardTheStage() {
        withStore { directory, files ->
            val short = VerifiedPlaybackSnapshotBuilder(files, {}, { handle(byteArrayOf(1, 2), 4) })
            assertThrows(IOException::class.java) { short.build(handle(byteArrayOf(1, 2, 3, 4)), 4) }
            assertTrue(directory.listFiles().isNullOrEmpty())
            var checks = 0
            val invalidated = VerifiedPlaybackSnapshotBuilder(files, {
                if (++checks > 2) throw IOException("Source changed")
            }, { handle(byteArrayOf(1, 2, 3, 4)) })
            assertThrows(IOException::class.java) { invalidated.build(handle(byteArrayOf(1, 2, 3, 4)), 4) }
            assertTrue(directory.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun overBudgetOrUnknownLengthNeverStartsASecondRead() {
        withStore { directory, files ->
            var opens = 0
            val builder = VerifiedPlaybackSnapshotBuilder(files, {}, { opens++; handle(byteArrayOf(1)) })
            assertThrows(IOException::class.java) { builder.build(handle(byteArrayOf(1, 2)), 1) }
            assertThrows(IOException::class.java) { builder.build(handle(byteArrayOf(1), null), 1) }
            assertEquals(0, opens)
            assertTrue(directory.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun verificationDeadlineDiscardsTheIncompleteStage() {
        withStore { directory, files ->
            val data = ByteArray(150_000)
            var elapsed = 0L
            var secondReads = 0
            val builder = VerifiedPlaybackSnapshotBuilder(
                files = files,
                checkCurrent = {},
                openFull = { secondReads++; handle(data) },
                onNetworkBytes = { elapsed = 60_000L },
                elapsedTimeMs = { elapsed },
            )
            assertThrows(IOException::class.java) { builder.build(handle(data), data.size.toLong()) }
            assertEquals(0, secondReads)
            assertTrue(directory.listFiles().isNullOrEmpty())
        }
    }

    private fun handle(bytes: ByteArray, length: Long? = bytes.size.toLong(), onClose: () -> Unit = {}) =
        NetworkReadHandle(ByteArrayInputStream(bytes), length, closeHandle = onClose)

    private inline fun withStore(block: (File, OfflineMediaFileStore) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "verified-playback-test-${UUID.randomUUID()}")
        try { block(directory, OfflineMediaFileStore(directory)) } finally { directory.deleteRecursively() }
    }
}
