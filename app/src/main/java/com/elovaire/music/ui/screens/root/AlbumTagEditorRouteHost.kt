package elovaire.music.droidbeauty.app.ui.screens

import android.app.Activity
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import elovaire.music.droidbeauty.app.core.runSuspendCatching
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.platform.ContentIo
import elovaire.music.droidbeauty.app.platform.ContentIoException
import elovaire.music.droidbeauty.app.platform.ContentIoFailureKind
import elovaire.music.droidbeauty.app.platform.MediaWriteTarget
import elovaire.music.droidbeauty.app.platform.MediaWriteTargetClassifier
import elovaire.music.droidbeauty.app.platform.classifiedMediaStoreWriteRequest
import elovaire.music.droidbeauty.app.platform.safTreeUriForDocument
import elovaire.music.droidbeauty.app.platform.takePersistableTreeWritePermission
import elovaire.music.droidbeauty.app.ui.screens.tags.TagWriteAction
import elovaire.music.droidbeauty.app.ui.screens.tags.TagWriteResults
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorSaveOutcome
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorViewModel
import elovaire.music.droidbeauty.app.ui.screens.tags.AlbumTagEditorScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AlbumTagEditorRouteHost(
    albumId: Long?,
    backStackEntry: NavBackStackEntry,
    viewModelFactory: ElovaireViewModelFactory,
    appLanguage: AppLanguage,
    onBack: () -> Unit,
) {
    val tagEditorViewModel: AlbumTagEditorViewModel = viewModel(
        viewModelStoreOwner = backStackEntry,
        key = "album_tag_editor_${albumId ?: "missing"}",
        factory = viewModelFactory,
    )
    val tagEditorState by tagEditorViewModel.uiState.collectAsStateWithLifecycle()

    TagWriteEffects(tagEditorViewModel, tagEditorState.platformAction)
    LaunchedEffect(tagEditorState.saveOutcome) {
        if (tagEditorState.saveOutcome is AlbumTagEditorSaveOutcome.Succeeded) onBack()
    }

    val coverArtPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        tagEditorViewModel.onPickedCoverArt(uri)
    }

    LaunchedEffect(albumId) {
        if (albumId == null) {
            tagEditorViewModel.clearAlbum()
        } else {
            tagEditorViewModel.loadAlbum(albumId)
        }
    }

    AlbumTagEditorScreen(
        state = tagEditorState,
        appLanguage = appLanguage,
        onBack = onBack,
        onSave = tagEditorViewModel::requestSave,
        onPickCoverArt = {
            coverArtPickerLauncher.launch(arrayOf("image/*"))
        },
        onAlbumTitleChange = tagEditorViewModel::onAlbumTitleChange,
        onAlbumArtistChange = tagEditorViewModel::onAlbumArtistChange,
        onReleaseYearChange = tagEditorViewModel::onReleaseYearChange,
        onGenreChange = tagEditorViewModel::onGenreChange,
        onTrackTitleChange = tagEditorViewModel::onTrackTitleChange,
        onTrackArtistChange = tagEditorViewModel::onTrackArtistChange,
        onTrackNumberChange = tagEditorViewModel::onTrackNumberChange,
        onDiscNumberChange = tagEditorViewModel::onDiscNumberChange,
    )
}

