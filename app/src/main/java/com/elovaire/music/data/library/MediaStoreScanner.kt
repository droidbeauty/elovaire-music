package elovaire.music.droidbeauty.app.data.library

import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import android.os.Build
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresApi
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.audio.AudioFormatDetector
import elovaire.music.droidbeauty.app.data.audio.AudioFormatPolicy
import elovaire.music.droidbeauty.app.data.audio.MediaMetadataRetrieverAdmission
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@Suppress("TooManyFunctions", "TooGenericExceptionCaught", "ComplexCondition")
internal class MediaStoreScanner(
    private val context: Context,
    indexRefresher: MediaStoreIndexRefresher? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val failureRegistry: MediaFailureRegistry = MediaFailureRegistry(),
    private val retrieverAdmission: MediaMetadataRetrieverAdmission = MediaMetadataRetrieverAdmission(),
    private val resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
) {
    private val metadataCache = ScannerMetadataCache()
    private val audioFormatDetector = AudioFormatDetector(context, failureRegistry)
    private val localMetadataReader = LocalAudioMetadataReader(
        context,
        failureRegistry,
        resourceTracker,
        retrieverAdmission,
    )
    private val scanRoots = LibraryScanRoots()
    private val mediaStoreIndexer = indexRefresher ?: MediaStoreIndexer(
        context = context,
        scanRoots = scanRoots::directFileRoots,
    )
    internal val targetExistenceProbe = MediaTargetExistenceProbe(context)
    fun setLibraryFolders(selections: List<LibraryFolderSelection>): Boolean {
        return scanRoots.setSelections(selections)
    }

    fun currentFilterFingerprint(): String {
        val local = scanRoots.filterFingerprint(FILTER_FINGERPRINT_VERSION)
        return local
    }

    internal fun currentSyncState(): LibraryMediaStoreSyncState? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) < 1
        ) return null
        return currentSyncStateApi30()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun currentSyncStateApi30(): LibraryMediaStoreSyncState? {
        return runCatching {
            val volumes = MediaStore.getExternalVolumeNames(context)
                .sorted()
                .mapNotNull { volumeName ->
                    val version = MediaStore.getVersion(context, volumeName)
                    LibraryMediaStoreVolumeSyncState(
                        volumeName = volumeName,
                        version = version,
                        generation = MediaStore.getGeneration(context, volumeName),
                    )
                }
            if (volumes.isEmpty()) return@runCatching null
            LibraryMediaStoreSyncState(
                filterFingerprint = currentFilterFingerprint(),
                volumes = volumes,
            )
        }.getOrNull()
    }

    fun primeMetadataCache(
        songs: List<Song>,
    ) {
        metadataCache.prime(songs)
    }

    fun clearMetadataCache() {
        metadataCache.clear()
    }

    internal fun onMemoryPressure(pressure: MemoryPressure) {
        metadataCache.onMemoryPressure(pressure)
    }

    fun scanRoots(): List<File> = scanRoots.directFileRoots()

    fun requiresMediaIndexRepair(): Boolean = scanRoots.requiresMediaIndexRepair()

    internal fun hasSafSelections(): Boolean = scanRoots.hasSafSelections()

    internal fun libraryFolderSelections(): List<LibraryFolderSelection> = scanRoots.selections()

    internal fun safTreeSelections(): List<LibraryFolderSelection> = scanRoots.safTreeSelections()

    fun invalidateMetadataCacheForPaths(paths: Collection<String>) {
        metadataCache.invalidatePaths(paths)
    }

    fun invalidateMetadataCacheForSongIds(songIds: Collection<Long>) {
        metadataCache.invalidateSongIds(songIds)
    }

    fun invalidateMetadataCache(songIds: Collection<Long>, paths: Collection<String>) {
        metadataCache.invalidate(songIds, paths)
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    suspend fun scan(
        refreshMediaIndex: Boolean = false,
        refreshMediaPaths: List<String> = emptyList(),
        enrichMetadata: Boolean = true,
        mediaStoreGenerationFloor: Long? = null,
        mediaStoreGenerationFloors: Map<String, Long> = emptyMap(),
        baseMediaStoreSongs: List<Song> = emptyList(),
        reuseMediaStoreState: Boolean = false,
        onProgress: ((current: Int, total: Int) -> Unit)? = null,
    ): List<Song> {
        if (reuseMediaStoreState) {
            return baseMediaStoreSongs
        }
        val decisionMap = ScannerDebugLogger.newDecisionMap()
        val indexRefreshJob: Deferred<MediaStoreIndexRefreshResult?>? = when {
            refreshMediaIndex -> {
                val scanContext = currentCoroutineContext()
                CoroutineScope(scanContext + ioDispatcher).async {
                    try {
                        ElovaireTrace.section("library_media_index_refresh") {
                            refreshMediaIndex {
                                scanContext.ensureActive()
                            }
                        }
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Exception) {
                        decisionMap.recordIndexRefreshFailure(failure)
                        null
                    }
                }
            }
            refreshMediaPaths.isNotEmpty() -> {
                val scanContext = currentCoroutineContext()
                CoroutineScope(scanContext + ioDispatcher).async {
                    try {
                        ElovaireTrace.section("library_media_index_refresh_paths") {
                            refreshMediaIndex(refreshMediaPaths) {
                                scanContext.ensureActive()
                            }
                        }
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Exception) {
                        decisionMap.recordIndexRefreshFailure(failure)
                        null
                    }
                }
            }
            else -> null
        }

        val progressEmitter = ScannerProgressEmitter(onProgress)

        suspend fun queryPlanForCurrentProvider(): MediaStoreQueryPlan {
            return ElovaireTrace.section("library_mediastore_scan") {
                val roots = scanRoots.mediaStoreQueryRelativeRoots()
                val canUseDelta = if (mediaStoreGenerationFloors.isEmpty()) {
                    mediaStoreGenerationFloor != null && mediaStoreGenerationFloor >= 0L
                } else {
                    hasValidMediaStoreGenerationFloors(mediaStoreGenerationFloors)
                }
                val index = if (canUseDelta && refreshMediaPaths.isEmpty() &&
                    !refreshMediaIndex && baseMediaStoreSongs.isNotEmpty()
                ) {
                    mediaStoreDeltaIdentityOrFallback {
                        ElovaireTrace.section("mediastore_delta_identity") {
                            MediaStoreAudioQuery.queryIdentity(context.contentResolver, roots)?.use { cursor ->
                                cursor.readDeltaIndex(mediaStoreGenerationFloor, mediaStoreGenerationFloors)
                            }
                        }
                    }
                } else {
                    null
                }
                // A volume generation can advance for changes outside the selected audio roots.
                // The identity pass still accounts for removals even when no rows need loading.
                if (index != null && !index.hasChanges) {
                    return@section MediaStoreQueryPlan(null, index.keys)
                }
                ElovaireTrace.section("mediastore_discovery") {
                    val delta = if (index == null) null else ElovaireTrace.section("mediastore_query_delta") {
                        if (mediaStoreGenerationFloors.isNotEmpty()) {
                            MediaStoreAudioQuery.queryDelta(context.contentResolver, mediaStoreGenerationFloors, roots)
                        } else {
                            MediaStoreAudioQuery.queryDelta(context.contentResolver, requireNotNull(mediaStoreGenerationFloor), roots)
                        }
                    }
                    if (delta != null) {
                        MediaStoreQueryPlan(delta, index?.keys)
                    } else {
                        val query = ElovaireTrace.section(
                            if (refreshMediaPaths.isEmpty()) "mediastore_query_full" else "mediastore_query_delta",
                        ) {
                            MediaStoreAudioQuery.query(context.contentResolver, roots)
                        }
                        MediaStoreQueryPlan(query, null)
                    }
                }
            }
        }

        suspend fun readQuery(
            queryPlan: MediaStoreQueryPlan,
            reportProgress: Boolean,
        ): MediaStoreQueryRead {
            val songs = mutableListOf<Song>()
            val scannedMetadataUris = mutableSetOf<String>()
            val rowIdentityKeys = mutableSetOf<String>()
            var totalRows = 0
            ElovaireTrace.section("library_mediastore_rows") {
                val queryResult = queryPlan.queryResult ?: return@section
                decisionMap.recordProjection(queryResult.projectionKind.name)
                val cursor = queryResult.cursor
                cursor.use {
                    totalRows = cursor.count.coerceAtLeast(0)
                    if (reportProgress) progressEmitter.emit(0, totalRows)
                    val rowMapper = MediaStoreAudioRowMapper(context, cursor)
                    val audioFileFilter = buildAudioFileFilter(
                        allowUnscopedMediaStoreRows = scanRoots.canIncludeUnscopedMediaStoreRows(),
                    )
                    if (queryResult.projectionKind == MediaStoreAudioQuery.ProjectionKind.Compatibility ||
                        !rowMapper.hasRelativePathColumn
                    ) {
                        decisionMap.recordFolderMetadataUnavailable()
                    }

                    val rowProcessor = MediaStoreRowProcessor(
                        context = context,
                        metadataCache = metadataCache,
                        audioFormatDetector = audioFormatDetector,
                        localMetadataReader = localMetadataReader,
                        audioFileFilter = audioFileFilter,
                        enrichMetadata = enrichMetadata,
                        decisionMap = decisionMap,
                    )
                    var processedRows = 0
                    while (cursor.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        processedRows += 1
                        try {
                            val row = rowMapper.row(cursor)
                            val processedSong = rowProcessor.process(row)
                            if (queryPlan.deltaIdentityKeys != null && row.volumeName != null) {
                                MediaIdentityResolver.mediaStore(row.volumeName, row.id)?.stableKey?.let(rowIdentityKeys::add)
                            }
                            processedSong?.let { song ->
                                scannedMetadataUris += song.identityKey
                                songs += song.song
                            }
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: RuntimeException) {
                            // One malformed provider row must not hide otherwise valid library rows.
                            decisionMap.recordMediaStoreExclude(
                                "Row processing failed: ${failure::class.simpleName ?: "Unknown"}",
                            )
                        }
                        if (reportProgress && (processedRows == totalRows || processedRows % 24 == 0)) {
                            progressEmitter.emit(processedRows, totalRows)
                        }
                    }
                }
            }
            return MediaStoreQueryRead(
                songs = songs,
                scannedMetadataUris = scannedMetadataUris,
                rowIdentityKeys = rowIdentityKeys,
                totalRows = totalRows,
            )
        }

        val indexRefreshResult = indexRefreshJob?.await()
        indexRefreshResult?.let(decisionMap::recordIndexRefresh)
        val queryPlan = queryPlanForCurrentProvider()
        val queryRead = readQuery(queryPlan, reportProgress = true)

        val totalRows = queryRead.totalRows
        val songs = queryRead.songs
        val scannedMetadataUris = queryRead.scannedMetadataUris
        val deltaIdentityKeys = queryPlan.deltaIdentityKeys
        val usingDelta = deltaIdentityKeys != null

        if (totalRows == 0) {
            progressEmitter.emit(1, 1)
        } else {
            progressEmitter.emit(totalRows, totalRows)
        }

        currentCoroutineContext().ensureActive()
        val mergedSongs = if (usingDelta) {
            val merged = mergeMediaStoreDelta(
                baseSongs = baseMediaStoreSongs,
                changedSongs = songs,
                changedRowIdentityKeys = queryRead.rowIdentityKeys,
                currentIdentityKeys = requireNotNull(deltaIdentityKeys),
            )
            scannedMetadataUris.addAll(merged.retainedIdentityKeys)
            merged.songs
        } else {
            songs
        }
        decisionMap.logSummary(mergedSongs.size)

        metadataCache.retainOnly(scannedMetadataUris)

        return mergedSongs
    }

    @Suppress("TooGenericExceptionCaught")
    internal suspend fun scanSafely(
        refreshMediaIndex: Boolean = false,
        refreshMediaPaths: List<String> = emptyList(),
        enrichMetadata: Boolean = true,
        mediaStoreGenerationFloor: Long? = null,
        mediaStoreGenerationFloors: Map<String, Long> = emptyMap(),
        baseMediaStoreSongs: List<Song> = emptyList(),
        reuseMediaStoreState: Boolean = false,
        onProgress: ((current: Int, total: Int) -> Unit)? = null,
    ): LocalLibraryScanResult {
        return try {
            LocalLibraryScanResult.Complete(
                scan(
                    refreshMediaIndex = refreshMediaIndex,
                    refreshMediaPaths = refreshMediaPaths,
                    enrichMetadata = enrichMetadata,
                    mediaStoreGenerationFloor = mediaStoreGenerationFloor,
                    mediaStoreGenerationFloors = mediaStoreGenerationFloors,
                    baseMediaStoreSongs = baseMediaStoreSongs,
                    reuseMediaStoreState = reuseMediaStoreState,
                    onProgress = onProgress,
                ),
            )
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            LocalLibraryScanResult.Unavailable(failure)
        }
    }

    suspend fun findExistingSongIds(songIds: Set<Long>): Set<Long> {
        if (songIds.isEmpty()) return emptySet()
        return songIds.chunked(MEDIASTORE_ID_QUERY_CHUNK_SIZE).flatMapTo(linkedSetOf()) { chunk ->
            queryExistingSongIdsOrRetain(chunk.toSet()) {
                val placeholders = List(chunk.size) { "?" }.joinToString(",")
                context.contentResolver.queryCancellable(
                    MediaStoreAudioQuery.collectionUri,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStoreAudioQuery.selection} AND " +
                        "${MediaStore.Audio.Media._ID} IN ($placeholders)",
                    chunk.map(Long::toString).toTypedArray(),
                    null,
                )?.use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    buildSet {
                        while (cursor.moveToNext()) add(cursor.getLong(idIndex))
                    }
                }
            }
        }
    }

    fun musicDirectory(): File {
        return MediaFilePathResolver.defaultMusicDirectory()
    }

    fun refreshMediaIndex(
        shouldContinue: () -> Unit = {},
    ): MediaStoreIndexRefreshResult = mediaStoreIndexer.refreshAll {
        shouldContinue()
    }

    fun refreshMediaIndex(
        paths: List<String>,
        shouldContinue: () -> Unit = {},
    ): MediaStoreIndexRefreshResult = mediaStoreIndexer.refreshPaths(paths) {
        shouldContinue()
    }

    private fun buildAudioFileFilter(
        allowUnscopedMediaStoreRows: Boolean = false,
    ): LibraryAudioFileFilter {
        return LibraryAudioFileFilter(
            selectedRelativeRoots = scanRoots.relativeRoots(),
            libraryRootPaths = scanRoots.normalizedFileRootPaths(),
            explicitCustomRootPaths = scanRoots.explicitCustomFileRootPaths(),
            explicitCustomRelativeRoots = scanRoots.explicitCustomRelativeRoots(),
            allowUnscopedMediaStoreRows = allowUnscopedMediaStoreRows,
        )
    }

    internal companion object {
        const val MEDIASTORE_ID_QUERY_CHUNK_SIZE = 400
    }

}

