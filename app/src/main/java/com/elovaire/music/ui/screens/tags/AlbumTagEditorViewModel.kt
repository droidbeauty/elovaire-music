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
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.LibraryTagUpdateWriter
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditRequest
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditor
import elovaire.music.droidbeauty.app.data.tags.mutatedUris
import elovaire.music.droidbeauty.app.data.tags.retryForFailures
import elovaire.music.droidbeauty.app.platform.matchesPlatformActionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal class AlbumTagEditorViewModel(
    private val libraryRepository: LibraryReader,
    private val libraryTagUpdates: LibraryTagUpdateWriter,
    private val tagEditorService: AlbumTagEditor,
    private val operationIdGenerator: OperationIdGenerator = UuidOperationIdGenerator,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel(), TagWriteResults {
    private val albumId = MutableStateFlow<Long?>(savedStateHandle[KEY_ALBUM_ID])
    private val _uiState = MutableStateFlow(AlbumTagEditorUiState())
    val uiState: StateFlow<AlbumTagEditorUiState> = _uiState.asStateFlow()
    private val writePermissionState = AlbumTagWritePermissionState(operationIdGenerator)

    private var draft: TagDraftRows<EditableTrackTagState>? = null

    init {
        viewModelScope.launch {
            combine(
                albumId,
                libraryRepository.contentState,
            ) { targetAlbumId, content ->
                targetAlbumId?.let { id -> content.albums.firstOrNull { it.id == id } }
            }.collectLatest { album ->
                if (album == null) {
                    draft = null
                    _uiState.value = _uiState.value.copy(
                        originalAlbum = null,
                        isLoading = false,
                    ).recalculateFlags()
                    return@collectLatest
                }
                val current = _uiState.value
                if (current.albumId == album.id && current.hasUnsavedChanges && current.originalAlbum != null) {
                    return@collectLatest
                }
                val original = album.toTagEditorUiState()
                val edits = TagDraftRows(original.tracks, original.releaseYear, original.genre)
                draft = edits
                val restored = restoreDraft(original, savedStateHandle, edits)
                edits.initialize(restored.tracks)
                _uiState.value = restored
            }
        }
    }

    fun loadAlbum(targetAlbumId: Long) {
        if (_uiState.value.albumId == targetAlbumId && _uiState.value.originalAlbum != null) return
        if (savedStateHandle.get<Long>(KEY_DRAFT_ALBUM_ID) != targetAlbumId) {
            savedStateHandle.clearSavedDraft()
        }
        savedStateHandle[KEY_ALBUM_ID] = targetAlbumId
        _uiState.value = AlbumTagEditorUiState(albumId = targetAlbumId, isLoading = true)
        albumId.value = targetAlbumId
    }

    fun clearAlbum() {
        savedStateHandle[KEY_ALBUM_ID] = null
        savedStateHandle.clearSavedDraft()
        draft = null
        albumId.value = null
        _uiState.value = AlbumTagEditorUiState(isLoading = false)
    }

    fun onAlbumTitleChange(value: String) = updateDraft { it.copy(albumTitle = value) }
    fun onAlbumArtistChange(value: String) = updateDraft { it.copy(albumArtist = value) }
    fun onReleaseYearChange(value: String) = updateDraft {
        it.copy(releaseYear = value.filter(Char::isDigit).take(4), yearClearedExplicitly = value.isBlank())
    }
    fun onGenreChange(value: String) = updateDraft { it.copy(genre = value) }

    fun onTrackTitleChange(songId: Long, value: String) = updateTrack(songId) { it.copy(title = value) }
    fun onTrackArtistChange(songId: Long, value: String) = updateTrack(songId) { it.copy(artist = value) }
    fun onTrackNumberChange(songId: Long, value: String) = updateTrack(songId) {
        it.copy(trackNumber = value.filter(Char::isDigit))
    }
    fun onDiscNumberChange(songId: Long, value: String) = updateTrack(songId) {
        it.copy(discNumber = value.filter(Char::isDigit))
    }

    fun onPickedCoverArt(uri: Uri?) = updateDraft {
        it.copy(selectedArtworkUri = uri ?: it.selectedArtworkUri, selectedArtworkBytes = null)
    }

    fun requestSave() {
        val currentState = _uiState.value.recalculateFlags()
        if (!currentState.canSave) return
        val request = currentState.toAlbumTagEditRequest() ?: return
        val pending = writePermissionState.begin(request) ?: return
        _uiState.value = currentState.copy(
            isSaving = true,
            statusMessage = null,
            saveFailures = emptyList(),
            platformAction = AlbumTagEditorPlatformAction.RequestWritePermission(
                operationId = pending.operationId,
                request = request,
                uris = request.mutatedUris(),
            ),
            saveOutcome = null,
        ).recalculateFlags()
    }

    override fun consumePlatformAction(operationId: String) {
        if (_uiState.value.platformAction?.operationId != operationId) return
        _uiState.value = _uiState.value.copy(platformAction = null)
    }

    override fun onWritePermissionResult(
        operationId: String,
        granted: Boolean,
    ) {
        if (!matchesPlatformActionResult(writePermissionState.pending(operationId)?.operationId, operationId)) return
        val pending = writePermissionState.consume(operationId) ?: return
        if (!granted) {
            _uiState.value = _uiState.value.copy(
                isSaving = false,
                statusMessage = "Write access was not granted",
                saveOutcome = null,
            ).recalculateFlags()
            return
        }
        viewModelScope.launch {
            performSave(pending.request, writeConsentGranted = true)
        }
    }

    /** A grouped MediaStore request is unavailable; the write itself must establish access. */
    override fun onWritePermissionNotRequired(operationId: String) {
        if (!matchesPlatformActionResult(writePermissionState.pending(operationId)?.operationId, operationId)) return
        val pending = writePermissionState.consume(operationId) ?: return
        viewModelScope.launch {
            performSave(pending.request, writeConsentGranted = false)
        }
    }

    override fun onSafWritePermissionResult(
        operationId: String,
        granted: Boolean,
        failureMessage: String,
    ) {
        val pending = writePermissionState.pending(operationId) ?: return
        if (!granted) {
            writePermissionState.consume(operationId)
            _uiState.value = _uiState.value.copy(
                isSaving = false,
                statusMessage = failureMessage,
                saveOutcome = null,
            ).recalculateFlags()
            return
        }
        _uiState.value = _uiState.value.copy(
            platformAction = AlbumTagEditorPlatformAction.RequestWritePermission(
                operationId = pending.operationId,
                request = pending.request,
                uris = pending.request.mutatedUris(),
            ),
            saveOutcome = null,
        )
    }

    override fun onWritePreflightFailed(
        operationId: String,
        message: String,
    ) {
        if (writePermissionState.consume(operationId) == null) return
        _uiState.value = _uiState.value.copy(
            isSaving = false,
            statusMessage = message,
            platformAction = null,
        ).recalculateFlags()
    }

    private suspend fun performSave(
        request: AlbumTagEditRequest,
        writeConsentGranted: Boolean,
    ) {
        _uiState.value = _uiState.value.copy(
            isSaving = true,
            statusMessage = null,
            saveFailures = emptyList(),
        ).recalculateFlags()
        runCatching {
            tagEditorService.applyEdits(
                request = request,
                writeConsentGranted = writeConsentGranted,
            )
        }.onSuccess { result ->
            if (result.editedSongIds.isNotEmpty()) {
                libraryTagUpdates.applyVerifiedTagEdits(result.editedSongs)
            }
            val failures = result.failures.map { failure ->
                TagEditFailureUi(
                    songId = failure.songId,
                    fileName = failure.fileName,
                    reason = failure.reason,
                    cause = failure.cause,
                )
            }
            _uiState.value = _uiState.value.copy(
                originalAlbum = result.editedSongs.takeIf {
                    it.isNotEmpty() && result.failures.isEmpty() && result.permissionRequest == null
                }?.let { editedSongs ->
                    request.album.copy(
                        title = editedSongs.firstOrNull()?.album ?: request.album.title,
                        artist = editedSongs.firstOrNull()?.albumArtist ?: editedSongs.firstOrNull()?.artist ?: request.album.artist,
                        songs = request.album.songs.map { song ->
                            editedSongs.firstOrNull { it.id == song.id } ?: song
                        },
                    )
                } ?: _uiState.value.originalAlbum,
                isSaving = false,
                saveFailures = failures,
                statusMessage = when {
                    result.permissionRequest != null && result.editedSongIds.isNotEmpty() -> "Saved with ${failures.size} issue(s)"
                    result.permissionRequest != null -> "Additional write access is needed to finish saving"
                    failures.isEmpty() -> null
                    result.editedSongIds.isNotEmpty() -> "Saved with ${failures.size} issue(s)"
                    else -> failures.firstOrNull()?.reason ?: "No tags were saved"
                },
                platformAction = null,
                saveOutcome = when {
                    failures.isEmpty() && result.permissionRequest == null && result.editedSongIds.isNotEmpty() ->
                        AlbumTagEditorSaveOutcome.Succeeded
                    result.editedSongIds.isNotEmpty() -> AlbumTagEditorSaveOutcome.PartiallySucceeded(failures)
                    else -> null
                },
            ).recalculateFlags()
            if (result.permissionRequest == null && failures.isEmpty() && result.editedSongIds.isNotEmpty()) {
                savedStateHandle.clearSavedDraft()
            }
            if (result.permissionRequest != null) {
                val retryRequest = request.retryForFailures(
                    failedSongIds = result.failures.map { it.songId }.toSet(),
                )
                val pending = writePermissionState.begin(retryRequest)
                if (pending == null) {
                    _uiState.value = _uiState.value.copy(
                        isSaving = false,
                        statusMessage = "A write-access request is already pending",
                    ).recalculateFlags()
                    return@onSuccess
                }
                _uiState.value = _uiState.value.copy(
                    platformAction = AlbumTagEditorPlatformAction.RequestRecoverableWritePermission(
                        operationId = pending.operationId,
                        request = retryRequest,
                        intentSender = result.permissionRequest.intentSender,
                    ),
                )
            }
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            val recoverableIntentSender = when {
                throwable is RecoverableSecurityException -> {
                    throwable.userAction.actionIntent.intentSender
                }

                else -> null
            }
            if (recoverableIntentSender != null) {
                val pending = writePermissionState.begin(request)
                if (pending == null) {
                    _uiState.value = _uiState.value.copy(
                        isSaving = false,
                        statusMessage = "A write-access request is already pending",
                    ).recalculateFlags()
                    return@onFailure
                }
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    statusMessage = null,
                    platformAction = null,
                ).recalculateFlags()
                _uiState.value = _uiState.value.copy(
                    platformAction = AlbumTagEditorPlatformAction.RequestRecoverableWritePermission(
                        operationId = pending.operationId,
                        request = request,
                        intentSender = recoverableIntentSender,
                    ),
                )
            } else {
                Log.w("AlbumTagEditor", safePrivacyFailureMessage("Unable to save tags", throwable))
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    statusMessage = "Unable to save tags",
                    platformAction = null,
                ).recalculateFlags()
            }
        }
    }

    private fun updateTrack(songId: Long, transform: (EditableTrackTagState) -> EditableTrackTagState) {
        val edits = draft ?: return
        updateDraft { state ->
            state.copy(tracks = edits.edit(state.tracks, songId, transform), statusMessage = null, saveFailures = emptyList())
        }
    }

    private fun updateDraft(transform: (AlbumTagEditorUiState) -> AlbumTagEditorUiState) {
        val edits = draft ?: return
        val current = _uiState.value
        val original = current.originalAlbum ?: return
        val next = transform(current).copy(statusMessage = null, saveFailures = emptyList()).recalculateFlags(edits)
        _uiState.value = next
        if (savedStateHandle.get<Long>(KEY_DRAFT_ALBUM_ID) != next.albumId) {
            savedStateHandle[KEY_DRAFT_ALBUM_ID] = next.albumId
        }
        if (next.tracks !== current.tracks) {
            edits.save(savedStateHandle, KEY_TRACKS)
            return
        }
        savedStateHandle.saveEdit(KEY_ALBUM_TITLE, next.albumTitle, original.title)
        savedStateHandle.saveEdit(KEY_ALBUM_ARTIST, next.albumArtist, original.artist)
        savedStateHandle.saveEdit(KEY_RELEASE_YEAR, next.releaseYear, edits.year)
        savedStateHandle.saveEdit(KEY_YEAR_CLEARED, next.yearClearedExplicitly, false)
        savedStateHandle.saveEdit(KEY_GENRE, next.genre, edits.genre)
        savedStateHandle.saveEdit(KEY_ARTWORK_URI, next.selectedArtworkUri?.toString(), original.artUri?.toString())
    }
}

