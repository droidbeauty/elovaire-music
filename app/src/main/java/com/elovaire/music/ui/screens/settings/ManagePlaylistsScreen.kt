package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.platform.readWithProgress
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.screens.common.secondaryBodyTextStyle

import android.content.Context
import android.net.Uri
import android.widget.Toast
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.ui.i18n.playlistUserDataOperationFailure
import java.io.IOException
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.annotation.DrawableRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.playlists.deserializePlaylists
import elovaire.music.droidbeauty.app.data.playlists.serializePlaylists
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.core.ServerPlaylistActions
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.ui.i18n.PlaylistManagementCopy
import elovaire.music.droidbeauty.app.ui.i18n.playlistManagementCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

internal class PlaylistExportViewModel : ViewModel() {
    var pendingExport: List<Playlist>? = null

    fun completeExport(context: Context, uri: Uri?, language: AppLanguage) {
        val playlists = pendingExport ?: return
        pendingExport = null
        if (uri != null) {
            val app = context.applicationContext
            viewModelScope.launch {
                if (!writePlaylistFile(app, uri, playlists)) app.showPlaylistFailure(language)
            }
        }
    }
}

@Composable
internal fun ManagePlaylistsScreen(
    appLanguage: AppLanguage,
    playlists: List<Playlist>,
    songsById: Map<Long, Song>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onImportPlaylists: (List<Playlist>) -> PlaylistMutationRequest,
    serverSources: List<NetworkLibrarySource> = emptyList(),
    serverPlaylistActions: ServerPlaylistActions? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val copy = remember(appLanguage) { playlistManagementCopy(appLanguage) }
    val userPlaylists = remember(playlists) { playlists.filterNot(Playlist::isSystem) }
    val availableServers = remember(serverSources) {
        serverSources.filter { it.enabled && it.protocol == NetworkLibraryProtocol.OpenSubsonic }
    }
    var showServerPlaylists by remember { mutableStateOf(false) }
    val listState = rememberElovaireLazyListState("manage_playlists_screen")
    val exportState: PlaylistExportViewModel = viewModel()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        exportState.completeExport(context, uri, appLanguage)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = readPlaylistFile(context.applicationContext, uri)
                if (imported.isEmpty() || onImportPlaylists(imported).await() !is PlaylistMutationResult.Success) {
                    context.showPlaylistFailure(appLanguage)
                }
            }
        }
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val topInset = backTopBarInset(maxWidth, copy.title, actionCount = if (availableServers.isNotEmpty() && serverPlaylistActions != null) 2 else 1)
        if (userPlaylists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topInset, bottom = navigationBarInsetDp()),
                contentAlignment = Alignment.Center,
            ) {
                ManagePlaylistsEmptyState(copy)
            }
        } else {
            LazyColumn(
                state = listState,
                overscrollEffect = null,
                modifier = Modifier
                    .fillMaxSize()
                    .ensureSingleItemRubberBand(listState),
                contentPadding = PaddingValues(
                    start = ElovaireSpacing.screenHorizontalPadding,
                    top = topInset + ElovaireSpacing.detailListTopGap,
                    end = ElovaireSpacing.screenHorizontalPadding,
                    bottom = bottomPadding + navigationBarInsetDp() + 98.dp,
                ),
            ) {
                itemsIndexed(
                    items = userPlaylists,
                    key = { _, playlist -> playlist.id },
                    contentType = { _, _ -> "manage-playlist-row" },
                ) { index, playlist ->
                    ManagePlaylistRow(
                        playlist = playlist,
                        topPadding = if (index == 0) 0.dp else 10.dp,
                        preview = buildPlaylistPreview(playlist.songIds, songsById),
                        appLanguage = appLanguage,
                        exportContentDescription = copy.exportAction,
                        onExport = {
                            exportState.pendingExport = listOf(playlist)
                            exportLauncher.launch(playlistExportFileName(playlist.name))
                        },
                    )
                    if (index != userPlaylists.lastIndex) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                .height(1.dp),
                        )
                    }
                }
            }
        }

        if (userPlaylists.size >= 2) {
            PlaylistManagementActionBar(
                exportAllLabel = copy.exportAll,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = bottomPadding + 18.dp),
                onExportAll = {
                    exportState.pendingExport = userPlaylists
                    exportLauncher.launch("elovaire-playlists.elv")
                },
            )
        }

        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.title,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
            actions = listOfNotNull(
                if (availableServers.isNotEmpty() && serverPlaylistActions != null) TopBarActionSpec(
                    iconResId = R.drawable.ic_lucide_server,
                    contentDescription = "${copy.importAction} · OpenSubsonic",
                    onClick = { showServerPlaylists = true },
                ) else null,
                TopBarActionSpec(
                    iconResId = R.drawable.ic_lucide_plus,
                    contentDescription = copy.importAction,
                    onClick = { importLauncher.launch(arrayOf("application/octet-stream", "text/plain")) },
                ),
            ),
        )
        if (showServerPlaylists && serverPlaylistActions != null) {
            ServerPlaylistImportDialog(
                appLanguage = appLanguage,
                sources = availableServers,
                songs = songsById.values.toList(),
                actions = serverPlaylistActions,
                onDismiss = { showServerPlaylists = false },
            )
        }
    }
}

