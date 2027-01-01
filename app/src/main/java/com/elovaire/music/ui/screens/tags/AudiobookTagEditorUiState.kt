package elovaire.music.droidbeauty.app.ui.screens.tags

import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.Immutable
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditRequest
import elovaire.music.droidbeauty.app.data.tags.EditableAlbumTrack
import elovaire.music.droidbeauty.app.data.tags.TagFieldEdit
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Song

internal sealed interface AudiobookTagEditorPlatformAction : TagWriteAction {

    data class RequestWritePermission(
        override val operationId: String,
        val request: AudiobookTagEditRequest,
        override val uris: List<Uri>,
    ) : AudiobookTagEditorPlatformAction

    data class RequestRecoverableWritePermission(
        override val operationId: String,
        val request: AudiobookTagEditRequest,
        override val intentSender: IntentSender,
    ) : AudiobookTagEditorPlatformAction
}

internal sealed interface AudiobookTagEditorSaveOutcome {
    data class Succeeded(val stableKey: String) : AudiobookTagEditorSaveOutcome
    data class PartiallySucceeded(
        val failures: List<TagEditFailureUi>,
    ) : AudiobookTagEditorSaveOutcome
}

@Immutable
internal data class AudiobookTagEditorUiState(
    val bookKey: String? = null,
    val originalBook: Audiobook? = null,
    val bookTitle: String = "",
    val author: String = "",
    val description: String = "",
    val releaseYear: String = "",
    val genre: String = "",
    val parts: List<EditableAudiobookPartState> = emptyList(),
    val selectedArtworkUri: Uri? = null,
    val selectedArtworkBytes: ByteArray? = null,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val canSave: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val validationErrors: List<TagValidationIssue> = emptyList(),
    val saveFailures: List<TagEditFailureUi> = emptyList(),
    val statusMessage: String? = null,
    val platformAction: AudiobookTagEditorPlatformAction? = null,
    val saveOutcome: AudiobookTagEditorSaveOutcome? = null,
)

@Immutable
internal data class EditableAudiobookPartState(
    override val songId: Long,
    val uri: Uri,
    val originalTitle: String,
    val originalArtist: String,
    val originalTrackNumber: Int,
    val originalDiscNumber: Int,
    override val title: String,
    override val artist: String,
    override val trackNumber: String,
    override val discNumber: String,
    val durationMs: Long,
    override val fileName: String,
) : TagDraftRow

internal fun Audiobook.toTagEditorUiState(): AudiobookTagEditorUiState {
    val songs = canonicalSongs()
    val state = AudiobookTagEditorUiState(
        bookKey = stableKey,
        originalBook = this,
        bookTitle = title,
        author = author,
        description = description.orEmpty(),
        releaseYear = songs.firstNotNullOfOrNull { it.releaseYear }?.toString().orEmpty(),
        genre = songs.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty(),
        parts = songs.mapIndexed { index, song ->
            EditableAudiobookPartState(
                songId = song.id,
                uri = song.uri,
                originalTitle = song.title,
                originalArtist = song.artist,
                originalTrackNumber = song.trackNumber.takeIf { it > 0 } ?: index + 1,
                originalDiscNumber = song.discNumber.takeIf { it > 0 } ?: 1,
                title = song.title,
                artist = song.artist,
                trackNumber = (song.trackNumber.takeIf { it > 0 } ?: index + 1).toString(),
                discNumber = (song.discNumber.takeIf { it > 0 } ?: 1).toString(),
                durationMs = song.durationMs,
                fileName = song.fileName,
            )
        },
        selectedArtworkUri = artUri,
        isLoading = false,
    )
    return state.copy(validationErrors = state.validationIssues(draft = null))
}

