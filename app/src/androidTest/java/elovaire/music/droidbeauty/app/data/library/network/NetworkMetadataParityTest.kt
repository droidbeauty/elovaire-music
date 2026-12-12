package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.audio.AudioTagIO
import elovaire.music.droidbeauty.app.data.audio.EmbeddedTagMetadataReader
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import elovaire.music.droidbeauty.app.data.artwork.loadEmbeddedNetworkArtwork
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.AndroidArtwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkMetadataParityTest {
    @Test
    fun scannedNetworkTrackLoadsEmbeddedArtworkAndRejectsChangedCredentials() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("network-art-", ".mp3", context.cacheDir)
        val image = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        var bytes = byteArrayOf()
        var rangeReads = 0
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, maxEntries: Int, maxDepth: Int) =
                NetworkListingResult.Complete(listOf(NetworkFileEntry("song.mp3", false, bytes.size.toLong(), 1L)))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, path: String, position: Long, length: Long): NetworkReadHandle {
                if (length >= 0) rangeReads++
                val end = if (length < 0) bytes.size else minOf(bytes.size.toLong(), position + length).toInt()
                val segment = bytes.copyOfRange(position.toInt(), end)
                return NetworkReadHandle(ByteArrayInputStream(segment), segment.size.toLong()) { }
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.mp3")
                .use { input -> file.outputStream().use(input::copyTo) }
            image.eraseColor(0xff336699.toInt())
            val encoded = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            AudioTagIO.edit(file) { tag ->
                tag.deleteArtworkField()
                tag.setField(AndroidArtwork().apply { binaryData = encoded; mimeType = "image/png"; pictureType = 3; width = 32; height = 32 })
            }
            bytes = file.readBytes()
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
            val song = NetworkLibraryScanner(context, registry, inventory).scanWithStatus(listOf(source), true, true).songs.single()
            val stored = requireNotNull(ServerArtworkUri.parse(requireNotNull(song.artUri)))
            assertTrue(stored.embedded)
            val currentUri = ServerArtworkUri.createEmbedded(source,
                registry.sourceGeneration(id), registry.credentialGeneration(source), stored.artworkId, stored.embeddedSize, stored.inventoryGeneration)
            val current = requireNotNull(ServerArtworkUri.parse(currentUri))
            val result = requireNotNull(loadEmbeddedNetworkArtwork(registry, current, 96, ArtworkPurpose.UiLarge, BackendResourceRegistry) { true })
            assertEquals(0xff336699.toInt(), result.getPixel(result.width / 2, result.height / 2))
            assertTrue(rangeReads > 0)
            val unknownSize = requireNotNull(loadEmbeddedNetworkArtwork(registry, current.copy(embeddedSize = null),
                96, ArtworkPurpose.UiLarge, BackendResourceRegistry) { true })
            assertEquals(0xff336699.toInt(), unknownSize.getPixel(unknownSize.width / 2, unknownSize.height / 2))
            val key = requireNotNull(artworkRequestKey(currentUri, 96, ArtworkPurpose.UiLarge)).cacheKey
            ArtworkBitmapCache.put(key, result)
            registry.invalidate(id)
            assertNull(ArtworkBitmapCache[key])
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "new secret"))
            assertNull(loadEmbeddedNetworkArtwork(registry, current, 96, ArtworkPurpose.UiLarge, BackendResourceRegistry) { true })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            image.recycle()
            file.delete()
        }
    }

    @Test
    fun boundedFlacMp4VorbisAndWavTagsUseTheLocalParser() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav, "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var bytes = byteArrayOf()
        var fetched = 0L
        var opens = 0
        val etag = "\"fixture\""
        var changeRevision = false
        val fileSystem = WebDavNetworkFileSystem(connectionFactory = { url ->
            opens++
            object : java.net.HttpURLConnection(url) {
                val range get() = getRequestProperty("Range")?.substringAfter('=')
                val start get() = range?.substringBefore('-')?.toInt() ?: 0
                val end get() = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(bytes.lastIndex) ?: bytes.lastIndex
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (range == null) 200 else 206
                override fun getContentLengthLong() = end - start + 1L
                override fun getHeaderField(name: String?) = when (name) {
                    "ETag" -> if (changeRevision && opens > 1) "\"changed\"" else etag
                    "Content-Range" -> "bytes $start-$end/${bytes.size}"
                    "Content-Length" -> contentLengthLong.toString()
                    else -> null
                }
                override fun getInputStream(): java.io.InputStream {
                    fetched += contentLengthLong
                    return ByteArrayInputStream(bytes, start, end - start + 1)
                }
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fileSystem))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            for (extension in listOf("flac", "m4a", "ogg", "wav")) {
                val original = File.createTempFile("metadata-original-", ".$extension", context.cacheDir)
                try {
                    InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.$extension")
                        .use { input -> original.outputStream().use(input::copyTo) }
                    val sourceBytes = original.readBytes()
                    val padding = 2 * 1024 * 1024
                    bytes = if (extension == "flac") {
                        ByteArray(sourceBytes.size + padding).also { sourceBytes.copyInto(it) }
                    } else if (extension == "ogg") {
                        ByteArray(sourceBytes.size + padding).also {
                            sourceBytes.copyInto(it)
                            sourceBytes.copyInto(it, it.size - sourceBytes.size)
                        }
                    } else if (extension == "wav") {
                        ByteArray(sourceBytes.size + padding).also {
                            sourceBytes.copyInto(it, 0, 0, 36)
                            sourceBytes.copyInto(it, 36, 110, sourceBytes.size)
                            sourceBytes.copyInto(it, sourceBytes.size + padding - 74, 36, 110)
                            ByteBuffer.wrap(it, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(it.size - 8)
                            ByteBuffer.wrap(it, 40, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(4410 + padding)
                        }
                    } else {
                        val moovOffset = 4504
                        ByteArray(sourceBytes.size + padding).also {
                            sourceBytes.copyInto(it, 0, 0, moovOffset)
                            sourceBytes.copyInto(it, moovOffset + padding, moovOffset)
                            ByteBuffer.wrap(it, 36, 4).putInt(4468 + padding)
                        }
                    }
                    val reader = NetworkMetadataReader(registry, context)
                    val entry = NetworkFileEntry("song.$extension", false, sizeBytes = bytes.size.toLong())
                    val reference = requireNotNull(reader.read(source, entry))
                    repeat(13) { sample ->
                        fetched = 0
                        opens = 0
                        val start = System.nanoTime()
                        val actual = reader.read(source, entry.copy(etag = etag), force = true)
                        val elapsed = System.nanoTime() - start
                        android.util.Log.i("NetworkProjection", "$extension ${bytes.size} $sample $elapsed $fetched $opens")
                        assertEquals(reference, actual)
                        assertTrue("$extension fetched $fetched bytes", fetched in 1..bytes.size / 5L)
                    }
                    opens = 0
                    changeRevision = true
                    assertNull(reader.read(source, entry.copy(etag = etag), force = true))
                    changeRevision = false
                    val probe = RangeMediaDataSource(
                        registry, source, entry.copy(etag = etag), bytes.size.toLong(),
                        maxReadBytes = 1L, validateMetadata = true,
                    )
                    probe.use {
                        val failure = runCatching { it.bytes(0, 1) }.exceptionOrNull()
                        assertTrue(failure is NetworkRangeUnsupportedException)
                        assertTrue(!it.checkRevision())
                    }
                    val reserve = maxOf(512L * 1024L * 1024L, context.cacheDir.totalSpace / 20L)
                    val result = NetworkMetadataReader(registry, context, availableSpace = { reserve + 1024 * 1024L })
                        .read(source, NetworkFileEntry("song.$extension", false, sizeBytes = bytes.size.toLong()))
                    assertEquals(EmbeddedTagMetadataReader(context).read(original.absolutePath), result?.embedded)
                    assertTrue("Missing embedded tags in $extension", result?.embedded != null)
                } finally {
                    original.delete()
                }
            }
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun remoteTagsMatchLocalParserAndForcedScanRereadsUnchangedRevision() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("nas-tags-", ".mp3", context.cacheDir)
        InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.mp3").use { input ->
            file.outputStream().use(input::copyTo)
        }
        AudioTagIO.edit(file) {
            it.setField(FieldKey.TITLE, "Title One")
            it.setField(FieldKey.COMMENT, "Book description")
        }
        var bytes = file.readBytes()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, maxEntries: Int, maxDepth: Int) =
                NetworkListingResult.Complete(listOf(NetworkFileEntry("song.mp3", false, sizeBytes = bytes.size.toLong(), modifiedAtMs = 1)))
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, path: String, position: Long, length: Long): NetworkReadHandle {
                val end = if (length < 0) bytes.size else minOf(bytes.size.toLong(), position + length).toInt()
                val segment = bytes.copyOfRange(position.toInt(), end)
                return NetworkReadHandle(ByteArrayInputStream(segment), segment.size.toLong()) { }
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to fs))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val entry = NetworkFileEntry("song.mp3", false, sizeBytes = bytes.size.toLong(), modifiedAtMs = 1)
            val remote = NetworkMetadataReader(registry, context).read(source, entry)
            assertEquals(EmbeddedTagMetadataReader(context).read(file.absolutePath), remote?.embedded)
            assertEquals("Title One", remote?.embedded?.title)
            assertEquals("Title One", NetworkMetadataReader(registry, context).read(source, entry.copy(sizeBytes = null))?.embedded?.title)
            val constrained = NetworkMetadataReader(registry, context, availableSpace = { 0L }).read(source, entry)
            assertEquals(false, constrained?.succeeded)
            assertEquals("Title One", constrained?.title)
            val ordinaryBytes = bytes
            bytes = ByteArray(2 * 1024 * 1024).also { ordinaryBytes.copyInto(it) }
            val reserve = maxOf(512L * 1024L * 1024L, context.cacheDir.totalSpace / 20L)
            val sparse = NetworkMetadataReader(registry, context, availableSpace = { reserve + 1024 * 1024L })
                .read(source, entry.copy(sizeBytes = bytes.size.toLong()))
            assertEquals(true, sparse?.succeeded)
            assertEquals(EmbeddedTagMetadataReader(context).read(file.absolutePath), sparse?.embedded)
            bytes = ordinaryBytes
            val temporaryFiles = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("network-tag-") }.toSet()
            assertEquals(null, NetworkMetadataReader(registry, context).read(source, entry.copy(sizeBytes = bytes.size.toLong() + 1)))
            assertEquals(temporaryFiles, context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("network-tag-") }.toSet())

            val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
            val scanner = NetworkLibraryScanner(context, registry, inventory)
            val first = scanner.scanWithStatus(listOf(source), true, true).songs.single()
            assertEquals("Title One", first.title)
            assertEquals("Book description", first.description)
            assertEquals(first.description, inventory.load(source).single().song.description)
            val cached = inventory.load(source).single()
            inventory.replace(source, listOf(cached.copy(song = cached.song.copy(
                title = "Previously verified", metadataResolved = false,
            ))), NetworkAvailability.Available, System.currentTimeMillis())
            val constrainedScanner = NetworkLibraryScanner(context, registry, inventory,
                metadataReaderOverride = NetworkMetadataReader(registry, context, availableSpace = { 0L }))
            val preserved = constrainedScanner.scanWithStatus(listOf(source), false, true).songs.single()
            assertEquals("Previously verified", preserved.title)
            assertEquals(false, preserved.metadataResolved)
            AudioTagIO.edit(file) { it.setField(FieldKey.TITLE, "Title Two") }
            val updated = file.readBytes()
            assertEquals(bytes.size, updated.size)
            bytes = updated
            val refreshed = scanner.scanWithStatus(listOf(source), true, true)
            assertTrue(refreshed.isComplete)
            assertEquals("Title Two", refreshed.songs.single().title)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            file.delete()
        }
    }
}
