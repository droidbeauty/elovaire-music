package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventoryDao
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventoryEntity
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventorySourceEntity
import java.util.UUID
import java.io.IOException
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkScanCommitRaceInstrumentedTest {
    @Test fun localInventoryFailureDoesNotReportRemoteSourceUnavailable(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val failingDao = object : NetworkInventoryDao by database.networkInventoryDao() {
            override suspend fun networkInventorySnapshot(sourceId: String): Pair<NetworkInventorySourceEntity?, List<NetworkInventoryEntity>> {
                throw SQLiteException("fixture database failure")
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        val availability = CopyOnWriteArrayList<NetworkProbeResult>()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, failingDao),
                onAvailabilityChanged = { _, value -> availability += value })
            assertEquals(false, scanner.scanWithStatus(listOf(source), true, false).isComplete)
            assertTrue(availability.isEmpty())
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test fun olderMetadataFailureCannotReplaceNewerAvailability(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val availability = CopyOnWriteArrayList<NetworkProbeResult>()
        val tracker = object : BackendResourceTracker {
            override fun acquire(kind: BackendResourceKind): Closeable {
                if (kind == BackendResourceKind.ActiveMetadataRead) {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    throw IOException("old metadata failure")
                }
                return Closeable { }
            }
            override fun set(kind: BackendResourceKind, count: Int) = Unit
            override fun adjust(kind: BackendResourceKind, delta: Int) = Unit
            override fun snapshot(): Map<String, Int> = emptyMap()
            override fun clear() = Unit
        }
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Complete(
                listOf(NetworkFileEntry("track.flac", false, sizeBytes = 10, modifiedAtMs = 1)))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Fixture does not read media")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
            val scanner = NetworkLibraryScanner(context, registry, inventory,
                onAvailabilityChanged = { _, value -> availability += value }, resourceTracker = tracker)
            val older = async(Dispatchers.IO) { scanner.scanWithStatus(listOf(source), true, true) }
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            assertTrue(scanner.scanWithStatus(listOf(source), true, false).isComplete)
            release.countDown()
            assertEquals(false, withTimeout(10_000) { older.await() }.isComplete)
            assertEquals(listOf(NetworkAvailability.Available), availability.map { it.availability })
            assertTrue(inventory.hasFreshListing(source, System.currentTimeMillis()))
        } finally {
            release.countDown()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test fun olderFailedScanCannotReplaceNewerAvailability(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val availability = CopyOnWriteArrayList<NetworkProbeResult>()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult {
                if (calls.incrementAndGet() == 1) {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    throw IOException("old connection failed")
                }
                return NetworkListingResult.Complete(listOf(NetworkFileEntry("new.flac", false, sizeBytes = 10, modifiedAtMs = 1)))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
            val scanner = NetworkLibraryScanner(context, registry, inventory, onAvailabilityChanged = { _, value -> availability += value })
            val older = async(Dispatchers.IO) { scanner.scanWithStatus(listOf(source), true, false) }
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            assertTrue(scanner.scanWithStatus(listOf(source), true, false).isComplete)
            release.countDown()
            assertEquals(false, withTimeout(10_000) { older.await() }.isComplete)
            assertEquals(listOf(NetworkAvailability.Available), availability.map { it.availability })
            assertTrue(inventory.hasFreshListing(source, System.currentTimeMillis()))
        } finally {
            release.countDown()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test fun scanCannotOverwriteVerifiedTagEditsMadeDuringListing(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val listingEntered = CountDownLatch(1)
        val releaseListing = CountDownLatch(1)
        val calls = AtomicInteger()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult {
                if (calls.incrementAndGet() == 2) {
                    listingEntered.countDown()
                    check(releaseListing.await(10, TimeUnit.SECONDS))
                }
                return NetworkListingResult.Complete(listOf(NetworkFileEntry("track.flac", false, sizeBytes = 10, modifiedAtMs = 1)))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
            val availability = CopyOnWriteArrayList<NetworkProbeResult>()
            val scanner = NetworkLibraryScanner(context, registry, inventory, onAvailabilityChanged = { _, value -> availability += value })
            val initial = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            val pending = async(Dispatchers.IO) { scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false) }
            assertTrue(listingEntered.await(10, TimeUnit.SECONDS))
            inventory.applyVerifiedTags(source, listOf(initial.songs.single().copy(title = "Verified edit")))
            releaseListing.countDown()
            val result = withTimeout(10_000) { pending.await() }
            assertEquals(false, result.isComplete)
            assertEquals("Verified edit", inventory.load(source).single().song.title)
            assertEquals("Verified edit", result.songs.single().title)
            assertEquals(1, availability.size)
        } finally {
            releaseListing.countDown()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test fun olderOverlappingScanCannotOverwriteNewerInventory(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val calls = AtomicInteger()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult {
                val old = calls.incrementAndGet() == 1
                if (old) {
                    firstEntered.countDown()
                    check(releaseFirst.await(10, TimeUnit.SECONDS))
                }
                return NetworkListingResult.Complete(listOf(NetworkFileEntry(if (old) "old.flac" else "new.flac",
                    false, sizeBytes = 10, modifiedAtMs = 1)))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
            val availability = CopyOnWriteArrayList<NetworkProbeResult>()
            val scanner = NetworkLibraryScanner(context, registry, inventory, onAvailabilityChanged = { _, value -> availability += value })
            val older = async(Dispatchers.IO) { scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false) }
            assertTrue(firstEntered.await(10, TimeUnit.SECONDS))
            val newer = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertTrue(newer.isComplete)
            releaseFirst.countDown()
            val oldResult = withTimeout(10_000) { older.await() }
            assertEquals(false, oldResult.isComplete)
            assertEquals(listOf("new.flac"), inventory.load(source).map { it.entry.path })
            assertEquals(newer.songs.map { it.uri }, oldResult.songs.map { it.uri })
            assertEquals(1, availability.size)
        } finally {
            releaseFirst.countDown()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test fun sourceRemovalWaitsForInventoryCommitAndLeavesNoStaleInventory(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.networkInventoryDao()
        val commitEntered = CompletableDeferred<Unit>()
        val releaseCommit = CompletableDeferred<Unit>()
        val mutationRequested = CompletableDeferred<Unit>()
        val mutationEntered = CompletableDeferred<Unit>()
        val delayedDao = object : NetworkInventoryDao by dao {
            override suspend fun replaceNetworkInventory(source: NetworkInventorySourceEntity, entries: List<NetworkInventoryEntity>) {
                commitEntered.complete(Unit)
                releaseCommit.await()
                dao.replaceNetworkInventory(source, entries)
            }
        }
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Complete(
                listOf(NetworkFileEntry("track.flac", false, sizeBytes = 10, modifiedAtMs = 1)))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, delayedDao))
            val scan = async(Dispatchers.IO) { scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false) }
            withTimeout(10_000) { commitEntered.await() }
            val removal = async(Dispatchers.IO) {
                mutationRequested.complete(Unit)
                OfflineItemCoordination.withSource(id) {
                    mutationEntered.complete(Unit)
                    sources.remove(id)
                    dao.removeNetworkInventory(id)
                }
            }
            withTimeout(10_000) { mutationRequested.await() }
            assertNull(withTimeoutOrNull(500) { mutationEntered.await() })
            releaseCommit.complete(Unit)
            assertTrue(withTimeout(10_000) { scan.await() }.isComplete)
            withTimeout(10_000) { removal.await() }
            assertNull(dao.networkInventorySource(id))
            assertEquals(emptyList<NetworkInventoryEntity>(), dao.networkInventory(id))
        } finally {
            releaseCommit.complete(Unit)
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }
}
