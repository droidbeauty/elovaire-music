package elovaire.music.droidbeauty.app.data.playback

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import elovaire.music.droidbeauty.app.core.hasAudioReadPermission
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.audio.AudioFormatDetector
import elovaire.music.droidbeauty.app.data.audio.AudioFormatPolicy
import elovaire.music.droidbeauty.app.data.audio.PlaybackSupport
import elovaire.music.droidbeauty.app.data.library.queryCancellable
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

internal object ExternalAudioIntentHandler {
    private const val EXTERNAL_ALBUM_ID_BASE = -9_000_000_000_000L

    fun canHandle(intent: Intent?): Boolean {
        val uri = intent?.data ?: return false
        return intent.action == Intent.ACTION_VIEW &&
            ExternalAudioMetadataPolicy.acceptsUri(uri.scheme, uri.toString().length) &&
            ExternalAudioMetadataPolicy.acceptsDeclaredMimeType(intent.type)
    }

    suspend fun buildSong(
        context: Context,
        intent: Intent?,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clock: AppClock = AndroidAppClock,
        resourceTracker: BackendResourceTracker = BackendResourceRegistry,
    ): Song? = withContext(ioDispatcher) {
        if (!canHandle(intent)) return@withContext null
        val uri = intent?.data ?: return@withContext null
        if (uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) &&
            uri.authority.equals("${context.packageName}.update.fileprovider", ignoreCase = true)
        ) return@withContext null
        if (uri.scheme.equals(ContentResolver.SCHEME_FILE, ignoreCase = true) && !uri.isReadableFileAudioInput(context)) {
            return@withContext null
        }

        val contentResolver = context.contentResolver
        val mimeType = intent.type
            ?: contentResolver.safeType(uri)
            ?: uri.extensionMimeType()

        val displayName = ExternalAudioMetadataPolicy.sanitizeDisplayName(
            contentResolver.queryDisplayName(uri)
            ?: uri.lastPathSegment
            ?: "External audio",
        )
        val declaredCapability = ExternalAudioMetadataPolicy.resolveCapability(
            displayName = displayName,
            pathSegment = uri.lastPathSegment,
            mimeType = mimeType,
        )
        if (declaredCapability == null && !uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) {
            return@withContext null
        }
        val playbackUri = context.resolvePlaybackUri(uri, displayName, clock)
            ?: return@withContext null
        val detected = AudioFormatDetector(context).detect(playbackUri, displayName, mimeType)
        if (!detected.detectionSucceeded || AudioFormatPolicy.playbackSupport(detected) == PlaybackSupport.Unsupported) {
            return@withContext null
        }

        val title = ExternalAudioMetadataPolicy.titleFromDisplayName(displayName)
        val durationMs = detected.durationMs ?: contentResolver.readDurationMs(context, playbackUri, resourceTracker)
        val uriValue = playbackUri.toString()

