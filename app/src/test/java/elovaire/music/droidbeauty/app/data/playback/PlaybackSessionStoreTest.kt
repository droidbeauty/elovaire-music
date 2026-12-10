package elovaire.music.droidbeauty.app.data.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionStoreTest {
    @Test
    fun persistedQueueParserStopsAfterValidQueueLimit() {
        assertEquals(listOf(4L, 5L), parsePersistedPlaybackQueue("invalid,4,0,5,6", 2))
    }

    @Test
    fun networkScopesMustMatchQueueAndRejectConflictingValues() {
        val first = "a".repeat(64)
        val second = "b".repeat(64)
        assertEquals(mapOf(-2L to second), parsePlaybackSourceScopes(
            "-1:$first,-1:$second,-2:$second,5:$first,-3:invalid", listOf(-1L, -2L, 5L),
        ))
        assertTrue(parsePlaybackSourceScopes(null, listOf(-1L)).isEmpty())
    }

    @Test
    fun changingNetworkScopeRewritesTheSessionStructure() {
        val previous = session(listOf(-1L), -1L).copy(networkSourceScopes = mapOf(-1L to "a".repeat(64)))
        val next = previous.copy(networkSourceScopes = mapOf(-1L to "b".repeat(64)))
        assertEquals(PlaybackSessionSavePlan.StructureAndRecovery, playbackSessionSavePlan(previous, next))
    }

    @Test
    fun normalizationUsesCurrentSongIdentityAndDropsInvalidIds() {
        val normalized = normalizePersistedPlaybackSession(session(queueSongIds = listOf(0L, -1L, 2L, 3L, 2L), currentSongId = 3L))

        assertEquals(listOf(-1L, 2L, 3L, 2L), normalized.queueSongIds)
        assertEquals(2, normalized.currentIndex)
        assertEquals(3L, normalized.currentSongId)
    }

    @Test
    fun emptyQueueHasNoCurrentSong() {
        val normalized = normalizePersistedPlaybackSession(session(queueSongIds = emptyList(), currentSongId = 3L))

        assertEquals(-1, normalized.currentIndex)
        assertNull(normalized.currentSongId)
        assertEquals(0L, normalized.positionMs)
    }

    @Test
    fun normalizationRetainsBuiltInSmartPlaylistIdentity() {
        val value = session(listOf(1L), 1L).copy(sourcePlaylistId = -1L)
        assertEquals(-1L, normalizePersistedPlaybackSession(value).sourcePlaylistId)
        assertNull(normalizePersistedPlaybackSession(value.copy(sourcePlaylistId = 0L)).sourcePlaylistId)
    }

    @Test
    fun persistedFormatRejectsUnknownFutureVersions() {
        assertEquals(true, isSupportedPlaybackSessionVersion(LEGACY_FORMAT_VERSION))
        assertTrue(isSupportedPlaybackSessionVersion(DUAL_FILE_FORMAT_VERSION))
        assertEquals(true, isSupportedPlaybackSessionVersion(CURRENT_FORMAT_VERSION))
        assertEquals(false, isSupportedPlaybackSessionVersion(CURRENT_FORMAT_VERSION + 1))
        assertEquals(false, isSupportedPlaybackSessionVersion(-1))
    }

    @Test
    fun clockRollbackDoesNotDiscardAnOtherwiseFreshSession() {
        assertEquals(true, isPlaybackSessionFresh(nowWallTimeMs = 900L, savedAtWallTimeMs = 1_000L))
        assertEquals(false, isPlaybackSessionFresh(nowWallTimeMs = 7L * 24L * 60L * 60L * 1_000L + 1_001L, savedAtWallTimeMs = 1_000L))
    }

    @Test
    fun positionOnlySaveDoesNotRewriteQueueStructure() {
        val previous = session(queueSongIds = (1L..10_000L).toList(), currentSongId = 1L)
        val next = previous.copy(positionMs = 5_000L)

        assertEquals(PlaybackSessionSavePlan.Recovery, playbackSessionSavePlan(previous, next))
    }

    @Test
    fun queueChangePersistsStructureAndRecoveryTogether() {
        val previous = session(queueSongIds = listOf(1L, 2L), currentSongId = 1L)
        val next = previous.copy(queueSongIds = listOf(1L, 2L, 3L))

        assertEquals(PlaybackSessionSavePlan.StructureAndRecovery, playbackSessionSavePlan(previous, next))
    }

    @Test
    fun equalSessionDoesNotWriteAgain() {
        val saved = session(queueSongIds = listOf(1L), currentSongId = 1L)

        assertEquals(PlaybackSessionSavePlan.None, playbackSessionSavePlan(saved, saved))
    }

    private fun session(
        queueSongIds: List<Long>,
        currentSongId: Long?,
    ) = PersistedPlaybackSession(
        queueSongIds = queueSongIds,
        currentSongId = currentSongId,
        currentIndex = 99,
        positionMs = -3L,
        repeatMode = PlaybackRepeatMode.Off,
        shuffleEnabled = false,
        sourcePlaylistId = null,
        wasPlaying = true,
        savedAtWallTimeMs = 1L,
    )

}
