package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineMediaFileStoreInstrumentedTest {
    @Test
    fun storesShareStageOwnershipAndRefuseUnexpectedTargets() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        val other = OfflineMediaFileStore(directory.resolve("."))
        try {
            val stage = store.createStage()
            store.append(stage, 0, 3, byteArrayOf(1, 2, 3).inputStream()) {
                assertThrows(IOException::class.java) { other.discardStage(stage) }
            }
            assertEquals(3L, other.stageSize(stage))
            val invalid = "${UUID.randomUUID()}.partial"
            assertTrue(directory.resolve(invalid).mkdir())
            assertThrows(IOException::class.java) { other.discardStage(invalid) }
            assertTrue(directory.resolve(invalid).isDirectory)
            assertThrows(IllegalArgumentException::class.java) { other.stageSize("0-0-0-0-0.partial") }
            assertThrows(IllegalArgumentException::class.java) { other.stageSize("x".repeat(36) + ".partial") }
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun verificationStopsAtRecordedLengthAndPreservesTransientErrors() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val stage = store.createStage()
            store.append(stage, 0, 4, byteArrayOf(1, 2, 3, 4).inputStream())
            val stored = store.commit(stage, 4)
            val failure = IOException("storage unavailable")
            assertSame(failure, assertThrows(IOException::class.java) {
                store.verify(stored.name, 4, stored.sha256) { throw failure }
            })
            var checks = 0
            assertFalse(store.verify(stored.name, 4, stored.sha256) {
                if (++checks == 1) directory.resolve(stored.name).appendBytes(ByteArray(200_000))
                check(checks <= 2)
            })
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun skippingCannotEscapeTheVerifiedWindowOrIgnoreRevocation() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val stage = store.createStage()
            store.append(stage, 0, 5, byteArrayOf(1, 2, 3, 4, 5).inputStream())
            val stored = store.commit(stage, 5)
            var current = true
            store.openVerified(stored.name, 5, stored.sha256, 1, 3, checkCurrent = {
                if (!current) throw networkSourceChangedFailure()
            }).use { handle ->
                assertEquals(0L, handle.input.skip(-1))
                assertEquals(1L, handle.input.skip(1))
                assertEquals(3, handle.input.read())
                current = false
                assertThrows(NetworkRemoteIoException::class.java) { handle.input.skip(1) }
                current = true
                assertEquals(1L, handle.input.skip(Long.MAX_VALUE))
                assertEquals(-1, handle.input.read())
            }
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun sourceFailurePreservesItsIdentityAndPartialBytesForResume() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val stage = store.createStage()
            val failure = IOException("interrupted source")
            val input = object : InputStream() {
                private var first = true
                override fun read(): Int = error("Bulk reads expected")
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (!first) throw failure
                    first = false
                    byteArrayOf(1, 2, 3).copyInto(buffer, offset)
                    return 3
                }
            }
            val caught = assertThrows(IOException::class.java) { store.append(stage, 0, 6, input) }
            assertSame(failure, caught)
            assertEquals(3L, store.stageSize(stage))
            store.append(stage, 3, 6, ByteArrayInputStream(byteArrayOf(4, 5, 6)))
            val complete = store.commit(stage, 6)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), File(directory, complete.name).readBytes())
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun cancelledVerificationPropagatesAndDoesNotPreventAValidRead() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val bytes = byteArrayOf(1, 2, 3, 4)
            val stage = store.createStage()
            store.append(stage, 0, bytes.size.toLong(), ByteArrayInputStream(bytes))
            val stored = store.commit(stage, bytes.size.toLong())
            val cancellation = CancellationException("cancel verification")
            val caught = assertThrows(CancellationException::class.java) {
                store.openVerified(stored.name, stored.sizeBytes, stored.sha256, 0, -1, checkCancelled = { throw cancellation })
            }
            assertSame(cancellation, caught)
            store.openVerified(stored.name, stored.sizeBytes, stored.sha256, 0, -1).use { handle ->
                assertArrayEquals(bytes, handle.input.readBytes())
            }
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun incompleteTransferCanResumeAndCommitWithoutReplacingPreviousSnapshot() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val original = "old original".toByteArray()
            val oldStage = store.createStage()
            store.append(oldStage, 0, original.size.toLong(), ByteArrayInputStream(original))
            val old = store.commit(oldStage, original.size.toLong())

            val replacement = "new complete original".toByteArray()
            val stage = store.createStage()
            assertThrows(IOException::class.java) {
                store.append(stage, 0, replacement.size.toLong(), ByteArrayInputStream(replacement.copyOfRange(0, 5)))
            }
            assertEquals(5L, store.stageSize(stage))
            assertThrows(IOException::class.java) { store.commit(stage, replacement.size.toLong()) }
            assertTrue(store.verify(old.name, old.sizeBytes, old.sha256))
            assertThrows(IOException::class.java) {
                store.append(stage, 4, replacement.size.toLong(), ByteArrayInputStream(replacement))
            }
            store.append(stage, 5, replacement.size.toLong(), ByteArrayInputStream(replacement.copyOfRange(5, replacement.size)))
            val complete = store.commit(stage, replacement.size.toLong())
            assertFalse(File(directory, stage).exists())
            assertArrayEquals(replacement, File(directory, complete.name).readBytes())
            assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(replacement), complete.sha256)
            assertTrue(store.verify(complete.name, complete.sizeBytes, complete.sha256))
            assertTrue(store.verify(old.name, old.sizeBytes, old.sha256))
            File(directory, complete.name).writeBytes(byteArrayOf(1))
            assertFalse(store.verify(complete.name, complete.sizeBytes, complete.sha256))
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun cancellationKeepsOnlyStagingDataAndRejectsUnsafeNames() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val stage = store.createStage()
            var checks = 0
            assertThrows(CancellationException::class.java) {
                store.append(stage, 0, 100_000, ByteArrayInputStream(ByteArray(100_000))) {
                    if (++checks > 2) throw CancellationException("cancelled")
                }
            }
            assertTrue(store.stageSize(stage) in 1 until 100_000)
            assertFalse(File(directory, stage.removeSuffix(".partial") + ".media").exists())
            assertThrows(IllegalArgumentException::class.java) { store.stageSize("../outside.partial") }
            val outside = File(directory.parentFile, "offline-outside-${UUID.randomUUID()}")
            outside.writeText("outside")
            try {
                val linkName = "${UUID.randomUUID()}.partial"
                Files.createSymbolicLink(File(directory, linkName).toPath(), outside.toPath())
                assertThrows(IOException::class.java) { store.stageSize(linkName) }
                assertEquals("outside", outside.readText())
            } finally { outside.delete() }
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun recoveryDiscardsBytesBeyondTheLastDurableCheckpoint() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val bytes = "123456".toByteArray()
            val stage = store.createStage()
            store.append(stage, 0, bytes.size.toLong(), ByteArrayInputStream(bytes))
            store.truncateStage(stage, 4)
            assertEquals(4L, store.stageSize(stage))
            assertThrows(IOException::class.java) { store.truncateStage(stage, 5) }
            store.append(stage, 4, bytes.size.toLong(), ByteArrayInputStream(bytes.copyOfRange(4, bytes.size)))
            val complete = store.commit(stage, bytes.size.toLong())
            assertArrayEquals(bytes, File(directory, complete.name).readBytes())
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun verifiedSeekKeepsItsDescriptorAndRejectsSameSizeCorruptionOnReopen() {
        val directory = testDirectory()
        val store = OfflineMediaFileStore(directory)
        try {
            val original = ByteArray(150_000) { (it * 17).toByte() }
            val size = original.size.toLong()
            val stage = store.createStage()
            store.append(stage, 0, size, original.inputStream())
            val media = store.commit(stage, size)
            val file = directory.resolve(media.name)
            val time = Files.getLastModifiedTime(file.toPath())
            val other = directory.resolve("fixture-replacement")
            val changed = original.copyOf().apply { this[70_000] = 1 }
            other.writeBytes(changed)
            Files.setLastModifiedTime(other.toPath(), time)
            fun seek() = store.openVerified(media.name, size, media.sha256, 69_000, 2_000)
            checkNotNull(store.readLease(media.name)).use {
                assertTrue(store.deleteLease(media.name) == null)
                seek().use { handle ->
                    Files.move(other.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    assertArrayEquals(original.copyOfRange(69_000, 71_000), handle.input.readBytes())
                }
                assertThrows(IOException::class.java) { seek().close() }
                file.writeBytes(original)
                Files.setLastModifiedTime(file.toPath(), time)
                seek().use { assertEquals(2_000, it.input.readBytes().size) }
                file.writeBytes(changed)
                Files.setLastModifiedTime(file.toPath(), time)
                assertThrows(IOException::class.java) { seek().close() }
            }
            checkNotNull(store.deleteLease(media.name)).use { store.discardMedia(media.name) }
            assertFalse(file.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun testDirectory(): File =
        ApplicationProvider.getApplicationContext<Context>().filesDir.resolve("offline-store-test-${UUID.randomUUID()}")
}
