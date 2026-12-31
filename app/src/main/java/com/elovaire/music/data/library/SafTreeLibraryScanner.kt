package elovaire.music.droidbeauty.app.data.library

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.RemoteException
import android.os.Bundle
import android.provider.DocumentsContract
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.audio.AudioFormatDetector
import elovaire.music.droidbeauty.app.data.audio.AudioFormatPolicy
import elovaire.music.droidbeauty.app.data.audio.AudioQualityFormatter
import elovaire.music.droidbeauty.app.data.audio.DetectedAudioFormat
import elovaire.music.droidbeauty.app.data.audio.MediaMetadataRetrieverAdmission
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.File
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal sealed interface SafTreeScanResult {
    val selection: LibraryFolderSelection

    data class Complete(
        override val selection: LibraryFolderSelection,
        val songs: List<Song>,
    ) : SafTreeScanResult

    data class Incomplete(
        override val selection: LibraryFolderSelection,
        val songs: List<Song>,
        val failure: SafScanIncompleteException,
    ) : SafTreeScanResult

    data class Unavailable(
        override val selection: LibraryFolderSelection,
        val failure: SafProviderUnavailableException,
    ) : SafTreeScanResult
}

internal data class SafProviderCursorStatus(
    val loading: Boolean,
    val error: Boolean,
)

internal fun safProviderCursorStatus(extras: Bundle): SafProviderCursorStatus {
    return SafProviderCursorStatus(
        loading = runCatching { extras.getBoolean(DocumentsContract.EXTRA_LOADING, false) }
            .getOrDefault(false),
        error = runCatching { extras.getString(DocumentsContract.EXTRA_ERROR) }
            .getOrNull()
            ?.isNotBlank() == true,
    )
}

