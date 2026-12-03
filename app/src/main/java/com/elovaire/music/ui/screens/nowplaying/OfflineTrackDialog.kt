package elovaire.music.droidbeauty.app.ui.screens

import android.text.format.Formatter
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import elovaire.music.droidbeauty.app.core.OfflineTrackActions
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackTransferState
import elovaire.music.droidbeauty.app.data.library.network.OfflineSnapshotAvailability
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackStatus
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.OfflineFailureCopy
import elovaire.music.droidbeauty.app.ui.i18n.OfflineTrackCopy
import elovaire.music.droidbeauty.app.ui.i18n.NetworkSourcesCopy
import elovaire.music.droidbeauty.app.ui.i18n.UpdateActionCopy
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.aboutUpdateCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookCopy
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.networkSourcesCopy
import elovaire.music.droidbeauty.app.ui.i18n.offlineTrackCopy
import elovaire.music.droidbeauty.app.ui.i18n.offlineFailureCopy
import elovaire.music.droidbeauty.app.ui.i18n.pauseLabel
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.updateActionCopy
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.DestructiveRed
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch

@Composable
internal fun OfflineTrackDialog(song: Song, actions: OfflineTrackActions, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { offlineTrackCopy(language) }
    val failureCopy = remember(language) { offlineFailureCopy(language) }
    val update = remember(language) { updateActionCopy(language) }
    val network = remember(language) { networkSourcesCopy(language) }
    val statusFlow: kotlinx.coroutines.flow.Flow<OfflineStatusLoad> = remember(actions, song.uri) {
        observeOfflineStatus(actions, song)
    }
    val loaded by statusFlow.collectAsStateWithLifecycle(initialValue = OfflineStatusLoad.Loading)
    val status = (loaded as? OfflineStatusLoad.Loaded)?.status
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val actionColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
    val destructiveColor = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        lerp(DestructiveRed, MaterialTheme.colorScheme.onSurface, 0.3f)
    } else DestructiveRed
    var busy by remember(song.id) { mutableStateOf(false) }
    var failed by remember(song.id) { mutableStateOf(false) }
    var confirmRemoval by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(status) { failed = false }

    fun runAction(block: suspend () -> Boolean) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                failed = !block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DynamicBackdropSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                shape = RoundedCornerShape(ElovaireRadii.card),
                overlayAlpha = 0.95f,
                borderColor = blurSurfaceBorderColor(),
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = if (confirmRemoval) copy.removeTitle else copy.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(text = song.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (confirmRemoval) {
                        OfflineRemovalConfirmation(
                            copy = copy, network = network, language = language, busy = busy,
                            canRemove = status?.explicitlyPinned == true, actionColors = actionColors,
                            destructiveColor = destructiveColor, onCancel = { confirmRemoval = false },
                            onRemove = {
                                val item = status?.itemKey ?: return@OfflineRemovalConfirmation
                                confirmRemoval = false
                                runAction { actions.removeExplicitPin(item) }
                            },
                        )
                    } else {
                        val current = status
                        if (current == null) {
                            Text(offlineUnavailableText(loaded, update, copy, network),
                                style = MaterialTheme.typography.bodyMedium, color = readableSecondaryTextColor())
                        } else {
                            val stateText = offlineStatusText(current, copy, failureCopy, update, network, language)
                            Text(stateText, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium, color = readableSecondaryTextColor())
                            if (current.isAvailableOffline) {
                                val transferText = offlineTransferText(current, copy, failureCopy, update, network)
                                if (transferText != null) Text(transferText, style = MaterialTheme.typography.bodyMedium,
                                    color = readableSecondaryTextColor())
                            }
                            if (current.downloadState == OfflineTrackTransferState.Downloading) {
                                Text(offlineProgressText(context, current), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        if (failed) Text(copy.failed, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            if (current != null && !current.explicitlyPinned) {
                                TextButton(onClick = { runAction { actions.download(song); true } },
                                    enabled = !busy && current.sourceEnabled, colors = actionColors) { Text(aboutUpdateCopy(language).download) }
                            }
                            if (current != null && canPauseOfflineTransfer(current)) {
                                TextButton(onClick = { runAction { actions.pause(current.itemKey) } }, enabled = !busy, colors = actionColors) {
                                    Text(pauseLabel(language))
                                }
                            }
                            if (current != null && canRetryOfflineTransfer(current)) {
                                TextButton(onClick = { runAction { actions.retry(current.itemKey) } },
                                    enabled = !busy && current.sourceEnabled, colors = actionColors) { Text(update.retry) }
                            }
                            if (current?.explicitlyPinned == true) {
                                TextButton(onClick = { confirmRemoval = true }, enabled = !busy, colors = actionColors) { Text(network.remove) }
                            }
                            TextButton(onClick = onDismiss, enabled = !busy, colors = actionColors) { Text(libraryFoldersCopy(language).done) }
                        }
                    }
                }
            }
        }
    }
}

private fun offlineUnavailableText(
    loaded: OfflineStatusLoad,
    update: UpdateActionCopy,
    copy: OfflineTrackCopy,
    network: NetworkSourcesCopy,
): String = when (loaded) {
    OfflineStatusLoad.Loading -> update.checking
    OfflineStatusLoad.Failed -> copy.failed
    is OfflineStatusLoad.Loaded -> network.sourceUnavailable
}

