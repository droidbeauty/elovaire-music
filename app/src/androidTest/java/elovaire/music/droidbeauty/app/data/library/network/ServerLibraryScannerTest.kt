package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import elovaire.music.droidbeauty.app.data.library.db.ServerLibraryTrackEntity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.ServerScanCheckpointEntity
import elovaire.music.droidbeauty.app.data.library.db.ServerScanChangedException
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendResourceTracker
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType

@RunWith(AndroidJUnit4::class)
class ServerLibraryScannerTest {
    @Test
    fun networkReferencesRejectDuplicateAndConflictingFields() {
        val item = NetworkResourceUri.createItem("server", "a&b + c")
        val file = NetworkResourceUri.create("server", "Music/A+B & C.flac")
        assertEquals("a&b + c", NetworkResourceUri.itemId(item))
        assertEquals("Music/A+B & C.flac", NetworkResourceUri.path(file))
        for (uri in listOf(item, file)) {
            for (name in listOf("item", "path")) {
                assertEquals(null, NetworkResourceUri.resource(uri.buildUpon().appendQueryParameter(name, "x").build()))
            }
        }
    }

    @Test
    fun sharedCoversStayScopedAndFallbackAlbumIdsRemainStable() {
        val source = NetworkLibrarySource("server", "NAS", NetworkLibraryProtocol.Jellyfin,
            "https://nas.example", "", "user", "key")
        val track = ServerLibraryTrackEntity("server", "1", "a".repeat(64), null,
            "Track", "Artist", "Album", 1000, 1, "cover")
        val songs = listOf(track, track.copy(itemId = "2"), track.copy(itemId = "3", sourceScope = "b".repeat(64)))
            .toServerSongs(source, 1, 2, 3)
        val album = networkFingerprint("6:Artist5:Album")
        val expected = NetworkSourceIdentity.songId(serverSongIdentityScope(source), "", "server-album:$album")
        assertTrue(songs.all { it.albumId == expected })
        assertEquals(songs[0].artUri, songs[1].artUri)
        assertFalse(songs[0].artUri == songs[2].artUri)
    }

