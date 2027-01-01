package elovaire.music.droidbeauty.app.ui.screens.tags

import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.Immutable
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditRequest
import elovaire.music.droidbeauty.app.data.tags.EditableAlbumTrack
import elovaire.music.droidbeauty.app.data.tags.TagFieldEdit
import elovaire.music.droidbeauty.app.data.tags.TagEditFailureCause
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song

internal sealed interface TagWriteAction {
    val operationId: String
    val uris: List<Uri> get() = emptyList()
    val intentSender: IntentSender? get() = null
}

internal interface TagWriteResults {
    fun consumePlatformAction(operationId: String)
    fun onWritePermissionResult(operationId: String, granted: Boolean)
    fun onWritePermissionNotRequired(operationId: String)
    fun onSafWritePermissionResult(operationId: String, granted: Boolean, failureMessage: String = "Write access was not granted")
    fun onWritePreflightFailed(operationId: String, message: String)
    fun onWritePermissionLaunchFailed(operationId: String) {
        onWritePreflightFailed(operationId, "Android could not open the write-access request")
    }
}

internal sealed interface AlbumTagEditorPlatformAction : TagWriteAction {

    data class RequestWritePermission(
        override val operationId: String,
        val request: AlbumTagEditRequest,
        override val uris: List<Uri>,
    ) : AlbumTagEditorPlatformAction

    data class RequestRecoverableWritePermission(
        override val operationId: String,
        val request: AlbumTagEditRequest,
        override val intentSender: IntentSender,
    ) : AlbumTagEditorPlatformAction
}

internal sealed interface AlbumTagEditorSaveOutcome {
    data object Succeeded : AlbumTagEditorSaveOutcome
    data class PartiallySucceeded(
        val failures: List<TagEditFailureUi>,
    ) : AlbumTagEditorSaveOutcome
}

@Immutable
internal data class AlbumTagEditorUiState(
    val albumId: Long? = null,
    val originalAlbum: Album? = null,
    val albumTitle: String = "",
    val albumArtist: String = "",
    val releaseYear: String = "",
    val genre: String = "",
    val yearClearedExplicitly: Boolean = false,
    val tracks: List<EditableTrackTagState> = emptyList(),
    val selectedArtworkUri: Uri? = null,
    val selectedArtworkBytes: ByteArray? = null,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val canSave: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val validationErrors: List<TagValidationIssue> = emptyList(),
    val saveFailures: List<TagEditFailureUi> = emptyList(),
    val statusMessage: String? = null,
    val platformAction: AlbumTagEditorPlatformAction? = null,
    val saveOutcome: AlbumTagEditorSaveOutcome? = null,
)

@Immutable
internal data class EditableTrackTagState(
    override val songId: Long,
    val uri: Uri,
    val originalTitle: String,
    val originalArtist: String,
    val originalAlbum: String,
    override val title: String,
    override val artist: String,
    override val trackNumber: String,
    override val discNumber: String,
    val durationMs: Long,
    override val fileName: String,
) : TagDraftRow

@Immutable
internal data class TagEditFailureUi(
    val songId: Long,
    val fileName: String,
    val reason: String,
    val cause: TagEditFailureCause? = null,
)

internal fun Album.withEditedSongs(editedSongs: List<Song>): Album {
    val first = editedSongs.firstOrNull() ?: return this
    val merged = if (songs.size == editedSongs.size && songs.indices.all { songs[it].id == editedSongs[it].id }) {
        editedSongs.toList()
    } else {
        val edits = HashMap<Long, Song>(editedSongs.size)
        for (song in editedSongs) edits.putIfAbsent(song.id, song)
        songs.map { edits[it.id] ?: it }
    }
    return copy(
        title = first.album,
        artist = first.albumArtist ?: first.artist,
        songs = merged,
    )
}

internal fun Album.toTagEditorUiState(): AlbumTagEditorUiState {
    val releaseYear = songs.firstNotNullOfOrNull { it.releaseYear }?.toString().orEmpty()
    val genre = songs.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty()
    return AlbumTagEditorUiState(
        albumId = id,
        originalAlbum = this,
        albumTitle = title,
        albumArtist = artist,
        releaseYear = releaseYear,
        genre = genre,
        yearClearedExplicitly = false,
        tracks = songs.mapIndexed { index, song ->
            EditableTrackTagState(
                songId = song.id,
                uri = song.uri,
                originalTitle = song.title,
                originalArtist = song.artist,
                originalAlbum = song.album,
                title = song.title,
                artist = song.artist,
                trackNumber = (song.trackNumber.takeIf { it > 0 } ?: index + 1).toString(),
                discNumber = (song.discNumber.takeIf { it > 0 } ?: 1).toString(),
                durationMs = song.durationMs,
                fileName = song.fileName,
            )
        },
        selectedArtworkUri = artUri,
        selectedArtworkBytes = null,
        isLoading = false,
    ).recalculateFlags()
}

