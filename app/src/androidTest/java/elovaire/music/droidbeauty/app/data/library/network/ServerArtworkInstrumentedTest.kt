package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkGradientCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.ResponseBody
import okhttp3.MediaType
import okio.BufferedSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerArtworkInstrumentedTest {
    @Test
    fun embeddedArtworkPreservesEscapingAndOptionalSize() {
        val source = NetworkLibrarySource("dav", "Library", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "music", "user", "key")
        val path = "Artist + Album/01 & #?%=🎵.flac"
        for (size in listOf(null, 0L, 1024L)) {
            val uri = ServerArtworkUri.createEmbedded(source, 1, 2, path, size, 3)
            val parsed = requireNotNull(ServerArtworkUri.parse(uri))
            assertEquals(path, parsed.artworkId)
            assertEquals(size?.takeIf { it > 0 }, parsed.embeddedSize)
            assertEquals(serverInventoryScope(source), parsed.sourceScope)
        }
    }

    @Test
    fun artworkQueryRequiresEveryFieldExactlyOnce() {
        val source = NetworkLibrarySource("server", "NAS", NetworkLibraryProtocol.Jellyfin,
            "https://nas.example", "", "user", "key")
        val artwork = ServerArtworkUri.create(source, 1, 2, "a+b & c", 3)
        assertEquals("a+b & c", ServerArtworkUri.parse(artwork)?.artworkId)
        assertNull(ServerArtworkUri.parse(artwork.buildUpon().appendQueryParameter("artwork", "other").build()))
        assertNull(ServerArtworkUri.parse(artwork.buildUpon().appendQueryParameter("extra", "1").build()))
        val duplicate = artwork.encodedQuery!!.replace("inventoryGeneration=", "sourceGeneration=")
        assertNull(ServerArtworkUri.parse(artwork.buildUpon().encodedQuery(duplicate).build()))
    }

    @Test
    fun clientsRequestAuthenticatedArtworkAndRejectNonImages() {
        val image = byteArrayOf(1, 2, 3)
        var imageResponse = true
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            when (request.url.encodedPath) {
                "/rest/getOpenSubsonicExtensions.view" -> response(chain.request(), 404, byteArrayOf(), "application/json")
                "/rest/getCoverArt.view" -> {
                    assertEquals("cover/opaque", request.url.queryParameter("id"))
                    assertEquals("384", request.url.queryParameter("size"))
                    assertEquals("user", request.url.queryParameter("u"))
                    response(request, 200, image, if (imageResponse) "image/png" else "text/xml")
                }
                "/Items/album/Images/Primary" -> {
                    assertEquals("384", request.url.queryParameter("maxWidth"))
                    assertEquals("384", request.url.queryParameter("maxHeight"))
                    assertTrue(request.header("Authorization")!!.contains("Token=\"token\""))
                    response(request, 200, image, "image/jpeg")
                }
                else -> throw IOException("Unexpected fixture request")
            }
        }.build()
        OpenSubsonicClient("https://server.example", "user", "secret", http).use { client ->
            assertArrayEquals(image, client.artwork("cover/opaque", 384))
            imageResponse = false
            assertThrows(IOException::class.java) { client.artwork("cover/opaque", 384) }
        }
        JellyfinClient("https://server.example", "device", http).use { client ->
            assertArrayEquals(image, client.artwork(JellyfinSession("user", "token"), "album", 384))
        }
    }

    @Test
    fun oversizedArtworkIsRejectedBeforeReadingItsBody() {
        val body = object : ResponseBody() {
            override fun contentType(): MediaType = "image/png".toMediaType()
            override fun contentLength(): Long = 8L * 1024 * 1024 + 1
            override fun source(): BufferedSource = throw AssertionError("Oversized body must not be read")
        }
        val request = okhttp3.Request.Builder().url("https://server.example/art").build()
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
            .message("fixture").body(body).build()
        assertThrows(IOException::class.java) { readServerArtwork(response) }
    }

    @Test
    fun artworkReadAndPurgeDoNotFollowSymbolicLinks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val cache = ServerArtworkDiskCache(context)
        val ref = ServerArtworkReference(id, "scope", 1, 1, "cover", 2)
        val source = context.filesDir.resolve("server_artwork_v1").resolve(networkFingerprint(id))
        val fixture = context.cacheDir.resolve("art-$id").apply { mkdirs() }
        val original = fixture.resolve("original").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            cache.store(ref, byteArrayOf(3)) { true }
            val cached = source.resolve(networkFingerprint(ref.sourceScope)).listFiles()!!.single()
            assertTrue(cached.delete())
            java.nio.file.Files.createSymbolicLink(cached.toPath(), original.toPath())
            assertNull(cache.read(ref))
            java.nio.file.Files.delete(cached.toPath())
            val scope = checkNotNull(cached.parentFile)
            java.nio.file.Files.delete(scope.toPath())
            java.nio.file.Files.createSymbolicLink(scope.toPath(), fixture.toPath())
            val linkedFile = fixture.resolve(cached.name).apply { writeBytes(byteArrayOf(7)) }
            assertNull(cache.read(ref))
            assertThrows(IOException::class.java) { cache.store(ref, byteArrayOf(4)) { true } }
            cache.remove(ref)
            assertArrayEquals(byteArrayOf(7), linkedFile.readBytes())
            cache.purgeSource(id)
            assertArrayEquals(byteArrayOf(1, 2), original.readBytes())
        } finally {
            cache.purgeSource(id)
            fixture.deleteRecursively()
        }
    }

    @Test
    fun diskArtworkSurvivesRecreationAndPurgesOnlyItsSource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key-$id")
        val reference = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(source, 1, 1, "album", 7)))
        val other = reference.copy(sourceId = UUID.randomUUID().toString())
        val cache = ServerArtworkDiskCache(context)
        try {
            cache.store(reference, byteArrayOf(1, 2, 3)) { true }
            cache.store(other, byteArrayOf(4, 5)) { true }
            assertArrayEquals(byteArrayOf(1, 2, 3), ServerArtworkDiskCache(context).read(reference))
            assertNull(cache.read(reference.copy(sourceScope = "a".repeat(64))))
            assertNull(cache.read(reference.copy(inventoryGeneration = 8)))
            cache.store(reference, byteArrayOf(9)) { false }
            assertArrayEquals(byteArrayOf(1, 2, 3), cache.read(reference))
            cache.purgeSource(id)
            assertNull(cache.read(reference))
            assertArrayEquals(byteArrayOf(4, 5), cache.read(other))
        } finally {
            cache.purgeSource(id)
            cache.purgeSource(other.sourceId)
        }
    }

    @Test
    fun sourceChangeDuringDiskWriteCannotPublishArtwork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key-$id")
        val reference = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(source, 1, 1, "album", 1)))
        val cache = ServerArtworkDiskCache(context)
        val writing = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val current = AtomicBoolean(true)
        val checks = AtomicInteger()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val write = executor.submit {
                cache.store(reference, byteArrayOf(1, 2, 3)) {
                    if (checks.incrementAndGet() == 2) { writing.countDown(); check(resume.await(5, TimeUnit.SECONDS)) }
                    current.get()
                }
            }
            assertTrue(writing.await(5, TimeUnit.SECONDS))
            current.set(false)
            resume.countDown()
            write.get(5, TimeUnit.SECONDS)
            assertNull(cache.read(reference))
        } finally {
            resume.countDown()
            executor.shutdownNow()
            cache.purgeSource(id)
        }
    }

    @Test
    fun diskArtworkEvictsOldEntriesAtTheFileLimit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key-$id")
        var now = 1_000_000L
        val clock = object : AppClock {
            override fun wallTimeMs(): Long = now
            override fun elapsedTimeMs(): Long = now
        }
        val cache = ServerArtworkDiskCache(context, clock)
        fun reference(index: Int) = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(source, 1, 1, "cover-$index", 1)))
        try {
            repeat(257) { index ->
                now += 1_000
                cache.store(reference(index), byteArrayOf(1)) { true }
            }
            assertNull(cache.read(reference(0)))
            assertArrayEquals(byteArrayOf(1), cache.read(reference(256)))
        } finally { cache.purgeSource(id) }
    }

    @Test
    fun diskArtworkCleansAnInterruptedTemporaryFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key-$id")
        val reference = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(source, 1, 1, "cover", 1)))
        val directory = context.filesDir.resolve("server_artwork_v1").resolve(networkFingerprint(id))
            .resolve(networkFingerprint(reference.sourceScope))
        check(directory.mkdirs())
        val interrupted = directory.resolve("interrupted.tmp").apply { writeBytes(byteArrayOf(1, 2)) }
        val cache = ServerArtworkDiskCache(context)
        try {
            cache.store(reference, byteArrayOf(3)) { true }
            assertFalse(interrupted.exists())
            assertArrayEquals(byteArrayOf(3), cache.read(reference))
        } finally { cache.purgeSource(id) }
    }

    @Test
    fun sourceChangesPurgeArtworkOnlyWhenItsScopeChanges(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key-$id")
        val secret = NetworkCredentials("user", "secret")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val journal = NetworkSourceMutationJournal(context)
        val cache = ServerArtworkDiskCache(context)
        var lateArtworkKey: String? = null
        val backend = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?,
                purpose: NetworkReadPurpose): ServerOriginalRead = throw IOException("Not used")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> backend })
        val coordinator = NetworkSourceCoordinator(sources, { credentials }, { registry },
            NetworkInventoryStore(context, database.networkInventoryDao()), journal, purgeServerArtwork = { sourceId ->
                cache.purgeSource(sourceId)
                lateArtworkKey?.let { ArtworkBitmapCache.put(it, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) }
            })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, secret)
            val original = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(source, 1, 1, "album", 1)))
            cache.store(original, byteArrayOf(1)) { true }
            val inventory = ServerLibraryInventory(database.networkInventoryDao())
            inventory.merge(source, listOf(RemoteMusicTrack("track", null, "Title", "Artist", "Album", 1000, 1, "album")))
            inventory.recordWalk(source, 1000)
            coordinator.save(source.copy(name = "Renamed"), secret)
            assertArrayEquals(byteArrayOf(1), cache.read(original))
            assertEquals(listOf("track"), inventory.load(source).map { it.itemId })
            assertEquals(1L, inventory.generation(source))
            val selected = source.copy(name = "Renamed", serverLibraryId = "library-a")
            coordinator.save(selected, secret)
            assertNull(cache.read(original))
            val selectedArt = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(selected, 1, 1, "album", 1)))
            cache.store(selectedArt, byteArrayOf(2)) { true }
            val selectedUri = ServerArtworkUri.create(selected, 1, 1, "album", 1)
            lateArtworkKey = requireNotNull(artworkRequestKey(selectedUri, 384, ArtworkPurpose.UiLarge)).cacheKey
            coordinator.remove(selected)
            assertNull(cache.read(selectedArt))
            assertNull(ArtworkBitmapCache[lateArtworkKey])
        } finally {
            registry.release()
            cache.purgeSource(id)
            journal.clear(id)
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test
    fun interruptedSourceRemovalPurgesArtworkDuringRecovery(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val journal = NetworkSourceMutationJournal(context)
        val cache = ServerArtworkDiskCache(context)
        val reference = requireNotNull(ServerArtworkUri.parse(ServerArtworkUri.create(source, 1, 1, "cover", 1)))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            cache.store(reference, byteArrayOf(1)) { true }
            journal.prepareRemove(source)
            var invalidatedAfterRemoval = 0
            try {
                journal.recover(sources, credentials, NetworkInventoryStore(context, database.networkInventoryDao()),
                    invalidateRuntime = { if (sources.sources.value.none { it.id == id }) invalidatedAfterRemoval++ },
                    purgeServerArtwork = { throw IOException("fixture purge failure") })
                throw AssertionError("Purge failure must keep the mutation pending")
            } catch (_: IOException) { }
            assertEquals(1, invalidatedAfterRemoval)
            assertTrue(journal.pending().any { it.sourceId == id })
            journal.recover(sources, credentials, NetworkInventoryStore(context, database.networkInventoryDao()),
                purgeServerArtwork = cache::purgeSource)
            assertNull(cache.read(reference))
            assertTrue(journal.pending().none { it.sourceId == id })
        } finally {
            cache.purgeSource(id)
            journal.clear(id)
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }

    @Test
    fun artworkIdentityAndCacheFollowSourceAndCredentials(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var changeCredentialsDuringRead = false
        val backend = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?,
                purpose: NetworkReadPurpose): ServerOriginalRead = throw IOException("Not used")
            override fun artwork(itemId: String, size: Int): ByteArray {
                if (changeCredentialsDuringRead) credentials.put(id, source.credentialKey, NetworkCredentials("user", "changed again"))
                return "$itemId:$size".toByteArray()
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> backend })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = ServerArtworkUri.create(source, registry.sourceGeneration(id), registry.credentialGeneration(source), "cover/id", 1)
            val reference = requireNotNull(ServerArtworkUri.parse(uri))
            assertEquals("cover/id", reference.artworkId)
            val selected = ServerArtworkUri.create(source.copy(serverLibraryId = "library-a"),
                registry.sourceGeneration(id), registry.credentialGeneration(source), "cover/id", 1)
            assertFalse(registry.isCurrentServerArtwork(requireNotNull(ServerArtworkUri.parse(selected))))
            assertFalse(uri.toString().contains("secret"))
            assertNull(ServerArtworkUri.parse(uri.buildUpon().appendQueryParameter("artwork", "other").build()))
            assertArrayEquals("cover/id:384".toByteArray(), registry.serverArtworkBlocking(reference, 384))
            val key = requireNotNull(artworkRequestKey(uri, 384, ArtworkPurpose.UiLarge)).cacheKey
            ArtworkBitmapCache.put(key, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
            val gradientKey = "$key|gradient|fixture"
            ArtworkGradientCache.putGradient(gradientKey, listOf(1, 2))
            val revision = ArtworkGradientCache.invalidationRevision.value
            registry.invalidate(id)
            assertNull(ArtworkBitmapCache[key])
            assertNull(ArtworkGradientCache.gradient(gradientKey))
            assertTrue(ArtworkGradientCache.invalidationRevision.value > revision)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "new secret"))
            assertTrue(registry.isCurrentServerArtwork(reference))
            assertArrayEquals("cover/id:384".toByteArray(), registry.serverArtworkBlocking(reference, 384))
            changeCredentialsDuringRead = true
            assertThrows(IOException::class.java) { registry.serverArtworkBlocking(reference, 384) }
            sources.upsert(source.copy(credentialKey = "replacement-$id"))
            assertFalse(registry.isCurrentServerArtwork(reference))
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    private fun response(request: okhttp3.Request, code: Int, bytes: ByteArray, type: String): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(bytes.toResponseBody(type.toMediaType())).build()
}
