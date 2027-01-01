package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.core.AppClock
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalAudioIntentHandlerTest {
    @Test
    fun copyingStopsBeforeExceedingReportedSizeOrFreeSpace() = kotlinx.coroutines.runBlocking {
        val bytes = ByteArray(65536)
        for (size in listOf(32768L, null)) {
            val output = java.io.ByteArrayOutputStream()
            try {
                ExternalAudioPrivateCopy.copyAudioStream(bytes.inputStream(), output, size) {
                    if (size != null) Long.MAX_VALUE else 4L * 1024 * 1024 + 32768 - output.size()
                }
                org.junit.Assert.fail("Expected copy to stop")
            } catch (_: java.io.IOException) {
                assertEquals(32768, output.size())
            }
        }
    }

    @Test
    fun pruningEvictsOldestCompletedCopiesAndPreservesCurrentAndTemporaryFiles() {
        val directory = Files.createTempDirectory("audio-pruning").toFile()
        try {
            val now = 100_000L
            fun staged(name: String, age: Long) = File(directory, name).apply {
                writeBytes(ByteArray(5))
                setLastModified(now - age)
            }
            val keep = staged("keep.mp3", 40_000L)
            val fresh = staged("fresh.mp3", 10_000L)
            val old = staged("old.mp3", 20_000L)
            val temporary = staged("pending.tmp", 30_000L)
            ExternalAudioPrivateCopy.prune(directory, keep, object : AppClock {
                override fun wallTimeMs() = now
                override fun elapsedTimeMs() = 0L
            }, maxCacheBytes = 10L)
            assertFalse(old.exists())
            assertTrue(keep.exists() && fresh.exists() && temporary.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cachePruningDoesNotCountFilesAlreadyDeletedByAgePass() {
        val directory = Files.createTempDirectory("elovaire-audio-cache").toFile()
        try {
            val expired = File(directory, "expired.mp3").apply { writeBytes(ByteArray(10)) }
            val fresh = File(directory, "fresh.mp3").apply { writeBytes(ByteArray(2)) }
            val nowMs = 30L * 24L * 60L * 60L * 1_000L
            expired.setLastModified(nowMs - 8L * 24L * 60L * 60L * 1_000L)
            fresh.setLastModified(nowMs - 1L * 24L * 60L * 60L * 1_000L)

            ExternalAudioPrivateCopy.prune(
                directory = directory,
                keep = File(directory, "keep.mp3"),
                clock = object : AppClock {
                    override fun wallTimeMs(): Long = nowMs
                    override fun elapsedTimeMs(): Long = 0L
                },
                maxCacheBytes = 10L,
            )

            assertFalse(expired.exists())
            assertTrue(fresh.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun externalInputPolicyAcceptsOnlyBoundedAudioInputs() {
        assertTrue(ExternalAudioMetadataPolicy.acceptsUri("content", 120))
        assertTrue(ExternalAudioMetadataPolicy.acceptsUri("file", 120))
        assertFalse(ExternalAudioMetadataPolicy.acceptsUri("https", 120))
        assertFalse(ExternalAudioMetadataPolicy.acceptsUri("content", 4_097))
        assertTrue(ExternalAudioMetadataPolicy.acceptsDeclaredMimeType("audio/flac"))
        assertTrue(ExternalAudioMetadataPolicy.acceptsDeclaredMimeType("audio/vendor-specific"))
        assertTrue(ExternalAudioMetadataPolicy.acceptsDeclaredMimeType("application/octet-stream"))
        assertFalse(ExternalAudioMetadataPolicy.acceptsDeclaredMimeType("text/plain"))
    }

    @Test
    fun fileAudioMustResolveInsideSharedStorageAndOutsideAppPrivateRoots() {
        val root = Files.createTempDirectory("elovaire-shared-audio").toFile()
        val private = Files.createTempDirectory("elovaire-private-audio").toFile()
        try {
            val publicAudio = File(root, "Music/song.mp3").apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(1))
            }
            val privateAudio = File(private, "song.mp3").apply { writeBytes(byteArrayOf(1)) }
            val nestedPrivateAudio = File(root, "Android/data/app/files/song.mp3").apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(1))
            }
            val obbPrivateAudio = File(root, "Android/obb/app/song.mp3").apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(1))
            }
            val escapedLink = File(root, "Music/linked-song.mp3")
            Files.createSymbolicLink(escapedLink.toPath(), privateAudio.toPath())

            assertTrue(isAllowedExternalAudioPath(publicAudio, listOf(root)))
            assertFalse(isAllowedExternalAudioPath(privateAudio, listOf(root)))
            assertFalse(isAllowedExternalAudioPath(nestedPrivateAudio, listOf(root), listOf(File(root, "Android/data/app"))))
            assertFalse(isAllowedExternalAudioPath(obbPrivateAudio, listOf(root), listOf(File(root, "Android/obb/app"))))
            assertFalse(isAllowedExternalAudioPath(escapedLink, listOf(root)))
        } finally {
            root.deleteRecursively()
            private.deleteRecursively()
        }
    }

    @Test
    fun externalAppMediaDirectoryIsDerivedOnlyFromTheExpectedAppFilesPath() {
        val root = File("/storage/emulated/0")

        assertEquals(
            File(root, "Android/media/com.example.music"),
            externalAppMediaDirectory(File(root, "Android/data/com.example.music/files"), "com.example.music"),
        )
        assertNull(externalAppMediaDirectory(File(root, "Android/data/other/files"), "com.example.music"))
    }

    @Test
    fun stableExternalId_isDeterministicAndStaysWithinItsReservedRange() {
        val base = -8_000_000_000_000L
        val first = stableExternalId("content://provider/audio/one", base)

        assertEquals(first, stableExternalId("content://provider/audio/one", base))
        assertTrue(first in base until (base + 1_000_000_000_000L))
    }

    @Test
    fun stableExternalId_usesDifferentValuesForDifferentUris() {
        val base = -8_000_000_000_000L

        assertNotEquals(
            stableExternalId("content://provider/audio/one", base),
            stableExternalId("content://provider/audio/two", base),
        )
    }
}
