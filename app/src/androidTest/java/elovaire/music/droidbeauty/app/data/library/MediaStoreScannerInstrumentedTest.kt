package elovaire.music.droidbeauty.app.data.library

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendResourceTracker
import elovaire.music.droidbeauty.app.data.audio.AudioFormatDetector
import java.io.Closeable

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import elovaire.music.droidbeauty.app.quality.deleteTestOwnedRows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaStoreScannerInstrumentedTest {
    @Test
    fun providerNullFlagsStayUnknownAndMissingPathsDoNotGuessFiles() {
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.IS_MUSIC, MediaStore.Audio.AudioColumns.IS_AUDIOBOOK)
        MatrixCursor(columns).use { cursor ->
            cursor.addRow(arrayOf<Any?>(1L, "unknown.mp3", null, null))
            cursor.addRow(arrayOf<Any?>(2L, "another.mp3", 0, 1))
            val mapper = MediaStoreAudioRowMapper(context, cursor)
            assertTrue(cursor.moveToFirst())
            val unknown = mapper.row(cursor)
            assertEquals(null, unknown.isMusic)
            assertEquals(null, unknown.isAudiobook)
            assertEquals(null, unknown.filePath)
            assertTrue(cursor.moveToNext())
            val known = mapper.row(cursor)
            assertEquals(false, known.isMusic)
            assertEquals(true, known.isAudiobook)
        }
    }

    @Test
    fun missingDurationPreservesMetadataAndReleasesRetrieversAcrossRevisions() = runBlocking {
        val uri = insertWav("elovaire-scan-${System.nanoTime()}.wav")
        val row = MediaStoreAudioQuery.query(resolver, TEST_RELATIVE_ROOTS).cursor.use { cursor ->
            val mapper = MediaStoreAudioRowMapper(context, cursor)
            generateSequence { if (cursor.moveToNext()) mapper.row(cursor) else null }
                .first { it.id == ContentUris.parseId(uri) }
        }.copy(filePath = null)
        var opens = 0
        var live = 0
        var peak = 0
        val tracker = object : BackendResourceTracker by NoOpBackendResourceTracker {
            override fun acquire(kind: BackendResourceKind): Closeable {
                if (kind != BackendResourceKind.ActiveRetriever) return Closeable {}
                opens++
                live++
                peak = maxOf(peak, live)
                return Closeable { live-- }
            }
        }
        val processor = MediaStoreRowProcessor(
            context, ScannerMetadataCache(), AudioFormatDetector(context),
            LocalAudioMetadataReader(context, resourceTracker = tracker),
            LibraryAudioFileFilter(selectedRelativeRoots = TEST_RELATIVE_ROOTS, libraryRootPaths = emptySet()),
            enrichMetadata = true, decisionMap = ScannerDebugLogger.ScannerDecisionMap(false),
        )
        suspend fun process(source: MediaStoreAudioRow): MediaStoreProcessedSong? {
            opens = 0
            val result = processor.process(source)
            assertEquals(0, live)
            return result
        }
        val missing = row.copy(durationMs = 0)
        val first = requireNotNull(process(missing))
        val coldOpens = opens
        assertTrue(first.song.durationMs > 0)
        assertEquals(first, process(missing))
        assertEquals(1, opens)
        assertEquals(first, process(row.copy(durationMs = first.song.durationMs)))
        assertEquals(0, opens)
        val changed = missing.copy(dateModifiedSeconds = (row.dateModifiedSeconds ?: 0L) + 1)
        assertEquals(first.identityKey, requireNotNull(process(changed)).identityKey)
        assertEquals(coldOpens, opens)
        android.util.Log.i("ScanFixture", "indexedMs=${row.durationMs} missingOpens=$coldOpens peak=$peak")
        assertEquals(1, peak)
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver: ContentResolver = context.contentResolver
    private val insertedUris = mutableListOf<Uri>()

    @After
    fun tearDown() {
        resolver.deleteTestOwnedRows(insertedUris, "scanner")
        insertedUris.clear()
    }

    @Test
    fun appOwnedMusicRowSurvivesDirectQueryAndScanner() {
        val fixtureName = "elovaire-scan-${System.nanoTime()}.wav"
        val uri = insertWav(fixtureName)

        val directRows = runBlocking {
            MediaStoreAudioQuery.query(resolver, TEST_RELATIVE_ROOTS).cursor.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(nameIndex))
                }
            }
        }
        assertTrue(fixtureName in directRows)

        val scanner = MediaStoreScanner(context).apply { setLibraryFolders(testLibraryFolders()) }
        val songs = runBlocking {
            scanner.scan(
                refreshMediaIndex = false,
                enrichMetadata = false,
            )
        }

        assertTrue("MediaStore fixture was not included: $uri", songs.any { song ->
            song.fileName == fixtureName
        })
    }

    @Test
    fun fastAndEnrichedScansPreserveTheSameMediaIdentityAndKind() {
        val fixtureName = "elovaire-scan-enriched-${System.nanoTime()}.wav"
        val uri = insertWav(fixtureName)
        val scanner = MediaStoreScanner(context).apply { setLibraryFolders(testLibraryFolders()) }

        val fast = runBlocking { scanner.scan(refreshMediaIndex = false, enrichMetadata = false) }
            .single { it.fileName == fixtureName }
        val enriched = runBlocking { scanner.scan(refreshMediaIndex = false, enrichMetadata = true) }
            .single { it.fileName == fixtureName }

        assertEquals(ContentUris.parseId(uri), fast.id)
        assertEquals(fast.id, enriched.id)
        assertEquals(fast.uri, enriched.uri)
        assertEquals(fast.uri, fast.artUri)
        assertEquals(enriched.uri, enriched.artUri)
        assertEquals(fast.mediaKind, enriched.mediaKind)
        assertEquals(fast.audioFormat, enriched.audioFormat)
        assertTrue(enriched.metadataResolved)

        val untagged = enriched.copy(releaseYear = null, genre = "Unknown Genre", audioQuality = null)
        assertFalse(cachedSongsNeedMetadata(listOf(untagged)))
        assertTrue(cachedSongsNeedMetadata(listOf(untagged, fast)))
        val document = untagged.copy(uri = Uri.parse("content://example.documents/document/42"))
        assertTrue(cachedSongsNeedMetadata(listOf(document)))

        scanner.invalidateMetadataCacheForSongIds(listOf(enriched.id))
        val refreshed = runBlocking { scanner.scan(enrichMetadata = false) }.single { it.fileName == fixtureName }
        assertTrue(cachedSongsNeedMetadata(listOf(refreshed)))
    }

    @Test
    fun generationScanRetainsUnchangedRowsAndReconcilesDeletionsAndAdditions() = runBlocking {
        val token = "elovaire-scan-${System.nanoTime()}"
        val removed = insertWav("$token-removed.wav")
        insertWav("$token-kept.wav")
        val scanner = MediaStoreScanner(context).apply { setLibraryFolders(testLibraryFolders()) }
        val base = scanner.scan()
        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val floor = MediaStore.getGeneration(context, volume)
        val kept = base.single { it.fileName == "$token-kept.wav" }
        assertTrue(base.any { it.fileName == "$token-removed.wav" })
        resolver.deleteTestOwnedRows(listOf(removed), "scanner")
        insertedUris.remove(removed)
        val remaining = scanner.scan(
            baseMediaStoreSongs = base,
            mediaStoreGenerationFloor = floor,
            enrichMetadata = false,
        )
        assertEquals(kept, remaining.single { it.fileName.startsWith(token) })
        insertWav("$token-added.wav")
        val updated = scanner.scan(
            baseMediaStoreSongs = remaining,
            mediaStoreGenerationFloors = mapOf(volume to floor),
            enrichMetadata = false,
        )
        assertEquals(kept, updated.single { it.fileName == kept.fileName })
        assertTrue(updated.any { it.fileName == "$token-added.wav" })
    }

    @Test
    fun generationScanReloadsRenamedMediaEvenWhenItsIdIsUnchanged() = runBlocking {
        val token = "elovaire-scan-${System.nanoTime()}"
        val uri = insertWav("$token.wav")
        val scanner = MediaStoreScanner(context).apply { setLibraryFolders(testLibraryFolders()) }
        val original = scanner.scan()
        val id = original.single { it.fileName == "$token.wav" }.id
        val floor = MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val rename = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, "$token-renamed.wav") }
        assertEquals(1, resolver.update(uri, rename, null, null))
        val current = scanner.scan(baseMediaStoreSongs = original, mediaStoreGenerationFloor = floor)
        assertEquals("$token-renamed.wav", current.single { it.id == id }.fileName)
    }

    @Test
    fun rowMapperPreservesTitlesAndUrisWhenVolumesChange() {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.MediaColumns.VOLUME_NAME,
        )
        MatrixCursor(columns).use { cursor ->
            cursor.addRow(arrayOf<Any?>(1L, "first.mp3", " Track ", null))
            cursor.addRow(arrayOf<Any?>(2L, "second.mp3", "<unknown>", " external_primary "))
            cursor.addRow(arrayOf<Any?>(3L, "third.mp3", "", " external_primary "))
            cursor.addRow(arrayOf<Any?>(4L, ".mp3", null, "other-volume"))
            cursor.addRow(arrayOf<Any?>(5L, "last.mp3", " Last ", null))
            val mapper = MediaStoreAudioRowMapper(context, cursor)
            val rows = buildList { while (cursor.moveToNext()) add(mapper.row(cursor)) }

            assertEquals(listOf("Track", "second", "third", "Untitled Track", "Last"), rows.map { it.title })
            val volumes = listOf(null, "external_primary", "external_primary", "other-volume", null)
            rows.forEachIndexed { index, row ->
                val collection = volumes[index]?.let(MediaStore.Audio.Media::getContentUri)
                    ?: MediaStoreAudioQuery.collectionUri
                assertEquals(ContentUris.withAppendedId(collection, row.id), row.uri)
            }
        }
    }

    @Test
    fun indexRepairFailureDoesNotSuppressMediaStoreRows() {
        val fixtureName = "elovaire-scan-failure-${System.nanoTime()}.wav"
        insertWav(fixtureName)

        val scanner = MediaStoreScanner(
            context = context,
            indexRefresher = object : MediaStoreIndexRefresher {
                override fun refreshAll(shouldContinue: () -> Unit): MediaStoreIndexRefreshResult =
                    MediaStoreIndexRefreshResult.Unavailable(IllegalStateException("test index failure"))

                override fun refreshPaths(
                    paths: List<String>,
                    shouldContinue: () -> Unit,
                ): MediaStoreIndexRefreshResult =
                    MediaStoreIndexRefreshResult.Unavailable(IllegalStateException("test index failure"))
            },
        ).apply { setLibraryFolders(testLibraryFolders()) }
        val songs = runBlocking {
            scanner.scan(
                refreshMediaIndex = true,
                enrichMetadata = false,
            )
        }

        assertTrue(songs.any { song -> song.fileName == fixtureName })
        if (BuildConfig.DEBUG) {
            assertTrue(ScannerDebugLogger.latestDiagnosticSnapshot()?.indexRefresh?.startsWith("Unavailable:") == true)
        }
    }

    @Test
    fun unpublishedMediaStoreRowsAreNotDiscoverable() {
        val fixtureName = "elovaire-pending-${System.nanoTime()}.wav"
        val uri = resolver.insert(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fixtureName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ElovaireScanTest")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            },
        ) ?: error("Unable to insert pending MediaStore fixture.")
        insertedUris += uri
        resolver.openOutputStream(uri)?.use { output -> output.write(wavBytes()) }
            ?: error("Unable to write pending MediaStore fixture.")

        fun queryContainsFixture(): Boolean = runBlocking {
            MediaStoreAudioQuery.query(resolver, TEST_RELATIVE_ROOTS).cursor.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(nameIndex))
                }.contains(fixtureName)
            }
        }

        assertFalse(queryContainsFixture())
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
            null,
            null,
        )
        assertTrue(queryContainsFixture())

        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Audio.Media.IS_TRASHED, 1) },
            null,
            null,
        )
        assertFalse(queryContainsFixture())
    }

    @Test
    fun minimalProviderProjectionKeepsAudioRowDiscoverable() {
        val cursor = MatrixCursor(
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
            ),
        ).apply {
            addRow(arrayOf<Any?>(42L, "missing-metadata.mp3"))
        }

        val row = cursor.use {
            assertTrue(it.moveToFirst())
            MediaStoreAudioRowMapper(context, it).row(it)
        }

        assertEquals(0L, row.durationMs)
        assertNull(row.relativePath)
        assertNull(row.volumeName)
        assertTrue(
            LibraryAudioFileFilter(
                selectedRelativeRoots = setOf("music"),
                libraryRootPaths = emptySet(),
                allowUnscopedMediaStoreRows = true,
            ).evaluate(AudioScanCandidateMapper.toCandidate(row, detectedFormat = null))
                is AudioFileFilterDecision.Include,
        )
    }

    @Test
    fun optionalProjectionFailureFallsBackToMinimalDiscoveryProjection() {
        val fallbackCursor = MatrixCursor(
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
            ),
        ).apply {
            addRow(arrayOf<Any?>(44L, "projection-fallback.mp3"))
        }

        val result = runBlocking {
            MediaStoreAudioQuery.query(
                MediaStoreAudioQuery.QueryExecutor { projection, _, _, _ ->
                    if (projection.contentEquals(MediaStoreAudioQuery.projection)) {
                        throw IllegalArgumentException("optional provider column is unavailable")
                    }
                    fallbackCursor
                },
            )
        }

        assertEquals(MediaStoreAudioQuery.ProjectionKind.Compatibility, result.projectionKind)
        result.cursor.use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("projection-fallback.mp3", cursor.getString(1))
        }
    }

    @Test
    fun knownOutOfScopeRelativePathIsNotWidenedByCompatibilityFallback() {
        val cursor = MatrixCursor(
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
            ),
        ).apply {
            addRow(arrayOf<Any?>(43L, "outside.mp3", "Download/Elovaire"))
        }

        val row = cursor.use {
            assertTrue(it.moveToFirst())
            MediaStoreAudioRowMapper(context, it).row(it)
        }

        assertTrue(
            LibraryAudioFileFilter(
                selectedRelativeRoots = setOf("music"),
                libraryRootPaths = emptySet(),
                allowUnscopedMediaStoreRows = true,
            ).evaluate(AudioScanCandidateMapper.toCandidate(row, detectedFormat = null))
                is AudioFileFilterDecision.Exclude,
        )
    }

    @Test
    fun relativePathQueryReturnsOnlyRowsUnderSelectedFixtureRoot() {
        val selectedName = "elovaire-selected-${System.nanoTime()}.wav"
        val outsideName = "elovaire-outside-${System.nanoTime()}.wav"
        insertWav(selectedName)
        insertWav(outsideName, "Music/ElovaireScanTestOutside")

        val rows = runBlocking {
            MediaStoreAudioQuery.query(resolver, TEST_RELATIVE_ROOTS).cursor.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(nameIndex))
                }
            }
        }

        assertTrue(selectedName in rows)
        assertFalse(outsideName in rows)
    }

    private fun insertWav(
        fileName: String,
        relativePath: String = TEST_RELATIVE_PATH,
    ): Uri {
        val uri = resolver.insert(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            },
        ) ?: error("Unable to insert MediaStore fixture.")
        insertedUris += uri
        resolver.openOutputStream(uri)?.use { output -> output.write(wavBytes()) }
            ?: error("Unable to write MediaStore fixture.")
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
            null,
            null,
        )
        return uri
    }

    private fun wavBytes(): ByteArray {
        val sampleRate = 8_000
        val samples = sampleRate / 4
        val pcm = ByteArray(samples * 2)
        for (index in 0 until samples) {
            val sample = (kotlin.math.sin(index * 2.0 * Math.PI * 440.0 / sampleRate) * 10_000.0).toInt()
            pcm[index * 2] = sample.toByte()
            pcm[index * 2 + 1] = (sample shr 8).toByte()
        }
        return ByteArrayOutputStream(44 + pcm.size).apply {
            writeAscii("RIFF")
            writeLittleEndianInt(36 + pcm.size)
            writeAscii("WAVEfmt ")
            writeLittleEndianInt(16)
            writeLittleEndianShort(1)
            writeLittleEndianShort(1)
            writeLittleEndianInt(sampleRate)
            writeLittleEndianInt(sampleRate * 2)
            writeLittleEndianShort(2)
            writeLittleEndianShort(16)
            writeAscii("data")
            writeLittleEndianInt(pcm.size)
            write(pcm)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun ByteArrayOutputStream.writeLittleEndianShort(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }

    private fun ByteArrayOutputStream.writeLittleEndianInt(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }

    private fun testLibraryFolders(): List<LibraryFolderSelection> = listOf(
        LibraryFolderSelection(
            uri = null,
            path = File(MediaFilePathResolver.defaultMusicDirectory(), "ElovaireScanTest").absolutePath,
            displayName = "Elovaire scan test",
        ),
    )

    private companion object {
        const val TEST_RELATIVE_PATH = "Music/ElovaireScanTest"
        val TEST_RELATIVE_ROOTS = setOf(TEST_RELATIVE_PATH)
    }

}