internal suspend fun queryExistingSongIdsOrRetain(
    requestedSongIds: Set<Long>,
    query: suspend () -> Set<Long>?,
): Set<Long> = try {
    query() ?: requestedSongIds
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    requestedSongIds
}

internal suspend fun <T> mediaStoreDeltaIdentityOrFallback(
    readIdentity: suspend () -> T?,
): T? = try {
    readIdentity()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: SecurityException) {
    throw failure
} catch (_: Exception) {
    null
}

internal class MediaStoreQueryUnavailableException(cause: Throwable? = null) : IllegalStateException(
    "MediaStore audio query returned no cursor.",
    cause,
)

private data class MediaStoreDeltaIndex(val keys: Set<String>, val hasChanges: Boolean)

private suspend fun Cursor.readDeltaIndex(floor: Long?, floors: Map<String, Long>): MediaStoreDeltaIndex? {
    val idIndex = getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
    val volumeIndex = getColumnIndexOrThrow(MediaStore.MediaColumns.VOLUME_NAME)
    val addedIndex = getColumnIndexOrThrow(MediaStore.MediaColumns.GENERATION_ADDED)
    val modifiedIndex = getColumnIndexOrThrow(MediaStore.MediaColumns.GENERATION_MODIFIED)
    val scanContext = currentCoroutineContext()
    val keys = hashSetOf<String>()
    var hasChanges = false
    while (moveToNext()) {
        scanContext.ensureActive()
        val volume = getString(volumeIndex)
        val identity = MediaIdentityResolver.mediaStore(volume, getLong(idIndex)) ?: return null
        keys += identity.stableKey
        val generation = if (floors.isEmpty()) floor else floors[volume]
        if (generation == null || isNull(addedIndex) || isNull(modifiedIndex)) return null
        hasChanges = hasChanges || getLong(addedIndex) > generation || getLong(modifiedIndex) > generation
    }
    return MediaStoreDeltaIndex(keys, hasChanges)
}

