package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventorySourceEntity
import elovaire.music.droidbeauty.app.data.library.db.NetworkScanDirectoryEntity
import elovaire.music.droidbeauty.app.data.library.db.NetworkScanEpochEntity
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.LibraryRepository
import elovaire.music.droidbeauty.app.data.library.LibraryScanCoordinator
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.MediaStoreScanner
import elovaire.music.droidbeauty.app.data.library.SafTreeLibraryScanner
import elovaire.music.droidbeauty.app.core.AppBackgroundWorkPolicy
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import java.io.File
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkScanCheckpointInstrumentedTest {
    @Test fun reconciliationDoesNotRemoveEntriesOutsideTheConfiguredRoot(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = db.networkInventoryDao()
            val song = Song(id = 7, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
                releaseYear = null, genre = "", audioFormat = "FLAC", audioQuality = null, fileName = "song.flac",
                albumId = 1, durationMs = 0, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                uri = NetworkResourceUri.create("source", "Music2/song.flac"), artUri = null)
            val outside = NetworkInventoryEntry(NetworkFileEntry("Music2/song.flac", false), song).toEntity("source", 1)
            val inside = NetworkInventoryEntry(NetworkFileEntry("Music/old.flac", false), song).toEntity("source", 1)
            dao.upsertNetworkInventorySource(NetworkInventorySourceEntity("source", 1, 0, "Available", "location"))
            dao.upsertNetworkInventory(listOf(outside, inside))
            val epoch = NetworkScanEpochEntity("source", "epoch", "scope", "location", 1, 0)
            val root = NetworkScanDirectoryEntity("source", "Music", 0, false)
            assertTrue(dao.beginNetworkScan(epoch, root))
            assertTrue(dao.commitNetworkScanDirectory(epoch, root, emptyList(), emptyList()))
            assertTrue(dao.finishNetworkScan(requireNotNull(dao.networkScanEpoch("source")), "Music", 100))
            assertEquals(listOf("Music2/song.flac"), dao.networkInventory("source").map { it.relativePath })
        } finally { db.close() }
    }

    @Test fun revokedPermissionPreventsReconciliation(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val allowed = AtomicBoolean(true)
        val fs = object : NetworkFileSystem {
            override val supportsDirectoryListing = true
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(
                listOf(NetworkFileEntry("Music/legacy.flac", false, sizeBytes = 0)), "entry-budget")
            override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                directory: String): List<NetworkDirectoryChild> {
                allowed.set(false)
                return emptyList()
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("No media reads")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            localNetworkAccessAllowed = allowed::get)
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            assertEquals(setOf(id), scanner.scanWithStatus(listOf(source), true, false).continuationSourceIds)
            val interrupted = scanner.scanWithStatus(listOf(source), enrichMetadata = true)
            assertFalse(interrupted.isComplete)
            assertEquals(listOf("Music/legacy.flac"), db.networkInventoryDao().networkInventory(id).map { it.relativePath })
            assertEquals(0L, db.networkInventoryDao().networkInventorySource(id)?.committedAtMs)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
        }
    }

    @Test fun metadataCheckpointRejectsStaleInventoryAndPendingTraversal(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = db.networkInventoryDao()
            assertTrue(dao.networkPathFollows("Music/\uD800\uDC00.mp3", "Music/\uE000.mp3"))
            val epoch = NetworkScanEpochEntity("source", "epoch", "scope", "location", null, null)
            val root = NetworkScanDirectoryEntity("source", "Music", 0, false)
            assertTrue(dao.beginNetworkScan(epoch, root))
            assertFalse(dao.commitNetworkScanMetadata(epoch, "Music/a.mp3", emptyList()))
            assertTrue(dao.commitNetworkScanDirectory(epoch, root, emptyList(), emptyList()))
            val finished = requireNotNull(dao.networkScanEpoch("source"))
            assertTrue(dao.commitNetworkScanMetadata(finished, "Music/a.mp3", emptyList()))
            val metadataEpoch = requireNotNull(dao.networkScanEpoch("source"))
            dao.upsertNetworkInventorySource(NetworkInventorySourceEntity("source", 2, 0, "Available", "location"))
            assertFalse(dao.commitNetworkScanMetadata(metadataEpoch, null, emptyList()))
            assertEquals("Music/a.mp3", dao.networkScanEpoch("source")?.metadataAfterPath)
        } finally { db.close() }
    }

    @Test fun metadataBatchesResumeAfterReopenAndSkipFailedItemsForThisPass(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.mp3").use { it.readBytes() }
        val id = UUID.randomUUID().toString()
        val name = "metadata-checkpoint-${UUID.randomUUID()}.db"
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val tracks = (0 until 35).map { index ->
            NetworkFileEntry("Music/track%02d.mp3".format(index), false,
                sizeBytes = if (index == 0) 0 else bytes.size.toLong(), modifiedAtMs = 1)
        }
        val fs = object : NetworkFileSystem {
            override val supportsDirectoryListing = true
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(emptyList(), "entry-budget")
            override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                directory: String) = tracks.map { NetworkDirectoryChild(it, false) }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle {
                val end = if (length < 0) bytes.size else minOf(bytes.size.toLong(), position + length).toInt()
                val segment = bytes.copyOfRange(position.toInt(), end)
                return NetworkReadHandle(ByteArrayInputStream(segment), segment.size.toLong()) { }
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        fun open() = Room.databaseBuilder(context, ElovaireDatabase::class.java, name).build()
        var db = open()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            var scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            assertEquals(setOf(id), scanner.scanWithStatus(listOf(source), true, false).continuationSourceIds)
            assertTrue(scanner.scanWithStatus(listOf(source), enrichMetadata = false).continuationSourceIds.isEmpty())
            val first = scanner.scanWithStatus(listOf(source), enrichMetadata = true)
            assertEquals(setOf(id), first.continuationSourceIds)
            assertEquals("Music/track31.mp3", db.networkInventoryDao().networkScanEpoch(id)?.metadataAfterPath)
            db.close()
            db = open()
            scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            val resumed = scanner.scanWithStatus(listOf(source), enrichMetadata = false)
            assertFalse(resumed.isComplete)
            assertEquals(setOf(id), resumed.continuationSourceIds)
            assertNull(db.networkInventoryDao().networkScanEpoch(id)?.metadataAfterPath)
            assertEquals(34, resumed.songs.count { it.metadataResolved })
            assertFalse(resumed.songs.single { it.fileName == "track00.mp3" }.metadataResolved)
            scanner.scanWithStatus(listOf(source), enrichMetadata = false)
            val reconciled = scanner.scanWithStatus(listOf(source), enrichMetadata = true)
            assertTrue(reconciled.isComplete)
            assertEquals(34, reconciled.songs.count { it.metadataResolved })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun repositoryAutomaticallyContinuesCheckpointBatches(): Unit = runBlocking {
        verifyRepositoryCheckpointContinuation(recreateScanner = false)
    }

    @Test fun repositoryContinuesCheckpointAfterScannerRecreation(): Unit = runBlocking {
        verifyRepositoryCheckpointContinuation(recreateScanner = true)
    }

    private suspend fun verifyRepositoryCheckpointContinuation(recreateScanner: Boolean) {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.mp3").use { it.readBytes() }
        val directory = File(base.cacheDir, "checkpoint-repository-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
        }
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val fixtureName = if (recreateScanner) "song.flac" else "song.mp3"
        val fixtureSize = if (recreateScanner) 0L else bytes.size.toLong()
        val fs = object : NetworkFileSystem {
            override val supportsDirectoryListing = true
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(
                listOf(NetworkFileEntry("Music/legacy.mp3", false, sizeBytes = fixtureSize, modifiedAtMs = 1)), "entry-budget")
            override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                directory: String): List<NetworkDirectoryChild> = if (directory == "Music") {
                (0 until 35).map { NetworkDirectoryChild(NetworkFileEntry("Music/album%02d".format(it), true), true) }
            } else listOf(NetworkDirectoryChild(NetworkFileEntry("$directory/$fixtureName", false,
                sizeBytes = fixtureSize, modifiedAtMs = 1), false))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle {
                val end = if (length < 0) bytes.size else minOf(bytes.size.toLong(), position + length).toInt()
                val segment = bytes.copyOfRange(position.toInt(), end)
                return NetworkReadHandle(ByteArrayInputStream(segment), segment.size.toLong()) { }
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        var networkScanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
        val localScanner = MediaStoreScanner(context).apply {
            setLibraryFolders(listOf(LibraryFolderSelection(null, directory.absolutePath, "Fixture")))
        }
        val coordinator = LibraryScanCoordinator(localScanner, SafTreeLibraryScanner(context), { networkScanner })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = LibraryRepository(context, coordinator, scope,
            AppBackgroundWorkPolicy(MutableStateFlow(true)), backendEventSink = NoOpBackendEventSink)
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            if (recreateScanner) {
                assertEquals(setOf(id), networkScanner.scanWithStatus(listOf(source), true, false).continuationSourceIds)
                assertEquals(setOf(id), networkScanner.scanWithStatus(listOf(source), enrichMetadata = false).continuationSourceIds)
                networkScanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            }
            coordinator.setNetworkSources(listOf(source))
            withContext(Dispatchers.Main) { repository.start(); repository.onPermissionChanged(true) }
            val result = withTimeoutOrNull(30_000) { repository.contentState.first { state ->
                state.songs.count { NetworkResourceUri.sourceId(it.uri) == id && (recreateScanner || it.metadataResolved) } == 35 &&
                    state.songs.none { it.fileName == "legacy.mp3" }
            } }
            check(result != null) { "state=${repository.scanState.value}; songs=${repository.contentState.value.songs.size}; epoch=${db.networkInventoryDao().networkScanEpoch(id)}; pending=${db.networkInventoryDao().nextNetworkScanDirectory(id)}" }
            if (recreateScanner) withTimeout(30_000) { repository.scanState.first { it.isAuthoritative } }
            assertNull(db.networkInventoryDao().nextNetworkScanDirectory(id))
        } finally {
            withContext(Dispatchers.Main) { repository.release() }
            scope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test fun removedSourceCannotCommitAResumedDirectory(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fs = object : NetworkFileSystem {
            override val supportsDirectoryListing = true
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(
                listOf(NetworkFileEntry("Music/legacy.flac", false)), "entry-budget")
            override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                directory: String): List<NetworkDirectoryChild> {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                return listOf(NetworkDirectoryChild(NetworkFileEntry("Music/late.flac", false), false))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            assertEquals(setOf(id), scanner.scanWithStatus(listOf(source), true, false).continuationSourceIds)
            val pending = async(Dispatchers.IO) { scanner.scanWithStatus(listOf(source), enrichMetadata = false) }
            assertTrue(withContext(Dispatchers.IO) { entered.await(10, TimeUnit.SECONDS) })
            sources.remove(id)
            release.countDown()
            assertTrue(withTimeout(10_000) { pending.await() }.songs.isEmpty())
            assertEquals(listOf("Music/legacy.flac"), db.networkInventoryDao().networkInventory(id).map { it.relativePath })
        } finally {
            release.countDown()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
        }
    }

    @Test fun failedDirectoryRemainsPendingAndResumesWithoutLosingPriorEntries(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var fail = true
        val fs = object : NetworkFileSystem {
            override val supportsDirectoryListing = true
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(
                listOf(NetworkFileEntry("Music/legacy.flac", false, sizeBytes = 0)), "entry-budget")
            override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                directory: String): List<NetworkDirectoryChild> {
                if (directory == "Music") return listOf(NetworkDirectoryChild(NetworkFileEntry("Music/album", true), true))
                if (fail) { fail = false; throw NetworkRemoteIoException(RemoteIoFailureKind.Permission, "denied") }
                return listOf(NetworkDirectoryChild(NetworkFileEntry("Music/album/song.flac", false, sizeBytes = 0), false))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val availability = mutableListOf<NetworkProbeResult>()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()),
                onAvailabilityChanged = { _, status -> availability.add(status) })
            assertEquals(setOf(id), scanner.scanWithStatus(listOf(source), true, false).continuationSourceIds)
            val interrupted = scanner.scanWithStatus(listOf(source), enrichMetadata = false)
            assertTrue(interrupted.continuationSourceIds.isEmpty())
            assertEquals(NetworkAvailability.Unavailable, availability.last().availability)
            assertEquals("Music/album", db.networkInventoryDao().nextNetworkScanDirectory(id)?.path)
            val resumed = scanner.scanWithStatus(listOf(source), enrichMetadata = false)
            assertFalse(resumed.isComplete)
            assertEquals(2, resumed.songs.size)
            assertEquals(NetworkAvailability.Available, availability.last().availability)
            val restarting = scanner.scanWithStatus(listOf(source), enrichMetadata = true)
            assertFalse(restarting.isComplete)
            assertEquals(setOf(id), restarting.continuationSourceIds)
            assertTrue(restarting.songs.any { it.fileName == "legacy.flac" })
            val complete = scanner.scanWithStatus(listOf(source), enrichMetadata = true)
            assertTrue(complete.isComplete)
            assertEquals(listOf("song.flac"), complete.songs.map { it.fileName })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
        }
    }

    @Test fun cappedScanContinuesAcrossDatabaseReopenWithoutDeletingUnseenTracks(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "scan-resume-${UUID.randomUUID()}.db"
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val fs = object : NetworkFileSystem {
            override val supportsDirectoryListing = true
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(
                listOf(NetworkFileEntry("Music/legacy.flac", false)), "entry-budget")
            override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                directory: String): List<NetworkDirectoryChild> = if (directory == "Music") {
                (0 until 35).map { NetworkDirectoryChild(NetworkFileEntry("Music/album%02d".format(it), true), true) }
            } else listOf(NetworkDirectoryChild(NetworkFileEntry("$directory/song.flac", false), false))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("Metadata is disabled")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        fun open() = Room.databaseBuilder(context, ElovaireDatabase::class.java, name).build()
        var db = open()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val first = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
                .scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertFalse(first.isComplete)
            assertEquals(setOf(id), first.continuationSourceIds)
            db.close()
            db = open()
            val resumed = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            val batch = resumed.scanWithStatus(listOf(source), enrichMetadata = false)
            assertFalse(batch.isComplete)
            assertEquals(setOf(id), batch.continuationSourceIds)
            assertEquals(32, batch.songs.size)
            val finished = resumed.scanWithStatus(listOf(source), enrichMetadata = false)
            assertFalse(finished.isComplete)
            assertTrue(finished.continuationSourceIds.isEmpty())
            assertEquals(36, finished.songs.size)
            assertTrue(finished.songs.any { it.fileName == "legacy.flac" })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun frontierSurvivesReopenAndRejectsStaleEpochs(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "scan-checkpoint-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, ElovaireDatabase::class.java, name).build()
        var db = open()
        val epoch = NetworkScanEpochEntity("source", "epoch-1", "account-scope", "location", null, null)
        val root = NetworkScanDirectoryEntity("source", "Music", 0, false)
        val child = NetworkScanDirectoryEntity("source", "Music/album", 1, false)
        val song = Song(id = 7, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "FLAC", audioQuality = null, fileName = "song.flac",
            albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
            uri = NetworkResourceUri.create("source", "Music/song.flac"), artUri = null)
        val entry = NetworkInventoryEntry(NetworkFileEntry("Music/song.flac", false), song).toEntity("source", 1)
        try {
            val dao = db.networkInventoryDao()
            assertTrue(dao.beginNetworkScan(epoch, root))
            assertTrue(dao.commitNetworkScanDirectory(epoch, root, listOf(child, child), listOf(entry)))
            assertFalse(dao.commitNetworkScanDirectory(epoch, root, listOf(child), emptyList()))
            db.close()
            db = open()
            val reopened = db.networkInventoryDao()
            val resumed = requireNotNull(reopened.networkScanEpoch("source"))
            assertEquals(1L, resumed.inventoryGeneration)
            assertEquals(child, reopened.nextNetworkScanDirectory("source"))
            assertFalse(reopened.finishNetworkScan(resumed, "Music", 100))
            assertEquals(listOf("Music/song.flac"), reopened.networkInventory("source").map { it.relativePath })
            val invalidChild = NetworkScanDirectoryEntity("source", "outside", 2, false)
            assertTrue(runCatching { reopened.commitNetworkScanDirectory(resumed, child, listOf(invalidChild), emptyList()) }.isFailure)
            assertEquals(child, reopened.nextNetworkScanDirectory("source"))
            assertEquals(1L, reopened.networkInventorySource("source")?.generation)
            reopened.upsertNetworkInventorySource(NetworkInventorySourceEntity("source", 2, 55, "Available", "location"))
            assertFalse(reopened.commitNetworkScanDirectory(resumed, child, emptyList(), emptyList()))
            assertFalse(reopened.finishNetworkScan(resumed, "Music", 100))
            assertEquals(child, reopened.nextNetworkScanDirectory("source"))
            assertEquals(55L, reopened.networkInventorySource("source")?.committedAtMs)
            reopened.removeNetworkInventory("source")
            assertNull(reopened.networkScanEpoch("source"))
            assertNull(reopened.nextNetworkScanDirectory("source"))
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
