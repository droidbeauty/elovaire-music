package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventorySourceEntity
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class NetworkPartialFreshnessInstrumentedTest {
    @Test fun legacyInventoryMigratesIntoTheDatabaseWithoutOverwritingIt(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("legacy-inventory-${UUID.randomUUID()}").apply { mkdirs() }
        val isolatedContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = directory
        }
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val source = NetworkLibrarySource("source", "NAS", NetworkLibraryProtocol.Smb,
            "nas.example", "Music", "user", "credential")
        val legacyFile = directory.resolve("network_library_cache_v1.json")
        fun writeLegacy(title: String) {
            val song = JSONObject().put("id", 1).put("title", title)
                .put("uri", NetworkResourceUri.create(source.id, "Music/song.flac").toString())
            legacyFile.writeText(JSONObject().put("sources", JSONObject().put(source.id, JSONArray().put(song)))
                .put("lastSuccessfulScan", JSONObject().put(source.id, 123L)).toString())
        }
        try {
            writeLegacy("Original")
            val inventory = NetworkInventoryStore(isolatedContext, db.networkInventoryDao())
            val migrated = inventory.loadSnapshot(source)
            assertEquals("Original", migrated.entries.single().song.title)
            assertEquals(123L, migrated.token?.committedAtMs)
            writeLegacy("Changed")
            assertEquals("Original", inventory.load(source).single().song.title)
            assertTrue(legacyFile.isFile)
        } finally {
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test fun legacyImportCannotOverwriteNewerInventory(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = db.networkInventoryDao()
            val newer = NetworkInventorySourceEntity("source", 4, 200, "Available", "location")
            dao.upsertNetworkInventorySource(newer)
            val legacy = newer.copy(generation = 1, committedAtMs = 100)
            assertFalse(dao.importLegacyNetworkInventory(legacy, emptyList()))
            assertEquals(newer, dao.networkInventorySource("source"))
            dao.removeNetworkInventory("source")
            assertTrue(dao.importLegacyNetworkInventory(legacy, emptyList()))
            assertEquals(legacy, dao.networkInventorySource("source"))
        } finally { db.close() }
    }

    @Test fun incompleteListingCannotMixInventoryFromAnotherSourceLocation(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val old = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "old.example", "Music", "user", "test-$id")
        val replacement = old.copy(server = "new.example")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult = if (source.server == old.server) {
                NetworkListingResult.Complete(listOf(NetworkFileEntry("old.flac", false, sizeBytes = 10, modifiedAtMs = 1)))
            } else NetworkListingResult.Incomplete(listOf(NetworkFileEntry("new.flac", false, sizeBytes = 10, modifiedAtMs = 1)), "limit")
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(old)
            credentials.put(id, old.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, db.networkInventoryDao())
            val scanner = NetworkLibraryScanner(context, registry, inventory)
            assertTrue(scanner.scanWithStatus(listOf(old), true, false).isComplete)
            sources.upsert(replacement)
            assertFalse(scanner.scanWithStatus(listOf(replacement), true, false).isComplete)
            assertTrue(inventory.load(replacement).isEmpty())
            assertEquals(listOf("old.flac"), inventory.load(old).map { it.entry.path })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(old.credentialKey)
            db.close()
        }
    }

    @Test fun incompleteListingsPersistObservedEntriesWithoutDeletingUnseenOnes(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val a = NetworkFileEntry("a.flac", false, sizeBytes = 10, modifiedAtMs = 1)
        val b = NetworkFileEntry("b.flac", false, sizeBytes = 20, modifiedAtMs = 1)
        var calls = 0
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult = when (++calls) {
                1 -> NetworkListingResult.Incomplete(listOf(a), "directory-failure",
                    NetworkRemoteIoException(RemoteIoFailureKind.Permission, "denied"))
                2 -> NetworkListingResult.Incomplete(listOf(b), "limit")
                3 -> throw IOException("offline")
                else -> NetworkListingResult.Complete(listOf(b))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, db.networkInventoryDao())
            val availability = mutableListOf<NetworkProbeResult>()
            val scanner = NetworkLibraryScanner(context, registry, inventory,
                onAvailabilityChanged = { _, result -> availability.add(result) })
            assertFalse(scanner.scanWithStatus(listOf(source), true, false).isComplete)
            assertEquals(NetworkAvailability.Unavailable, availability.last().availability)
            assertEquals(listOf("a.flac"), inventory.load(source).map { it.entry.path })
            assertFalse(scanner.scanWithStatus(listOf(source), true, false).isComplete)
            val reopened = NetworkInventoryStore(context, db.networkInventoryDao())
            assertEquals(listOf("a.flac", "b.flac"), reopened.load(source).map { it.entry.path })
            val olderPartial = reopened.loadSnapshot(source)
            assertFalse(reopened.hasFreshListing(source, System.currentTimeMillis()))
            val offline = scanner.scanWithStatus(listOf(source), true, false)
            assertFalse(offline.isComplete)
            assertEquals(2, offline.songs.size)
            assertTrue(scanner.scanWithStatus(listOf(source), true, false).isComplete)
            assertFalse(reopened.retainPartial(source, olderPartial.token, olderPartial.entries))
            assertEquals(listOf("b.flac"), reopened.load(source).map { it.entry.path })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
        }
    }

    @Test fun emptyFirstListingCreatesFreshInventoryState(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, maxEntries: Int, maxDepth: Int) =
                NetworkListingResult.Complete(emptyList())
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("No tracks")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, db.networkInventoryDao())
            val result = NetworkLibraryScanner(context, registry, inventory).scanWithStatus(listOf(source), true, false)
            assertTrue(result.isComplete)
            assertTrue(inventory.hasFreshListing(source, System.currentTimeMillis()))
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
        }
    }

    @Test fun oldIncompleteListingCannotInvalidateNewerInventory(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val source = NetworkLibrarySource("source", "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
            val dao = db.networkInventoryDao()
            val fingerprint = NetworkSourceIdentity.locationFingerprint(source)
            dao.upsertNetworkInventorySource(NetworkInventorySourceEntity(source.id, 1, 100, "Available", fingerprint))
            val store = NetworkInventoryStore(context, dao)
            val token = store.freshnessToken(source)
            dao.upsertNetworkInventorySource(NetworkInventorySourceEntity(source.id, 2, 200, "Available", fingerprint))
            store.invalidateFreshness(source, token)
            assertEquals(200L, dao.networkInventorySource(source.id)?.committedAtMs)
            val beforeRefresh = store.freshnessToken(source)
            dao.upsertNetworkInventorySource(NetworkInventorySourceEntity(source.id, 2, 201, "Available", fingerprint))
            store.invalidateFreshness(source, beforeRefresh)
            assertEquals(201L, dao.networkInventorySource(source.id)?.committedAtMs)
            val beforeSameTimestampRefresh = store.freshnessToken(source)
            store.refresh(source, NetworkAvailability.Available, 201)
            store.invalidateFreshness(source, beforeSameTimestampRefresh)
            assertEquals(201L, dao.networkInventorySource(source.id)?.committedAtMs)
            val beforeInvalidation = store.freshnessToken(source)
            store.invalidateFreshness(source, store.freshnessToken(source))
            assertEquals(0L, dao.networkInventorySource(source.id)?.committedAtMs)
            assertTrue(checkNotNull(store.freshnessToken(source)).generation > checkNotNull(beforeInvalidation).generation)
        } finally { db.close() }
    }

    @Test fun incompleteForcedListingPreservesInventoryAndRequiresAnotherListing(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        var calls = 0
        val a = NetworkFileEntry("a.flac", false, sizeBytes = 10, modifiedAtMs = 1)
        val b = NetworkFileEntry("b.flac", false, sizeBytes = 20, modifiedAtMs = 1)
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult {
                calls++
                if (calls == 4) throw IOException("fixture timeout")
                return if (calls == 2) NetworkListingResult.Incomplete(listOf(a), "fixture-limit")
                else NetworkListingResult.Complete(listOf(a, b))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, db.networkInventoryDao())
            val scanner = NetworkLibraryScanner(context, registry, inventory)
            val initial = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertTrue(initial.isComplete)
            assertTrue(inventory.hasFreshListing(source, System.currentTimeMillis()))
            val partial = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertFalse(partial.isComplete)
            assertEquals(initial.songs.map { it.uri }.toSet(), partial.songs.map { it.uri }.toSet())
            assertEquals(initial.songs.map { it.uri }.toSet(), inventory.load(source).map { it.song.uri }.toSet())
            assertFalse(inventory.hasFreshListing(source, System.currentTimeMillis()))
            assertTrue(scanner.scanWithStatus(listOf(source), enrichMetadata = false).isComplete)
            assertEquals(3, calls)
            val failed = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertFalse(failed.isComplete)
            assertEquals(initial.songs.map { it.uri }.toSet(), failed.songs.map { it.uri }.toSet())
            assertFalse(inventory.hasFreshListing(source, System.currentTimeMillis()))
            assertTrue(scanner.scanWithStatus(listOf(source), enrichMetadata = false).isComplete)
            assertEquals(5, calls)
            credentials.remove(source.credentialKey)
            assertFalse(scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false).isComplete)
            assertFalse(inventory.hasFreshListing(source, System.currentTimeMillis()))
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            assertTrue(scanner.scanWithStatus(listOf(source), enrichMetadata = false).isComplete)
            assertEquals(6, calls)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
        }
    }
}