        Song(
            id = stableExternalId(uriValue, EXTERNAL_SONG_ID_BASE),
            title = title,
            isExplicit = false,
            artist = "Unknown Artist",
            album = "External audio",
            releaseYear = null,
            genre = "",
            audioFormat = detected.displayName,
            audioQuality = null,
            fileName = displayName,
            albumId = stableExternalId(uriValue, EXTERNAL_ALBUM_ID_BASE),
            durationMs = durationMs,
            trackNumber = 0,
            discNumber = 0,
            dateAddedSeconds = 0L,
            dateModifiedSeconds = null,
            uri = playbackUri,
            artUri = null,
            metadataResolved = true,
            albumArtist = null,
        )
    }

    private suspend fun Context.resolvePlaybackUri(
        uri: Uri,
        displayName: String,
        clock: AppClock,
    ): Uri? {
        if (!uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) return uri
        if (hasDurableContentAccess(uri)) return uri
        return ExternalAudioPrivateCopy.materialize(this, uri, displayName, clock)
    }

    private fun Context.hasDurableContentAccess(uri: Uri): Boolean {
        val resolver = contentResolver
        val hasPersistedGrant = runCatching {
            resolver.persistedUriPermissions.any { permission ->
                permission.isReadPermission && permissionGrantsUri(permission.uri, uri)
            }
        }.getOrDefault(false)
        if (hasPersistedGrant) return true
        return uri.authority == MediaStore.AUTHORITY && hasAudioReadPermission()
    }

    private fun Context.permissionGrantsUri(
        grantUri: Uri,
        uri: Uri,
    ): Boolean {
        if (grantUri == uri) return true
        return runCatching {
            DocumentsContract.isTreeUri(grantUri) &&
                grantUri.authority == uri.authority &&
                DocumentsContract.buildDocumentUriUsingTree(
                    grantUri,
                    DocumentsContract.getDocumentId(uri),
                ) == uri
        }.getOrDefault(false)
    }

    private fun Uri.isReadableFileAudioInput(context: Context): Boolean {
        val file = path?.let(::File) ?: return false
        if (!file.isFile || !file.canRead()) return false
        val excludedRoots = buildList {
            add(context.filesDir)
            add(context.cacheDir)
            add(context.noBackupFilesDir)
            context.getExternalFilesDirs(null).filterNotNull().forEach { directory ->
                add(directory.parentFile ?: directory)
                externalSharedStorageRoot(directory)?.let { root ->
                    add(File(root, "Android${File.separator}obb${File.separator}${context.packageName}"))
                }
            }
            context.externalCacheDirs.filterNotNull().forEach { directory ->
                add(directory.parentFile ?: directory)
            }
            context.getExternalFilesDirs(null).filterNotNull().forEach { directory ->
                externalAppMediaDirectory(directory, context.packageName)?.let(::add)
            }
        }
        val externalRoots = buildList {
            context.getExternalFilesDirs(null).filterNotNull().forEach { directory ->
                externalSharedStorageRoot(directory)?.let(::add)
            }
        }
        if (!isAllowedExternalAudioPath(file, externalRoots, excludedRoots)) return false
        val displayName = ExternalAudioMetadataPolicy.sanitizeDisplayName(file.name)
        return ExternalAudioMetadataPolicy.resolveCapability(
            displayName = displayName,
            pathSegment = file.name,
            mimeType = extensionMimeType(),
        ) != null
    }

    private fun File.ancestors(): Sequence<File> = generateSequence(this) { it.parentFile }

    private fun externalSharedStorageRoot(externalFilesDirectory: File): File? =
        externalFilesDirectory.ancestors().firstOrNull { it.name == "Android" }?.parentFile

    private fun Uri.extensionMimeType(): String? {
        val extension = lastPathSegment
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.ROOT)
            ?.takeIf(String::isNotBlank)
            ?: return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }

    private suspend fun ContentResolver.queryDisplayName(uri: Uri): String? {
        return try {
            queryCancellable(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun ContentResolver.safeType(uri: Uri): String? {
        return runCatching { getType(uri) }
            .getOrNull()
            ?.trim()
            ?.takeIf(String::isNotBlank)
    }

    private fun ContentResolver.readDurationMs(
        context: Context,
        uri: Uri,
        resourceTracker: BackendResourceTracker,
    ): Long {
        return runCatching {
            val resource = resourceTracker.acquire(BackendResourceKind.ActiveRetriever)
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    ExternalAudioMetadataPolicy.boundedDurationMs(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION),
                    )
                } finally {
                    retriever.release()
                }
            } finally {
                resource.close()
            }
        }.getOrDefault(0L)
    }
}

internal fun isAllowedExternalAudioPath(
    file: File,
    sharedStorageRoots: List<File>,
    excludedRoots: List<File> = emptyList(),
): Boolean = runCatching {
    val canonicalFile = file.canonicalFile
    if (!canonicalFile.isFile || !canonicalFile.canRead()) return@runCatching false
    val filePath = canonicalFile.toPath()
    val insideSharedStorage = sharedStorageRoots.any { root ->
        val canonicalRoot = root.canonicalFile.toPath()
        filePath != canonicalRoot && filePath.startsWith(canonicalRoot)
    }
    insideSharedStorage && excludedRoots.none { root ->
        filePath.startsWith(root.canonicalFile.toPath())
    }
}.getOrDefault(false)

