package elovaire.music.droidbeauty.app.data.playlists

import elovaire.music.droidbeauty.app.domain.model.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistHelpersTest {
    @Test
    fun versionedRecordsKeepTrackIdsInsideTheirOwnField() {
        val valid = "1\u001fQQ\u001f-2,3,3\u001ftrue"
        val invalid = "$valid\u001fextra"
        val other = "2\u001fQg\u001f\u001ffalse,8"
        assertEquals(
            listOf(Playlist(1, "A", listOf(-2L, 3L, 3L), isSystem = true), Playlist(2, "B")),
            deserializePlaylists("v2:$invalid\u001e$valid\u001e$other"),
        )
    }

    @Test
    fun cleanupPreservesPrefixAndRepeatedSurvivorsAcrossPlaylists() {
        val lists = listOf(
            Playlist(1L, "Mixed", listOf(1L, 1L, 2L, -4L, 3L, -4L, 3L)),
            Playlist(2L, "All", listOf(-4L, -4L)),
            Playlist(3L, "Last", listOf(1L, 2L, -4L)),
        )
        val result = requireNotNull(removeSongReferencesFromPlaylists(lists, setOf(0L, -4L)))
        assertEquals(listOf(1L, 1L, 2L, 3L, 3L), result[0].songIds)
        assertTrue(result[1].songIds.isEmpty())
        assertEquals(listOf(1L, 2L), result[2].songIds)
    }

    @Test
    fun firstValidRecordWinsAndImportsOwnTheirTrackLists() {
        val ids = mutableListOf(4L, 0L, 4L)
        val imported = distinctImportedPlaylists(emptyList(), listOf(Playlist(1, "Música", ids)))
        ids.clear()
        assertEquals(listOf(4L, 4L), imported.single().songIds)
        val record = serializePlaylists(imported).removePrefix("v2:")
        val malformed = "1\u001f!\u001f3\u001ffalse"
        val other = serializePlaylists(listOf(Playlist(1, "Other"))).removePrefix("v2:")
        assertEquals(imported, deserializePlaylists("v2:$malformed\u001e$record\u001e$other"))
    }

    @Test
    fun editsStayRecoverableAndIdsRoundTripAtNumericBoundaries() {
        val lists = List(MAX_PLAYLIST_COUNT) { Playlist(it + 1L, "List") }
        assertNull(createPlaylistEntries(lists, "One more", 1L))
        assertNull(renamePlaylistEntry(lists, 1L, "x".repeat(MAX_PLAYLIST_NAME_CHARS + 1)))
        val ids = listOf(Long.MIN_VALUE, Long.MAX_VALUE, 999999999999999999L, -5L, 42L, 42L)
        val playlist = Playlist(1L, "At limit", ids)
        assertEquals(playlist, deserializePlaylists(serializePlaylists(listOf(playlist))).single())
    }

    @Test
    fun restoreCountsInvalidFieldsAndDistinguishesLegacyRepetitions() {
        val fields = "-3,,invalid,+1,0,-3,"
        val current = deserializePlaylists("v2:1\u001FQQ\u001F$fields\u001Ffalse")
        val legacy = deserializePlaylists("1\u001FA\u001F$fields")
        assertEquals(listOf(-3L, 1L, -3L), current.single().songIds)
        assertEquals(listOf(-3L, 1L), legacy.single().songIds)
        val excessive = ",".repeat(MAX_PLAYLIST_SONG_COUNT)
        assertTrue(deserializePlaylists("1\u001FA\u001F$excessive").isEmpty())
    }

    @Test
    fun deletingTracksPreservesUnaffectedListsAndRemainingDuplicates() {
        val unaffected = Playlist(1L, "A", listOf(4L, 4L))
        val affected = Playlist(2L, "B", listOf(2L, 4L, 2L, 4L, 3L))
        val lists = listOf(unaffected, affected)
        assertNull(removeSongReferencesFromPlaylists(lists, setOf(7L)))
        val result = requireNotNull(removeSongReferencesFromPlaylists(lists, setOf(2L)))
        assertTrue(result.first() === unaffected)
        assertEquals(listOf(4L, 4L, 3L), result.last().songIds)
    }

    @Test
    fun importedPlaylistKeysIgnoreZerosButPreserveOrderAndRepetitions() {
        val saved = Playlist(1L, "  A  Mix ", listOf(0L, -2L, 3L))
        val same = Playlist(2L, "A Mix", listOf(-2L, 0L, 3L))
        val reversed = same.copy(songIds = listOf(3L, -2L))
        val repeated = same.copy(songIds = listOf(-2L, -2L, 3L))
        assertEquals(listOf(reversed, repeated),
            distinctImportedPlaylists(listOf(saved), listOf(same, reversed, repeated, reversed)))
    }

    @Test
    fun serializedPlaylistFieldsPreserveOccurrencesAndSkipSystemEntries() {
        val system = Playlist(9L, "System", isSystem = true)
        val first = Playlist(1L, "A", listOf(0L, -7L, 0L, -7L, 3L, 0L))
        val last = Playlist(2L, "B", listOf(0L))
        assertEquals("v2:", serializePlaylists(listOf(system)))
        assertEquals(
            "v2:1\u001FQQ\u001F-7,-7,3\u001Ffalse\u001E2\u001FQg\u001F\u001Ffalse",
            serializePlaylists(listOf(system, first, system, last, system)),
        )
    }

    @Test
    fun importAcceptsUtf8BomBeforeTheVersionMarker() {
        val playlists = listOf(Playlist(7L, "Trip", listOf(1L, 1L)))
        assertEquals(playlists, deserializePlaylists("\uFEFF" + serializePlaylists(playlists)))
    }

    @Test
    fun malformedFieldsDoNotCreateCorruptedPlaylists() {
        val extra = "\u001F".repeat(100_000)
        assertTrue(deserializePlaylists("v2:1\u001FQQ\u001F3\u001Ffalse$extra").isEmpty())
        assertTrue(deserializePlaylists("1\u001FA\u001F3\u001Ffalse$extra").isEmpty())
        assertTrue(deserializePlaylists("v2:1\u001F_w\u001F3\u001Ffalse").isEmpty())
    }

    @Test
    fun createPlaylistEntries_trimsNameAndProducesUniquePositiveId() {
        val existing = listOf(
            Playlist(id = 100L, name = "Existing"),
            Playlist(id = 101L, name = "Another"),
        )

        val result = createPlaylistEntries(
            playlists = existing,
            name = "  New   Playlist  ",
            nextPlaylistId = 100L,
        )

        requireNotNull(result)
        assertEquals("New Playlist", result.createdPlaylist.name)
        assertTrue(result.createdPlaylist.id > 0L)
        assertTrue(result.createdPlaylist.id !in existing.map { it.id }.toSet())
        assertEquals(result.createdPlaylist, result.playlists.first())
    }

    @Test
    fun createPlaylistEntries_rejectsBlankName() {
        val result = createPlaylistEntries(
            playlists = emptyList(),
            name = "   ",
            nextPlaylistId = 1L,
        )

        assertNull(result)
    }

    @Test
    fun distinctImportedPlaylists_blocksExactDuplicatesAndKeepsDifferentPlaylists() {
        val existing = listOf(
            Playlist(id = 1L, name = "Road Trip", songIds = listOf(7L, 3L)),
        )

        val result = distinctImportedPlaylists(
            existing = existing,
            incoming = listOf(
                Playlist(id = 99L, name = "  Road   Trip ", songIds = listOf(7L, 3L, 3L)),
                Playlist(id = 100L, name = "Road Trip", songIds = listOf(7L)),
                Playlist(id = 101L, name = "Road Trip", songIds = listOf(7L)),
            ),
        )

        assertEquals(
            listOf(
                Playlist(id = 99L, name = "Road Trip", songIds = listOf(7L, 3L, 3L)),
                Playlist(id = 100L, name = "Road Trip", songIds = listOf(7L)),
            ),
            result,
        )
    }

    @Test
    fun addSongsToPlaylistEntries_noOpsWhenPlaylistMissing() {
        val result = addSongsToPlaylistEntries(
            playlists = listOf(Playlist(id = 1L, name = "Test")),
            playlistId = 2L,
            songIds = listOf(1L, 2L),
        )

        assertNull(result)
    }

    @Test
    fun addSongsToPlaylistEntries_normalizesNonZeroDistinctIdsAndPreservesOrder() {
        val result = addSongsToPlaylistEntries(
            playlists = listOf(Playlist(id = 1L, name = "Test", songIds = listOf(3L, 1L))),
            playlistId = 1L,
            songIds = listOf(1L, -1L, 2L, 3L, 2L, 0L, 4L),
        )

        requireNotNull(result)
        assertEquals(listOf(3L, 1L, -1L, 2L, 4L), result.single().songIds)
    }

    @Test
    fun updatePlaylistSongIdsEntry_normalizesIds() {
        val result = updatePlaylistSongIdsEntry(
            playlists = listOf(Playlist(id = 1L, name = "Test", songIds = listOf(1L))),
            playlistId = 1L,
            songIds = listOf(-5L, 3L, 3L, 2L, 0L, 1L),
        )

        requireNotNull(result)
        assertEquals(listOf(-5L, 3L, 3L, 2L, 1L), result.single().songIds)
    }

    @Test
    fun renamePlaylistEntry_noOpsWhenPlaylistMissing() {
        val result = renamePlaylistEntry(
            playlists = listOf(Playlist(id = 1L, name = "Test")),
            playlistId = 9L,
            name = "Renamed",
        )

        assertNull(result)
    }

    @Test
    fun deletePlaylistEntries_ignoresMissingIdsAndSystemPlaylists() {
        val result = deletePlaylistEntries(
            playlists = listOf(
                Playlist(id = 1L, name = "User"),
                Playlist(id = 2L, name = "System", isSystem = true),
            ),
            playlistIds = setOf(1L, 2L, 9L),
        )

        requireNotNull(result)
        assertEquals(listOf(Playlist(id = 2L, name = "System", isSystem = true)), result)
    }

    @Test
    fun removeSongReferencesFromPlaylists_removesNegativeSafSongIds() {
        val result = removeSongReferencesFromPlaylists(
            playlists = listOf(Playlist(id = 1L, name = "Test", songIds = listOf(4L, -8L, 2L))),
            songIds = setOf(-8L),
        )

        requireNotNull(result)
        assertEquals(listOf(4L, 2L), result.single().songIds)
    }

    @Test
    fun removeSongReferencesFromPlaylists_removesBatchInOnePass() {
        val result = removeSongReferencesFromPlaylists(
            playlists = listOf(Playlist(id = 1L, name = "Test", songIds = listOf(1L, 2L, 3L, 4L))),
            songIds = setOf(2L, 4L),
        )

        requireNotNull(result)
        assertEquals(listOf(1L, 3L), result.single().songIds)
    }
}

