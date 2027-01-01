package elovaire.music.droidbeauty.app.data.playback

import android.net.TestUri
import elovaire.music.droidbeauty.app.testing.testSong
import java.io.File
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalAudioStagingPolicyTest {
    @Test
    fun unknownProviderTimesCannotAuthorizePermanentReuse() {
        assertFalse(ExternalAudioStageMetadata(100L, 0L).hasReliableRevision)
        assertFalse(isExternalAudioStageFresh(20, Long.MIN_VALUE, 30))
        val uri = TestUri("content://audio/file")
        assertNotEquals(externalAudioStageKey(uri, ExternalAudioStageMetadata(10, null)),
            externalAudioStageKey(uri, ExternalAudioStageMetadata(11, null)))
    }

    @Test
    fun stageIdentityChangesWhenProviderRevisionChanges() {
        val uri = TestUri("content://provider/document/1")

        val original = externalAudioStageKey(uri, ExternalAudioStageMetadata(100L, 10L))
        val changedSize = externalAudioStageKey(uri, ExternalAudioStageMetadata(101L, 10L))
        val changedRevision = externalAudioStageKey(uri, ExternalAudioStageMetadata(100L, 11L))

        assertNotEquals(original, changedSize)
        assertNotEquals(original, changedRevision)
        assertEquals(original, externalAudioStageKey(uri, ExternalAudioStageMetadata(100L, 10L)))
    }

    @Test
    fun incompleteProviderMetadataCannotAuthorizeCacheReuse() {
        assertTrue(ExternalAudioStageMetadata(100L, 10L).hasReliableRevision)
        assertFalse(ExternalAudioStageMetadata(100L, null).hasReliableRevision)
        assertFalse(ExternalAudioStageMetadata(null, 10L).hasReliableRevision)
        assertFalse(ExternalAudioStageMetadata().hasReliableRevision)
    }

    @Test
    fun wallClockRollbackDoesNotMakeUnknownRevisionStageFresh() {
        assertTrue(isExternalAudioStageFresh(nowMs = 20L, modifiedAtMs = 10L, maxAgeMs = 20L))
        assertFalse(isExternalAudioStageFresh(nowMs = 9L, modifiedAtMs = 10L, maxAgeMs = 20L))
        assertFalse(isExternalAudioStageFresh(nowMs = 31L, modifiedAtMs = 10L, maxAgeMs = 20L))
    }

    @Test
    fun copySpaceCheckUsesRemainingFreeSpaceRatherThanBytesAlreadyCopied() {
        val currentFreeBytes = 500L * 1024L * 1024L

        assertTrue(hasExternalAudioCopySpace(currentFreeBytes, 32 * 1024))
        assertFalse(hasExternalAudioCopySpace(4L * 1024L * 1024L + 32 * 1024 - 1, 32 * 1024))
    }

    @Test
    fun activePlaybackStageIsProtectedFromPruning() {
        val directory = File("/tmp/elovaire-external-audio-stage")
        val active = File(directory, "active.mp3")
        val inactive = File(directory, "inactive.mp3")
        ExternalAudioStageUsage.registerDirectory(directory)
        val song = testSong().copy(uri = TestUri("file://${active.absolutePath}"))
        ExternalAudioStageUsage.setActivePlaybackSongs(listOf(testSong(2L), song))

        assertTrue(ExternalAudioStageUsage.isActive(active))
        assertFalse(ExternalAudioStageUsage.isActive(inactive))

        val replacement = song.copy(uri = TestUri("file://${inactive.absolutePath}"))
        ExternalAudioStageUsage.setActivePlaybackSongs(listOf(replacement))
        assertFalse(ExternalAudioStageUsage.isActive(active))
        assertTrue(ExternalAudioStageUsage.isActive(inactive))

        ExternalAudioStageUsage.setActivePlaybackSongs(emptyList())
        assertFalse(ExternalAudioStageUsage.isActive(inactive))
    }
}