private fun SavedStateHandle.clearSavedDraft() {
    remove<Long>(KEY_DRAFT_ALBUM_ID)
    remove<String>(KEY_ALBUM_TITLE)
    remove<String>(KEY_ALBUM_ARTIST)
    remove<String>(KEY_RELEASE_YEAR)
    remove<String>(KEY_GENRE)
    remove<Boolean>(KEY_YEAR_CLEARED)
    remove<String>(KEY_ARTWORK_URI)
    remove<HashMap<String, ArrayList<String>>>(KEY_TRACKS)
}

private fun restoreDraft(
    state: AlbumTagEditorUiState,
    handle: SavedStateHandle,
    edits: TagDraftRows<EditableTrackTagState>,
): AlbumTagEditorUiState {
    if (handle.get<Long>(KEY_DRAFT_ALBUM_ID) != state.albumId) return state
    val trackDrafts = handle.get<HashMap<String, ArrayList<String>>>(KEY_TRACKS).orEmpty()
    return state.copy(
        tracks = state.tracks.mapIndexed { index, track ->
            val draft = (trackDrafts[edits.key(index)] ?: trackDrafts[track.songId.toString()])
                ?.takeIf { it.size == 4 } ?: return@mapIndexed track
            track.copy(title = draft[0], artist = draft[1], trackNumber = draft[2], discNumber = draft[3])
        },
        albumTitle = handle.get<String>(KEY_ALBUM_TITLE) ?: state.albumTitle,
        albumArtist = handle.get<String>(KEY_ALBUM_ARTIST) ?: state.albumArtist,
        releaseYear = handle.get<String>(KEY_RELEASE_YEAR) ?: state.releaseYear,
        genre = handle.get<String>(KEY_GENRE) ?: state.genre,
        yearClearedExplicitly = handle.get<Boolean>(KEY_YEAR_CLEARED) ?: state.yearClearedExplicitly,
        selectedArtworkUri = handle.get<String>(KEY_ARTWORK_URI)
            ?.takeIf(String::isNotBlank)
            ?.let(Uri::parse)
            ?: state.selectedArtworkUri,
    ).recalculateFlags()
}

private const val KEY_ALBUM_ID = "album_tag_editor.album_id"
private const val KEY_DRAFT_ALBUM_ID = "album_tag_editor.draft_album_id"
private const val KEY_ALBUM_TITLE = "album_tag_editor.album_title"
private const val KEY_ALBUM_ARTIST = "album_tag_editor.album_artist"
private const val KEY_RELEASE_YEAR = "album_tag_editor.release_year"
private const val KEY_GENRE = "album_tag_editor.genre"
private const val KEY_YEAR_CLEARED = "album_tag_editor.year_cleared"
private const val KEY_ARTWORK_URI = "album_tag_editor.artwork_uri"
private const val KEY_TRACKS = "album_tag_editor.tracks"
