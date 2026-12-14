package elovaire.music.droidbeauty.app.ui.screens.tags

import android.app.RecoverableSecurityException
import android.net.Uri
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.core.OperationIdGenerator
import elovaire.music.droidbeauty.app.core.UuidOperationIdGenerator
import elovaire.music.droidbeauty.app.data.library.AudiobookCatalog
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.LibraryTagUpdateWriter
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditRequest
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditor
import elovaire.music.droidbeauty.app.data.tags.TagEditFailure
import elovaire.music.droidbeauty.app.data.tags.retryForFailures
import elovaire.music.droidbeauty.app.data.tags.mutatedUris
import elovaire.music.droidbeauty.app.platform.matchesPlatformActionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AudiobookTagEditorViewModel(
    private val libraryRepository: LibraryReader,
    private val libraryTagUpdates: LibraryTagUpdateWriter,
    private val tagEditorService: AudiobookTagEditor,
    private val remapProgressKey: suspend (String, String) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val operationIdGenerator: OperationIdGenerator = UuidOperationIdGenerator,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel(), TagWriteResults {
    private val bookKey = MutableStateFlow<String?>(savedStateHandle[KEY_BOOK_KEY])
    private val _uiState = MutableStateFlow(AudiobookTagEditorUiState())
    val uiState: StateFlow<AudiobookTagEditorUiState> = _uiState.asStateFlow()
    private val writePermissionState = AudiobookTagWritePermissionState(operationIdGenerator)

    private var draft: TagDraftRows<EditableAudiobookPartState>? = null

    init {
        viewModelScope.launch {
            combine(bookKey, libraryRepository.contentState) { targetKey, content ->
                targetKey?.let { key -> content.audiobooks.firstOrNull { it.stableKey == key } }
            }.collectLatest { book ->
                if (book == null) {
                    draft = null
                    _uiState.value = _uiState.value.copy(originalBook = null, isLoading = false).recalculateFlags()
                    return@collectLatest
                }
                val current = _uiState.value
                if (current.bookKey == book.stableKey && current.hasUnsavedChanges && current.originalBook != null) return@collectLatest
                val original = book.toTagEditorUiState()
                val edits = TagDraftRows(original.parts, original.releaseYear, original.genre)
                draft = edits
                val restored = savedStateHandle.restoreDraft(original, edits)
                edits.initialize(restored.parts)
                _uiState.value = restored
            }
        }
    }

    fun loadBook(targetBookKey: String) {
        if (_uiState.value.bookKey == targetBookKey && _uiState.value.originalBook != null) return
        if (savedStateHandle.get<String>(KEY_DRAFT_BOOK_KEY) != targetBookKey) savedStateHandle.clearSavedDraft()
        savedStateHandle[KEY_BOOK_KEY] = targetBookKey
        bookKey.value = targetBookKey
        _uiState.value = AudiobookTagEditorUiState(bookKey = targetBookKey, isLoading = true)
    }

    fun onBookTitleChange(value: String) = updateDraft { it.copy(bookTitle = value, statusMessage = null, saveFailures = emptyList()) }
    fun onAuthorChange(value: String) = updateDraft { it.copy(author = value, statusMessage = null, saveFailures = emptyList()) }
    fun onDescriptionChange(value: String) = updateDraft { it.copy(description = value, statusMessage = null, saveFailures = emptyList()) }
    fun onReleaseYearChange(value: String) = updateDraft {
        it.copy(releaseYear = value.filter(Char::isDigit).take(4), statusMessage = null, saveFailures = emptyList())
    }
    fun onGenreChange(value: String) = updateDraft { it.copy(genre = value, statusMessage = null, saveFailures = emptyList()) }

    fun onPartTitleChange(songId: Long, value: String) = updatePart(songId) { it.copy(title = value) }
    fun onPartArtistChange(songId: Long, value: String) = updatePart(songId) { it.copy(artist = value) }
    fun onPartTrackNumberChange(songId: Long, value: String) = updatePart(songId) { it.copy(trackNumber = value.filter(Char::isDigit)) }
    fun onPartDiscNumberChange(songId: Long, value: String) = updatePart(songId) { it.copy(discNumber = value.filter(Char::isDigit)) }

    fun onPickedCoverArt(uri: Uri?) {
        if (uri == null) return
        updateDraft { it.copy(selectedArtworkUri = uri, selectedArtworkBytes = null, statusMessage = null) }
    }

    fun requestSave() {
        val current = _uiState.value.recalculateFlags()
        if (current.isSaving || !current.canSave) return
        val request = current.toAudiobookTagEditRequest() ?: return
        val pending = writePermissionState.begin(request) ?: return
        _uiState.value = current.copy(
            isSaving = true,
            statusMessage = null,
            saveFailures = emptyList(),
            saveOutcome = null,
            platformAction = AudiobookTagEditorPlatformAction.RequestWritePermission(
                operationId = pending.operationId,
                request = request,
                uris = request.mutatedUris(),
            ),
        ).recalculateFlags()
    }

    override fun consumePlatformAction(operationId: String) {
        if (_uiState.value.platformAction?.operationId == operationId) {
            _uiState.value = _uiState.value.copy(platformAction = null)
        }
    }

    override fun onWritePermissionResult(operationId: String, granted: Boolean) {
        if (!matchesPlatformActionResult(writePermissionState.pending(operationId)?.operationId, operationId)) return
        val pending = writePermissionState.consume(operationId) ?: return
        if (!granted) {
            _uiState.finishFailure("Write access was not granted")
            return
        }
        viewModelScope.launch { performSave(pending.request, true) }
    }

    override fun onWritePermissionNotRequired(operationId: String) {
        if (!matchesPlatformActionResult(writePermissionState.pending(operationId)?.operationId, operationId)) return
        val pending = writePermissionState.consume(operationId) ?: return
        viewModelScope.launch { performSave(pending.request, false) }
    }

    override fun onSafWritePermissionResult(operationId: String, granted: Boolean, failureMessage: String) {
        val pending = writePermissionState.pending(operationId) ?: return
        if (!granted) {
            writePermissionState.consume(operationId)
            _uiState.finishFailure(failureMessage)
            return
        }
        _uiState.value = _uiState.value.copy(
            platformAction = AudiobookTagEditorPlatformAction.RequestWritePermission(
                operationId = pending.operationId,
                request = pending.request,
                uris = pending.request.mutatedUris(),
            ),
        )
    }

    override fun onWritePreflightFailed(operationId: String, message: String) {
        if (writePermissionState.consume(operationId) != null) _uiState.finishFailure(message)
    }

    private suspend fun performSave(request: AudiobookTagEditRequest, writeConsentGranted: Boolean) {
        _uiState.value = _uiState.value.copy(isSaving = true, statusMessage = null, saveFailures = emptyList())
            .recalculateFlags()
        runCatching { tagEditorService.applyEdits(request, writeConsentGranted) }
            .onSuccess { result ->
                if (result.editedSongs.isNotEmpty()) libraryTagUpdates.applyVerifiedTagEdits(result.editedSongs)
                val failures = result.failures.map { it.toUiFailure() }
                val savedKey = request.bookKey
                    .let { oldKey ->
                        libraryRepository.contentState.value.songs.firstOrNull { it.id in result.editedSongIds }
                            ?.let { song -> AudiobookCatalog.findContaining(libraryRepository.contentState.value.songs, song)?.stableKey }
                            ?: oldKey
                }
                if (result.permissionRequest == null && failures.isEmpty() && result.editedSongs.isNotEmpty() && savedKey != request.bookKey) {
                    withContext(ioDispatcher) {
                        remapProgressKey(request.bookKey, savedKey)
                    }
                }
                _uiState.value = _uiState.value.copy(
                    isSaving = result.permissionRequest != null,
                    statusMessage = when {
                        result.permissionRequest != null -> "Additional write access is needed to finish saving"
                        failures.isEmpty() -> null
                        result.editedSongs.isNotEmpty() -> "Saved with ${failures.size} issue(s)"
                        else -> failures.firstOrNull()?.reason ?: "No tags were saved"
                    },
                    saveFailures = failures,
                    platformAction = null,
                    saveOutcome = when {
                        failures.isEmpty() && result.permissionRequest == null && result.editedSongs.isNotEmpty() ->
                            AudiobookTagEditorSaveOutcome.Succeeded(savedKey)
                        result.editedSongs.isNotEmpty() -> AudiobookTagEditorSaveOutcome.PartiallySucceeded(failures)
                        else -> null
                    },
                ).recalculateFlags()
                if (result.permissionRequest != null) {
                    val retryRequest = request.retryForFailures(result.failures.map { it.songId }.toSet())
                    val pending = writePermissionState.begin(retryRequest)
                    if (pending != null) {
                        _uiState.value = _uiState.value.copy(
                            platformAction = AudiobookTagEditorPlatformAction.RequestRecoverableWritePermission(
                                operationId = pending.operationId,
                                request = retryRequest,
                                intentSender = result.permissionRequest.intentSender,
                            ),
                        )
                    }
                } else if (failures.isEmpty() && result.editedSongs.isNotEmpty()) {
                    savedStateHandle.clearSavedDraft()
                }
            }
            .onFailure { throwable ->
                if (throwable is CancellationException) throw throwable
                val intentSender = (throwable as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
                if (intentSender != null) {
                    val pending = writePermissionState.begin(request)
                    if (pending != null) {
                        _uiState.value = _uiState.value.copy(
                            isSaving = false,
                            platformAction = AudiobookTagEditorPlatformAction.RequestRecoverableWritePermission(
                                operationId = pending.operationId,
                                request = request,
                                intentSender = intentSender,
                            ),
                        ).recalculateFlags()
                    }
                } else {
                    Log.w("AudiobookTagEditor", safePrivacyFailureMessage("Unable to save audiobook tags", throwable))
                    _uiState.finishFailure("Unable to save audiobook tags")
                }
            }
    }

    private fun updatePart(songId: Long, transform: (EditableAudiobookPartState) -> EditableAudiobookPartState) {
        val edits = draft ?: return
        updateDraft { state ->
            state.copy(parts = edits.edit(state.parts, songId, transform), statusMessage = null, saveFailures = emptyList())
        }
    }

    private fun updateDraft(transform: (AudiobookTagEditorUiState) -> AudiobookTagEditorUiState) {
        val edits = draft ?: return
        val current = _uiState.value
        val original = current.originalBook ?: return
        if (current.isSaving) return
        val next = transform(current).recalculateFlags(edits)
        _uiState.value = next
        if (savedStateHandle.get<String>(KEY_DRAFT_BOOK_KEY) != next.bookKey) {
            savedStateHandle[KEY_DRAFT_BOOK_KEY] = next.bookKey
        }
        if (next.parts !== current.parts) {
            edits.save(savedStateHandle, KEY_PART_ROWS)
            savedStateHandle.remove<String>(KEY_PARTS)
            return
        }
        savedStateHandle.saveEdit(KEY_TITLE, next.bookTitle, original.title)
        savedStateHandle.saveEdit(KEY_AUTHOR, next.author, original.author)
        savedStateHandle.saveEdit(KEY_DESCRIPTION, next.description, original.description.orEmpty())
        savedStateHandle.saveEdit(KEY_YEAR, next.releaseYear, edits.year)
        savedStateHandle.saveEdit(KEY_GENRE, next.genre, edits.genre)
        savedStateHandle.saveEdit(KEY_ARTWORK, next.selectedArtworkUri?.toString(), original.artUri?.toString())
    }
}

private fun SavedStateHandle.restoreDraft(state: AudiobookTagEditorUiState, edits: TagDraftRows<EditableAudiobookPartState>): AudiobookTagEditorUiState {
    if (get<String>(KEY_DRAFT_BOOK_KEY) != state.bookKey) return state
    val partDrafts = get<String>(KEY_PARTS).orEmpty()
        .lineSequence()
        .mapNotNull { line ->
            val values = line.split('|').map(::unescapeDraftValue)
            if (values.size != 5) return@mapNotNull null
            values[0].toLongOrNull()?.let { id -> id to values.drop(1) }
        }.toMap()
    val saved = get<HashMap<String, ArrayList<String>>>(KEY_PART_ROWS).orEmpty()
    val restoredParts = state.parts.mapIndexed { index, part ->
        val draft = saved[edits.key(index)]?.takeIf { it.size == 4 } ?: partDrafts[part.songId] ?: return@mapIndexed part
        part.copy(
            title = draft[0],
            artist = draft[1],
            trackNumber = draft[2],
            discNumber = draft[3],
        )
    }
    return state.copy(
        bookTitle = get<String>(KEY_TITLE) ?: state.bookTitle,
        author = get<String>(KEY_AUTHOR) ?: state.author,
        description = get<String>(KEY_DESCRIPTION) ?: state.description,
        releaseYear = get<String>(KEY_YEAR) ?: state.releaseYear,
        genre = get<String>(KEY_GENRE) ?: state.genre,
        selectedArtworkUri = get<String>(KEY_ARTWORK)?.takeIf(String::isNotBlank)?.let(Uri::parse)
            ?: state.selectedArtworkUri,
        parts = restoredParts,
    ).recalculateFlags()
}

private fun SavedStateHandle.clearSavedDraft() {
    remove<String>(KEY_DRAFT_BOOK_KEY)
    remove<String>(KEY_TITLE)
    remove<String>(KEY_AUTHOR)
    remove<String>(KEY_DESCRIPTION)
    remove<String>(KEY_YEAR)
    remove<String>(KEY_GENRE)
    remove<String>(KEY_ARTWORK)
    remove<Any>(KEY_PART_ROWS)
    remove<String>(KEY_PARTS)
}

private fun MutableStateFlow<AudiobookTagEditorUiState>.finishFailure(message: String) {
    value = value.copy(isSaving = false, statusMessage = message, platformAction = null, saveOutcome = null)
        .recalculateFlags()
}

private fun unescapeDraftValue(value: String): String = value
    .replace("%0A", "\n")
    .replace("%7C", "|")
    .replace("%25", "%")

private fun TagEditFailure.toUiFailure() = TagEditFailureUi(songId, fileName, reason, cause)

private const val KEY_BOOK_KEY = "audiobook_tag_editor.book_key"
private const val KEY_DRAFT_BOOK_KEY = "audiobook_tag_editor.draft_book_key"
private const val KEY_TITLE = "audiobook_tag_editor.title"
private const val KEY_AUTHOR = "audiobook_tag_editor.author"
private const val KEY_DESCRIPTION = "audiobook_tag_editor.description"
private const val KEY_YEAR = "audiobook_tag_editor.year"
private const val KEY_GENRE = "audiobook_tag_editor.genre"
private const val KEY_ARTWORK = "audiobook_tag_editor.artwork"
private const val KEY_PART_ROWS = "audiobook_tag_editor.part_rows"
private const val KEY_PARTS = "audiobook_tag_editor.parts"

private data class PendingAudiobookTagWrite(
    val operationId: String,
    val request: AudiobookTagEditRequest,
)

private class AudiobookTagWritePermissionState(
    private val operationIdGenerator: OperationIdGenerator,
) {
    private var pending: PendingAudiobookTagWrite? = null

    fun begin(request: AudiobookTagEditRequest): PendingAudiobookTagWrite? {
        if (pending != null) return null
        val next = PendingAudiobookTagWrite(operationIdGenerator.nextId(), request)
        pending = next
        return next
    }

    fun pending(operationId: String): PendingAudiobookTagWrite? = pending?.takeIf { it.operationId == operationId }
    fun consume(operationId: String): PendingAudiobookTagWrite? = pending(operationId)?.also { pending = null }
}
