package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.core.OfflineCollectionStatus
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.OfflineCollectionCopy
import elovaire.music.droidbeauty.app.ui.i18n.OfflineTrackCopy
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.aboutUpdateCopy
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.incompleteOfflineCollectionCopy
import elovaire.music.droidbeauty.app.ui.i18n.networkSourcesCopy
import elovaire.music.droidbeauty.app.ui.i18n.offlineCollectionCopy
import elovaire.music.droidbeauty.app.ui.i18n.offlineTrackCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.updateActionCopy
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.RoseAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
internal fun OfflineCollectionControl(kind: String, id: Long, title: String, songs: List<Song>, membershipComplete: Boolean) {
    val actions = LocalSongMenuActions.current.offlineCollections ?: return
    val language = LocalAppLanguage.current
    val copy = offlineTrackCopy(language)
    val collectionCopy = offlineCollectionCopy(language)
    val stateFlow = remember(actions, kind, id) {
        actions.observe(kind, id).map<OfflineCollectionStatus, CollectionLoad> { CollectionLoad.Ready(it) }
            .catch { failure ->
                if (failure is CancellationException || failure !is Exception) throw failure
                emit(CollectionLoad.Failed)
            }
    }
    val loaded by stateFlow.collectAsStateWithLifecycle(initialValue = CollectionLoad.Loading)
    val status = (loaded as? CollectionLoad.Ready)?.status
    val hasRemote = remember(actions, songs) { songs.any(actions::supports) }
    if (!hasRemote && (status?.pinned ?: 0) == 0) return
    var showDialog by remember(kind, id) { mutableStateOf(false) }
    var confirming by remember(kind, id) { mutableStateOf(false) }
    var busy by remember(kind, id) { mutableStateOf(false) }
    var failed by remember(kind, id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val actionColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
    fun runAction(block: suspend () -> Int) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try { failed = block() <= 0 }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    AlbumHeaderActionButton(R.drawable.ic_lucide_download, copy.title, Color.White, RoseAccent, 18.dp) { showDialog = true }
    if (!showDialog) return
    Dialog(onDismissRequest = { if (!busy) { showDialog = false; confirming = false } }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DynamicBackdropSurface(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                shape = RoundedCornerShape(ElovaireRadii.card), overlayAlpha = 0.95f, borderColor = blurSurfaceBorderColor()) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(if (confirming) copy.removeTitle else copy.title, style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (confirming) {
                        Text(copy.removeMessage, color = readableSecondaryTextColor())
                        TextButton(onClick = { confirming = false }, enabled = !busy, colors = actionColors) { Text(uiPhrase(language, UiPhrase.Cancel)) }
                        TextButton(onClick = { confirming = false; runAction { actions.remove(kind, id) } }, enabled = !busy, colors = actionColors) {
                            Text(networkSourcesCopy(language).remove, color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Text(collectionCopy.networkPolicy, color = readableSecondaryTextColor())
                        OfflineCollectionStatusContent(loaded, copy, collectionCopy, language)
                        if (!membershipComplete) Text(incompleteOfflineCollectionCopy(language), color = readableSecondaryTextColor())
                        if (failed) Text(copy.failed, color = MaterialTheme.colorScheme.error)
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            if (hasRemote) TextButton(onClick = { runAction { actions.download(kind, id, songs) } },
                                enabled = !busy && membershipComplete && status != null, colors = actionColors) { Text(aboutUpdateCopy(language).download) }
                            if ((status?.needsAttention ?: 0) > 0) TextButton(onClick = { runAction { actions.retry(kind, id) } },
                                enabled = !busy, colors = actionColors) { Text(updateActionCopy(language).retry) }
                            if ((status?.pinned ?: 0) > 0) TextButton(onClick = { confirming = true }, enabled = !busy, colors = actionColors) {
                                Text(networkSourcesCopy(language).remove)
                            }
                            TextButton(onClick = { showDialog = false }, enabled = !busy, colors = actionColors) { Text(libraryFoldersCopy(language).done) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineCollectionStatusContent(
    loaded: CollectionLoad,
    copy: OfflineTrackCopy,
    collectionCopy: OfflineCollectionCopy,
    language: AppLanguage,
) {
    when (loaded) {
        CollectionLoad.Loading -> Text(updateActionCopy(language).checking, color = readableSecondaryTextColor())
        CollectionLoad.Failed -> Text(copy.failed, color = MaterialTheme.colorScheme.error)
        is CollectionLoad.Ready -> {
            if (loaded.status.pinned > 0) {
                Text("${collectionCopy.transferred}: ${loaded.status.transferred} / ${loaded.status.pinned}",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.onSurface)
                if (loaded.status.needsAttention > 0) Text(copy.failed, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private sealed interface CollectionLoad {
    data object Loading : CollectionLoad
    data object Failed : CollectionLoad
    data class Ready(val status: OfflineCollectionStatus) : CollectionLoad
}