internal fun AudiobookTagEditorUiState.toAudiobookTagEditRequest(): AudiobookTagEditRequest? {
    val book = originalBook ?: return null
    val songs = book.canonicalSongs()
    val originalSongs = songs.associateBy { it.id }
    val tracks = parts.mapNotNull { part ->
        val original = originalSongs[part.songId] ?: return@mapNotNull null
        val trackNumber = part.trackNumber.toIntOrNull()?.coerceAtLeast(1) ?: part.originalTrackNumber
        val discNumber = part.discNumber.toIntOrNull()?.coerceAtLeast(1) ?: part.originalDiscNumber
        if (part.title.trim() == original.title.trim() &&
            part.artist.trim() == original.artist.trim() &&
            trackNumber == part.originalTrackNumber &&
            discNumber == part.originalDiscNumber
        ) {
            return@mapNotNull null
        }
        EditableAlbumTrack(
            songId = part.songId,
            title = part.title,
            artist = part.artist,
            trackNumber = trackNumber,
            discNumber = discNumber,
            durationMs = part.durationMs,
        )
    }
    val originalYear = songs.firstNotNullOfOrNull { it.releaseYear }?.toString().orEmpty()
    return AudiobookTagEditRequest(
        bookKey = book.stableKey,
        songs = songs,
        bookTitle = bookTitle.toTextEdit(book.title),
        author = author.toTextEdit(book.author),
        description = description.toTextEdit(book.description.orEmpty()),
        releaseYear = when {
            releaseYear.trim() == originalYear -> TagFieldEdit.Unchanged
            releaseYear.isBlank() -> TagFieldEdit.Cleared
            else -> releaseYear.toIntOrNull()?.let(TagFieldEdit<Int>::Value) ?: TagFieldEdit.Unchanged
        },
        genre = genre.toTextEdit(songs.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty()),
        coverArtUri = selectedArtworkUri?.takeIf { it.toString() != book.artUri?.toString() },
        coverArtBytes = selectedArtworkBytes,
        tracks = tracks,
    )
}

internal fun AudiobookTagEditorUiState.recalculateFlags(draft: TagDraftRows<EditableAudiobookPartState>? = null): AudiobookTagEditorUiState {
    val book = originalBook
    val errors = validationIssues(draft)
    val originalSongs = if (draft == null) book?.canonicalSongs().orEmpty() else emptyList()
    val originalYear = draft?.year ?: originalSongs.firstNotNullOfOrNull { it.releaseYear }?.toString().orEmpty()
    val originalGenre = draft?.genre ?: originalSongs.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty()
    val hasChanges = book != null && (
        selectedArtworkBytes != null ||
            selectedArtworkUri?.toString() != book.artUri?.toString() ||
            bookTitle.trim() != book.title.trim() ||
            author.trim() != book.author.trim() ||
            description.trim() != book.description.orEmpty().trim() ||
            releaseYear.trim() != originalYear.trim() ||
            genre.trim() != originalGenre.trim() ||
            (draft?.hasChanges ?: parts.any { part ->
                part.title.trim() != part.originalTitle.trim() ||
                    part.artist.trim() != part.originalArtist.trim() ||
                    part.trackNumber.toIntOrNull()?.coerceAtLeast(1) != part.originalTrackNumber ||
                    part.discNumber.toIntOrNull()?.coerceAtLeast(1) != part.originalDiscNumber
            })
        )
    return copy(
        validationErrors = errors,
        hasUnsavedChanges = hasChanges,
        canSave = !isLoading && !isSaving && errors.isEmpty() && hasChanges,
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

private fun Audiobook.canonicalSongs(): List<Song> {
    val seen = HashSet<String>(parts.size)
    return parts.mapNotNull { part ->
        val song = part.song
        val key = song.uri.toString().ifBlank { "id:${song.id}" }
        song.takeIf { seen.add(key) }
    }
}

private fun AudiobookTagEditorUiState.validationIssues(
    draft: TagDraftRows<EditableAudiobookPartState>?,
): List<TagValidationIssue> = buildList {
    if (bookTitle.isBlank()) add(TagValidationIssue(TagValidationKind.BookTitle))
    if (author.isBlank()) add(TagValidationIssue(TagValidationKind.Author))
    if (releaseYear.isNotBlank() && releaseYear.toIntOrNull() !in 1..9999) {
        add(TagValidationIssue(TagValidationKind.ReleaseYear))
    }
    if (draft == null) parts.forEach { validateRow(it) } else draft.errors.forEach { addAll(it) }
}
