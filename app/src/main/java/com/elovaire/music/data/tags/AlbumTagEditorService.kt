package elovaire.music.droidbeauty.app.data.tags

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.net.Uri
import android.os.Build
import android.util.Log
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.data.audio.AudioFormatDetector
import elovaire.music.droidbeauty.app.data.audio.DetectedAudioFormat
import elovaire.music.droidbeauty.app.data.audio.AudioFormatPolicy
import elovaire.music.droidbeauty.app.data.audio.AudioTagIO
import elovaire.music.droidbeauty.app.data.audio.EmbeddedDescriptionMetadata
import elovaire.music.droidbeauty.app.data.artwork.isArtworkBoundsSafe
import elovaire.music.droidbeauty.app.data.audio.TagWriteSupport
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationJournal
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationRuntime
import elovaire.music.droidbeauty.app.data.mutation.MediaFileMutationRunner
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationFaultInjector
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationTransactionPhase
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationStage
import elovaire.music.droidbeauty.app.data.mutation.NoOpMediaMutationFaultInjector
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationOperation
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationType
import elovaire.music.droidbeauty.app.data.mutation.VerifiedMediaFileMutationResult
import elovaire.music.droidbeauty.app.data.mutation.VerifiedMediaFileMutationTransaction
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.platform.ContentIo
import elovaire.music.droidbeauty.app.platform.MediaWriteTargetClassifier
import elovaire.music.droidbeauty.app.platform.MediaWriteTarget
import elovaire.music.droidbeauty.app.platform.mediaStoreWritePendingIntent
import elovaire.music.droidbeauty.app.domain.kernel.MediaMutationStatus
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.File
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.reference.PictureTypes

internal data class EditableAlbumTrack(
    val songId: Long,
    val title: String,
    val artist: String,
    val trackNumber: Int,
    val discNumber: Int,
    val durationMs: Long? = null,
)

internal sealed interface TagFieldEdit<out T> {
    data object Unchanged : TagFieldEdit<Nothing>
    data object Cleared : TagFieldEdit<Nothing>
    data class Value<T>(val value: T) : TagFieldEdit<T>
}

internal data class AlbumTagEditRequest(
    val album: Album,
    val albumTitle: TagFieldEdit<String>,
    val albumArtist: TagFieldEdit<String>,
    override val releaseYear: TagFieldEdit<Int>,
    override val genre: TagFieldEdit<String>,
    override val coverArtUri: Uri?,
    override val coverArtBytes: ByteArray? = null,
    override val tracks: List<EditableAlbumTrack>,
) : TagMutationRequest {
    override val songs: List<Song> get() = album.songs
    override val collectionTitle: TagFieldEdit<String> get() = albumTitle
    override val collectionArtist: TagFieldEdit<String> get() = albumArtist
    override val collectionDescription: TagFieldEdit<String> get() = TagFieldEdit.Unchanged
}

internal data class TagEditApplyResult(
    val editedSongIds: List<Long>,
    val editedUris: List<Uri>,
    val editedFilePaths: List<String>,
    val editedSongs: List<Song>,
    val artworkChanged: Boolean,
    val failures: List<TagEditFailure> = emptyList(),
    val permissionRequest: PendingIntent? = null,
)

internal interface AlbumTagEditor {
    suspend fun applyEdits(
        request: AlbumTagEditRequest,
        writeConsentGranted: Boolean,
    ): TagEditApplyResult

    suspend fun applyEdits(request: AlbumTagEditRequest): TagEditApplyResult =
        applyEdits(request, writeConsentGranted = false)
}

internal data class TagEditFailure(
    val songId: Long,
    val fileName: String,
    val reason: String,
    val cause: TagEditFailureCause = TagEditFailureCause.Unknown(reason),
)

internal sealed interface TagEditFailureCause {
    data object UnsupportedFormat : TagEditFailureCause
    data object UnsupportedArtworkFormat : TagEditFailureCause
    data object CannotReadArtwork : TagEditFailureCause
    data object CannotOpenInput : TagEditFailureCause
    data object CannotOpenOutput : TagEditFailureCause
    data object TempWriteFailed : TagEditFailureCause
    data object TempVerificationFailed : TagEditFailureCause
    data object PersistedVerificationFailed : TagEditFailureCause
    data object PermissionRequired : TagEditFailureCause
    data object PermissionDeniedAfterGrant : TagEditFailureCause
    data object RollbackFailed : TagEditFailureCause
    data class InvalidInput(val failure: TagEditValidationFailure) : TagEditFailureCause
    data class TagLibraryFailure(val message: String) : TagEditFailureCause
    data class Unknown(val message: String?) : TagEditFailureCause
}