internal fun externalAppMediaDirectory(externalFilesDirectory: File, packageName: String): File? {
    if (packageName.isBlank() || packageName.contains('/') || packageName.contains('\\')) return null
    val suffix = "${File.separator}Android${File.separator}data${File.separator}$packageName${File.separator}files"
    val path = externalFilesDirectory.absolutePath
    if (!path.endsWith(suffix)) return null
    return File(
        path.removeSuffix(suffix),
        "Android${File.separator}media${File.separator}$packageName",
    )
}

internal object ExternalAudioPrivateCopy {
    private const val DIRECTORY_NAME = "external_audio"
    private const val COPY_BUFFER_SIZE = 32 * 1024
    private const val MAX_COPY_BYTES = 512L * 1024L * 1024L
    private val lockRegistry = mutableMapOf<String, StageLock>()
    private val lockRegistryGuard = Any()

    suspend fun materialize(
        context: Context,
        sourceUri: Uri,
        displayName: String,
        clock: AppClock,
    ): Uri? {
        val metadata = queryMetadata(context.contentResolver, sourceUri)
        val cacheKey = if (metadata.hasReliableRevision) {
            externalAudioStageKey(sourceUri, metadata)
        } else {
            freshExternalAudioStageKey(sourceUri)
        }
        return withStageLock(sourceUri.toString()) {
            ExternalAudioStageUsage.registerDirectory(context.noBackupFilesDir.resolve(DIRECTORY_NAME))
            materializeLocked(context, sourceUri, displayName, metadata, cacheKey, clock)
        }
    }

    private suspend fun materializeLocked(
        context: Context,
        sourceUri: Uri,
        displayName: String,
        metadata: ExternalAudioStageMetadata,
        cacheKey: String,
        clock: AppClock,
    ): Uri? {
        val directory = context.noBackupFilesDir.resolve(DIRECTORY_NAME)
        if (!directory.exists() && !directory.mkdirs()) return null
        val target = directory.resolve("$cacheKey${extension(displayName)}")
        if (isReusableTarget(target, metadata, clock)) {
            prune(directory, target, clock)
            return Uri.fromFile(target)
        }
        if (target.exists() && !target.isFile) return null

        val declaredSize = metadata.sizeBytes
        if (declaredSize != null && declaredSize > MAX_COPY_BYTES) return null
        prune(directory, target, clock)
        if (!hasFreeSpaceForCopy(directory, declaredSize)) return null

        val temporary = runCatching {
            File.createTempFile(".${target.name}.", ".tmp", directory)
        }.getOrNull() ?: return null
        return try {
            copyToTemporary(context, sourceUri, temporary, directory, declaredSize)
            commitTemporary(temporary, target)
            verifyStagedTarget(target, declaredSize)
            prune(directory, target, clock)
            Uri.fromFile(target)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            temporary.delete()
            throw cancelled
        } catch (_: IOException) {
            temporary.delete()
            null
        } catch (_: SecurityException) {
            temporary.delete()
            null
        } catch (_: IllegalArgumentException) {
            temporary.delete()
            null
        }
    }

    private fun isReusableTarget(
        target: File,
        metadata: ExternalAudioStageMetadata,
        clock: AppClock,
    ): Boolean {
        if (!target.isFile || target.length() <= 0L) return false
        return if (metadata.hasReliableRevision) {
            target.length() == metadata.sizeBytes
        } else {
            isExternalAudioStageFresh(
                nowMs = clock.wallTimeMs(),
                modifiedAtMs = target.lastModified(),
                maxAgeMs = UNKNOWN_REVISION_TTL_MS,
            )
        }
    }

    private fun hasFreeSpaceForCopy(directory: File, declaredSize: Long?): Boolean {
        val required = declaredSize
            ?.coerceAtMost(MAX_COPY_BYTES)
            ?.let { it + MIN_EXTERNAL_AUDIO_REMAINING_BYTES }
            ?: MIN_EXTERNAL_AUDIO_REMAINING_BYTES
        return StatFs(directory.path).availableBytes >= required
    }