@Composable
internal fun TagWriteEffects(viewModel: TagWriteResults, platformAction: TagWriteAction?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var pendingWriteOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSafWriteOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    var safWriteAttemptedOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    val mediaStoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        pendingWriteOperationId?.let { operationId ->
            viewModel.onWritePermissionResult(operationId, result.resultCode == Activity.RESULT_OK)
        }
        pendingWriteOperationId = null
    }
    val safWriteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        val operationId = pendingSafWriteOperationId ?: return@rememberLauncherForActivityResult
        pendingSafWriteOperationId = null
        val granted = uri != null && takePersistableTreeWritePermission(context, uri)
        viewModel.onSafWritePermissionResult(
            operationId = operationId,
            granted = granted,
            failureMessage = if (uri == null) {
                "Write access was not granted"
            } else {
                "The selected folder did not grant persistent write access"
            },
        )
        if (!granted) safWriteAttemptedOperationId = null
    }
    LaunchedEffect(platformAction) {
        val action = platformAction ?: return@LaunchedEffect
        val id = action.operationId
        runSuspendCatching {
            val request = action.intentSender?.let { IntentSenderRequest.Builder(it).build() }
                ?: when (val check = withContext(Dispatchers.IO) { checkTagWrite(context, action.uris) }) {
                    is TagWriteCheck.Unsupported -> {
                        viewModel.onWritePreflightFailed(id, check.reason)
                        return@runSuspendCatching
                    }
                    is TagWriteCheck.Document -> {
                        if (safWriteAttemptedOperationId == id) {
                            safWriteAttemptedOperationId = null
                            viewModel.onSafWritePermissionResult(id, false, check.message)
                        } else {
                            safWriteAttemptedOperationId = id
                            pendingSafWriteOperationId = id
                            safWriteLauncher.launch(safTreeUriForDocument(check.uri))
                            viewModel.consumePlatformAction(id)
                        }
                        return@runSuspendCatching
                    }
                    is TagWriteCheck.Ready -> check.request
                }
            safWriteAttemptedOperationId = null
            if (request == null) {
                viewModel.consumePlatformAction(id)
                viewModel.onWritePermissionNotRequired(id)
            } else {
                pendingWriteOperationId = id
                mediaStoreLauncher.launch(request)
                viewModel.consumePlatformAction(id)
            }
        }.onFailure { failure ->
            pendingWriteOperationId = null
            pendingSafWriteOperationId = null
            safWriteAttemptedOperationId = null
            Log.w("TagEditor", safePrivacyFailureMessage("Unable to request write access", failure))
            viewModel.onWritePermissionLaunchFailed(id)
        }
    }
}

private sealed interface TagWriteCheck {
    data class Unsupported(val reason: String) : TagWriteCheck
    data class Document(val uri: Uri, val message: String) : TagWriteCheck
    data class Ready(val request: IntentSenderRequest?) : TagWriteCheck
}

private suspend fun checkTagWrite(context: android.content.Context, uris: List<Uri>): TagWriteCheck {
    val media = mutableListOf<Uri>()
    val documents = mutableListOf<Uri>()
    for (uri in uris) {
        when (val target = MediaWriteTargetClassifier.classify(context, uri)) {
            is MediaWriteTarget.Unsupported -> return TagWriteCheck.Unsupported(target.reason)
            is MediaWriteTarget.SafDocument -> documents.add(target.uri)
            is MediaWriteTarget.MediaStoreItem -> media.add(target.uri)
            is MediaWriteTarget.FileUri -> Unit
        }
    }
    if (documents.isNotEmpty()) {
        val contentIo = ContentIo(context.contentResolver)
        for (uri in documents) {
            runSuspendCatching { contentIo.requireSafWriteAccess(uri) }.onFailure { failure ->
                if (failure !is ContentIoException) {
                    Log.w("TagEditor", safePrivacyFailureMessage("Unable to check document write access", failure))
                }
                return TagWriteCheck.Document(uri, safWriteErrorMessage(failure))
            }
        }
    }
    return TagWriteCheck.Ready(classifiedMediaStoreWriteRequest(context, media))
}

internal fun safWriteErrorMessage(failure: Throwable): String = when ((failure as? ContentIoException)?.kind) {
    ContentIoFailureKind.PermissionRequired -> "The selected document has no persisted write permission."
    ContentIoFailureKind.MalformedProviderContract -> "Unable to query document write capability."
    ContentIoFailureKind.UnsupportedWriteCapability -> "The selected document provider does not support writing this file."
    else -> "The selected document provider does not allow tag editing"
}