private data class MediaStoreQueryPlan(
    val queryResult: MediaStoreAudioQuery.QueryResult?,
    val deltaIdentityKeys: Set<String>?,
)

private data class MediaStoreQueryRead(
    val songs: List<Song>,
    val scannedMetadataUris: MutableSet<String>,
    val rowIdentityKeys: Set<String>,
    val totalRows: Int,
)

internal data class MediaStoreDeltaMergeResult(
    val songs: List<Song>,
    val retainedIdentityKeys: Set<String>,
)

internal fun mergeMediaStoreDelta(
    baseSongs: List<Song>,
    changedSongs: List<Song>,
    changedRowIdentityKeys: Set<String>,
    currentIdentityKeys: Set<String>,
): MediaStoreDeltaMergeResult {
    val changedByKey = LinkedHashMap<String, Song>(changedSongs.size)
    changedSongs.forEach { changedSong ->
        val key = MediaIdentityResolver.stableKey(changedSong)
        changedByKey[key] = changedSong
    }
    val baseKeys = HashSet<String>(baseSongs.size)
    val retainedIdentityKeys = changedByKey.keys.toMutableSet()
    val mergedSongs = buildList(baseSongs.size + changedSongs.size) {
        baseSongs.forEach { baseSong ->
            val key = MediaIdentityResolver.stableKey(baseSong)
            baseKeys += key
            if (key in changedRowIdentityKeys) {
                changedByKey[key]?.let { changedSong ->
                    add(changedSong)
                    retainedIdentityKeys += key
                }
            } else if (key in currentIdentityKeys) {
                add(baseSong)
                retainedIdentityKeys += key
            }
        }
        changedByKey.forEach { (key, changedSong) ->
            if (key !in baseKeys) {
                add(changedSong)
            }
        }
    }
    return MediaStoreDeltaMergeResult(mergedSongs, retainedIdentityKeys)
}

