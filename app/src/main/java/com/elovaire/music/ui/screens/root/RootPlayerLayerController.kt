package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue

internal class RootPlayerLayerController(
    private val stateName: () -> String,
    private val setStateName: (String) -> Unit,
    private val readSnapshot: () -> NowPlayingTransitionSnapshot?,
    private val setTransitionSnapshot: (NowPlayingTransitionSnapshot?) -> Unit,
    val currentSongPresent: Boolean,
    private val readGeneration: () -> Long,
    private val setTransitionGeneration: (Long) -> Unit,
) {
    val state: PlayerLayerState
        get() = stateName().toPlayerLayerStateOrDefault()
    val transitionSnapshot: NowPlayingTransitionSnapshot?
        get() = readSnapshot()
    val transitionGeneration: Long
        get() = readGeneration()

    fun requestOpen(snapshot: NowPlayingTransitionSnapshot?) {
        if (!currentSongPresent || state == PlayerLayerState.Expanded) {
            return
        }
        advanceTransitionGeneration()
        updateState(PlayerLayerState.Expanded)
        setTransitionSnapshot(snapshot)
    }

    fun hide(returnToCompact: Boolean) {
        if (state != PlayerLayerState.Compact) {
            advanceTransitionGeneration()
        }
        updateState(playerLayerStateAfterHide(returnToCompact, currentSongPresent))
    }

    fun resetIfSongMissing(currentSongPresent: Boolean) {
        if (!currentSongPresent) {
            if (state != PlayerLayerState.Compact || transitionSnapshot != null) {
                advanceTransitionGeneration()
            }
            updateState(PlayerLayerState.Compact)
            setTransitionSnapshot(null)
        }
    }

    fun clearTransitionSnapshot(expectedGeneration: Long = transitionGeneration) {
        if (expectedGeneration == transitionGeneration) {
            setTransitionSnapshot(null)
        }
    }

    fun finishReturnToCompact(expectedGeneration: Long = transitionGeneration) {
        if (expectedGeneration == transitionGeneration && state == PlayerLayerState.ReturningToCompact) {
            updateState(PlayerLayerState.Compact)
        }
    }

    private fun advanceTransitionGeneration() {
        setTransitionGeneration(transitionGeneration + 1L)
    }

    private fun updateState(nextState: PlayerLayerState) {
        setStateName(nextState.name)
    }
}

// The outgoing transition and its completion callback do not survive recreation.
private val PlayerLayerSaver = Saver<String, String>(
    save = { it },
    restore = { if (it == PlayerLayerState.ReturningToCompact.name) PlayerLayerState.Compact.name else it },
)

@Composable
internal fun rememberRootPlayerLayerController(
    currentSongId: Long?,
    currentSongPresent: Boolean,
): RootPlayerLayerController {
    var transitionSnapshot by remember { mutableStateOf<NowPlayingTransitionSnapshot?>(null) }
    var stateName by rememberSaveable(stateSaver = PlayerLayerSaver) { mutableStateOf(PlayerLayerState.Compact.name) }
    var transitionGeneration by rememberSaveable { mutableLongStateOf(0L) }
    // Defer snapshot reads to the layers that display the player and dock.
    val controller = remember(currentSongPresent) {
        RootPlayerLayerController(
            stateName = { stateName },
            setStateName = { stateName = it },
            readSnapshot = { transitionSnapshot },
            setTransitionSnapshot = { transitionSnapshot = it },
            currentSongPresent = currentSongPresent,
            readGeneration = { transitionGeneration },
            setTransitionGeneration = { transitionGeneration = it },
        )
    }
    LaunchedEffect(currentSongId) {
        controller.resetIfSongMissing(currentSongId != null)
    }
    return controller
}

internal fun playerLayerStateAfterHide(
    returnToCompact: Boolean,
    currentSongPresent: Boolean,
): PlayerLayerState {
    return if (returnToCompact && currentSongPresent) {
        PlayerLayerState.ReturningToCompact
    } else {
        PlayerLayerState.Compact
    }
}
