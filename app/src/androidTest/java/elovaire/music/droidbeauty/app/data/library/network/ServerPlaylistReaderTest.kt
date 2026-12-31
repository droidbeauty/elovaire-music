package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.settings.PlaylistStore
import elovaire.music.droidbeauty.app.data.settings.RoomUserDataStore
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerPlaylistReaderTest {
    @Test
    fun previewPreservesOrderRejectsUnresolvedItemsAndGuardsAccountChanges() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val summary = RemotePlaylistSummary("playlist", "Saved", 3)
        var entries = listOf(RemotePlaylistEntry("a", true), RemotePlaylistEntry("b", true), RemotePlaylistEntry("a", true))
        val backend = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override suspend fun playlists() = listOf(summary)
            override suspend fun playlist(id: String) = RemotePlaylist(summary, entries)
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?,
                purpose: NetworkReadPurpose): ServerOriginalRead = throw IOException("Not used")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> backend })
        val store = RoomUserDataStore(context, database.userDataDao(), object : AppClock {
            override fun wallTimeMs() = 1_000L
            override fun elapsedTimeMs() = 500L
        })
        fun song(item: String, owner: NetworkLibrarySource = source): Song {
            val songId = NetworkSourceIdentity.songId(serverSongIdentityScope(owner), "", "server-track:$item")
            return Song(songId, item, false, "Artist", "Album", null, "", "mp3", null, item,
                1L, 1_000L, 1, 1, 0L, uri = NetworkResourceUri.createItem(owner.id, item), artUri = null)
        }
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val reader = ServerPlaylistReader(registry)
            val listing = reader.list(id)
            val a = song("a")
            val b = song("b")
            val mismatched = listOf(a.copy(uri = b.uri), a.copy(uri = NetworkResourceUri.createItem("other", "a")))
            assertEquals(
                listOf(ServerPlaylistItem.Unresolved("a"), ServerPlaylistItem.Unsupported("a")),
                resolveServerPlaylistItems(source, listOf(RemotePlaylistEntry("a", true), RemotePlaylistEntry("a", false)), mismatched),
            )
            val incomplete = reader.preview(listing, summary.id, listOf(a))
            assertEquals(listOf(ServerPlaylistItem.Resolved(a.id), ServerPlaylistItem.Unresolved("b"),
                ServerPlaylistItem.Resolved(a.id)), incomplete.items)
            assertTrue(runCatching { reader.import(incomplete, store) }.exceptionOrNull() is IOException)
            assertTrue(store.playlists.value.isEmpty())
            val complete = reader.preview(listing, summary.id, listOf(a, b))
            val started = CompletableDeferred<Unit>()
            val pending = CompletableDeferred<PlaylistMutationResult>()
            val delayedStore = object : PlaylistStore by store {
                override fun importPlaylists(playlists: List<elovaire.music.droidbeauty.app.domain.model.Playlist>) = pending.also {
                    started.complete(Unit)
                }
            }
            val importJob = launch { reader.import(complete, delayedStore) }
            started.await()
            importJob.cancel()
            val sourceEdit = async { OfflineItemCoordination.withSource(id) { Unit } }
            yield()
            assertFalse(sourceEdit.isCompleted)
            pending.complete(PlaylistMutationResult.Success(changed = true))
            importJob.join()
            sourceEdit.await()
            assertTrue(reader.import(complete, store) is PlaylistMutationResult.Success)
            assertEquals(listOf(a.id, b.id, a.id), store.playlists.value.single().songIds)
            entries = listOf(RemotePlaylistEntry("a", false), RemotePlaylistEntry("b", true), RemotePlaylistEntry("a", true))
            assertTrue(reader.preview(listing, summary.id, listOf(a, b)).items.first() is ServerPlaylistItem.Unsupported)
            sources.upsert(source.copy(username = "other"))
            assertTrue(runCatching { reader.import(complete, store) }.exceptionOrNull() is NetworkScanSupersededException)
        } finally {
            store.release()
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }
}