internal sealed interface LocalLibraryScanResult {
    data class Complete(val songs: List<Song>) : LocalLibraryScanResult
    data class Unavailable(val failure: Throwable) : LocalLibraryScanResult
}

internal fun canQueryMediaStoreGenre(songId: Long): Boolean {
    return songId in 1L..Int.MAX_VALUE.toLong()
}

internal fun mediaStoreGenreVolumes(preferredVolumeName: String?): List<String> {
    val preferredVolume = preferredVolumeName?.trim()?.takeIf { it.isNotBlank() }
    return if (preferredVolume != null) {
        listOf(preferredVolume)
    } else {
        listOf(MediaStore.VOLUME_EXTERNAL, MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}

internal fun sortAlbumSongs(albumSongs: List<Song>): List<Song> {
    if (albumSongs.size < 2) return albumSongs
    if (albumSongs.none { it.trackNumber > 0 }) {
        var previous = ""
        for (song in albumSongs) {
            val name = song.fileName.lowercase(Locale.ROOT)
            if (previous > name) {
                val keyed = albumSongs.mapTo(ArrayList(albumSongs.size)) { it to it.fileName.lowercase(Locale.ROOT) }
                keyed.sortBy { it.second }
                return keyed.map { it.first }
            }
            previous = name
        }
        return albumSongs
    }
    // A strict track sequence needs neither filename tie breaking nor a sorted copy.
    var disc = 0
    var track = 0
    var ordered = true
    for (song in albumSongs) {
        val nextDisc = song.discNumber.coerceAtLeast(1)
        if (song.trackNumber <= 0 || nextDisc < disc || nextDisc == disc && song.trackNumber <= track) {
            ordered = false
            break
        }
        disc = nextDisc
        track = song.trackNumber
    }
    if (ordered) return albumSongs
    var fileNames: MutableMap<String, String>? = null
    return albumSongs.sortedWith { a, b ->
        var order = a.discNumber.coerceAtLeast(1).compareTo(b.discNumber.coerceAtLeast(1))
        if (order == 0) order = (a.trackNumber <= 0).compareTo(b.trackNumber <= 0)
        if (order == 0) order = a.trackNumber.coerceAtLeast(0).compareTo(b.trackNumber.coerceAtLeast(0))
        if (order == 0 && a.fileName != b.fileName) {
            val names = fileNames ?: hashMapOf<String, String>().also { fileNames = it }
            order = names.getOrPut(a.fileName) { a.fileName.lowercase(Locale.ROOT) }
                .compareTo(names.getOrPut(b.fileName) { b.fileName.lowercase(Locale.ROOT) })
        }
        order
    }
}

internal fun Song.qualityNeedsEnrichment(): Boolean {
    if (audioQuality.isNullOrBlank()) return true
    if (audioFormat in LOSSLESS_AUDIO_FORMATS) return !audioQuality.hasLosslessQuality()
    if (audioFormat in LOSSY_AUDIO_FORMATS) return '/' !in audioQuality
    return when (audioFormat.uppercase(Locale.ROOT)) {
        in LOSSLESS_AUDIO_FORMATS -> !audioQuality.hasLosslessQuality()
        in LOSSY_AUDIO_FORMATS -> '/' !in audioQuality
        else -> false
    }
}

internal fun isSupportedAudioExtension(extension: String): Boolean {
    return extension.lowercase(Locale.ROOT) in AudioFormatPolicy.scannerExtensions
}

internal fun isSupportedAudioFileName(fileName: String): Boolean {
    // Avoid allocating an extension and a lowercase copy for common library formats.
    if (fileName.endsWith(".mp3", ignoreCase = true)) return "mp3" in AudioFormatPolicy.scannerExtensions
    if (fileName.endsWith(".flac", ignoreCase = true)) return "flac" in AudioFormatPolicy.scannerExtensions
    return isSupportedAudioExtension(fileName.substringAfterLast('.', ""))
}

internal fun isSupportedLibrarySong(song: Song): Boolean {
    if (isSupportedAudioFileName(song.fileName)) return true
    val normalizedFormat = song.audioFormat.trim().uppercase(Locale.ROOT)
    return normalizedFormat in SUPPORTED_DETECTED_FORMAT_NAMES
}

private val SUPPORTED_DETECTED_FORMAT_NAMES = setOf(
    "MP3",
    "M4A",
    "M4B",
    "MP4 AUDIO",
    "AAC",
    "FLAC",
    "WAV",
    "OGG",
    "OGG/VORBIS",
    "OGG/OPUS",
    "OGG/FLAC",
    "OPUS",
    "AMR",
    "3GP AUDIO",
    "MKA",
)

private const val FILTER_FINGERPRINT_VERSION = 5

private val LOSSY_AUDIO_FORMATS = setOf(
    "MP3",
    "AAC",
    "OGG",
    "OGG/OPUS",
    "OPUS",
    "AMR",
    "3GP",
    "3GP AUDIO",
    "MP4",
    "MP4 AUDIO",
    "M4A",
    "MKA",
)
private val LOSSLESS_AUDIO_FORMATS = setOf("FLAC", "WAV")
private val LOSSLESS_QUALITY_REGEX = Regex("""\d{1,2}/\d{1,3}(?:\.\d{1,3})?kHz""")

// Adjacent albums and mixed-quality compilations often alternate between two rates.
@Volatile private var lastValidLosslessQuality: String? = null
@Volatile private var previousValidLosslessQuality: String? = null

private fun String.hasLosslessQuality(): Boolean {
    if (this == lastValidLosslessQuality || this == previousValidLosslessQuality) return true
    if (!LOSSLESS_QUALITY_REGEX.matches(this)) return false
    previousValidLosslessQuality = lastValidLosslessQuality
    lastValidLosslessQuality = this
    return true
}
