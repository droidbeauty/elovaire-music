package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerLibraryScannerTest {
    @Test
    fun serverScansKeepOpaqueIdentityAndRetainTracksWhenAListingFails() = runBlocking {
        for (protocol in listOf(NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin)) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val id = UUID.randomUUID().toString()
            val source = NetworkLibrarySource(id, "Server", protocol, "https://server.example", "", "user", "test-$id")
            val sources = NetworkLibrarySourceStore(context)
            val credentials = NetworkCredentialStore(context)
            val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
            val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
            var fail = false
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, database.networkInventoryDao()),
                serverSourceProvider = { _, _ -> fixture { visit ->
                    visit(listOf(track("../opaque/track")))
                    if (fail) throw IOException("fixture unavailable")
                    visit(listOf(track("second")))
                } })
            try {
                sources.upsert(source)
                credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
                val complete = scanner.scanWithStatus(listOf(source), forceRefresh = true)
                assertTrue(complete.isComplete)
                assertEquals(setOf("../opaque/track", "second"), complete.songs.mapNotNull { NetworkResourceUri.itemId(it.uri) }.toSet())
                assertTrue(complete.songs.all { NetworkResourceUri.path(it.uri) == null })
                val ids = complete.songs.associate { NetworkResourceUri.itemId(it.uri) to it.id }
                fail = true
                val incomplete = scanner.scanWithStatus(listOf(source), forceRefresh = true)
                assertFalse(incomplete.isComplete)
                assertEquals(ids, incomplete.songs.associate { NetworkResourceUri.itemId(it.uri) to it.id })
            } finally {
                registry.release()
                database.close()
                sources.remove(id)
                credentials.remove(source.credentialKey)
            }
        }
    }

    @Test
    fun changedSourceCannotPublishAnInFlightServerScan() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
        val scanner = NetworkLibraryScanner(context, registry, inventory, serverSourceProvider = { _, _ -> fixture { visit ->
            visit(listOf(track("first")))
            sources.upsert(source.copy(username = "different-account"))
            visit(listOf(track("second")))
        } })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val result = scanner.scanWithStatus(listOf(source), forceRefresh = true)
            assertFalse(result.isComplete)
            assertTrue(result.songs.isEmpty())
            assertEquals(listOf("first"), inventory.loadServerTracks(source).map { it.itemId })
            assertTrue(inventory.loadServerTracks(source.copy(username = "different-account")).isEmpty())
        } finally {
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    private fun track(id: String) = RemoteMusicTrack(id, "album/id", id, "Artist", "Album", 1000, 1, null)

    private fun fixture(block: suspend (suspend (List<RemoteMusicTrack>) -> Unit) -> Unit): RemoteMusicSource =
        object : RemoteMusicSource {
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = block(visit)
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?): ServerOriginalRead =
                throw IOException("Not used")
        }
}
