package elovaire.music.droidbeauty.app.data.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionStoreTest {
    @Test
    fun restoredQueuePreservesSignedAndUnicodeIdsWithoutAcceptingOversizedEntries() {
        val raw = "123456789012345678,+42,-42,٤٢,000000000000000000001,42,0,9x,${Long.MIN_VALUE},${Long.MAX_VALUE}"
        assertEquals(
            listOf(123456789012345678L, 42L, -42L, 42L, 42L, Long.MIN_VALUE, Long.MAX_VALUE),
            parsePersistedPlaybackQueue(raw, 10),
        )
    }

    @Test
    fun invalidEntriesDoNotShiftPlaybackToAnotherCopyOfTheTrack() {
        val original = session(listOf(7L, 0L, 9L, 7L, 7L), 7L).copy(currentIndex = 3, positionMs = 321L)
        val preparation = PlaybackSessionPreparation()
        for (input in listOf(original, preparation.prepare(original))) {
            val result = normalizePersistedPlaybackSession(input)
            assertEquals(2, result.currentIndex)
            assertEquals(321L, result.positionMs)
        }
        assertEquals(3, preparation.prepare(original.copy(currentIndex = 4)).currentIndex)
    }

    @Test
    fun excessiveScopeRecordsCannotHideAConflictingSource() {
        val first = "a".repeat(64)
        val boundary = "-1:$first" + ",0".repeat(9_999)
        assertEquals(first, parsePlaybackSourceScopes(boundary, listOf(-1L))[-1L])
        assertTrue(parsePlaybackSourceScopes(boundary + ",-1:" + "b".repeat(64), listOf(-1L)).isEmpty())
    }

    @Test
    fun sessionEncodingPreservesBoundariesDuplicatesAndScopeOrder() {
        val ids = listOf(Long.MIN_VALUE, 42L, 42L, -2L, Long.MAX_VALUE)
        val scopes = linkedMapOf(-2L to "a".repeat(64), Long.MIN_VALUE to "3".repeat(64))
        val encoded = serializePlaybackQueue(ids)
        val encodedScopes = serializePlaybackSourceScopes(scopes)
        assertEquals(ids.joinToString(","), encoded)
        assertEquals(scopes.entries.joinToString(",") { "${it.key}:${it.value}" }, encodedScopes)
        assertEquals(ids, parsePersistedPlaybackQueue(",0,9223372036854775808,$encoded,,", ids.size))
        assertEquals(scopes, parsePlaybackSourceScopes("bad,:,$encodedScopes,", ids))
        assertEquals("", serializePlaybackQueue(emptyList()))
        assertEquals("", serializePlaybackSourceScopes(emptyMap()))
    }

    @Test
    fun onlyNewerMatchingBookProgressOverridesSessionEvenAfterRewinding() {
        val saved = session(listOf(1L, 2L), 2L).copy(positionMs = 60_000L, savedAtWallTimeMs = 200L)
        val rewind = AudiobookProgress(2L, 12_000L, completed = false, updatedAtMs = 201L)
        assertEquals(12_000L, saved.restorePositionMs(2L, rewind))
        assertEquals(0L, saved.restorePositionMs(2L, rewind.copy(positionMs = 0L)))
        assertEquals(60_000L, saved.restorePositionMs(2L, rewind.copy(updatedAtMs = 199L)))
        assertEquals(60_000L, saved.restorePositionMs(2L, rewind.copy(songId = 1L)))
        assertEquals(60_000L, saved.restorePositionMs(2L, null))
        assertEquals(0L, saved.restorePositionMs(1L, rewind))
    }

    @Test
    fun largeQueueKeepsCurrentOccurrenceAndItsSourceScope() {
        val ids = List(12_000) { -1L - it % 50 }
        val scopes = ids.distinct().associateWith { "a".repeat(64) }
        val preparation = PlaybackSessionPreparation()
        for (index in listOf(0, 10_501, 11_999, 9_999)) {
            val original = session(ids, ids[index]).copy(currentIndex = index, positionMs = 321L, networkSourceScopes = scopes)
            for (input in listOf(original, preparation.prepare(original))) {
                val restored = normalizePersistedPlaybackSession(input)
                assertEquals(10_000, restored.queueSongIds.size)
                assertEquals(ids[index], restored.currentSongId)
                assertEquals(if (index < 10_000) index else index - 2_000, restored.currentIndex)
                assertEquals(scopes, restored.networkSourceScopes)
                assertEquals(321L, restored.positionMs)
            }
        }
    }

    @Test
    fun missingSongDoesNotTransferPositionToReplacement() {
        val missing = session(listOf(1L, 3L), 2L).copy(currentIndex = 1, positionMs = 32_000L)
        val restored = normalizePersistedPlaybackSession(missing)
        assertEquals(3L, restored.currentSongId)
        assertEquals(0L, restored.positionMs)
    }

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