@Composable
private fun OfflineRemovalConfirmation(
    copy: OfflineTrackCopy,
    network: NetworkSourcesCopy,
    language: AppLanguage,
    busy: Boolean,
    canRemove: Boolean,
    actionColors: ButtonColors,
    destructiveColor: androidx.compose.ui.graphics.Color,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    Text(copy.removeMessage, style = MaterialTheme.typography.bodyMedium, color = readableSecondaryTextColor())
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        TextButton(onClick = onCancel, enabled = !busy, colors = actionColors) {
            Text(uiPhrase(language, UiPhrase.Cancel))
        }
        TextButton(onClick = onRemove, enabled = !busy && canRemove, colors = actionColors) {
            Text(network.remove, color = destructiveColor)
        }
    }
}

private fun observeOfflineStatus(actions: OfflineTrackActions, song: Song): kotlinx.coroutines.flow.Flow<OfflineStatusLoad> =
    actions.observe(song).map<OfflineTrackStatus?, OfflineStatusLoad> { OfflineStatusLoad.Loaded(it) }
        .catch { failure ->
            if (failure is CancellationException || failure !is Exception) throw failure
            emit(OfflineStatusLoad.Failed)
        }

private fun canPauseOfflineTransfer(status: OfflineTrackStatus): Boolean =
    status.explicitlyPinned && status.pinCount == 1 && status.downloadState in setOf(
        OfflineTrackTransferState.Queued,
        OfflineTrackTransferState.Downloading,
        OfflineTrackTransferState.RetryableFailure,
    )

private fun canRetryOfflineTransfer(status: OfflineTrackStatus): Boolean =
    status.explicitlyPinned && (status.downloadState in setOf(
        OfflineTrackTransferState.Paused,
        OfflineTrackTransferState.Failed,
        OfflineTrackTransferState.WaitingForAuthentication,
        OfflineTrackTransferState.WaitingForPermission,
        OfflineTrackTransferState.WaitingForStorage,
    ) || (status.downloadState == OfflineTrackTransferState.Complete &&
        status.snapshot == OfflineSnapshotAvailability.MissingOrCorrupt))

private fun offlineStatusText(
    current: OfflineTrackStatus,
    copy: OfflineTrackCopy,
    failureCopy: OfflineFailureCopy,
    update: UpdateActionCopy,
    network: NetworkSourcesCopy,
    language: AppLanguage,
): String {
    return when {
        !current.sourceEnabled -> network.sourceUnavailable
        current.snapshot == OfflineSnapshotAvailability.AuthorizationUnavailable -> network.authenticationRequired
        current.snapshot == OfflineSnapshotAvailability.Checking -> update.checking
        current.isAvailableOffline -> copy.available
        current.downloadState == OfflineTrackTransferState.Queued ||
            current.downloadState == OfflineTrackTransferState.RetryableFailure -> copy.queued
        current.downloadState == OfflineTrackTransferState.Downloading -> update.downloading
        current.downloadState == OfflineTrackTransferState.Paused -> copy.paused
        current.downloadState == OfflineTrackTransferState.Removing -> copy.removing
        current.downloadState == OfflineTrackTransferState.WaitingForAuthentication -> network.authenticationRequired
        current.downloadState == OfflineTrackTransferState.WaitingForStorage -> failureCopy.storage
        current.downloadState == OfflineTrackTransferState.Failed &&
            current.failureKind == "RevisionUnavailable" -> failureCopy.unverifiable
        current.downloadState == OfflineTrackTransferState.WaitingForPermission ||
            current.downloadState == OfflineTrackTransferState.Failed ||
            current.downloadState == OfflineTrackTransferState.Unknown -> copy.failed
        current.snapshot == OfflineSnapshotAvailability.MissingOrCorrupt -> failureCopy.corrupt
        else -> audiobookCopy(language).notStarted
    }
}

private fun offlineTransferText(
    current: OfflineTrackStatus,
    copy: OfflineTrackCopy,
    failureCopy: OfflineFailureCopy,
    update: UpdateActionCopy,
    network: NetworkSourcesCopy,
): String? {
    return when (current.downloadState) {
        OfflineTrackTransferState.Queued, OfflineTrackTransferState.RetryableFailure -> copy.queued
        OfflineTrackTransferState.Downloading -> update.downloading
        OfflineTrackTransferState.Paused -> copy.paused
        OfflineTrackTransferState.WaitingForAuthentication -> network.authenticationRequired
        OfflineTrackTransferState.WaitingForStorage -> failureCopy.storage
        OfflineTrackTransferState.Failed -> if (current.failureKind == "RevisionUnavailable")
            failureCopy.unverifiable else copy.failed
        OfflineTrackTransferState.WaitingForPermission, OfflineTrackTransferState.Unknown -> copy.failed
        OfflineTrackTransferState.Removing -> copy.removing
        else -> null
    }
}

private sealed interface OfflineStatusLoad {
    data object Loading : OfflineStatusLoad
    data object Failed : OfflineStatusLoad
    data class Loaded(val status: OfflineTrackStatus?) : OfflineStatusLoad
}

private fun offlineProgressText(context: android.content.Context, status: OfflineTrackStatus): String {
    val downloaded = Formatter.formatShortFileSize(context, status.downloadedBytes.coerceAtLeast(0L))
    val total = status.totalBytes?.takeIf { it > 0L } ?: return downloaded
    val fraction = (status.downloadedBytes.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
    return "$downloaded / ${Formatter.formatShortFileSize(context, total)} (${NumberFormat.getPercentInstance().format(fraction)})"
}
