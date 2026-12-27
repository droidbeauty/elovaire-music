package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.core.ServerPlaylistActions
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistItem
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistListing
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistPreview
import elovaire.music.droidbeauty.app.data.library.network.RemotePlaylistSummary
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.networkSourcesCopy
import elovaire.music.droidbeauty.app.ui.i18n.navigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.playlistManagementCopy
import elovaire.music.droidbeauty.app.ui.i18n.playlistUserDataStoreFailure
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private sealed interface ServerPlaylistDialogState {
    data object Sources : ServerPlaylistDialogState
    data object Loading : ServerPlaylistDialogState
    data class Listing(val value: ServerPlaylistListing) : ServerPlaylistDialogState
    data class Review(val value: ServerPlaylistPreview) : ServerPlaylistDialogState
    data class Failure(val message: String) : ServerPlaylistDialogState
}

@Composable
internal fun ServerPlaylistImportDialog(
    appLanguage: AppLanguage,
    sources: List<NetworkLibrarySource>,
    songs: List<Song>,
    actions: ServerPlaylistActions,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val copy = remember(appLanguage) { playlistManagementCopy(appLanguage) }
    val networkCopy = remember(appLanguage) { networkSourcesCopy(appLanguage) }
    var state by remember { mutableStateOf<ServerPlaylistDialogState>(ServerPlaylistDialogState.Sources) }
    var request by remember { mutableStateOf<Job?>(null) }
    var importing by remember { mutableStateOf(false) }
    fun dismiss() {
        if (!importing) {
            request?.cancel()
            onDismiss()
        }
    }
    fun load(block: suspend () -> ServerPlaylistDialogState) {
        request?.cancel()
        state = ServerPlaylistDialogState.Loading
        request = scope.launch {
            state = try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                ServerPlaylistDialogState.Failure(networkCopy.sourceUnavailable)
            } catch (_: SecurityException) {
                ServerPlaylistDialogState.Failure(networkCopy.allowLocalNetworkSettings)
            }
        }
    }
    fun back() {
        if (importing) return
        when (val current = state) {
            is ServerPlaylistDialogState.Review -> state = ServerPlaylistDialogState.Listing(current.value.listing)
            is ServerPlaylistDialogState.Listing, is ServerPlaylistDialogState.Failure -> state = ServerPlaylistDialogState.Sources
            else -> dismiss()
        }
    }
    val review = (state as? ServerPlaylistDialogState.Review)?.value
    val unavailableItems = remember(review) { review?.items.orEmpty().filterNot { it is ServerPlaylistItem.Resolved } }
    ServerPlaylistDialogCard(
        onDismissRequest = ::back,
        onBackdropClick = ::dismiss,
        step = if (importing) ServerPlaylistDialogState.Loading else state,
        title = { Text("${copy.importAction} · OpenSubsonic") },
        text = {
            ServerPlaylistDialogContent(state, sources, unavailableItems, appLanguage, importing,
                onSource = { source -> load { ServerPlaylistDialogState.Listing(actions.list(source.id)) } },
                onPlaylist = { listing, playlist ->
                    load { ServerPlaylistDialogState.Review(actions.preview(listing, playlist.id, songs)) }
                },
            )
        },
        confirmButton = {
            if (review != null) PopupConfirmButton(label = copy.importAction, enabled = unavailableItems.isEmpty() && !importing, onClick = {
                importing = true
                request = scope.launch {
                    try {
                        when (actions.import(review)) {
                            is PlaylistMutationResult.Success -> onDismiss()
                            else -> state = ServerPlaylistDialogState.Failure(playlistUserDataStoreFailure(appLanguage))
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: IOException) {
                        state = ServerPlaylistDialogState.Failure(networkCopy.sourceUnavailable)
                    } finally {
                        importing = false
                    }
                }
            })
        },
        dismissButton = {
            if (!importing && (state is ServerPlaylistDialogState.Listing || state is ServerPlaylistDialogState.Review ||
                    state is ServerPlaylistDialogState.Failure)) {
                TextButton(onClick = ::back) { Text(navigationAccessibilityCopy(appLanguage).back) }
            } else TextButton(enabled = !importing, onClick = ::dismiss) { Text(uiPhrase(appLanguage, UiPhrase.Cancel)) }
        },
    )
}

@Composable
private fun ServerPlaylistDialogContent(
    state: ServerPlaylistDialogState,
    sources: List<NetworkLibrarySource>,
    unavailableItems: List<ServerPlaylistItem>,
    appLanguage: AppLanguage,
    importing: Boolean,
    onSource: (NetworkLibrarySource) -> Unit,
    onPlaylist: (ServerPlaylistListing, RemotePlaylistSummary) -> Unit,
) {
    val copy = playlistManagementCopy(appLanguage)
    when (state) {
        ServerPlaylistDialogState.Sources -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
            items(sources, key = NetworkLibrarySource::id) { source ->
                Text(source.name, modifier = Modifier.fillMaxWidth().elovaireClickable { onSource(source) }
                    .padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
        ServerPlaylistDialogState.Loading -> CircularProgressIndicator(
            modifier = Modifier.semantics { contentDescription = copy.importAction },
        )
        is ServerPlaylistDialogState.Listing -> {
            if (state.value.playlists.isEmpty()) Text(copy.emptyTitle) else LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                items(state.value.playlists, key = { it.id }) { playlist ->
                    Column(modifier = Modifier.fillMaxWidth().elovaireClickable { onPlaylist(state.value, playlist) }
                        .padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(playlist.name, style = MaterialTheme.typography.bodyLarge)
                        Text(localizedCountLabel(playlist.songCount, "song", appLanguage), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        is ServerPlaylistDialogState.Review -> if (importing) {
            CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = copy.importAction })
        } else LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
            item {
                Text(state.value.playlist.name, style = MaterialTheme.typography.titleMedium)
                Text(localizedCountLabel(state.value.items.size, "song", appLanguage), modifier = Modifier.padding(top = 6.dp))
                if (unavailableItems.isNotEmpty()) Text(
                    "${localizedCountLabel(unavailableItems.size, "song", appLanguage)} · ${libraryFoldersCopy(appLanguage).unavailable}",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            items(unavailableItems) { item ->
                val id = when (item) {
                    is ServerPlaylistItem.Unresolved -> item.title ?: item.itemId
                    is ServerPlaylistItem.Unsupported -> item.title ?: item.itemId
                    is ServerPlaylistItem.Resolved -> return@items
                }
                Text(id, modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        is ServerPlaylistDialogState.Failure -> Text(state.message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun ServerPlaylistDialogCard(
    onDismissRequest: () -> Unit,
    onBackdropClick: () -> Unit,
    step: ServerPlaylistDialogState,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    FoldSafeDialog(onDismissRequest = onDismissRequest, onBackdropClick = onBackdropClick) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.titleLarge) {
                title()
            }
            Box(
                Modifier.fillMaxWidth().popupStepMotion(step::class).heightIn(min = 60.dp),
                contentAlignment = if (step == ServerPlaylistDialogState.Loading) Alignment.Center else Alignment.CenterStart,
            ) { text() }
            PopupActions {
                dismissButton()
                confirmButton()
            }
        }
    }
}