    @Test
    fun invalidatedServerSessionPreservesItsCloseFailure(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val secret = NetworkCredentials("user", "secret")
        val closeFailure = IOException("fixture close failure")
        lateinit var registry: NetworkFileSystemRegistry
        registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            registry.invalidate(id)
            val backend = fixture { }
            object : RemoteMusicSource by backend {
                override fun close() { throw closeFailure }
            }
        })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, secret)
            val failure = assertThrows(NetworkRemoteIoException::class.java) { registry.serverSourceBlocking(source, secret) }
            assertEquals(listOf(closeFailure), failure.suppressed.toList())
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun repeatedJellyfinAuthenticationFailureStopsAfterOneRetry(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val secret = NetworkCredentials("user", "secret")
        var sessions = 0
        var closed = 0
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            sessions++
            object : RemoteMusicSource {
                override fun probe(): Unit = throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "expired")
                override fun close() { closed++ }
                override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
                override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead =
                    throw IOException("Not used")
            }
        })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, secret)
            assertEquals(NetworkAvailability.AuthenticationRequired, registry.probeBlocking(source, secret).availability)
            assertEquals(2, sessions)
            assertEquals(2, closed)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun invalidatingOneSourceDoesNotCloseAnotherSourceSession(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val suffix = UUID.randomUUID().toString()
        val first = NetworkLibrarySource("Aa$suffix", "First", NetworkLibraryProtocol.Jellyfin, "https://first.example", "", "user", "first-$suffix")
        val second = NetworkLibrarySource("BB$suffix", "Second", NetworkLibraryProtocol.Jellyfin, "https://second.example", "", "user", "second-$suffix")
        val secret = NetworkCredentials("user", "secret")
        val closed = mutableListOf<String>()
        var creations = 0
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { source, _ ->
            creations++
            val backend = fixture { }
            object : RemoteMusicSource by backend { override fun close() { closed += source.id } }
        })
        try {
            assertEquals(first.id.hashCode(), second.id.hashCode())
            sources.upsert(first)
            sources.upsert(second)
            credentials.put(first.id, first.credentialKey, secret)
            credentials.put(second.id, second.credentialKey, secret)
            registry.serverSourceBlocking(first, secret)
            val secondSession = registry.serverSourceBlocking(second, secret)
            registry.invalidate(first.id)
            assertEquals(listOf(first.id), closed)
            assertTrue(secondSession === registry.serverSourceBlocking(second, secret))
            assertEquals(2, creations)
        } finally {
            registry.release()
            sources.remove(first.id)
            sources.remove(second.id)
            credentials.remove(first.credentialKey)
            credentials.remove(second.credentialKey)
        }
    }

    @Test
    fun invalidatedInFlightSessionIsClosedAndNeverPublished(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val secret = NetworkCredentials("user", "secret")
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val closed = AtomicInteger()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            entered.countDown()
            check(proceed.await(5, TimeUnit.SECONDS))
            val backend = fixture { }
            object : RemoteMusicSource by backend { override fun close() { closed.incrementAndGet() } }
        })
        val executor = Executors.newSingleThreadExecutor()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, secret)
            val result = executor.submit<Boolean> {
                try { registry.serverSourceBlocking(source, secret); false } catch (_: IOException) { true }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            registry.invalidate(id)
            proceed.countDown()
            assertTrue(result.get(5, TimeUnit.SECONDS))
            assertEquals(1, closed.get())
        } finally {
            proceed.countDown()
            executor.shutdownNow()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun concurrentRequestsShareOneServerSession(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val secret = NetworkCredentials("user", "secret")
        val starts = CountDownLatch(8)
        val creations = AtomicInteger()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            creations.incrementAndGet()
            check(starts.await(5, TimeUnit.SECONDS))
            fixture { }
        })
        val executor = Executors.newFixedThreadPool(8)
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, secret)
            val results = List(8) { executor.submit<RemoteMusicSource> {
                starts.countDown()
                registry.serverSourceBlocking(source, secret)
            } }.map { it.get(10, TimeUnit.SECONDS) }
            assertEquals(1, creations.get())
            assertTrue(results.all { it === results.first() })
        } finally {
            executor.shutdownNow()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun jellyfinProbeRenewsAnExpiredSessionAndChecksTheServer(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val secret = NetworkCredentials("user", "secret")
        var sessions = 0
        var probes = 0
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            val session = ++sessions
            object : RemoteMusicSource {
                override fun probe() {
                    probes++
                    if (session == 1) throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "expired")
                }
                override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
                override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead =
                    throw IOException("Not used")
            }
        })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, secret)
            assertEquals(NetworkAvailability.Available, registry.probeBlocking(source, secret).availability)
            assertEquals(2, sessions)
            assertEquals(2, probes)
            assertEquals(NetworkAvailability.Available, registry.probeBlocking(source, secret).availability)
            assertEquals(3, probes)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun cancelledServerWalkStopsWaitingForCapacity(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val waiting = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        val tracker = object : BackendResourceTracker by NoOpBackendResourceTracker {
            override fun adjust(kind: BackendResourceKind, delta: Int) {
                if (kind == BackendResourceKind.WaitingNetworkBackgroundRead && delta == 1 && attempts.incrementAndGet() == 4) {
                    waiting.complete(Unit)
                }
            }
        }
        val registry = NetworkFileSystemRegistry(NetworkLibrarySourceStore(context), NetworkCredentialStore(context), emptyMap(),
            resourceTracker = tracker)
        val gates = List(3) { CompletableDeferred<Unit>() }
        val acquired = List(3) { CompletableDeferred<Unit>() }
        val holders = List(3) { index -> async {
            registry.withServerListingPermit { acquired[index].complete(Unit); gates[index].await() }
        } }
        try {
            withTimeout(5_000) { acquired.forEach { it.await() } }
            val blocked = async { registry.withServerListingPermit { Unit } }
            withTimeout(5_000) { waiting.await() }
            withTimeout(5_000) { blocked.cancelAndJoin() }
        } finally {
            gates.forEach { it.complete(Unit) }
            holders.forEach { it.await() }
            registry.release()
        }
    }

    @Test
    fun cancelledServerWalkReleasesItsListingPermit(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = NetworkFileSystemRegistry(NetworkLibrarySourceStore(context), NetworkCredentialStore(context), emptyMap())
        try {
            val entered = CompletableDeferred<Unit>()
            val cancelled = async { registry.withServerListingPermit { entered.complete(Unit); awaitCancellation() } }
            entered.await()
            cancelled.cancelAndJoin()
            val gates = List(3) { CompletableDeferred<Unit>() }
            val acquired = List(3) { CompletableDeferred<Unit>() }
            val holders = List(3) { index -> async {
                registry.withServerListingPermit { acquired[index].complete(Unit); gates[index].await() }
            } }
            withTimeout(5_000) { acquired.forEach { it.await() } }
            gates.forEach { it.complete(Unit) }
            holders.forEach { it.await() }
        } finally {
            registry.release()
        }
    }

    @Test
    fun cancelledServerScanDoesNotBecomeARecoverableListingFailure(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        val scanner = NetworkLibraryScanner(
            context, registry, NetworkInventoryStore(context, database.networkInventoryDao()),
            serverSourceProvider = { _, _ -> fixture { throw CancellationException("fixture cancelled") } },
        )
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            try {
                scanner.scanWithStatus(listOf(source), forceRefresh = true)
                fail("Cancellation was treated as a recoverable listing failure")
            } catch (cancelled: CancellationException) {
                assertEquals("fixture cancelled", cancelled.message)
            }
        } finally {
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun selectedJellyfinLibraryDoesNotExposeAnotherLibraryInventory(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val inventory = NetworkInventoryStore(context, database.networkInventoryDao()).serverLibrary
        try {
            inventory.merge(source, listOf(track("all-libraries")))
            val selected = source.copy(serverLibraryId = "library-a")
            assertTrue(inventory.load(selected).isEmpty())
            inventory.merge(selected, listOf(track("selected")))
            assertEquals(listOf("selected"), inventory.load(selected).map { it.itemId })
            assertEquals(listOf("all-libraries"), inventory.load(source).map { it.itemId })
            assertEquals(OfflineMediaIdentity.itemKey(source, NetworkResourceReference.ServerItem("selected")),
                OfflineMediaIdentity.itemKey(selected, NetworkResourceReference.ServerItem("selected")))
        } finally {
            database.close()
        }
    }

    @Test
    fun jellyfinScanRenewsAnExpiredSessionAndRestartsTheWalk(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        var sessions = 0
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            val session = ++sessions
            fixture { visit ->
                visit(listOf(track("first")))
                if (session == 1) throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "expired")
                visit(listOf(track("second")))
            }
        })
        val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, database.networkInventoryDao()))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val result = scanner.scanWithStatus(listOf(source), forceRefresh = true)
            assertTrue(result.isComplete)
            assertEquals(setOf("first", "second"), result.songs.mapNotNull { NetworkResourceUri.itemId(it.uri) }.toSet())
            assertEquals(2, sessions)
        } finally {
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun reusesServerSessionOnlyWhileSourceAndCredentialsRemainCurrent(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var creations = 0
        var closed = 0
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            creations++
            val backend = fixture { }
            object : RemoteMusicSource by backend {
                override fun close() { closed++ }
            }
        })
        try {
            sources.upsert(source)
            val first = NetworkCredentials("user", "first")
            credentials.put(id, source.credentialKey, first)
            registry.serverSourceBlocking(source, first)
            registry.serverSourceBlocking(source, first)
            assertEquals(1, creations)
            assertThrows(IOException::class.java) {
                registry.serverSourceBlocking(source, NetworkCredentials("user", "different"))
            }
            val second = NetworkCredentials("user", "second")
            credentials.put(id, source.credentialKey, second)
            registry.serverSourceBlocking(source, second)
            assertEquals(2, creations)
            assertEquals(1, closed)
            registry.invalidate(id)
            assertEquals(2, closed)
            registry.serverSourceBlocking(source, second)
            assertEquals(3, creations)
        } finally {
            registry.release()
            assertEquals(3, closed)
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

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
            var walks = 0
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, database.networkInventoryDao()),
                serverSourceProvider = { _, _ -> fixture { visit ->
                    walks++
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
                assertTrue(complete.songs.all { it.releaseYear == 2021 && it.genre == "Jazz" && it.discNumber == 2 &&
                    it.audioFormat == "FLAC" && it.albumArtist == "Album Artist" })
                assertTrue(complete.songs.all { song ->
                    song.artUri?.let(ServerArtworkUri::parse)?.let { it.sourceId == id && it.artworkId == "cover-id" &&
                        registry.isCurrentServerArtwork(it) } == true
                })
                val ids = complete.songs.associate { NetworkResourceUri.itemId(it.uri) to it.id }
                fail = true
                assertTrue(scanner.scanWithStatus(listOf(source)).isComplete)
                assertEquals(1, walks)
                val incomplete = scanner.scanWithStatus(listOf(source), forceRefresh = true)
                assertFalse(incomplete.isComplete)
                assertEquals(ids, incomplete.songs.associate { NetworkResourceUri.itemId(it.uri) to it.id })
                assertTrue(scanner.staleSourceIds(listOf(source), System.currentTimeMillis()).contains(id))
                fail = false
                val refreshed = scanner.scanWithStatus(listOf(source), forceRefresh = true)
                assertTrue(refreshed.isComplete)
                assertEquals(ids, refreshed.songs.associate { NetworkResourceUri.itemId(it.uri) to it.id })
                assertTrue(refreshed.songs.zip(complete.songs).all { (new, old) -> new.artUri != old.artUri })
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
            assertEquals(listOf("first"), inventory.serverLibrary.load(source).map { it.itemId })
            assertTrue(inventory.serverLibrary.load(source.copy(username = "different-account")).isEmpty())
        } finally {
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    private fun track(id: String) = RemoteMusicTrack(id, "album/id", id, "Artist", "Album", 1000, 1, "cover-id",
        2021, "Jazz", 2, "flac", "Album Artist")

    private fun fixture(block: suspend (suspend (List<RemoteMusicTrack>) -> Unit) -> Unit): RemoteMusicSource =
        object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = block(visit)
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead =
                throw IOException("Not used")
        }
}

