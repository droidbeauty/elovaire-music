package elovaire.music.droidbeauty.app.data.library.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerLibraryInventoryTest {
    @Test
    fun duplicatePageRollsBackSeenIdsAndKeepsCheckpoint() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.networkInventoryDao()
            val initial = ServerScanCheckpointEntity("s", "epoch", "scope", 0, 0, "bucket", null, null, null, null)
            val next = initial.copy(offset = 1)
            dao.putServerScanCheckpoint(initial)
            dao.commitServerScanPage(initial, next, listOf("seen"), emptyList())
            for (duplicate in listOf("seen", "new")) {
                val failure = runCatching {
                    dao.commitServerScanPage(next, next.copy(offset = 3), listOf("new", duplicate), emptyList())
                }.exceptionOrNull()
                assertTrue(failure is ServerScanChangedException)
                assertEquals(next, dao.serverScanCheckpoint("s"))
                assertEquals(1, dao.unverifiedServerScanCount("s"))
            }
            val verifying = next.copy(phase = 1)
            dao.putServerScanCheckpoint(verifying)
            val failure = runCatching {
                dao.commitServerScanPage(verifying, verifying, listOf("seen", "seen"), emptyList())
            }.exceptionOrNull()
            assertTrue(failure is ServerScanChangedException)
            assertEquals(1, dao.unverifiedServerScanCount("s"))
        } finally {
            database.close()
        }
    }

    @Test
    fun completedVerifiedScanRemovesOnlyUnseenTracksInItsScope() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.networkInventoryDao()
            fun track(source: String, id: String, scope: String) = ServerLibraryTrackEntity(
                source, id, scope, null, id, "Artist", "Album", 1000, 1, null,
            )
            dao.upsertServerLibraryTracks(listOf(track("first", "removed", "scope"),
                track("first", "kept", "scope"), track("first", "other-scope", "old-scope"),
                track("second", "removed", "scope")))
            val initial = ServerScanCheckpointEntity("first", "epoch", "scope", 0, 0, "", null, null, null, null)
            val verifying = initial.copy(phase = 1)
            assertTrue(dao.resetServerScan("first", null, initial))
            dao.commitServerScanPage(initial, verifying, listOf("kept", "added"), listOf(track("first", "added", "scope")))
            assertTrue(runCatching { dao.finishServerScan(verifying, 1L) }.isFailure)
            assertEquals(setOf("removed", "kept", "added"), dao.serverLibraryTracks("first", "scope").map { it.itemId }.toSet())
            dao.commitServerScanPage(verifying, verifying, listOf("kept", "added"), emptyList())
            dao.finishServerScan(verifying, 2L)
            assertEquals(setOf("kept", "added"), dao.serverLibraryTracks("first", "scope").map { it.itemId }.toSet())
            assertEquals(listOf("other-scope"), dao.serverLibraryTracks("first", "old-scope").map { it.itemId })
            assertFalse(dao.serverLibraryTracks("second", "scope").isEmpty())
            val empty = initial.copy(epochId = "empty")
            val emptyVerification = empty.copy(phase = 1)
            assertTrue(dao.resetServerScan("first", null, empty))
            dao.commitServerScanPage(empty, emptyVerification, emptyList(), emptyList())
            dao.finishServerScan(emptyVerification, 3L)
            assertTrue(dao.serverLibraryTracks("first", "scope").isEmpty())
            assertFalse(dao.serverLibraryTracks("second", "scope").isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun keepsOpaqueIdsScopedToSourceAndAccountAndRemovesOnlyTheRequestedSource() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.networkInventoryDao()
            fun track(source: String, scope: String) = ServerLibraryTrackEntity(
                source, "../opaque/track", scope, "album/id", "Title", "Artist", "Album", 1000, 1, null,
            )
            dao.upsertServerLibraryTracks(listOf(track("first", "account-a"), track("second", "account-b")))
            assertEquals(listOf("../opaque/track"), dao.serverLibraryTracks("first", "account-a").map { it.itemId })
            assertTrue(dao.serverLibraryTracks("first", "account-b").isEmpty())
            dao.removeNetworkInventory("first")
            assertTrue(dao.serverLibraryTracks("first", "account-a").isEmpty())
            assertEquals(1, dao.serverLibraryTracks("second", "account-b").size)
        } finally {
            database.close()
        }
    }
}
