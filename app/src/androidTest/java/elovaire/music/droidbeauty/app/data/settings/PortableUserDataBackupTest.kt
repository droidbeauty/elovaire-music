package elovaire.music.droidbeauty.app.data.settings

import android.net.Uri
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableUserDataBackupTest {
    @Test
    fun sameNamePlaylistsKeepSeparateOrdersAcrossRestoreAndReimport() {
        val songs = listOf(song(1).copy(title = "A"), song(2).copy(title = "B"))
        val original = UserDataSnapshot(playlists = listOf(
            Playlist(20, "Mix", listOf(1, 2, 1)),
            Playlist(10, "Mix", listOf(2, 1)),
        ))
        val backup = requireNotNull(decodePortableUserData(encodePortableUserData(original, songs, 100, "test")))
        val restored = backup.mergeInto(UserDataSnapshot(), songs).snapshot
        assertEquals(original.playlists, restored.playlists)
        val reopened = restored.copy(playlists = restored.playlists.reversed())
        assertEquals(reopened, backup.mergeInto(reopened, songs).snapshot)
        val partial = UserDataSnapshot(playlists = listOf(original.playlists.last()))
        assertEquals(reopened, backup.mergeInto(partial, songs).snapshot)
    }

    @Test
    fun sameNameSmartPlaylistsKeepDifferentRulesWithoutDuplicatingOnRetry() {
        val local = smartPlaylist(10, "Mix")
        val incoming = local.copy(limit = 10)
        val original = UserDataSnapshot(smartPlaylists = listOf(incoming, incoming.copy(id = 20, limit = 20)))
        val backup = requireNotNull(decodePortableUserData(encodePortableUserData(original, emptyList(), 100, "test")))
        val restored = backup.mergeInto(UserDataSnapshot(smartPlaylists = listOf(local)), emptyList()).snapshot
        assertEquals(listOf(null, 10, 20), restored.smartPlaylists.map { it.limit })
        assertEquals(3, restored.smartPlaylists.map { it.id }.toSet().size)
        assertEquals(restored, backup.mergeInto(restored, emptyList()).snapshot)
    }

    @Test
    fun incompleteIdentitiesCannotReplaceAValidPortableBackup() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "portable-identity-${System.nanoTime()}.json"
        val backup = PortableUserDataBackup(context, fileName = name)
        val snapshot = UserDataSnapshot(favoriteSongIds = listOf(1L))
        try {
            backup.write(snapshot, listOf(song(1L)), contentRevision = "first")
            val original = requireNotNull(backup.read())
            org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                backup.write(snapshot, listOf(song(1L).copy(title = " ")))
            }
            org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                backup.write(snapshot.copy(favoriteSongIds = listOf(2L)), listOf(song(2L)), contentRevision = "first")
            }
            assertEquals(original, backup.read())
        } finally {
            android.util.AtomicFile(context.filesDir.resolve(name)).delete()
        }
    }

    @Test
    fun smartPlaylistsMustSurviveTheBackupCodec() {
        val invalid = smartPlaylist(1L, "Rules").copy(limit = 0)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodePortableUserData(UserDataSnapshot(smartPlaylists = listOf(invalid)), emptyList(), 100L, "test")
        }
    }

    @Test
    fun playlistBackupRetainsRepeatedEntriesAndRepeatedRestoreIsIdempotent() {
        val first = song(1L).copy(title = "First")
        val second = song(2L).copy(title = "Second")
        val songs = listOf(first, second)
        val bytes = encodePortableUserData(UserDataSnapshot(playlists = listOf(Playlist(40L, "Saved", listOf(1L, 2L, 1L)))),
            songs, 100L, "test")
        val backup = requireNotNull(decodePortableUserData(bytes))
        val restored = backup.mergeInto(UserDataSnapshot(), songs).snapshot
        assertEquals(listOf(1L, 2L, 1L), restored.playlists.single().songIds)
        assertEquals(restored.playlists, backup.mergeInto(restored, songs).snapshot.playlists)
    }

    @Test
    fun portableExportNeverSilentlyDropsTheLastPlaylist() {
        val lists = List(2049) { Playlist(it + 1L, "List $it", emptyList()) }
        val snapshot = UserDataSnapshot(playlists = lists)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodePortableUserData(snapshot, emptyList(), 100L, "test")
        }
        val bytes = encodePortableUserData(snapshot.copy(playlists = lists.dropLast(1)), emptyList(), 100L, "test")
        assertEquals(2048, decodePortableUserData(bytes)?.playlists?.size)
    }

    @Test
    fun explicitExportRejectsMissingSongReferences() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val backup = PortableUserDataBackup(context)
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            backup.encode(UserDataSnapshot(favoriteSongIds = listOf(1L, 2L)), listOf(song(1L)), 100L, "test")
        }
    }

    @Test
    fun existingEmptyOrOversizedBackupIsNotTreatedAsMissing() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "portable-read-test-${System.nanoTime()}.json"
        val file = context.filesDir.resolve(name)
        val backup = PortableUserDataBackup(context, fileName = name)
        try {
            file.writeBytes(byteArrayOf())
            assertEquals(0, requireNotNull(backup.readBytes()).size)
            file.outputStream().use { it.write(ByteArray(4 * 1024 * 1024 + 1)) }
            org.junit.Assert.assertThrows(IllegalStateException::class.java) { backup.readBytes() }
            assertEquals(4L * 1024L * 1024L + 1L, file.length())
        } finally {
            file.delete()
        }
    }

    @Test
    fun automaticRestoreWaitsForEveryReferencedSong() {
        val first = song(1L).copy(title = "First song")
        val second = song(2L).copy(title = "Second song")
        val backup = requireNotNull(decodePortableUserData(encodePortableUserData(
            UserDataSnapshot(favoriteSongIds = listOf(1L, 2L)),
            listOf(first, second), 100L, "test",
        )))
        assertNull(backup.completeRestore(UserDataSnapshot(), listOf(first)))
        assertEquals(listOf(1L, 2L), backup.completeRestore(UserDataSnapshot(), listOf(first, second))?.favoriteSongIds)
    }

    @Test
    fun userDataRevisionRoundTripsWithPortablePayload() {
        val bytes = encodePortableUserData(
            snapshot = UserDataSnapshot(),
            songs = emptyList(),
            createdAtMs = 100L,
            appVersion = "test",
            userDataRevision = 42L,
        )

        assertEquals(42L, requireNotNull(decodePortableUserData(bytes)).userDataRevision)
    }

    @Test
    fun backupRebindsPlaylistFavoritesCountsAndRecentsToNewMediaIds() {
        val oldSong = song(id = 1L)
        val backup = encodePortableUserData(
            snapshot = UserDataSnapshot(
                playlists = listOf(Playlist(40L, "Saved", listOf(1L))),
                favoriteSongIds = listOf(1L),
                songPlayCounts = mapOf(1L to 3),
                recentSongIds = listOf(1L),
            ),
            songs = listOf(oldSong),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val payload = decodePortableUserData(backup)
        val newSong = oldSong.copy(id = 500L, uri = Uri.parse("content://media/external/audio/media/500"))

        assertNotNull(payload)
        val imported = requireNotNull(payload).mergeInto(UserDataSnapshot(), listOf(newSong))

        assertEquals(listOf(500L), imported.snapshot.playlists.single().songIds)
        assertEquals(listOf(500L), imported.snapshot.favoriteSongIds)
        assertEquals(3, imported.snapshot.songPlayCounts[500L])
        assertEquals(listOf(500L), imported.snapshot.recentSongIds)
        assertEquals(0, imported.unresolvedReferenceCount)
    }

    @Test
    fun ambiguousMediaIsNotAutomaticallyBound() {
        val source = song(1L)
        val bytes = encodePortableUserData(
            UserDataSnapshot(favoriteSongIds = listOf(1L)),
            listOf(source),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val duplicateA = source.copy(id = 500L, uri = Uri.parse("content://media/external/audio/media/500"))
        val duplicateB = source.copy(id = 900L, uri = Uri.parse("content://media/external/audio/media/900"))

        val imported = requireNotNull(decodePortableUserData(bytes)).mergeInto(
            UserDataSnapshot(),
            listOf(duplicateA, duplicateB),
        )

        assertEquals(emptyList<Long>(), imported.snapshot.favoriteSongIds)
        assertEquals(1, imported.unresolvedReferenceCount)
    }

    @Test
    fun probableMediaIsNotAutomaticallyBound() {
        val source = song(1L).copy(
            album = "Source album",
            durationMs = 0L,
            trackNumber = 0,
            discNumber = 0,
        )
        val bytes = encodePortableUserData(
            UserDataSnapshot(favoriteSongIds = listOf(1L)),
            listOf(source),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val candidate = source.copy(
            id = 500L,
            album = "Different album",
            fileName = "different.mp3",
            uri = Uri.parse("content://media/external/audio/media/500"),
        )

        val imported = requireNotNull(decodePortableUserData(bytes)).mergeInto(
            UserDataSnapshot(),
            listOf(candidate),
        )

        assertEquals(emptyList<Long>(), imported.snapshot.favoriteSongIds)
        assertEquals(1, imported.unresolvedReferenceCount)
    }

    @Test
    fun corruptedBackupIsRejected() {
        val bytes = encodePortableUserData(UserDataSnapshot(), emptyList(), 100L, "test")
        assertNull(decodePortableUserData(bytes.copyOf().also { it[it.lastIndex] = 'x'.code.toByte() }))
    }

    @Test
    fun importDoesNotMergeIntoSystemPlaylistWhenIdsCollide() {
        val source = song(1L)
        val bytes = encodePortableUserData(
            UserDataSnapshot(playlists = listOf(Playlist(1L, "Saved", listOf(1L)))),
            listOf(source),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val current = UserDataSnapshot(playlists = listOf(Playlist(1L, "Favorites", isSystem = true)))

        val imported = requireNotNull(decodePortableUserData(bytes)).mergeInto(current, listOf(source))

        assertEquals(emptyList<Long>(), imported.snapshot.playlists.first().songIds)
        assertEquals(true, imported.snapshot.playlists.first().isSystem)
        assertEquals(2, imported.snapshot.playlists.size)
    }

    @Test
    fun importMatchesNormalPlaylistsByNameAndAllocatesFreshIdsOnCollisions() {
        val backup = encodePortableUserData(
            UserDataSnapshot(
                playlists = listOf(
                    Playlist(7L, "B", listOf(1L)),
                    Playlist(8L, "C", listOf(1L)),
                ),
            ),
            songs = listOf(song(1L)),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val current = UserDataSnapshot(
            playlists = listOf(
                Playlist(7L, "A", listOf(100L)),
                Playlist(8L, "B", listOf(101L)),
            ),
        )

        val imported = requireNotNull(decodePortableUserData(backup)).mergeInto(current, emptyList())
        assertEquals(2, imported.unresolvedReferenceCount)
        val byName = imported.snapshot.playlists.associateBy(Playlist::name)

        assertEquals(listOf(100L), byName.getValue("A").songIds)
        assertEquals(listOf(101L), byName.getValue("B").songIds)
        assertEquals(3, imported.snapshot.playlists.size)
        assertEquals(listOf(7L, 8L), imported.snapshot.playlists.filter { it.name != "C" }.map(Playlist::id))
        assertTrue(imported.snapshot.playlists.single { it.name == "C" }.id !in setOf(7L, 8L))
    }

    @Test
    fun importPreservesSmartPlaylistWithCollidingSmartId() {
        val importedSmart = smartPlaylist(8L, "Imported Smart")
        val backup = encodePortableUserData(
            UserDataSnapshot(smartPlaylists = listOf(importedSmart)),
            songs = emptyList(),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val currentSmart = smartPlaylist(8L, "Existing Smart")

        val imported = requireNotNull(decodePortableUserData(backup)).mergeInto(
            UserDataSnapshot(smartPlaylists = listOf(currentSmart)),
            emptyList(),
        )

        assertEquals(
            setOf("Existing Smart", "Imported Smart"),
            imported.snapshot.smartPlaylists.map(SmartPlaylist::name).toSet(),
        )
        assertEquals(2, imported.snapshot.smartPlaylists.map(SmartPlaylist::id).toSet().size)
    }

    @Test
    fun importedSmartPlaylistCannotReuseNormalPlaylistId() {
        val backup = encodePortableUserData(
            UserDataSnapshot(smartPlaylists = listOf(smartPlaylist(7L, "Imported Smart"))),
            songs = emptyList(),
            createdAtMs = 100L,
            appVersion = "test",
        )
        val current = UserDataSnapshot(playlists = listOf(Playlist(7L, "Normal")))

        val imported = requireNotNull(decodePortableUserData(backup)).mergeInto(current, emptyList())
        val importedSmart = imported.snapshot.smartPlaylists.single()

        assertTrue(importedSmart.id != 7L)
        val allIds = imported.snapshot.playlists.map(Playlist::id) +
            imported.snapshot.smartPlaylists.map(SmartPlaylist::id)
        assertEquals(2, allIds.toSet().size)
    }

    @Test
    fun replacementLibraryCannotReuseStaleMetadataUnderTheSameRevision() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val backup = PortableUserDataBackup(context)
        val snapshot = UserDataSnapshot(favoriteSongIds = listOf(1))
        backup.encode(snapshot, listOf(song(1)), 1, contentRevision = "same")
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            backup.encode(snapshot, listOf(song(1).copy(title = "Different")), 2, contentRevision = "same")
        }
    }

    @Test
    fun invalidOrdinaryPlaylistsCannotDisplaceRestorableData() {
        for (rows in listOf(listOf(Playlist(0, "Test")), listOf(Playlist(1, " ")),
            listOf(Playlist(1, "One"), Playlist(1, "Two")))) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                encodePortableUserData(UserDataSnapshot(playlists = rows), emptyList(), 1, "test")
            }
        }
    }

    @Test
    fun directExportCannotDropReferencesOrTruncateRecents() {
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            encodePortableUserData(UserDataSnapshot(favoriteSongIds = listOf(1)), emptyList(), 1, "test")
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodePortableUserData(UserDataSnapshot(recentSongIds = List(25) { 1L }), listOf(song(1)), 1, "test")
        }
    }

    @Test
    fun appendedBackupAndTrailingGarbageAreRejected() {
        val bytes = encodePortableUserData(UserDataSnapshot(), emptyList(), 1, "test")
        assertNull(decodePortableUserData(bytes + bytes))
        assertNull(decodePortableUserData(bytes + byteArrayOf(0)))
        assertNotNull(decodePortableUserData(bytes + "\n".toByteArray()))
    }

    @Test
    fun incompleteRowsCannotMasqueradeAsACompleteRestore() {
        val original = encodePortableUserData(UserDataSnapshot(
            playlists = listOf(Playlist(1, "Mix", listOf(1))),
            favoriteSongIds = listOf(1), songPlayCounts = mapOf(1L to 3),
            smartPlaylists = listOf(smartPlaylist(2, "Smart")),
        ), listOf(song(1)), 1, "test")
        val changes = listOf<(org.json.JSONObject) -> Unit>(
            { it.getJSONArray("favorites").put(0, org.json.JSONObject.NULL) },
            { it.getJSONArray("playlists").getJSONObject(0).remove("songs") },
            { it.getJSONArray("song_counts").getJSONObject(0).put("count", 4294967297L) },
            { it.getJSONArray("playlists").getJSONObject(0).put("id", 1.5) },
            { it.put("smart_playlists", it.getString("smart_playlists") + "\u001ebroken") },
            { it.getJSONArray("favorites").getJSONObject(0).put("title", org.json.JSONObject.NULL) },
            { it.getJSONArray("favorites").getJSONObject(0).put("track", 4294967297L) },
            { it.getJSONArray("favorites").getJSONObject(0).put("duration_ms", 1000.5) },
        )
        for ((index, edit) in changes.withIndex()) {
            val root = org.json.JSONObject(original.decodeToString())
            edit(root)
            val keys = listOf("schema_version", "created_at_ms", "app_version", "playlists",
                "smart_playlists", "favorites", "song_counts", "recent_songs", "user_data_revision")
            val canonical = keys.joinToString("\n") { key ->
                val value = root.get(key).toString()
                "$key:${value.length}:$value"
            }
            root.put("checksum", java.security.MessageDigest.getInstance("SHA-256")
                .digest(canonical.toByteArray()).toHexString())
            assertNull("row $index", decodePortableUserData(root.toString().toByteArray()))
        }
    }

    @Test
    fun importDoesNotConsumeALaterExactContentMatch() {
        val songs = listOf(song(1).copy(title = "A"), song(2).copy(title = "B"))
        val source = UserDataSnapshot(playlists = listOf(
            Playlist(1, "Same", listOf(1)), Playlist(2, "Same", listOf(2)),
        ))
        val local = UserDataSnapshot(playlists = listOf(Playlist(9, "Same", listOf(2))))
        val backup = requireNotNull(decodePortableUserData(encodePortableUserData(source, songs, 1, "test")))
        val restored = requireNotNull(backup.completeRestore(local, songs))
        assertEquals(listOf(listOf(2L), listOf(1L)), restored.playlists.map { it.songIds })
        assertEquals(restored, backup.completeRestore(restored, songs))
    }

    @Test
    fun individuallyValidBackupsCannotMergePastRestoreLimits() {
        val local = UserDataSnapshot(playlists = List(2048) { Playlist(it + 1L, "Local $it") })
        val incoming = UserDataSnapshot(playlists = listOf(Playlist(1, "New")))
        val portable = requireNotNull(decodePortableUserData(encodePortableUserData(incoming, emptyList(), 1, "test")))
        assertTrue(portable.completeRestore(local, emptyList()) == null)
    }

    @Test
    fun repeatedLargeReferencesCannotExhaustTheExportBudget() {
        val snapshot = UserDataSnapshot(playlists = listOf(Playlist(1, "Mix", List(50_000) { 1L })))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodePortableUserData(snapshot, listOf(song(1)), 1, "test")
        }
    }

    private fun smartPlaylist(id: Long, name: String) = SmartPlaylist(
        id = id,
        name = name,
        createdAtMs = 1L,
        updatedAtMs = 1L,
    )

    private fun song(id: Long): Song = Song(
        id = id,
        title = "Title",
        isExplicit = false,
        artist = "Artist",
        album = "Album",
        releaseYear = null,
        genre = "",
        audioFormat = "MP3",
        audioQuality = null,
        fileName = "song.mp3",
        albumId = 1L,
        durationMs = 1_000L,
        trackNumber = 1,
        discNumber = 1,
        dateAddedSeconds = 1L,
        dateModifiedSeconds = 10L,
        libraryPath = "/storage/emulated/0/Music/song.mp3",
        uri = Uri.parse("content://media/external/audio/media/$id"),
        artUri = null,
        metadataResolved = true,
    )
}