internal fun AlbumTagEditorUiState.toAlbumTagEditRequest(): AlbumTagEditRequest? {
    val album = originalAlbum ?: return null
    val originalSongsById = HashMap<Long, Song>(album.songs.size)
        .apply { album.songs.forEach { putIfAbsent(it.id, it) } }
    return AlbumTagEditRequest(
        album = album,
        albumTitle = albumTitle.toTextEdit(album.title),
        albumArtist = albumArtist.toTextEdit(album.artist),
        releaseYear = when {
            yearClearedExplicitly && releaseYear.isBlank() -> TagFieldEdit.Cleared
            releaseYear.trim() == album.songs.firstNotNullOfOrNull { it.releaseYear }?.toString().orEmpty() -> TagFieldEdit.Unchanged
            else -> releaseYear.toIntOrNull()?.let(TagFieldEdit<Int>::Value) ?: TagFieldEdit.Unchanged
        },
        genre = genre.toTextEdit(album.songs.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty()),
        coverArtUri = selectedArtworkUri?.takeIf { selected ->
            selected.toString() != album.artUri?.toString()
        },
        coverArtBytes = selectedArtworkBytes,
        tracks = tracks.mapIndexedNotNull { index, track ->
            val original = originalSongsById[track.songId] ?: return@mapIndexedNotNull null
            val resolvedTrackNumber = track.trackNumber.toIntOrNull()?.coerceAtLeast(1) ?: (index + 1)
            val resolvedDiscNumber = track.discNumber.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val originalTrackNumber = original.trackNumber.takeIf { it > 0 } ?: (index + 1)
            val originalDiscNumber = original.discNumber.takeIf { it > 0 } ?: 1
            val changed = track.title.trim() != original.title.trim() ||
                track.artist.trim() != original.artist.trim() ||
                resolvedTrackNumber != originalTrackNumber ||
                resolvedDiscNumber != originalDiscNumber
            if (!changed) return@mapIndexedNotNull null
            EditableAlbumTrack(
                songId = track.songId,
                title = track.title,
                artist = track.artist,
                trackNumber = resolvedTrackNumber,
                discNumber = resolvedDiscNumber,
                durationMs = track.durationMs,
            )
        },
    )
}

private fun String.toTextEdit(original: String): TagFieldEdit<String> {
    val normalized = trim()
    return when {
        normalized == original.trim() -> TagFieldEdit.Unchanged
        normalized.isBlank() -> TagFieldEdit.Cleared
        else -> TagFieldEdit.Value(normalized)
    }
}

private fun AlbumTagEditorUiState.computeValidationErrors(draft: TagDraftRows<EditableTrackTagState>?): List<TagValidationIssue> {
    val errors = mutableListOf<TagValidationIssue>()
    if (albumTitle.isBlank()) errors += TagValidationIssue(TagValidationKind.AlbumTitle)
    if (albumArtist.isBlank()) errors += TagValidationIssue(TagValidationKind.AlbumArtist)
    if (releaseYear.isNotBlank() && releaseYear.toIntOrNull() !in 1..9999) {
        errors += TagValidationIssue(TagValidationKind.ReleaseYear)
    }
    if (draft == null) tracks.forEach { errors.validateRow(it) } else draft.errors.forEach { errors.addAll(it) }
    return errors
}

private fun AlbumTagEditorUiState.computeHasUnsavedChanges(draft: TagDraftRows<EditableTrackTagState>?): Boolean {
    val album = originalAlbum ?: return false
    if (selectedArtworkBytes != null) return true
    if (selectedArtworkUri?.toString() != album.artUri?.toString()) return true
    if (albumTitle.trim() != album.title.trim()) return true
    if (albumArtist.trim() != album.artist.trim()) return true
    if (draft != null) {
        return releaseYear.trim() != draft.year.trim() || genre.trim() != draft.genre.trim() || draft.hasChanges
    }
    if (releaseYear.trim() != album.songs.firstNotNullOfOrNull { it.releaseYear }?.toString().orEmpty().trim()) return true
    if (genre.trim() != album.songs.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty().trim()) return true
    val originalTracks = album.songs.associateBy { it.id }
    return tracks.withIndex().any { (index, track) ->
        val original = originalTracks[track.songId] ?: return@any true
        val originalTrackNumber = original.trackNumber.takeIf { it > 0 } ?: (index + 1)
        val originalDiscNumber = original.discNumber.takeIf { it > 0 } ?: 1
        track.title.trim() != original.title.trim() ||
            track.artist.trim() != original.artist.trim() ||
            track.trackNumber.trim() != originalTrackNumber.toString() ||
            track.discNumber.trim() != originalDiscNumber.toString()
    }
}

internal fun AlbumTagEditorUiState.recalculateFlags(draft: TagDraftRows<EditableTrackTagState>? = null): AlbumTagEditorUiState {
    val errors = computeValidationErrors(draft)
    val unsaved = computeHasUnsavedChanges(draft)
    return copy(
        validationErrors = errors,
        hasUnsavedChanges = unsaved,
        canSave = !isLoading && !isSaving && errors.isEmpty() && unsaved && originalAlbum != null,
    )
}