internal class AlbumTagEditorService(
    context: Context,
    private val mediaMutationJournal: MediaMutationJournal? = null,
    mediaMutationRuntime: MediaMutationRuntime? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val faultInjector: MediaMutationFaultInjector = NoOpMediaMutationFaultInjector,
    networkRegistryProvider: (() -> NetworkFileSystemRegistry)? = null,
) : AlbumTagEditor, TagMutationEditor {
    private val appContext = context.applicationContext
    private val contentResolver: ContentResolver = appContext.contentResolver
    private val contentIo = ContentIo(contentResolver)
    private val audioFormatDetector = AudioFormatDetector(appContext)
    private val mutationRunner = MediaFileMutationRunner(appContext, TEMP_TAG_EDIT_DIR_NAME, faultInjector, networkRegistryProvider)
    private val mutationTransaction = VerifiedMediaFileMutationTransaction(
        mutationRunner = mutationRunner,
        mediaMutationJournal = mediaMutationJournal,
        faultInjector = faultInjector,
    )
    private val mutationRuntime = mediaMutationRuntime ?: MediaMutationRuntime()
    override suspend fun applyEdits(
        request: AlbumTagEditRequest,
        writeConsentGranted: Boolean,
    ): TagEditApplyResult = applyEdits(request as TagMutationRequest, writeConsentGranted)

    override suspend fun applyEdits(
        request: TagMutationRequest,
        writeConsentGranted: Boolean,
    ): TagEditApplyResult = withContext(ioDispatcher) {
        mutationRuntime.withTargets(request.songs.map(Song::uri)) {
        logDebug("Applying tag edit songs=${request.songs.size} tracks=${request.tracks.size}")
        val plans = TagEditPlanner.plansFor(request)
        TagEditPlanner.validationFailure(request)?.let { validationFailure ->
            return@withTargets TagEditApplyResult(
                editedSongIds = emptyList(),
                editedUris = emptyList(),
                editedFilePaths = emptyList(),
                editedSongs = emptyList(),
                artworkChanged = false,
                failures = request.songs.map { song ->
                    TagEditFailure(
                        songId = song.id,
                        fileName = song.fileName,
                        reason = validationFailure.userMessage(),
                        cause = TagEditFailureCause.InvalidInput(validationFailure),
                    )
                },
            )
        }
        val coverArtBytes = request.coverArtBytes ?: request.coverArtUri?.let(::readBytes)
        val coverArtMimeType = coverArtBytes?.let(::detectMimeType)
        val editedSongIds = mutableListOf<Long>()
        val editedUris = mutableListOf<Uri>()
        val editedSongs = mutableListOf<Song>()
        val failures = mutableListOf<TagEditFailure>()
        var permissionRequest: PendingIntent? = null
        if (request.coverArtUri != null && coverArtBytes == null) {
            return@withTargets TagEditApplyResult(
                editedSongIds = emptyList(),
                editedUris = emptyList(),
                editedFilePaths = emptyList(),
                editedSongs = emptyList(),
                artworkChanged = false,
                failures = plans.map { plan ->
                    TagEditFailure(
                        songId = plan.song.id,
                        fileName = plan.song.fileName,
                        reason = "Unable to read the selected artwork.",
                        cause = TagEditFailureCause.CannotReadArtwork,
                    )
                },
            )
        }
        val detectedFormats = mutableMapOf<Long, DetectedAudioFormat?>()
        val preflightFailures = plans.mapNotNull { plan ->
            preflightFailure(
                plan = plan,
                hasArtwork = coverArtBytes != null,
                writeConsentGranted = writeConsentGranted,
                detectedFormats = detectedFormats,
            )
        }
        if (preflightFailures.isNotEmpty()) {
            return@withTargets TagEditApplyResult(
                editedSongIds = emptyList(),
                editedUris = emptyList(),
                editedFilePaths = emptyList(),
                editedSongs = emptyList(),
                artworkChanged = false,
                failures = preflightFailures,
            )
        }
        plans.forEach { plan ->
            val result = applyPlan(
                plan = plan,
                request = request,
                coverArtBytes = coverArtBytes,
                coverArtMimeType = coverArtMimeType,
                writeConsentGranted = writeConsentGranted,
                detectedFormat = detectedFormats[plan.song.id],
            )
            result.editedSong?.let { song ->
                editedSongIds += song.id
                editedUris += song.uri
                editedSongs += song
            }
            result.failure?.let(failures::add)
            if (permissionRequest == null) permissionRequest = result.permissionRequest
        }
        TagEditApplyResult(
            editedSongIds = editedSongIds,
            editedUris = editedUris,
            editedFilePaths = emptyList(),
            editedSongs = editedSongs,
            artworkChanged = coverArtBytes != null && editedSongIds.isNotEmpty(),
            failures = failures,
            permissionRequest = permissionRequest,
        )
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "TooGenericExceptionCaught")
    private suspend fun applyPlan(
        plan: TagEditPlan,
        request: TagMutationRequest,
        coverArtBytes: ByteArray?,
        coverArtMimeType: String?,
        writeConsentGranted: Boolean,
        detectedFormat: DetectedAudioFormat?,
    ): SingleTagEditResult {
        val song = plan.song
        val trackEdit = plan.trackEdit
        faultInjector.checkpoint(MediaMutationTransactionPhase.BeforeJournal)
        val mutationId = mediaMutationJournal?.create(
            MediaMutationOperation(
                type = if (coverArtBytes != null) MediaMutationType.ArtworkWrite else MediaMutationType.TagEdit,
                songId = song.id,
                albumId = song.albumId,
                uri = song.uri,
                displayName = song.fileName,
            ),
        )
        if (AudioFormatPolicy.tagWriteSupport(detectedFormat, song.fileName) != TagWriteSupport.Safe) {
            val capability = AudioFormatPolicy.capabilityForFileName(song.fileName)
            val extension = song.fileName.substringAfterLast('.', "unknown").take(12)
            logDebug("Skipped unsafe tag write extension=$extension reason=${capability?.notes ?: "unknown format"}")
            mutationId?.let {
                mediaMutationJournal.mark(it, MediaMutationStatus.Failed, "Unsupported tag write format")
            }
            return SingleTagEditResult(
                failure = TagEditFailure(
                    songId = song.id,
                    fileName = song.fileName,
                    reason = "This audio format cannot be tagged safely.",
                    cause = TagEditFailureCause.UnsupportedFormat,
                ),
            )
        }
        if (coverArtBytes != null && !AudioFormatPolicy.canEmbedArtwork(detectedFormat, song.fileName)) {
            mutationId?.let {
                mediaMutationJournal.mark(it, MediaMutationStatus.Failed, "Unsupported artwork write format")
            }
            return SingleTagEditResult(
                failure = TagEditFailure(
                    songId = song.id,
                    fileName = song.fileName,
                    reason = "Artwork cannot be embedded safely in this audio format.",
                    cause = TagEditFailureCause.UnsupportedArtworkFormat,
                ),
            )
        }
        if (trackEdit == null) {
            logDebug("Missing per-track edit row; applying album-level values only.")
        }
        val effectiveTrack = EffectiveTrackEdit.from(song, trackEdit)
        val expected = expectedTagValues(request, trackEdit, effectiveTrack)
        return when (val transaction = mutationTransaction.execute(
            song = song,
            operation = MediaMutationOperation(
                mutationId = mutationId,
                type = if (coverArtBytes != null) MediaMutationType.ArtworkWrite else MediaMutationType.TagEdit,
                songId = song.id,
                albumId = song.albumId,
                uri = song.uri,
                displayName = song.fileName,
            ),
            mutationId = mutationId,
            mutateWorkingCopy = { workingFile ->
                logPhase(TagEditWritePhase.TempWrite, song, writeConsentGranted)
                updateTagFile(
                    tempFile = workingFile,
                    originalSong = song,
                    request = request,
                    track = effectiveTrack,
                    coverArtBytes = coverArtBytes,
                    coverArtMimeType = coverArtMimeType,
                )
            },
            verifyWorkingCopy = { workingFile ->
                logPhase(TagEditWritePhase.TempVerification, song, writeConsentGranted)
                val verificationFailures = verifyWrittenTags(
                    tempFile = workingFile,
                    expected = expected,
                    expectedArtwork = coverArtBytes,
                )
                check(verificationFailures.isEmpty()) { verificationFailures.joinToString() }
            },
            verifyPersistedCopy = { persistedFile ->
                logPhase(TagEditWritePhase.PersistedVerification, song, writeConsentGranted)
                val verificationFailures = verifyWrittenTags(
                    tempFile = persistedFile,
                    expected = expected,
                    expectedArtwork = coverArtBytes,
                )
                check(verificationFailures.isEmpty()) { verificationFailures.joinToString() }
            },
        )) {
            is VerifiedMediaFileMutationResult.Success -> {
                val editedSong = song.copy(
                    title = trackEdit?.let { effectiveTrack.title } ?: song.title,
                    artist = trackEdit?.let { effectiveTrack.artist } ?: song.artist,
                    album = request.collectionTitle.valueOr(song.album),
                    albumArtist = request.collectionArtist.valueOr(song.albumArtist ?: song.artist)
                        .takeIf(String::isNotBlank),
                    releaseYear = request.releaseYear.valueOr(song.releaseYear),
                    genre = request.genre.valueOr(song.genre),
                    description = when (val edit = request.collectionDescription) {
                        TagFieldEdit.Unchanged -> song.description
                        TagFieldEdit.Cleared -> null
                        is TagFieldEdit.Value -> edit.value.trim()
                    },
                    trackNumber = trackEdit?.let { effectiveTrack.trackNumber } ?: song.trackNumber,
                    discNumber = trackEdit?.let { effectiveTrack.discNumber } ?: song.discNumber,
                    metadataResolved = true,
                )
                logDebug("Tag write completed")
                SingleTagEditResult(editedSong = editedSong)
            }
            is VerifiedMediaFileMutationResult.Failure -> mapTransactionFailure(
                song = song,
                writeConsentGranted = writeConsentGranted,
                transaction = transaction,
            )
        }
    }

    private suspend fun mapTransactionFailure(
        song: Song,
        writeConsentGranted: Boolean,
        transaction: VerifiedMediaFileMutationResult.Failure,
    ): SingleTagEditResult {
        val mutationId = transaction.mutationId
        val throwable = transaction.cause
        if (transaction.rollbackFailed) {
            mutationId?.let { mediaMutationJournal?.mark(it, MediaMutationStatus.NeedsRepair) }
            return SingleTagEditResult(
                failure = TagEditFailure(
                    songId = song.id,
                    fileName = song.fileName,
                    reason = "The song could not be restored after the tag write failed.",
                    cause = TagEditFailureCause.RollbackFailed,
                ),
            )
        }
        if (throwable is RecoverableSecurityException) {
            mutationId?.let { mediaMutationJournal?.mark(it, MediaMutationStatus.NeedsPermission) }
            return SingleTagEditResult(
                permissionRequest = throwable.userAction.actionIntent.takeIf { !writeConsentGranted },
                failure = TagEditFailure(
                    songId = song.id,
                    fileName = song.fileName,
                    reason = if (writeConsentGranted) {
                        "The system did not allow this file to be updated after write access was granted."
                    } else {
                        "Additional write access is required for this file."
                    },
                    cause = if (writeConsentGranted) {
                        TagEditFailureCause.PermissionDeniedAfterGrant
                    } else {
                        TagEditFailureCause.PermissionRequired
                    },
                ),
            )
        }
        val phase = transaction.stage.toTagEditWritePhase()
        if (throwable is SecurityException) {
            val permissionRequest = if (
                !writeConsentGranted && MediaWriteTargetClassifier.classify(appContext, song.uri) is MediaWriteTarget.MediaStoreItem
            ) {
                mediaStoreWritePendingIntent(appContext, listOf(song.uri))
            } else {
                null
            }
            mutationId?.let {
                mediaMutationJournal?.mark(
                    it,
                    if (permissionRequest != null) MediaMutationStatus.NeedsPermission else MediaMutationStatus.Failed,
                    phase.name,
                )
            }
            return SingleTagEditResult(
                permissionRequest = permissionRequest,
                failure = TagEditFailure(
                    songId = song.id,
                    fileName = song.fileName,
                    reason = phase.userMessage,
                    cause = if (permissionRequest != null) {
                        TagEditFailureCause.PermissionRequired
                    } else if (writeConsentGranted) {
                        TagEditFailureCause.PermissionDeniedAfterGrant
                    } else {
                        phase.cause
                    },
                ),
            )
        }
        logDebug(safePrivacyFailureMessage("Tag write failed phase=${phase.name}", throwable))
        return SingleTagEditResult(
            failure = TagEditFailure(
                songId = song.id,
                fileName = song.fileName,
                reason = phase.userMessage,
                cause = phase.cause,
            ),
        )
    }

    private fun expectedTagValues(
        request: TagMutationRequest,
        trackEdit: EditableAlbumTrack?,
        effectiveTrack: EffectiveTrackEdit,
    ): ExpectedTagValues = ExpectedTagValues(
        title = trackEdit?.let { effectiveTrack.title },
        artist = trackEdit?.let { effectiveTrack.artist },
        album = request.collectionTitle.expectedValue(),
        albumArtist = request.collectionArtist.expectedValue(),
        description = request.collectionDescription.expectedValue(),
        year = request.releaseYear.expectedYear(),
        genre = request.genre.expectedValue(),
        shouldClearAlbum = request.collectionTitle is TagFieldEdit.Cleared,
        shouldClearAlbumArtist = request.collectionArtist is TagFieldEdit.Cleared,
        shouldClearDescription = request.collectionDescription is TagFieldEdit.Cleared,
        shouldClearYear = request.releaseYear is TagFieldEdit.Cleared,
        shouldClearGenre = request.genre is TagFieldEdit.Cleared,
        trackNumber = trackEdit?.let { effectiveTrack.trackNumber.coerceAtLeast(1).toString() },
        discNumber = trackEdit?.let { effectiveTrack.discNumber.coerceAtLeast(1).toString() },
    )

    private fun preflightFailure(
        plan: TagEditPlan,
        hasArtwork: Boolean,
        writeConsentGranted: Boolean,
        detectedFormats: MutableMap<Long, DetectedAudioFormat?>,
    ): TagEditFailure? {
        val song = plan.song
        val preflight = runCatching {
            val detectedFormat = detectFormat(song)
            check(AudioFormatPolicy.tagWriteSupport(detectedFormat, song.fileName) == TagWriteSupport.Safe) {
                "This audio format cannot be tagged safely."
            }
            check(!hasArtwork || AudioFormatPolicy.canEmbedArtwork(detectedFormat, song.fileName)) {
                "Artwork cannot be embedded safely in this audio format."
            }
            mutationRunner.preflight(song)
            detectedFormats[song.id] = detectedFormat
        }
        preflight.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        val failure = preflight.exceptionOrNull() ?: run {
            logPhase(TagEditWritePhase.PermissionPreflight, song, writeConsentGranted)
            return null
        }
        logDebug(
            safePrivacyFailureMessage(
                "Preflight failed target=${MediaWriteTargetClassifier.classify(appContext, song.uri)::class.simpleName} " +
                    "uriScheme=${song.uri.scheme.orEmpty()}",
                failure,
            ),
        )
        val message = failure.message.orEmpty()
        val cause = when {
            message == "This audio format cannot be tagged safely." -> TagEditFailureCause.UnsupportedFormat
            message == "Artwork cannot be embedded safely in this audio format." ->
                TagEditFailureCause.UnsupportedArtworkFormat
            message.contains("write", ignoreCase = true) -> TagEditFailureCause.CannotOpenOutput
            else -> TagEditFailureCause.CannotOpenInput
        }
        return TagEditFailure(
            songId = song.id,
            fileName = song.fileName,
            reason = message.ifBlank { "This song is not ready for safe tag editing." },
            cause = cause,
        )
    }

    private fun detectFormat(song: Song): DetectedAudioFormat? {
        if (!AudioFormatPolicy.requiresContainerValidation(song.fileName.substringAfterLast('.', ""))) return null
        if (!NetworkResourceUri.isNetworkUri(song.uri)) return audioFormatDetector.detect(song.uri, song.fileName, null)
        val temporary = mutationRunner.copySongToTemp(song, "probe")
        return try {
            audioFormatDetector.detect(Uri.fromFile(temporary), song.fileName, null)
        } finally {
            temporary.delete()
        }
    }

    private fun logPhase(
        phase: TagEditWritePhase,
        song: Song,
        writeConsentGranted: Boolean,
        replacementBytes: Long? = null,
    ) {
        val target = MediaWriteTargetClassifier.classify(appContext, song.uri)
        logDebug(
            "phase=${phase.name} sdk=${Build.VERSION.SDK_INT} target=${target::class.simpleName} " +
                "authority=${song.uri.authority.orEmpty()} consent=$writeConsentGranted " +
                "replacementBytes=${replacementBytes ?: -1L}",
        )
    }

    private fun updateTagFile(
        tempFile: File,
        originalSong: Song,
        request: TagMutationRequest,
        track: EffectiveTrackEdit,
        coverArtBytes: ByteArray?,
        coverArtMimeType: String?,
    ) = AudioTagIO.edit(tempFile) { tag ->
        applyTextEdit(tag, FieldKey.ALBUM, request.collectionTitle)
        applyTextEdit(tag, FieldKey.ALBUM_ARTIST, request.collectionArtist)
        applyDescriptionEdit(tag, request.collectionDescription, originalSong.description)
        applyTextEdit(tag, FieldKey.GENRE, request.genre)
        if (request.tracks.any { it.songId == originalSong.id }) {
            setOrDeleteTextField(tag, FieldKey.ARTIST, track.artist.trim().ifBlank { originalSong.artist })
            setOrDeleteTextField(tag, FieldKey.TITLE, track.title.trim().ifBlank { originalSong.title })
            setOrDeleteTextField(tag, FieldKey.TRACK, track.trackNumber.coerceAtLeast(1).toString())
            setOrDeleteTextField(tag, FieldKey.DISC_NO, track.discNumber.coerceAtLeast(1).toString())
        }
        applyReleaseYear(tag, request.releaseYear)
        if (coverArtBytes != null && coverArtMimeType != null) {
            runCatching { tag.deleteArtworkField() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(coverArtBytes, 0, coverArtBytes.size, bounds)
            require(isArtworkBoundsSafe(bounds.outWidth, bounds.outHeight))
            if (tag is FlacTag) {
                tag.setField(
                    tag.createArtworkField(
                        coverArtBytes,
                        PictureTypes.DEFAULT_ID,
                        coverArtMimeType,
                        "",
                        bounds.outWidth,
                        bounds.outHeight,
                        0,
                        0,
                    ),
                )
            } else {
                tag.setField(AndroidArtwork().apply {
                    binaryData = coverArtBytes
                    mimeType = coverArtMimeType
                    description = ""
                    pictureType = PictureTypes.DEFAULT_ID
                    width = bounds.outWidth
                    height = bounds.outHeight
                })
            }
        }
    }

    private fun applyTextEdit(
        tag: org.jaudiotagger.tag.Tag,
        fieldKey: FieldKey,
        edit: TagFieldEdit<String>,
    ) {
        when (edit) {
            TagFieldEdit.Unchanged -> Unit
            TagFieldEdit.Cleared -> runCatching { tag.deleteField(fieldKey) }
            is TagFieldEdit.Value -> setOrDeleteTextField(tag, fieldKey, edit.value)
        }
    }

    private fun applyDescriptionEdit(
        tag: org.jaudiotagger.tag.Tag,
        edit: TagFieldEdit<String>,
        legacyValue: String?,
    ) {
        when (edit) {
            TagFieldEdit.Unchanged -> Unit
            TagFieldEdit.Cleared -> EmbeddedDescriptionMetadata.write(tag, null, legacyValue)
            is TagFieldEdit.Value -> EmbeddedDescriptionMetadata.write(tag, edit.value)
        }
    }

    private fun applyReleaseYear(
        tag: org.jaudiotagger.tag.Tag,
        edit: TagFieldEdit<Int>,
    ) {
        when (edit) {
            TagFieldEdit.Unchanged -> Unit
            TagFieldEdit.Cleared -> {
                runCatching { tag.deleteField(FieldKey.YEAR) }
                runCatching { tag.deleteField(FieldKey.ORIGINAL_YEAR) }
            }
            is TagFieldEdit.Value -> {
                val year = edit.value.coerceIn(MIN_RELEASE_YEAR, MAX_RELEASE_YEAR).toString()
                runCatching { tag.deleteField(FieldKey.YEAR) }
                tag.setField(tag.createField(FieldKey.YEAR, year))
                runCatching { tag.deleteField(FieldKey.ORIGINAL_YEAR) }
                runCatching { tag.setField(tag.createField(FieldKey.ORIGINAL_YEAR, year)) }
            }
        }
    }

    private fun setOrDeleteTextField(
        tag: org.jaudiotagger.tag.Tag,
        fieldKey: FieldKey,
        value: String?,
    ) {
        val normalizedValue = value?.trim().orEmpty()
        runCatching { tag.deleteField(fieldKey) }
        if (normalizedValue.isNotBlank()) {
            tag.setField(tag.createField(fieldKey, normalizedValue))
        }
    }

    private fun verifyWrittenTags(
        tempFile: File,
        expected: ExpectedTagValues,
        expectedArtwork: ByteArray?,
    ): List<String> {
        val tag = AudioTagIO.read(tempFile) ?: AudioFileIO.read(tempFile).tagOrCreateAndSetDefault
        val failures = mutableListOf<String>()

        fun check(field: FieldKey, expectedValue: String?, label: String) {
            val normalizedExpected = expectedValue.orEmpty().trim()
            if (normalizedExpected.isBlank()) return
            val actual = tag.getFirst(field).orEmpty().trim()
            if (!tagValuesMatch(field, normalizedExpected, actual)) {
                failures += "$label expected '$normalizedExpected' but was '$actual'"
            }
        }

        fun checkCleared(field: FieldKey, label: String, shouldBeCleared: Boolean) {
            if (!shouldBeCleared) return
            val actual = tag.getFirst(field).orEmpty().trim()
            if (actual.isNotEmpty()) {
                failures += "$label should be cleared but was '$actual'"
            }
        }

        check(FieldKey.TITLE, expected.title, "Title")
        check(FieldKey.ARTIST, expected.artist, "Artist")
        check(FieldKey.ALBUM, expected.album, "Album")
        check(FieldKey.ALBUM_ARTIST, expected.albumArtist, "Album artist")
        if (expected.description != null && !EmbeddedDescriptionMetadata.matches(tag, expected.description)) {
            failures += "Description did not match the saved value"
        }
        check(FieldKey.YEAR, expected.year, "Year")
        check(FieldKey.GENRE, expected.genre, "Genre")
        checkCleared(FieldKey.ALBUM, "Album", expected.shouldClearAlbum)
        checkCleared(FieldKey.ALBUM_ARTIST, "Album artist", expected.shouldClearAlbumArtist)
        if (expected.shouldClearDescription && EmbeddedDescriptionMetadata.read(tag) != null) {
            failures += "Description should be cleared"
        }
        checkCleared(FieldKey.YEAR, "Year", expected.shouldClearYear)
        checkCleared(FieldKey.GENRE, "Genre", expected.shouldClearGenre)
        check(FieldKey.TRACK, expected.trackNumber, "Track")
        check(FieldKey.DISC_NO, expected.discNumber, "Disc")
        if (expectedArtwork != null && tag.firstArtwork?.binaryData?.contentEquals(expectedArtwork) != true) {
            failures += "Artwork was not embedded correctly"
        }
        return failures
    }

    private fun tagValuesMatch(field: FieldKey, expected: String, actual: String): Boolean {
        if (field == FieldKey.TRACK || field == FieldKey.DISC_NO) {
            return actual.substringBefore('/').trim().toIntOrNull() == expected.toIntOrNull()
        }
        if (field == FieldKey.YEAR) {
            val expectedYear = YEAR_PATTERN.find(expected)?.value
            val actualYear = YEAR_PATTERN.find(actual)?.value
            return expectedYear != null && expectedYear == actualYear
        }
        return normalizeTagText(actual) == normalizeTagText(expected)
    }

    private fun normalizeTagText(value: String): String =
        Normalizer.normalize(value.trim(), Normalizer.Form.NFC)

    private fun readBytes(uri: Uri): ByteArray? {
        return runCatching { contentIo.readBytesBounded(uri, MAX_TAG_ARTWORK_BYTES) }.getOrNull()
    }

    private fun detectMimeType(bytes: ByteArray): String {
        return when {
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            bytes.size >= 12 && bytes.copyOfRange(0, 4).decodeToString() == "RIFF" && bytes.copyOfRange(8, 12).decodeToString() == "WEBP" -> "image/webp"
            else -> "image/jpeg"
        }
    }

    private data class EffectiveTrackEdit(
        val title: String,
        val artist: String,
        val trackNumber: Int,
        val discNumber: Int,
    ) {
        companion object {
            fun from(
                song: Song,
                track: EditableAlbumTrack?,
            ): EffectiveTrackEdit {
                return EffectiveTrackEdit(
                    title = track?.title?.trim().orEmpty().ifBlank { song.title },
                    artist = track?.artist?.trim().orEmpty().ifBlank { song.artist },
                    trackNumber = track?.trackNumber?.takeIf { it > 0 } ?: song.trackNumber.coerceAtLeast(1),
                    discNumber = track?.discNumber?.takeIf { it > 0 } ?: song.discNumber.coerceAtLeast(1),
                )
            }
        }
    }

    private data class ExpectedTagValues(
        val title: String?,
        val artist: String?,
        val album: String?,
        val albumArtist: String?,
        val description: String?,
        val year: String?,
        val genre: String?,
        val shouldClearAlbum: Boolean,
        val shouldClearAlbumArtist: Boolean,
        val shouldClearDescription: Boolean,
        val shouldClearYear: Boolean,
        val shouldClearGenre: Boolean,
        val trackNumber: String?,
        val discNumber: String?,
    )

    private data class SingleTagEditResult(
        val editedSong: Song? = null,
        val failure: TagEditFailure? = null,
        val permissionRequest: PendingIntent? = null,
    )

    private fun TagFieldEdit<String>.expectedValue(): String? = (this as? TagFieldEdit.Value)?.value

    private fun TagFieldEdit<Int>.expectedYear(): String? =
        (this as? TagFieldEdit.Value)?.value?.coerceIn(MIN_RELEASE_YEAR, MAX_RELEASE_YEAR)?.toString()

    private fun TagFieldEdit<String>.valueOr(fallback: String): String = when (this) {
        TagFieldEdit.Unchanged -> fallback
        TagFieldEdit.Cleared -> ""
        is TagFieldEdit.Value -> value.trim()
    }

    private fun TagFieldEdit<Int>.valueOr(fallback: Int?): Int? = when (this) {
        TagFieldEdit.Unchanged -> fallback
        TagFieldEdit.Cleared -> null
        is TagFieldEdit.Value -> value.coerceIn(MIN_RELEASE_YEAR, MAX_RELEASE_YEAR)
    }

    private companion object {
        val YEAR_PATTERN = Regex("""\b\d{4}\b""")
        const val TEMP_TAG_EDIT_DIR_NAME = "album-tag-edits"
        const val TAG = "AlbumTagEditor"
        const val MIN_RELEASE_YEAR = 1
        const val MAX_RELEASE_YEAR = 9999
    }

    private fun logDebug(message: String) {
        if (!BuildConfig.DEBUG) return
        Log.d(TAG, message)
    }
}

private fun TagEditValidationFailure.userMessage(): String = when (this) {
    TagEditValidationFailure.InvalidTrackSelection -> "The selected tracks are no longer valid for this album."
    TagEditValidationFailure.InvalidTrackNumber -> "Track and disc numbers must be between 1 and 9999."
    TagEditValidationFailure.TextTooLong -> "One or more tag values are too long to save safely."
    TagEditValidationFailure.ArtworkTooLarge -> "The selected artwork is too large to embed safely."
}

private enum class TagEditWritePhase(
    val cause: TagEditFailureCause,
    val userMessage: String,
) {
    PermissionPreflight(TagEditFailureCause.CannotOpenOutput, "This song is not ready for safe tag editing."),
    SourceRead(TagEditFailureCause.CannotOpenInput, "Unable to read this song for tag editing."),
    TempWrite(TagEditFailureCause.TempWriteFailed, "Unable to write tags safely."),
    TempVerification(TagEditFailureCause.TempVerificationFailed, "Changed tags could not be verified before saving."),
    OriginalOverwrite(TagEditFailureCause.CannotOpenOutput, "Unable to save tags to the song file."),
    PersistedVerification(
        TagEditFailureCause.PersistedVerificationFailed,
        "Changed tags could not be verified after saving.",
    ),
}

private fun MediaMutationStage.toTagEditWritePhase(): TagEditWritePhase = when (this) {
    MediaMutationStage.SourceRead -> TagEditWritePhase.SourceRead
    MediaMutationStage.TempWrite -> TagEditWritePhase.TempWrite
    MediaMutationStage.WorkingMutation -> TagEditWritePhase.TempWrite
    MediaMutationStage.WorkingVerification -> TagEditWritePhase.TempVerification
    MediaMutationStage.OriginalOverwrite -> TagEditWritePhase.OriginalOverwrite
    MediaMutationStage.PersistedVerification -> TagEditWritePhase.PersistedVerification
}
