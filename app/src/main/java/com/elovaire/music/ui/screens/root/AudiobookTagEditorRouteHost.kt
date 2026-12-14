package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.screens.tags.AudiobookTagEditorSaveOutcome
import elovaire.music.droidbeauty.app.ui.screens.tags.AudiobookTagEditorScreen
import elovaire.music.droidbeauty.app.ui.screens.tags.AudiobookTagEditorViewModel

@Composable
internal fun AudiobookTagEditorRouteHost(
    bookKey: String,
    backStackEntry: NavBackStackEntry,
    viewModelFactory: ElovaireViewModelFactory,
    appLanguage: AppLanguage,
    onBack: () -> Unit,
    onSaveSucceeded: (String) -> Unit,
) {
    val viewModel: AudiobookTagEditorViewModel = viewModel(
        viewModelStoreOwner = backStackEntry,
        key = "audiobook_tag_editor_$bookKey",
        factory = viewModelFactory,
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TagWriteEffects(viewModel, state.platformAction)
    LaunchedEffect(state.saveOutcome) {
        val success = state.saveOutcome as? AudiobookTagEditorSaveOutcome.Succeeded ?: return@LaunchedEffect
        onSaveSucceeded(success.stableKey)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        viewModel.onPickedCoverArt(uri)
    }
    LaunchedEffect(bookKey) { viewModel.loadBook(bookKey) }
    AudiobookTagEditorScreen(
        state = state,
        appLanguage = appLanguage,
        onBack = onBack,
        onSave = viewModel::requestSave,
        onPickCoverArt = { picker.launch(arrayOf("image/*")) },
        onBookTitleChange = viewModel::onBookTitleChange,
        onAuthorChange = viewModel::onAuthorChange,
        onDescriptionChange = viewModel::onDescriptionChange,
        onReleaseYearChange = viewModel::onReleaseYearChange,
        onGenreChange = viewModel::onGenreChange,
        onPartTitleChange = viewModel::onPartTitleChange,
        onPartArtistChange = viewModel::onPartArtistChange,
        onPartTrackNumberChange = viewModel::onPartTrackNumberChange,
        onPartDiscNumberChange = viewModel::onPartDiscNumberChange,
    )
}