    private suspend fun copyToTemporary(
        context: Context,
        sourceUri: Uri,
        temporary: File,
        directory: File,
        declaredSize: Long?,
    ) {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(temporary).use { output ->
                copyAudioStream(input, output, declaredSize) { StatFs(directory.path).availableBytes }
                output.fd.sync()
            }
        } ?: throw IOException("External audio source could not be opened.")
    }

    internal suspend fun copyAudioStream(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        declaredSize: Long?,
        availableBytes: () -> Long,
    ) {
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        var total = 0L
        var nextStorageCheck = 0L
        while (true) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            var read = input.read(buffer)
            if (read == 0) {
                val singleByte = input.read()
                if (singleByte < 0) break
                buffer[0] = singleByte.toByte()
                read = 1
            }
            if (read < 0) break
            if (total > MAX_COPY_BYTES - read) {
                throw IOException("External audio source exceeds the private copy limit.")
            }
            total += read
            if (total >= nextStorageCheck) {
                if (!hasExternalAudioCopySpace(availableBytes(), read)) {
                    throw IOException("Insufficient private storage for external audio.")
                }
                nextStorageCheck = total + (1L * 1024L * 1024L)
            }
            output.write(buffer, 0, read)
        }
        if (total == 0L) throw IOException("External audio source is empty.")
        if (declaredSize != null && total != declaredSize) {
            throw IOException("External audio source changed while it was copied.")
        }
    }

    private fun commitTemporary(temporary: File, target: File) {
        try {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (unsupported: AtomicMoveNotSupportedException) {
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (failure: IOException) {
                failure.addSuppressed(unsupported)
                throw failure
            }
        }
    }

    private fun verifyStagedTarget(target: File, declaredSize: Long?) {
        if (!target.isFile || target.length() <= 0L ||
            declaredSize != null && target.length() != declaredSize
        ) {
            throw IOException("External audio staging commit was incomplete.")
        }
    }

    private suspend fun <T> withStageLock(
        key: String,
        block: suspend () -> T,
    ): T {
        val stageLock = synchronized(lockRegistryGuard) {
            lockRegistry.getOrPut(key, ::StageLock).also { it.references += 1 }
        }
        return try {
            stageLock.mutex.withLock { block() }
        } finally {
            synchronized(lockRegistryGuard) {
                stageLock.references -= 1
                if (stageLock.references == 0) lockRegistry.remove(key, stageLock)
            }
        }
    }

    private suspend fun queryMetadata(
        resolver: android.content.ContentResolver,
        uri: Uri,
    ): ExternalAudioStageMetadata {
        return try {
            resolver.queryCancellable(
                uri,
                arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use ExternalAudioStageMetadata()
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                ExternalAudioStageMetadata(
                    sizeBytes = sizeIndex.takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { cursor.getLong(it) }
                        ?.takeIf { it >= 0L },
                    modifiedAtMs = modifiedIndex.takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { cursor.getLong(it) }
                        ?.takeIf { it >= 0L },
                )
            } ?: ExternalAudioStageMetadata()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            ExternalAudioStageMetadata()
        }
    }

    private fun freshExternalAudioStageKey(sourceUri: Uri): String {
        return externalAudioStageKey(
            sourceUri = sourceUri,
            metadata = ExternalAudioStageMetadata(
                sizeBytes = null,
                modifiedAtMs = null,
            ),
        )
    }

    private fun extension(displayName: String): String {
        val suffix = displayName.substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
            .filter { it.isLetterOrDigit() }
            .take(12)
        return suffix.takeIf(String::isNotBlank)?.let { ".$it" }.orEmpty()
    }

    internal fun prune(
        directory: File,
        keep: File,
        clock: AppClock,
        maxCacheBytes: Long = MAX_CACHE_BYTES,
    ) {
        val now = clock.wallTimeMs()
        val candidates = ArrayList<CacheEntry>()
        var totalBytes = 0L
        for (file in directory.listFiles() ?: return) {
            val temporary = file.name.endsWith(".tmp")
            val isProtected = file == keep || ExternalAudioStageUsage.isActive(file)
            val modified = file.lastModified()
            val maxAge = if (temporary) MAX_TEMP_FILE_AGE_MS else MAX_CACHE_AGE_MS
            if (!isProtected && now - modified > maxAge && file.delete()) continue
            if (temporary || !file.isFile) continue
            val size = file.length()
            totalBytes += size
            if (!isProtected) candidates.add(CacheEntry(file, modified, size))
        }
        if (totalBytes <= maxCacheBytes) return
        candidates.sortWith { left, right -> left.modified.compareTo(right.modified) }
        for ((file, modified, size) in candidates) {
            if (totalBytes <= maxCacheBytes) break
            if (ExternalAudioStageUsage.isActive(file) || file.lastModified() != modified) continue
            if (file.delete()) totalBytes -= size
        }
    }

    private data class CacheEntry(val file: File, val modified: Long, val size: Long)

    private const val MAX_CACHE_AGE_MS = 7L * 24L * 60L * 60L * 1_000L
    private const val MAX_TEMP_FILE_AGE_MS = 60L * 60L * 1_000L
    private const val MAX_CACHE_BYTES = 512L * 1024L * 1024L
    private const val UNKNOWN_REVISION_TTL_MS = 15L * 60L * 1_000L

    private class StageLock {
        val mutex = Mutex()
        var references = 0
    }
}