class PlaylistSerializationTest {
    @Test
    fun deserializePlaylists_readsLegacyEntries() {
        val legacy = listOf(
            "1\u001FPlaylist One\u001F7,3,3,-4\u001Ffalse",
            "2\u001FPlaylist Two\u001F\u001Ffalse",
        ).joinToString("\u001E")

        val result = deserializePlaylists(legacy)

        assertEquals(
            listOf(
                Playlist(id = 1L, name = "Playlist One", songIds = listOf(7L, 3L, -4L), isSystem = false),
                Playlist(id = 2L, name = "Playlist Two", songIds = emptyList(), isSystem = false),
            ),
            result,
        )
    }

    @Test
    fun deserializePlaylists_readsVersionTwoSeparatorCharactersAndEmoji() {
        val legacyV2 = "v2:1\u001FUm9hZCAfIFRyaXAgHiBNaXg\u001F5,5,2,-4,0\u001Ffalse" +
            "\u001E2\u001FTGF0ZSBOaWdodCDwn4yZ\u001F9,1\u001Ffalse"
        val deserialized = deserializePlaylists(legacyV2)

        assertEquals(
            listOf(
                Playlist(id = 1L, name = "Road \u001F Trip \u001E Mix", songIds = listOf(5L, 5L, 2L, -4L), isSystem = false),
                Playlist(id = 2L, name = "Late Night \uD83C\uDF19", songIds = listOf(9L, 1L), isSystem = false),
            ),
            deserialized,
        )
    }

    @Test
    fun playlistFile_roundTripsUserPlaylistsAndOmitsSystemPlaylists() {
        val source = listOf(
            Playlist(id = 42L, name = "Road Trip", songIds = listOf(7L, 3L, 3L)),
            Playlist(id = 43L, name = "Built in", isSystem = true),
        )

        val imported = deserializePlaylists(serializePlaylists(source))

        assertEquals(
            listOf(Playlist(id = 42L, name = "Road Trip", songIds = listOf(7L, 3L, 3L))),
            imported,
        )
    }

    @Test
    fun unknownVersionAndDuplicateIdsAreHandledDeterministically() {
        val duplicate = "1\u001FFirst\u001F1\u001Ffalse\u001E1\u001FSecond\u001F2\u001Ffalse"

        assertEquals(listOf(Playlist(1L, "First", listOf(1L))), deserializePlaylists(duplicate))
        assertTrue(deserializePlaylists("v99:$duplicate").isEmpty())
    }
}
