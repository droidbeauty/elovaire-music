package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.testing.testSong
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaStoreDeltaMergeTest {
    @Test
    fun deltaKeepsMetadataKeysFromTheScanAndUnchangedSongs() {
        val existing = testSong(1L)
        val current = MediaIdentityResolver.stableKey(existing)
        val scanned = linkedSetOf("other-source")
        val merged = mergeMediaStoreDelta(listOf(existing), emptyList(), emptySet(), setOf(current), scanned)
        assertEquals(setOf("other-source", current), scanned)
        assertEquals(scanned, merged.retainedIdentityKeys)
    }

    @Test
    fun repeatedBaseRowsReuseTheLastEditAndAppendOnlyNewSources() {
        val first = testSong(1L)
        val updated = first.copy(title = "Updated")
        val second = testSong(2L)
        val third = testSong(3L)
        val changedKeys = listOf(first, second, third).map { MediaIdentityResolver.stableKey(it) }
        val merged = mergeMediaStoreDelta(
            listOf(first, first), listOf(second, first, third, updated), changedKeys.toSet(), emptySet(),
        )
        assertEquals(listOf(updated, updated, second, third), merged.songs)
        assertEquals(changedKeys.toSet(), merged.retainedIdentityKeys)
    }

    @Test
    fun fileNameChecksAgreeWithTheScannerPolicy() {
        for (extension in listOf("flac", "FLAC", "FlAc", "Mp3", "mp3", "mka", "Opus", "m4b", "mp3 ", "txt", "")) {
            assertEquals(isSupportedAudioExtension(extension), isSupportedAudioFileName("album.track.$extension"))
        }
        assertEquals(false, isSupportedAudioFileName("mp3"))
    }

    @Test
    fun albumOrderMatchesReferenceForMissingNumbersAndLateInversions() {
        val numbered = List(48) { i ->
            testSong(i.toLong() + 1).copy(discNumber = i / 12 + 1, trackNumber = i % 12 + 1)
        }
        val byName = numbered.mapIndexed { i, song ->
            song.copy(trackNumber = 0, fileName = (i / 2).toString().padStart(3, '0') + if (i % 2 == 0) ".FLAC" else ".flac")
        }
        for (songs in listOf(numbered, byName)) {
            for (input in listOf(songs, songs.reversed(), songs.dropLast(2) + songs.takeLast(2).reversed())) {
                val expected = if (songs === byName) input.sortedBy { it.fileName.lowercase() }
                    else input.sortedWith(compareBy({ it.discNumber }, { it.trackNumber }))
                assertEquals(expected, sortAlbumSongs(input))
            }
        }
    }

    @Test
    fun qualityValidationRetainsFormatAndPrecisionRulesAcrossRepeatedValues() {
        val track = testSong(1L).copy(audioFormat = "FLAC", audioQuality = "16/44.1kHz")
        repeat(2) {
            assertEquals(false, track.qualityNeedsEnrichment())
            assertEquals(false, track.copy(audioFormat = "flac").qualityNeedsEnrichment())
            assertEquals(true, track.copy(audioFormat = "mp3", audioQuality = "128kbps").qualityNeedsEnrichment())
            assertEquals(true, track.copy(audioQuality = "16/44.1234kHz").qualityNeedsEnrichment())
            assertEquals(false, track.copy(audioFormat = "WAV", audioQuality = "24/96kHz").qualityNeedsEnrichment())
            assertEquals(true, track.copy(audioFormat = "MP3", audioQuality = "320kbps").qualityNeedsEnrichment())
        }
    }

    @Test
    fun mixedTrackTagsSortMissingNumbersByFileNameAfterNumberedTracks() {
        val missing = testSong(1L).copy(trackNumber = 0, fileName = "Alpha.flac")
        val negative = testSong(2L).copy(trackNumber = -1, fileName = "beta.flac")
        val numbered = testSong(3L).copy(trackNumber = Int.MAX_VALUE, fileName = "Z.flac")

        assertEquals(listOf(numbered, missing, negative), sortAlbumSongs(listOf(negative, numbered, missing)))
        assertEquals(listOf(missing, negative), sortAlbumSongs(listOf(negative, missing)))
    }

    @Test
    fun albumSortTreatsMissingDiscNumberAsDiscOne() {
        val unknownDisc = testSong(id = 1L).copy(discNumber = 0, trackNumber = 2)
        val secondDisc = testSong(id = 2L).copy(discNumber = 2, trackNumber = 1)
        val firstDisc = testSong(id = 3L).copy(discNumber = 1, trackNumber = 3)

        assertEquals(
            listOf(unknownDisc, firstDisc, secondDisc),
            sortAlbumSongs(listOf(secondDisc, firstDisc, unknownDisc)),
        )
    }

    @Test
    fun albumSortKeepsStableInputOrderForCaseInsensitiveFileNameTies() {
        val lowerCase = testSong(id = 1L).copy(fileName = "song.mp3", trackNumber = 1)
        val upperCase = testSong(id = 2L).copy(fileName = "SONG.mp3", trackNumber = 1)

        assertEquals(listOf(upperCase, lowerCase), sortAlbumSongs(listOf(upperCase, lowerCase)))
    }

    @Test
    fun deltaReplacesRetainsAndAppendsByStableIdentity() {
        val original = testSong(id = 1L, title = "Original")
        val retained = testSong(id = 2L, title = "Retained")
        val replacement = original.copy(title = "Replacement")
        val added = testSong(id = 3L, title = "Added")
        val currentIdentityKeys = setOf(
            MediaIdentityResolver.stableKey(replacement),
            MediaIdentityResolver.stableKey(retained),
            MediaIdentityResolver.stableKey(added),
        )

        val result = mergeMediaStoreDelta(
            baseSongs = listOf(original, retained),
            changedSongs = listOf(replacement, added),
            changedRowIdentityKeys = setOf(MediaIdentityResolver.stableKey(replacement)),
            currentIdentityKeys = currentIdentityKeys,
        )

        assertEquals(listOf(replacement, retained, added), result.songs)
        assertEquals(currentIdentityKeys, result.retainedIdentityKeys)
    }

    @Test
    fun deltaDropsBaseRowsMissingFromCurrentIdentitySet() {
        val retained = testSong(id = 1L)
        val deleted = testSong(id = 2L)
        val retainedKey = MediaIdentityResolver.stableKey(retained)

        val result = mergeMediaStoreDelta(
            baseSongs = listOf(retained, deleted),
            changedSongs = emptyList(),
            changedRowIdentityKeys = emptySet(),
            currentIdentityKeys = setOf(retainedKey),
        )

        assertEquals(listOf(retained), result.songs)
        assertEquals(setOf(retainedKey), result.retainedIdentityKeys)
    }

    @Test
    fun deltaRetainsCurrentBaseRowWhenChangedRowCouldNotBeProcessed() {
        val existing = testSong(id = 1L)
        val key = MediaIdentityResolver.stableKey(existing)

        val result = mergeMediaStoreDelta(
            baseSongs = listOf(existing),
            changedSongs = emptyList(),
            changedRowIdentityKeys = emptySet(),
            currentIdentityKeys = setOf(key),
        )

        assertEquals(listOf(existing), result.songs)
        assertEquals(setOf(key), result.retainedIdentityKeys)
    }

    @Test
    fun deltaDropsChangedRowsThatAreNoLongerAcceptedByLibraryFilters() {
        val movedOutsideLibrary = testSong(id = 1L)
        val unchanged = testSong(id = 2L)
        val movedKey = MediaIdentityResolver.stableKey(movedOutsideLibrary)
        val unchangedKey = MediaIdentityResolver.stableKey(unchanged)

        val result = mergeMediaStoreDelta(
            baseSongs = listOf(movedOutsideLibrary, unchanged),
            changedSongs = emptyList(),
            changedRowIdentityKeys = setOf(movedKey),
            currentIdentityKeys = setOf(movedKey, unchangedKey),
        )

        assertEquals(listOf(unchanged), result.songs)
        assertEquals(setOf(unchangedKey), result.retainedIdentityKeys)
    }

    @Test
    fun deltaDeduplicatesChangedRowsWithTheSameStableIdentity() {
        val first = testSong(id = 1L, title = "Old title")
        val second = first.copy(title = "Updated title")
        val key = MediaIdentityResolver.stableKey(first)

        val result = mergeMediaStoreDelta(
            baseSongs = emptyList(),
            changedSongs = listOf(first, second),
            changedRowIdentityKeys = setOf(key),
            currentIdentityKeys = setOf(key),
        )

        assertEquals(listOf(second), result.songs)
        assertEquals(setOf(key), result.retainedIdentityKeys)
    }
}
