package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import kotlinx.coroutines.launch

internal sealed interface PlaylistSaveState {
    data object Idle : PlaylistSaveState
    data object Saving : PlaylistSaveState
    data class Finished(val songIds: List<Long>, val result: PlaylistMutationResult) : PlaylistSaveState
}

internal class PlaylistSaveViewModel : ViewModel() {
    var state: PlaylistSaveState by mutableStateOf(PlaylistSaveState.Idle)
        private set

    fun save(songIds: List<Long>, update: (List<Long>) -> PlaylistMutationRequest) {
        if (state != PlaylistSaveState.Idle) return
        val savedIds = songIds.toList()
        state = PlaylistSaveState.Saving
        viewModelScope.launch {
            try {
                state = PlaylistSaveState.Finished(savedIds, update(savedIds).await())
            } finally {
                if (state == PlaylistSaveState.Saving) state = PlaylistSaveState.Idle
            }
        }
    }

    fun consumeResult() {
        if (state is PlaylistSaveState.Finished) state = PlaylistSaveState.Idle
    }
}