@Suppress("TooGenericExceptionCaught")
internal class SafTreeLibraryScanner(
    private val context: Context,
    private val failureRegistry: MediaFailureRegistry = MediaFailureRegistry(),
    private val retrieverAdmission: MediaMetadataRetrieverAdmission = MediaMetadataRetrieverAdmission(),
    private val resourceTracker: BackendResourceTracker = BackendResourceRegistry,
) {
    private val audioFormatDetector = AudioFormatDetector(context, failureRegistry)
    private val localMetadataReader = LocalAudioMetadataReader(
        context,
        failureRegistry,
        resourceTracker,
        retrieverAdmission,
    )
    private var fileMetadataCache = emptyMap<SafDocumentKey, CachedSafFile>()

    suspend fun scan(selections: List<LibraryFolderSelection>): List<Song> {
        return scanByTree(selections).flatMap { result ->
            when (result) {
                is SafTreeScanResult.Complete -> result.songs
                is SafTreeScanResult.Incomplete -> throw result.failure
                is SafTreeScanResult.Unavailable -> throw result.failure
            }
        }
    }

    suspend fun scanByTree(selections: List<LibraryFolderSelection>): List<SafTreeScanResult> {
        if (selections.isEmpty()) return emptyList()
        val refreshedCache = HashMap<SafDocumentKey, CachedSafFile>(fileMetadataCache.size)
        val albumIds = hashMapOf<String, Long>()
        val results = selections.mapNotNull { selection ->
            currentCoroutineContext().ensureActive()
            val treeUri = selection.uri ?: return@mapNotNull null
            try {
                if (!selection.hasPersistedReadPermission(context)) {
                    throw SafProviderUnavailableException(
                        authority = treeUri.authority,
                        operation = "validate-persisted-permission",
                        cause = SecurityException("Persisted SAF read permission is unavailable."),
                    )
                }
                // Each configured tree is an independent access source.  Providers may expose
                // overlapping roots, so one tree's traversal must not make another tree appear
                // empty; canonical song deduplication happens after source scans are merged.
                val outcome = scanTree(
                    selection = selection,
                    treeUri = treeUri,
                    refreshedCache = refreshedCache,
                    visitedDirectories = hashSetOf(),
                    albumIds = albumIds,
                )
                when {
                    outcome.providerFailure != null && outcome.songs.isEmpty() -> {
                        SafTreeScanResult.Unavailable(selection, outcome.providerFailure)
                    }
                    outcome.providerFailure != null -> {
                        SafTreeScanResult.Incomplete(
                            selection = selection,
                            songs = outcome.songs,
                            failure = SafScanIncompleteException(
                                treeUri.authority,
                                "${outcome.providerFailure.operation}: partial results",
                            ),
                        )
                    }
                    outcome.incompleteReason != null -> {
                        SafTreeScanResult.Incomplete(
                            selection = selection,
                            songs = outcome.songs,
                            failure = SafScanIncompleteException(treeUri.authority, outcome.incompleteReason),
                        )
                    }
                    else -> {
                        SafTreeScanResult.Complete(selection = selection, songs = outcome.songs)
                    }
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: SafScanIncompleteException) {
                SafTreeScanResult.Incomplete(selection, emptyList(), failure)
            } catch (failure: SafProviderUnavailableException) {
                SafTreeScanResult.Unavailable(selection, failure)
            } catch (failure: RuntimeException) {
                SafTreeScanResult.Unavailable(
                    selection,
                    SafProviderUnavailableException(
                        authority = treeUri.authority,
                        operation = "scan-tree",
                        cause = failure,
                    ),
                )
            }
        }
        fileMetadataCache = refreshedCache
        return results
    }

    @Suppress("LongMethod")
    private suspend fun scanTree(
        selection: LibraryFolderSelection,
        treeUri: Uri,
        refreshedCache: MutableMap<SafDocumentKey, CachedSafFile>,
        visitedDirectories: MutableSet<SafDocumentKey>,
        albumIds: MutableMap<String, Long>,
    ): SafTreeScanOutcome {
        val rootDocumentId = treeDocumentId(treeUri)
        val rootKey = LibraryFolderSelectionResolver.safSyntheticRoot(treeUri)
        val providerKey = treeUri.authority?.lowercase(Locale.ROOT).orEmpty()
        val canonicalRoot = LibrarySongDuplicateResolver.normalizedRealPath(selection.path)
            ?.let(::File)
            ?.let { runCatching { it.canonicalFile }.getOrNull() }
            ?.takeIf(File::isDirectory)
        val libraryRootPaths = buildSet {
            add(rootKey)
            LibrarySongDuplicateResolver.normalizedRealPath(selection.path)?.let(::add)
        }
        val audioFileFilter = LibraryAudioFileFilter(
            selectedRelativeRoots = emptySet(),
            libraryRootPaths = libraryRootPaths,
            explicitCustomRootPaths = libraryRootPaths,
            explicitCustomRelativeRoots = emptySet(),
        )
        val pending = ArrayDeque<SafDirectory>()
        pending += SafDirectory(documentId = rootDocumentId, relativePath = "")
        val songs = mutableListOf<Song>()
        var visitedDocuments = 0
        var incompleteReason: String? = null
        var providerFailure: SafProviderUnavailableException? = null
        var providerLoading = false
        var providerError = false
        while (pending.isNotEmpty() && incompleteReason == null) {
            currentCoroutineContext().ensureActive()
            val directory = pending.removeFirst()
            if (!visitedDirectories.add(SafDocumentKey(providerKey, directory.documentId))) continue
            try {
                val childQueryStatus = ElovaireTrace.suspendSection("library_saf_child_query") {
                    forEachChild(treeUri, directory.documentId, beforeRow = {
                        if (visitedDocuments >= MAX_DOCUMENTS) incompleteReason = "document budget exceeded"
                        else visitedDocuments++
                        incompleteReason == null
                    }) child@{ child ->
                        if (child.name.startsWith('.')) return@child true
                        val childRelativePath = listOf(directory.relativePath, child.name)
                            .filter(String::isNotBlank)
                            .joinToString("/")
                        if (child.isDirectory) {
                            if (childRelativePath.count { it == '/' } < MAX_DEPTH) {
                                pending += SafDirectory(
                                    documentId = child.documentId,
                                    relativePath = childRelativePath,
                                )
                            } else {
                                incompleteReason = "directory depth budget exceeded"
                                return@child false
                            }
                            return@child true
                        }
                        val extension = child.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (extension !in AudioFormatPolicy.scannerExtensions) return@child true
                        try {
                            val documentKey = SafDocumentKey(providerKey, child.documentId)
                            val cachedFile = (refreshedCache[documentKey] ?: fileMetadataCache[documentKey])
                                ?.takeIf { it.matches(child) }
                            val revisionKey = if (child.lastModifiedMs != null || child.sizeBytes != null) {
                                MediaIdentityResolver.sourceRevisionKey(
                                    modifiedAtMs = child.lastModifiedMs,
                                    sizeBytes = child.sizeBytes,
                                )
                            } else null
                            val identityKey = MediaIdentityResolver.safDocument(
                                providerKey,
                                child.documentId,
                            )?.stableKey
                            val libraryPath = resolveSafLibraryPath(canonicalRoot, rootKey, childRelativePath)
                            val mediaKind = AudioMediaKindClassifier.classify(
                                isAudiobook = null,
                                extension = extension,
                                relativePath = childRelativePath,
                                absolutePath = libraryPath,
                                // The selected tree itself is not part of [childRelativePath].
                                // Keep its display name as source context so a root named
                                // "Audiobooks" classifies supported files even when the
                                // provider cannot resolve the tree to a filesystem path.
                                sourcePath = selection.displayName,
                            )
                            val detectedFormat = cachedFile?.detectedFormat
                                ?: if (mediaKind == elovaire.music.droidbeauty.app.domain.model.AudioMediaKind.Audiobook) {
                                    // Audiobook classification is already determined by the
                                    // extension/folder. Avoid a second extractor pass for each
                                    // book file; SAF metadata reading below supplies duration.
                                    AudioScanCandidateMapper.fastDetectedFormat(extension, child.mimeType)
                                } else {
                                    audioFormatDetector.detect(
                                        uri = child.uri,
                                        fileName = child.name,
                                        mediaStoreMimeType = child.mimeType,
                                        revisionKey = revisionKey,
                                        identityKey = identityKey,
                                    )
                                }
                            val metadata = cachedFile?.metadata ?: readMetadata(
                                uri = child.uri,
                                filePath = libraryPath,
                                fileName = child.name,
                                identityKey = identityKey,
                                revisionKey = revisionKey,
                            )
                            if (child.hasStableChangeSignal) {
                                refreshedCache[documentKey] = CachedSafFile.from(child, detectedFormat, metadata)
                            }
                            val durationMs = detectedFormat.durationMs ?: metadata.durationMs ?: 0L
                            val audioQuality = AudioQualityFormatter.format(
                                container = detectedFormat.container,
                                bitDepth = metadata.bitDepth,
                                sampleRate = metadata.sampleRate ?: detectedFormat.sampleRate,
                                bitrate = metadata.bitrate ?: detectedFormat.bitrate,
                                codecMimeType = detectedFormat.codecMimeType,
                            )
                            val stableSongId = stableNegativeId(identityKey ?: "saf-uri:${child.uri}")
                            val candidate = AudioScanCandidate(
                                id = stableSongId,
                                uri = child.uri,
                                displayName = child.name,
                                title = metadata.title,
                                artist = metadata.artist,
                                album = metadata.album,
                                durationMs = durationMs,
                                mimeType = child.mimeType,
                                relativePath = childRelativePath.substringBeforeLast('/', ""),
                                absolutePath = libraryPath,
                                extension = extension,
                                isMusic = true,
                                isAudiobook = mediaKind == elovaire.music.droidbeauty.app.domain.model.AudioMediaKind.Audiobook,
                                detectedFormat = detectedFormat,
                            )
                            if (audioFileFilter.evaluate(candidate) !is AudioFileFilterDecision.Include) {
                                return@child true
                            }
                            val title = metadata.title ?: child.name.substringBeforeLast('.').ifBlank { child.name }
                            val artist = metadata.artist ?: "Unknown Artist"
                            val album = metadata.album ?: selection.displayName.ifBlank { "Unknown Album" }
                            val albumArtist = metadata.albumArtist ?: artist
                            val albumIdentity = "$providerKey|$rootKey|$albumArtist::$album"
                            songs += Song(
                                id = stableSongId,
                                title = title,
                                isExplicit = false,
                                artist = artist,
                                album = album,
                                description = metadata.description,
                                releaseYear = metadata.releaseYear,
                                genre = metadata.genre ?: "Unknown Genre",
                                audioFormat = detectedFormat.displayName,
                                audioQuality = audioQuality,
                                fileName = child.name,
                                albumId = albumIds.getOrPut(albumIdentity) {
                                    stableNegativeId("saf-album:$albumIdentity")
                                },
                                durationMs = durationMs,
                                trackNumber = metadata.trackNumber ?: 0,
                                discNumber = metadata.discNumber ?: 1,
                                dateAddedSeconds = 0L,
                                dateModifiedSeconds = child.lastModifiedMs?.div(1000L),
                                libraryPath = libraryPath,
                                uri = child.uri,
                                artUri = child.uri,
                                metadataResolved = true,
                                albumArtist = albumArtist,
                                volumeNormalization = metadata.volumeNormalization,
                                mediaKind = mediaKind,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: RuntimeException) {
                            // A malformed media item must not discard valid siblings.
                        }
                        true
                    }
                }
                providerLoading = providerLoading || childQueryStatus.loading
                providerError = providerError || childQueryStatus.error
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: SafProviderUnavailableException) {
                providerFailure = failure
            }
        }
        return finishSafTreeScan(
            treeUri = treeUri,
            songs = songs,
            incompleteReason = incompleteReason,
            providerFailure = providerFailure,
            providerLoading = providerLoading,
            providerError = providerError,
            hasPendingDirectories = pending.isNotEmpty(),
        )
    }

    private fun finishSafTreeScan(
        treeUri: Uri,
        songs: List<Song>,
        incompleteReason: String?,
        providerFailure: SafProviderUnavailableException?,
        providerLoading: Boolean,
        providerError: Boolean,
        hasPendingDirectories: Boolean,
    ): SafTreeScanOutcome {
        var resolvedIncompleteReason = incompleteReason
        var resolvedProviderFailure = providerFailure
        if (providerError) {
            if (songs.isEmpty() && resolvedProviderFailure == null) {
                resolvedProviderFailure = treeUri.providerFailure(
                    IllegalStateException("The document provider reported a cursor error."),
                    "provider cursor error",
                )
            } else if (resolvedIncompleteReason == null) {
                resolvedIncompleteReason = "provider cursor error"
            }
        }
        if (providerLoading && resolvedIncompleteReason == null) {
            resolvedIncompleteReason = SAF_PROVIDER_LOADING_REASON
        }
        if (resolvedIncompleteReason == null && hasPendingDirectories) {
            resolvedIncompleteReason = "directory traversal budget exceeded"
        }
        return SafTreeScanOutcome(
            songs = songs,
            incompleteReason = resolvedIncompleteReason,
            providerFailure = resolvedProviderFailure,
        )
    }

    private suspend fun forEachChild(
        treeUri: Uri,
        documentId: String,
        beforeRow: () -> Boolean,
        onChild: suspend (SafDocument) -> Boolean,
    ): SafProviderCursorStatus {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        return try {
            val cursor = context.contentResolver.queryCancellable(
                childrenUri,
                DOCUMENT_PROJECTION,
                null,
                null,
                null,
            ) ?: throw SafProviderUnavailableException(
                authority = treeUri.authority,
                operation = "query children",
                cause = IllegalStateException("The document provider returned no cursor."),
            )
            cursor.use {
                val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idIndex < 0 || nameIndex < 0) {
                    throw treeUri.providerFailure(
                        IllegalStateException("The document provider omitted a required child column."),
                        "query children missing required columns",
                    )
                }
                val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val flagsIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                cursor.visitSafRows(idIndex, nameIndex, beforeRow) { childId, name ->
                    val mimeType = mimeIndex
                        .takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let(cursor::getString)
                        ?.trim()
                        ?.ifBlank { null }
                    val flags = flagsIndex
                        .takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let(cursor::getInt)
                    onChild(
                        SafDocument(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId),
                            documentId = childId,
                            name = name,
                            mimeType = mimeType,
                            flags = flags,
                            lastModifiedMs = modifiedIndex
                                .takeIf { it >= 0 && !cursor.isNull(it) }
                                ?.let(cursor::getLong)
                                ?.takeIf { it > 0L },
                            sizeBytes = sizeIndex
                                .takeIf { it >= 0 && !cursor.isNull(it) }
                                ?.let(cursor::getLong)
                                ?.takeIf { it >= 0L },
                        ),
                    )
                }
            }
        } catch (throwable: CancellationException) {
            throw throwable
        } catch (failure: SafProviderUnavailableException) {
            throw failure
        } catch (failure: SecurityException) {
            throw treeUri.providerFailure(failure)
        } catch (failure: RemoteException) {
            throw treeUri.providerFailure(failure)
        } catch (failure: IllegalArgumentException) {
            throw treeUri.providerFailure(failure)
        } catch (failure: SQLiteException) {
            throw treeUri.providerFailure(failure)
        } catch (failure: IllegalStateException) {
            throw treeUri.providerFailure(failure)
        } catch (failure: RuntimeException) {
            throw treeUri.providerFailure(failure)
        }
    }

    private fun treeDocumentId(treeUri: Uri): String {
        return try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (failure: IllegalArgumentException) {
            throw treeUri.providerFailure(failure, "resolve tree document")
        }
    }

    private fun Uri.providerFailure(
        failure: Throwable,
        operation: String = "query children",
    ): SafProviderUnavailableException {
        return SafProviderUnavailableException(
            authority = authority,
            operation = operation,
            cause = failure,
        )
    }

    private suspend fun readMetadata(
        uri: Uri,
        filePath: String,
        fileName: String,
        identityKey: String?,
        revisionKey: String?,
    ): LocalAudioMetadata {
        return localMetadataReader.read(
            uri = uri,
            filePath = filePath,
            fileName = fileName,
            identityKey = identityKey,
            revisionKey = revisionKey,
        )
    }

    private data class SafDirectory(
        val documentId: String,
        val relativePath: String,
    )

    private data class SafTreeScanOutcome(
        val songs: List<Song>,
        val incompleteReason: String?,
        val providerFailure: SafProviderUnavailableException? = null,
    )

    private data class SafDocument(
        val uri: Uri,
        val documentId: String,
        val name: String,
        val mimeType: String?,
        val flags: Int?,
        val lastModifiedMs: Long?,
        val sizeBytes: Long?,
    ) {
        val isDirectory: Boolean = isSafDirectory(mimeType, flags)
        val hasStableChangeSignal: Boolean = lastModifiedMs != null || sizeBytes != null
    }

    private data class SafDocumentKey(
        val provider: String,
        val documentId: String,
    )

    private data class CachedSafFile(
        val name: String,
        val mimeType: String?,
        val lastModifiedMs: Long?,
        val sizeBytes: Long?,
        val detectedFormat: DetectedAudioFormat,
        val metadata: LocalAudioMetadata,
    ) {
        fun matches(document: SafDocument): Boolean {
            return document.hasStableChangeSignal &&
                name == document.name &&
                mimeType == document.mimeType &&
                lastModifiedMs == document.lastModifiedMs &&
                sizeBytes == document.sizeBytes
        }

        companion object {
            fun from(
                document: SafDocument,
                detectedFormat: DetectedAudioFormat,
                metadata: LocalAudioMetadata,
            ): CachedSafFile {
                return CachedSafFile(
                    name = document.name,
                    mimeType = document.mimeType,
                    lastModifiedMs = document.lastModifiedMs,
                    sizeBytes = document.sizeBytes,
                    detectedFormat = detectedFormat,
                    metadata = metadata,
                )
            }
        }
    }

    private companion object {
        // This is an abuse guard, not a normal-library limit. Child rows are processed directly
        // from the cursor so the bound does not require retaining the provider's whole tree.
        const val MAX_DOCUMENTS = 100_000
        const val MAX_DEPTH = 64
        val DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
    }
}