internal object ExternalAudioStageUsage {
    private val stageDirectory = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val activePaths = java.util.concurrent.atomic.AtomicReference<Set<String>>(emptySet())

    fun registerDirectory(directory: File) {
        stageDirectory.compareAndSet(null, directory.absolutePath)
    }

    // Playback publishes immutable queue snapshots. Avoid keeping a discarded
    // queue alive solely to recognize transport-only state changes.
    private var lastQueue: java.lang.ref.WeakReference<List<Song>>? = null

    @Synchronized
    fun setActivePlaybackSongs(songs: List<Song>) {
        val directory = stageDirectory.get() ?: return
        if (lastQueue?.get() === songs) return
        val prefix = if (directory.endsWith(File.separator)) directory else "$directory${File.separator}"
        val paths = buildSet {
            for (song in songs) {
                val path = song.uri.path ?: continue
                if (path.startsWith(prefix)) add(path)
            }
        }
        activePaths.set(paths)
        lastQueue = java.lang.ref.WeakReference(songs)
    }

    fun isActive(file: File): Boolean = file.absolutePath in activePaths.get()
}

internal data class ExternalAudioStageMetadata(
    val sizeBytes: Long? = null,
    val modifiedAtMs: Long? = null,
) {
    val hasReliableRevision: Boolean
        get() = sizeBytes != null && modifiedAtMs != null
}

internal fun externalAudioStageKey(
    sourceUri: Uri,
    metadata: ExternalAudioStageMetadata,
): String {
    val value = listOf(
        sourceUri.toString(),
        metadata.sizeBytes?.toString().orEmpty(),
        metadata.modifiedAtMs?.toString().orEmpty(),
    ).joinToString("|")
    return MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte) }
}

internal fun stableExternalId(
    uriValue: String,
    base: Long,
): Long {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(uriValue.toByteArray(Charsets.UTF_8))
    val positive = ByteBuffer.wrap(digest, 0, Long.SIZE_BYTES).long and Long.MAX_VALUE
    return base + (positive % EXTERNAL_ID_RANGE)
}

private const val EXTERNAL_ID_RANGE = 1_000_000_000_000L
private const val EXTERNAL_SONG_ID_BASE = -8_000_000_000_000L

internal fun isExternalAudioSongId(id: Long): Boolean =
    id >= EXTERNAL_SONG_ID_BASE && id < EXTERNAL_SONG_ID_BASE + EXTERNAL_ID_RANGE

internal fun hasExternalAudioCopySpace(availableBytes: Long, nextChunkBytes: Int): Boolean =
    availableBytes >= MIN_EXTERNAL_AUDIO_REMAINING_BYTES &&
        nextChunkBytes >= 0 &&
        nextChunkBytes.toLong() <= availableBytes - MIN_EXTERNAL_AUDIO_REMAINING_BYTES

internal fun isExternalAudioStageFresh(
    nowMs: Long,
    modifiedAtMs: Long,
    maxAgeMs: Long,
): Boolean = nowMs >= modifiedAtMs && nowMs - modifiedAtMs <= maxAgeMs

private const val MIN_EXTERNAL_AUDIO_REMAINING_BYTES = 4L * 1024L * 1024L