@Composable
private fun ManagePlaylistsEmptyState(copy: PlaylistManagementCopy) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_sticky_note_x),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = copy.emptyTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = copy.emptySubtitle,
                style = secondaryBodyTextStyle(),
                color = readableSecondaryTextColor(),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(0.86f),
            )
        }
    }
}

@Composable
private fun PlaylistManagementActionBar(
    exportAllLabel: String,
    modifier: Modifier = Modifier,
    onExportAll: () -> Unit,
) {
    Row(
        modifier = modifier,
    ) {
        PlaylistActionPill(
            text = exportAllLabel,
            accent = true,
            iconResId = R.drawable.ic_file_up,
            onClick = onExportAll,
        )
    }
}

@Composable
private fun ManagePlaylistRow(
    playlist: Playlist,
    topPadding: Dp,
    preview: PlaylistPreview,
    appLanguage: AppLanguage,
    exportContentDescription: String,
    onExport: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PlaylistArtworkPreview(
            songs = preview.songs,
            title = playlist.name,
            modifier = Modifier.size(72.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
        ) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
                        append(localizedCountLabel(playlist.songIds.size, "track", appLanguage))
                    }
                    append("  •  ")
                    withStyle(SpanStyle(color = readableSecondaryTextColor())) {
                        append(formatDuration(preview.durationMs))
                    }
                },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val exportInteractionSource = rememberElovaireInteractionSource()
        Surface(
            modifier = Modifier
                .size(40.dp)
                .elovaireActionBump(
                    interactionSource = exportInteractionSource,
                    label = "playlist_export_bump",
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = exportInteractionSource,
                    indication = null,
                    onClick = onExport,
                ),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_file_up),
                    contentDescription = exportContentDescription,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun PlaylistActionPill(
    text: String,
    accent: Boolean,
    @DrawableRes iconResId: Int? = null,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(ElovaireRadii.pill))
            .background(
                if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
            )
            .elovaireActionBump(
                interactionSource = interactionSource,
                label = "playlistActionPillScale",
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(ElovaireSpacing.actionPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconResId != null) {
            Icon(
                painter = painterResource(iconResId),
                contentDescription = null,
                tint = if (accent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (accent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun playlistExportFileName(name: String): String {
    val safeName = name.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_')
    return "${safeName.ifBlank { "playlist" }}.elv"
}

private fun Context.showPlaylistFailure(language: AppLanguage) {
    Toast.makeText(this, playlistUserDataOperationFailure(language), Toast.LENGTH_SHORT).show()
}

private suspend fun <T> playlistDocumentOperation(block: () -> T): T? = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }
}

internal suspend fun writePlaylistFile(context: Context, uri: Uri, playlists: List<Playlist>): Boolean =
    playlistDocumentOperation {
        val payload = serializePlaylists(playlists)
        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
            it.write(payload)
            true
        }
    } == true

internal suspend fun readPlaylistFile(context: Context, uri: Uri): List<Playlist> =
    playlistDocumentOperation {
        val content = context.contentResolver.openInputStream(uri)?.use { input ->
            input.readUtf8Bounded(MAX_PLAYLIST_IMPORT_BYTES)
        }
        deserializePlaylists(content)
    }.orEmpty()

private fun InputStream.readUtf8Bounded(maxBytes: Int): String? {
    val output = ByteArrayOutputStream(minOf(maxBytes, 8_192))
    val buffer = ByteArray(8_192)
    while (true) {
        val count = readWithProgress(buffer)
        if (count < 0) return output.toByteArray().toString(Charsets.UTF_8)
        if (output.size() > maxBytes - count) return null
        output.write(buffer, 0, count)
    }
}

private const val MAX_PLAYLIST_IMPORT_BYTES = 16 * 1024 * 1024
