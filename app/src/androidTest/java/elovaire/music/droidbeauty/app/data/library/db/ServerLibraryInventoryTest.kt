package elovaire.music.droidbeauty.app.data.library.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerLibraryInventoryTest {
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
