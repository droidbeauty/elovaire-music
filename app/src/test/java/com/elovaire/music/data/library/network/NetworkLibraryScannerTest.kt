package elovaire.music.droidbeauty.app.data.library.network

import android.net.TestUri
import elovaire.music.droidbeauty.app.data.audio.CanonicalMetadataResolver
import elovaire.music.droidbeauty.app.data.audio.EmbeddedTagMetadata
import elovaire.music.droidbeauty.app.data.audio.MetadataSourceValues
import elovaire.music.droidbeauty.app.data.library.platformMetadataGenre
import elovaire.music.droidbeauty.app.data.library.platformMetadataNumber
import elovaire.music.droidbeauty.app.data.library.platformMetadataYear
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Assert.fail
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NetworkLibraryScannerTest {
    @Test
    fun directoryArtWinsOverCachedArtworkAndMissingDirectoryArtKeepsTheCachedCover() {
        val source = NetworkLibrarySource("nas", "Music", NetworkLibraryProtocol.WebDav,
            "https://example.test", "", "listener", "key")
        val cached = TestUri("file:///old.jpg")
        val fresh = TestUri("file:///new.jpg")
        val original = inventory("Album/song.mp3", 1L)
        val previous = original.copy(song = original.song.copy(artUri = cached))
        assertEquals(fresh, networkEntryArtwork(source, previous.entry, previous, mapOf("Album" to fresh)))
        assertEquals(cached, networkEntryArtwork(source, previous.entry, previous, emptyMap()))
    }

    @Test
    fun traversalPreservesProtocolSpecificBudgetAndFailureBoundaries() {
        val folder = NetworkDirectoryChild(NetworkFileEntry("root/a", true), true)
        val song = NetworkDirectoryChild(NetworkFileEntry("root/song", false), false)
        val children = listOf(folder, song)
        val web = NetworkLibraryProtocol.WebDav
        val sftp = NetworkLibraryProtocol.Sftp
        fun listing(protocol: NetworkLibraryProtocol, count: Int, depth: Int) =
            walkNetworkDirectories("root", protocol, count, depth) { path ->
                if (path == "root") children else emptyList()
            }
        assertEquals(1, listing(sftp, 2, 0).entries.size)
        assertEquals(2, listing(web, 2, 0).entries.size)
        assertTrue(listing(sftp, 2, 1) is NetworkListingResult.Complete)
        assertEquals("entry-budget", (listing(web, 2, 1) as NetworkListingResult.Incomplete).reason)
        val partial = walkNetworkDirectories("root", web, 4, 1) { path ->
            if (path == "root") children else throw java.io.IOException("gone")
        }
        assertEquals("directory-failure", (partial as NetworkListingResult.Incomplete).reason)
        assertEquals(listOf(folder.entry, song.entry), partial.entries)
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            walkNetworkDirectories("root", sftp, 4, 1) { path ->
                if (path == "root") children else throw java.io.IOException("gone")
            }
        }
    }


    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun networkFingerprintsRemainCompatibleWithExistingHexKeys() {
        val inputs = listOf("", "source|path", "Zażółć/作者/📚") + (0 until 100).map { "source-$it" }
        inputs.forEach { input ->
            val expected = java.security.MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(java.util.Locale.ROOT, byte) }
            assertEquals(expected, networkFingerprint(input))
        }
    }

    @Test
    fun networkPlatformFallbackUsesLocalGenreNumberAndYearRules() {
        assertEquals("Rock", platformMetadataGenre(" Rock / Rock; Other "))
        assertEquals(3, platformMetadataNumber(" 3 / 12"))
        assertEquals(2022, platformMetadataYear("20220809") { error("Date should not be read") })
        assertEquals(2020, platformMetadataYear(null) { "20201231T032005.000Z" })
        assertEquals(2023, platformMetadataYear("0000") { "31/12/2023" })
        assertEquals(2021, platformMetadataYear("12345") { "2021-10-31" })
        assertEquals(1998, platformMetadataYear("02.04.1998") { error("Date should not be read") })
        assertEquals(2024, platformMetadataYear(null) { "2024-05-01" })
        assertEquals(2020, platformMetadataYear("2020") { error("Date should not be read") })
    }

    @Test
    fun networkMetadataPrefersTheSameEmbeddedTagsAsLocalMetadata() {
        val platform = NetworkMetadataReadResult(
            succeeded = true, durationMs = null, title = "Platform title", artist = "Platform artist",
            albumArtist = null, album = null, releaseYear = null, genre = null, trackNumber = null,
            discNumber = null, embedded = EmbeddedTagMetadata(title = "Embedded title", artist = "Embedded artist"),
        )
        val resolved = platform.resolveMetadata(MetadataSourceValues(title = "Filename"))
        assertEquals("Embedded title", resolved.title)
        assertEquals("Embedded artist", resolved.artist)
    }

    @Test
    fun legacyNetworkCacheHasAnExplicitReadBudget() {
        assertEquals(true, isLegacyNetworkInventoryCacheWithinLimit(1L))
        assertEquals(true, isLegacyNetworkInventoryCacheWithinLimit(16L * 1024L * 1024L))
        assertEquals(false, isLegacyNetworkInventoryCacheWithinLimit(16L * 1024L * 1024L + 1L))
        assertEquals(false, isLegacyNetworkInventoryCacheWithinLimit(0L))
    }

    @Test
    fun artworkStartupCleanupPreservesActiveAndFutureDatedDownloads() {
        val directory = temporaryFolder.newFolder("network-artwork-startup")
        val now = 200_000_000L
        val active = File(directory, "active.tmp").apply { writeBytes(byteArrayOf(1)); setLastModified(now) }
        val future = File(directory, "future.tmp").apply { writeBytes(byteArrayOf(1)); setLastModified(now + 1000) }
        val stale = File(directory, "stale.tmp").apply { writeBytes(byteArrayOf(1)); setLastModified(now - 90_000_000L) }
        removeStaleNetworkArtworkTemps(directory, now)
        assertTrue(active.exists())
        assertTrue(future.exists())
        assertTrue(!stale.exists())
    }

    @Test
    fun artworkTrimKeepsTemporaryFilesOwnedByConcurrentDownloads() {
        val directory = temporaryFolder.newFolder("network-artwork")
        File(directory, "cover.jpg").writeBytes(byteArrayOf(1))
        val activeDownload = File(directory, "other-cover.jpg.tmp").apply { writeBytes(byteArrayOf(2)) }

        trimNetworkArtworkFiles(
            directory = directory,
            maxArtworkBytes = 4L * 1024L * 1024L,
            maxArtworkFiles = 256,
            maxCacheBytes = 128L * 1024L * 1024L,
        )

        assertTrue(activeDownload.exists())
    }

    @Test
    fun artworkCacheIdentityFramesRemoteFieldsContainingSeparators() {
        val source = NetworkLibrarySource("source", "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "key")
        val first = NetworkFileEntry(
            path = "one|1",
            isDirectory = false,
            sizeBytes = 2L,
            modifiedAtMs = 3L,
            etag = "4",
        )
        val second = NetworkFileEntry(
            path = "one",
            isDirectory = false,
            sizeBytes = 1L,
            modifiedAtMs = 2L,
            etag = "3|4",
        )

        assertTrue(networkArtworkCacheKey(source, first) != networkArtworkCacheKey(source, second))
        assertTrue(networkArtworkCacheKey(source, first) != networkArtworkCacheKey(source.copy(credentialKey = "other"), first))
        assertTrue(networkArtworkCacheKey(source, first) != networkArtworkCacheKey(source.copy(username = "other"), first))
        assertTrue(networkArtworkCacheKey(source, first) != networkArtworkCacheKey(source.copy(server = "https://other.example"), first))
        assertEquals(networkArtworkCacheKey(source, first), networkArtworkCacheKey(source.copy(name = "Renamed"), first))
    }

    @Test
    fun artworkNamesKeepTheirPriorityAndIgnoreUnsupportedImages() {
        assertEquals(0, NetworkFileEntry("album/COVER.jpeg", false).artworkPriorityOrNull())
        assertEquals(1, NetworkFileEntry("album/folder.png", false).artworkPriorityOrNull())
        assertEquals(2, NetworkFileEntry("album/front.jpg", false).artworkPriorityOrNull())
        assertEquals(null, NetworkFileEntry("album/artist.jpg", false).artworkPriorityOrNull())
    }

    @Test
    fun partialListingPreservesUnseenCachedEntries() {
        val cached = listOf(inventory("old.mp3", 1L), inventory("kept.mp3", 2L))
        val discovered = listOf(inventory("new.mp3", 3L))

        val songs = mergePartialNetworkInventory(cached, discovered)

        assertEquals(listOf(1L, 2L, 3L), songs.map(Song::id))
    }

    @Test
    fun partialListingReplacesCachedEntryOnlyWhenPathWasObserved() {
        val cached = listOf(inventory("track.mp3", 1L))
        val discovered = listOf(inventory("track.mp3", 9L))

        val songs = mergePartialNetworkInventory(cached, discovered)

        assertEquals(listOf(9L), songs.map(Song::id))
    }

    @Test
    fun inventoryFallbackDoesNotTurnCancellationIntoAnEmptySuccessfulRead() = runTest {
        assertEquals(emptyList<NetworkInventoryEntry>(), loadNetworkInventoryOrEmpty { emptyList() })
        assertEquals(emptyList<NetworkInventoryEntry>(), loadNetworkInventoryOrEmpty {
            throw IllegalStateException("inventory unavailable")
        })
        try {
            loadNetworkInventoryOrEmpty {
                throw CancellationException("scan cancelled")
            }
            fail("Cancellation must propagate")
        } catch (cancelled: CancellationException) {
            assertEquals("scan cancelled", cancelled.message)
        }
    }

    @Test
    fun inventoryIndexesPreserveUniqueRelocationAndRejectAmbiguousIdentities() {
        val unique = inventory("old.mp3", 1L).copy(
            entry = NetworkFileEntry("old.mp3", false, sizeBytes = 42L, etag = "etag-a", sourceEntryId = "stable-id"),
        )
        val ambiguous = inventory("other.mp3", 2L).copy(
            entry = NetworkFileEntry("other.mp3", false, sizeBytes = 42L, etag = "etag-a", sourceEntryId = "stable-id"),
        )

        val uniqueIndexes = buildNetworkInventoryIndexes(listOf(unique))
        val ambiguousIndexes = buildNetworkInventoryIndexes(listOf(unique, ambiguous))

        assertEquals(unique, uniqueIndexes.byPath["old.mp3"])
        assertEquals(unique, uniqueIndexes.bySourceEntryId["stable-id"])
        assertEquals(null, ambiguousIndexes.bySourceEntryId["stable-id"])
    }

    @Test
    fun relocationRequiresUniqueIdAndAnAbsentOldPath() {
        val old = inventory("old.mp3", 1L).copy(entry = NetworkFileEntry("old.mp3", false, sizeBytes = 10, modifiedAtMs = 20, sourceEntryId = "id"))
        val previous = mapOf("id" to old)
        val moved = NetworkFileEntry("new.mp3", false, sizeBytes = 10, modifiedAtMs = 20, sourceEntryId = "id")
        assertEquals(old, safeNetworkRelocationCandidates(listOf(moved), previous, true)["new.mp3"])
        assertTrue(safeNetworkRelocationCandidates(listOf(moved), previous, false).isEmpty())
        assertTrue(safeNetworkRelocationCandidates(listOf(moved.copy(modifiedAtMs = 21)), previous, true).isEmpty())
        assertTrue(safeNetworkRelocationCandidates(listOf(moved, old.entry), previous, true).isEmpty())
        assertTrue(safeNetworkRelocationCandidates(listOf(moved, moved.copy(path = "duplicate.mp3")), previous, true).isEmpty())
        assertTrue(safeNetworkRelocationCandidates(listOf(moved.copy(sourceEntryId = null, etag = "same")), previous, true).isEmpty())
    }

    @Test
    fun sizeAloneDoesNotProveNetworkFileRevisionAndBlankIdsAreNotRelocationKeys() {
        val old = inventory("old.mp3", 1L).copy(
            entry = NetworkFileEntry("old.mp3", false, sizeBytes = 42L, sourceEntryId = " "),
        )
        assertEquals(false, old.hasSameRevision(old.entry))
        assertTrue(buildNetworkInventoryIndexes(listOf(old)).bySourceEntryId.isEmpty())
        val withEtag = old.copy(entry = old.entry.copy(etag = "etag"))
        assertTrue(withEtag.hasSameRevision(withEtag.entry))
    }

    @Test
    fun webDavContentRangeParserRejectsMalformedAndPreservesUnknownTotal() {
        assertEquals(
            WebDavContentRange(10L, 19L, 100L),
            parseWebDavContentRange("bytes 10-19/100"),
        )
        assertEquals(null, parseWebDavContentRange("bytes 10-19"))
        assertEquals(null, parseWebDavContentRange("bytes 19-10/100"))
        assertEquals(null, parseWebDavContentRange("bytes 10-19/not-a-size"))
        assertEquals(null, parseWebDavContentRange("bytes 10-19/*")?.totalLength)
        assertEquals(null, parseWebDavContentRange("bytes -1-9/10"))
        assertEquals(null, parseWebDavContentRange("bytes 0-9/9"))
        assertEquals(null, parseWebDavContentRange("bytes 0-9/-1"))
    }

    @Test
    fun networkMetadataUsesTheCanonicalResolverForInvalidAndFallbackValues() {
        val network = NetworkMetadataReadResult(
            succeeded = true,
            durationMs = 1_000L,
            title = "  ",
            artist = " Network artist ",
            albumArtist = " ",
            album = "Album",
            releaseYear = 0,
            genre = "  Genre  ",
            trackNumber = -2,
            discNumber = 2,
        )

        val resolved = CanonicalMetadataResolver.resolve(
            embedded = network.toMetadataSourceValues(),
            indexed = MetadataSourceValues(
                title = "Filename title",
                artist = "Filename artist",
                albumArtist = "Filename artist",
                trackNumber = "4",
                discNumber = "1",
            ),
        )

        assertEquals("Filename title", resolved.title)
        assertEquals("Network artist", resolved.artist)
        assertEquals("Filename artist", resolved.albumArtist)
        assertEquals(4, resolved.trackNumber)
        assertEquals(2, resolved.discNumber)
        assertEquals(null, resolved.releaseYear)
        assertEquals("Genre", resolved.genre)
    }

    private fun inventory(path: String, id: Long): NetworkInventoryEntry =
        NetworkInventoryEntry(
            entry = NetworkFileEntry(path = path, isDirectory = false),
            song = Song(
                id = id,
                title = path,
                isExplicit = false,
                artist = "Artist",
                album = "Album",
                releaseYear = null,
                genre = "Genre",
                audioFormat = "MP3",
                audioQuality = null,
                fileName = path,
                albumId = 1L,
                durationMs = 1_000L,
                trackNumber = 1,
                discNumber = 1,
                dateAddedSeconds = 1L,
                uri = TestUri("smb://source/$path"),
                artUri = null,
            ),
        )
}
