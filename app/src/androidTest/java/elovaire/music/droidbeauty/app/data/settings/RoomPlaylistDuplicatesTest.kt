package elovaire.music.droidbeauty.app.data.settings

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.domain.model.Playlist
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomPlaylistDuplicatesTest {
    @Test
    fun importedPlaylistRetainsRepeatedEntriesAcrossReloadAndFurtherEdits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "playlist-duplicates-test.db"
        context.deleteDatabase(name)
        var database = Room.databaseBuilder(context, ElovaireDatabase::class.java, name).build()
        try {
            val store = RoomUserDataStore(context, database.userDataDao(), object : AppClock {
                override fun wallTimeMs() = 1_000L
                override fun elapsedTimeMs() = 500L
            })
            assertTrue(store.importPlaylists(listOf(Playlist(99L, "Server", listOf(11L, 22L, 11L)))).await() is PlaylistMutationResult.Success)
            val imported = store.playlists.value.single { it.name == "Server" }
            assertEquals(listOf(11L, 22L, 11L), imported.songIds)
            assertTrue(store.addSongsToPlaylist(imported.id, listOf(22L, 33L)).await() is PlaylistMutationResult.Success)
            assertEquals(listOf(11L, 22L, 11L, 33L), database.userDataDao().songIdsForPlaylist(imported.id))
            val drained = CompletableDeferred<Unit>()
            store.release { drained.complete(Unit) }
            withTimeout(10_000L) { drained.await() }
            database.close()
            database = Room.databaseBuilder(context, ElovaireDatabase::class.java, name).build()
            assertEquals(listOf(11L, 22L, 11L, 33L), database.userDataDao().songIdsForPlaylist(imported.id))
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