internal suspend fun Cursor.visitSafRows(
    idIndex: Int,
    nameIndex: Int,
    beforeRow: () -> Boolean,
    onRow: suspend (String, String) -> Boolean,
): SafProviderCursorStatus {
    var status = safProviderCursorStatus(extras)
    while (moveToNext()) {
        currentCoroutineContext().ensureActive()
        if (!beforeRow()) break
        val id = getString(idIndex)
        val name = getString(nameIndex)?.trim()
        if (id.isNullOrBlank() || name.isNullOrBlank()) {
            // Keep valid siblings, but never publish a partial listing as authoritative.
            if (!status.error) status = status.copy(error = true)
            continue
        }
        if (!onRow(id, name)) break
    }
    return status
}

internal fun isSafDirectory(
    mimeType: String?,
    flags: Int?,
): Boolean {
    return mimeType == DocumentsContract.Document.MIME_TYPE_DIR ||
        mimeType == null && flags?.and(DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) ==
        DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
}

internal fun resolveSafLibraryPath(
    canonicalRoot: File?,
    rootKey: String,
    childRelativePath: String,
): String {
    val syntheticPath = "$rootKey/$childRelativePath"
    val root = canonicalRoot ?: return syntheticPath
    return runCatching {
        val candidate = File(root, childRelativePath).canonicalFile
        if (
            candidate.path.startsWith("${root.path}${File.separator}") &&
            candidate.isFile
        ) {
            candidate.absolutePath
        } else {
            syntheticPath
        }
    }.getOrDefault(syntheticPath)
}

private fun stableNegativeId(input: String): Long {
    val digest = checkNotNull(STABLE_ID_DIGEST.get()).digest(input.toByteArray())
    val positive = digest.take(8).fold(0L) { acc, byte ->
        (acc shl 8) or (byte.toLong() and 0xffL)
    } and Long.MAX_VALUE
    return -positive.coerceAtLeast(1L)
}

private val STABLE_ID_DIGEST = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
