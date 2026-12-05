package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkArtworkScopeInstrumentedTest {
    @Test fun changedArtworkIsNotCachedUnderAnOlderListingRevision(): Unit = runBlocking {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(base.cacheDir, "artwork-revision-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
        }
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "credential-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        var servedTag: String? = "\"new\""
        var bytes = byteArrayOf(1, 2, 3)
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Complete(listOf(
                NetworkFileEntry("Music/song.flac", false, sizeBytes = 0),
                NetworkFileEntry("Music/cover.jpg", false, sizeBytes = 3, etag = "\"old\""),
            ))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle =
                NetworkReadHandle(ByteArrayInputStream(bytes), bytes.size.toLong(),
                    webDavRevision = servedTag?.let { NetworkWebDavRevision(it, bytes.size.toLong()) }) { }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            suspend fun assertOnlyEmbeddedFallback() {
                val uri = requireNotNull(scanner.scanWithStatus(listOf(source), true, true).songs.single().artUri)
                val reference = requireNotNull(ServerArtworkUri.parse(uri))
                assertTrue(reference.embedded)
                assertEquals("Music/song.flac", reference.artworkId)
                assertTrue(directory.resolve("network_artwork_v1").listFiles().orEmpty().isEmpty())
            }
            assertOnlyEmbeddedFallback()
            servedTag = null
            assertOnlyEmbeddedFallback()
            servedTag = "\"old\""
            bytes = byteArrayOf(1, 2)
            assertOnlyEmbeddedFallback()
            bytes = byteArrayOf(1, 2, 3)
            val art = requireNotNull(scanner.scanWithStatus(listOf(source), true, true).songs.single().artUri)
            assertArrayEquals(byteArrayOf(1, 2, 3), File(requireNotNull(art.path)).readBytes())
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test fun changingAccountDoesNotReuseAnotherAccountsArtwork(): Unit = runBlocking {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(base.cacheDir, "artwork-scope-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
        }
        val id = UUID.randomUUID().toString()
        val first = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user-a", "credential-a-$id")
        val second = first.copy(username = "user-b", credentialKey = "credential-b-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val artworkA = byteArrayOf(1, 2, 3)
        val artworkB = byteArrayOf(4, 5, 6)
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Complete(listOf(
                NetworkFileEntry("Music/song.flac", false, sizeBytes = 0, modifiedAtMs = 1),
                NetworkFileEntry("Music/cover.jpg", false, sizeBytes = 3, modifiedAtMs = 1, etag = "\"same\""),
            ))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle {
                val bytes = if (credentials.username == "user-a") artworkA else artworkB
                return NetworkReadHandle(ByteArrayInputStream(bytes), bytes.size.toLong(),
                    webDavRevision = NetworkWebDavRevision("\"same\"", bytes.size.toLong())) { }
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        try {
            sources.upsert(first)
            credentials.put(id, first.credentialKey, NetworkCredentials("user-a", "secret"))
            val inventory = NetworkInventoryStore(context, db.networkInventoryDao())
            val scanner = NetworkLibraryScanner(context, registry, inventory)
            val firstArt = requireNotNull(scanner.scanWithStatus(listOf(first), true, true).songs.single().artUri)
            assertArrayEquals(artworkA, File(requireNotNull(firstArt.path)).readBytes())
            sources.upsert(second)
            credentials.put(id, second.credentialKey, NetworkCredentials("user-b", "secret"))
            inventory.remove(id)
            val secondArt = requireNotNull(scanner.scanWithStatus(listOf(second), true, true).songs.single().artUri)
            assertNotEquals(firstArt, secondArt)
            assertArrayEquals(artworkB, File(requireNotNull(secondArt.path)).readBytes())
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(first.credentialKey)
            credentials.remove(second.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }
}