@RunWith(AndroidJUnit4::class)
class ServerIndexCheckpointTest {
    @Test
    fun staleIndexerCannotOverwriteOrClearANewerCheckpoint(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        try {
            val dao = database.networkInventoryDao()
            val old = ServerScanCheckpointEntity("source", "old-epoch", "scope", 0, 0, "", null, null, null, null)
            val replacement = old.copy(epochId = "new-epoch")
            assertTrue(dao.resetServerScan("source", null, old))
            assertTrue(dao.resetServerScan("source", old, replacement))
            assertFalse(dao.resetServerScan("source", old, null))
            val failure = runCatching { dao.commitServerScanPage(old, old.copy(offset = 1), listOf("item"), emptyList()) }.exceptionOrNull()
            assertTrue(failure is ServerScanChangedException)
            assertEquals(replacement, dao.serverScanCheckpoint("source"))
        } finally { database.close() }
    }

    @Test
    fun jellyfinIndexResumesAcrossLibrariesAndRejectsChangedPageCounts(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        var changed = false
        val requests = mutableListOf<Pair<String, Int>>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = when (request.url.encodedPath) {
                "/UserViews" -> """{"Items":[{"Id":"b","Name":"B","CollectionType":"music"},{"Id":"a","Name":"A","CollectionType":"music"}]}"""
                "/Items" -> {
                    val bucket = requireNotNull(request.url.queryParameter("ParentId"))
                    val offset = requireNotNull(request.url.queryParameter("StartIndex")).toInt()
                    requests += bucket to offset
                    val total = if (bucket == "a") if (changed) 13 else 12 else 3
                    val item = if (offset >= total) "" else {
                        val itemId = if (offset == 0) "shared" else "$bucket-$offset"
                        """{"Id":"$itemId","Name":"Track $offset"}"""
                    }
                    """{"TotalRecordCount":$total,"Items":[$item]}"""
                }
                else -> throw AssertionError("Unexpected Jellyfin request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val backend = JellyfinMusicSource(JellyfinClient(source.server, "device", http), JellyfinSession("user", "token"))
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
        fun scanner() = NetworkLibraryScanner(context, registry, inventory, serverSourceProvider = { _, _ -> backend })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val first = scanner().scanWithStatus(listOf(source), forceRefresh = true)
            assertFalse(first.isComplete)
            assertEquals(10, first.songs.size)
            assertEquals("a", database.networkInventoryDao().serverScanCheckpoint(id)?.bucketId)
            var result = scanner().scanWithStatus(listOf(source))
            var attempts = 0
            while (!result.isComplete && attempts++ < 10) result = scanner().scanWithStatus(listOf(source))
            assertTrue(result.isComplete)
            assertEquals(14, result.songs.size)
            assertTrue(requests.contains("b" to 0))
            assertEquals(null, database.networkInventoryDao().serverScanCheckpoint(id))
            assertFalse(scanner().scanWithStatus(listOf(source), forceRefresh = true).isComplete)
            changed = true
            val incomplete = scanner().scanWithStatus(listOf(source))
            assertFalse(incomplete.isComplete)
            assertEquals(14, incomplete.songs.size)
            assertEquals(null, database.networkInventoryDao().serverScanCheckpoint(id))
        } finally {
            backend.close()
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun subsonicIndexResumesAcrossDatabaseReopenAndVerifiesEveryPage(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val databaseName = "server-scan-$id"
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val offsets = mutableListOf<Int>()
        var changed = false
        var failOffset: Int? = null
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val extension = request.url.encodedPath.endsWith("getOpenSubsonicExtensions.view")
            val offset = request.url.queryParameter("songOffset")?.toIntOrNull()
            if (offset != null) offsets += offset
            val payload = if (extension) "{}" else if (offset != null && offset < 22) {
                val itemId = if (changed && offset == 9) "replacement" else "track-$offset"
                """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"$itemId","title":"Track $offset"}]}}}"""
            } else """{"subsonic-response":{"status":"ok","searchResult3":{}}}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (extension) 404 else if (offset == failOffset) 503 else 200)
                .message("fixture").body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val backend = OpenSubsonicMusicSource(OpenSubsonicClient(source.server, "user", "secret", http))
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        var database = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            fun scanner() = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, database.networkInventoryDao()),
                serverSourceProvider = { _, _ -> backend })
            val first = scanner().scanWithStatus(listOf(source), forceRefresh = true)
            assertFalse(first.isComplete)
            assertEquals(setOf(id), first.continuationSourceIds)
            assertEquals(10, first.songs.size)
            failOffset = 10
            val failed = scanner().scanWithStatus(listOf(source))
            assertFalse(failed.isComplete)
            assertEquals(10, failed.songs.size)
            assertEquals(10, database.networkInventoryDao().serverScanCheckpoint(id)?.offset)
            failOffset = null
            database.close()
            database = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
            var result = scanner().scanWithStatus(listOf(source))
            var attempts = 0
            while (!result.isComplete && attempts++ < 10) result = scanner().scanWithStatus(listOf(source))
            assertTrue(result.isComplete)
            assertEquals((0 until 22).map { "track-$it" }.toSet(), result.songs.mapNotNull { NetworkResourceUri.itemId(it.uri) }.toSet())
            assertTrue(offsets.count { it == 0 } >= 2)
            assertTrue(offsets.contains(9))
            assertEquals(null, database.networkInventoryDao().serverScanCheckpoint(id))
            assertFalse(scanner().scanWithStatus(listOf(source), forceRefresh = true).isComplete)
            changed = true
            val interrupted = scanner().scanWithStatus(listOf(source))
            assertFalse(interrupted.isComplete)
            assertEquals(22, interrupted.songs.size)
            assertEquals(null, database.networkInventoryDao().serverScanCheckpoint(id))
            changed = false
            assertFalse(scanner().scanWithStatus(listOf(source), forceRefresh = true).isComplete)
            assertFalse(scanner().scanWithStatus(listOf(source)).isComplete)
            assertFalse(scanner().scanWithStatus(listOf(source)).isComplete)
            changed = true
            val changedDuringVerification = scanner().scanWithStatus(listOf(source))
            assertFalse(changedDuringVerification.isComplete)
            assertEquals(22, changedDuringVerification.songs.size)
            assertEquals(null, database.networkInventoryDao().serverScanCheckpoint(id))
        } finally {
            backend.close()
            registry.release()
            database.close()
            context.deleteDatabase(databaseName)
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }
}
