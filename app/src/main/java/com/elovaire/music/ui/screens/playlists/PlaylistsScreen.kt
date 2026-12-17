package elovaire.music.droidbeauty.app.ui.screens
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import elovaire.music.droidbeauty.app.ui.interaction.mediaContextClick
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import elovaire.music.droidbeauty.app.ui.motion.InlineActionMotionHost
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistResult
import kotlinx.coroutines.launch
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.MiscPhrase
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.builtInSmartPlaylistTitle
import elovaire.music.droidbeauty.app.ui.i18n.miscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.playlistMainCopy
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistSortLabel
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions

@Composable
internal fun PlaylistsScreen(
    playlists: List<Playlist>,
    playlistsReady: Boolean = true,
    playlistsFailed: Boolean = false,
    smartPlaylists: List<SmartPlaylistResult>,
    smartLoading: Boolean = false,
    songsById: Map<Long, Song>,
    topPadding: Dp,
    bottomPadding: Dp,
    scrollToTopRequestVersion: Long,
    onRenamePlaylist: (Long, String) -> PlaylistMutationRequest,
    onDeletePlaylists: (Set<Long>) -> PlaylistMutationRequest,
    onOpenPlaylist: (Playlist, ExpandOrigin) -> Unit,
    onOpenSmartPlaylist: (SmartPlaylistResult, ExpandOrigin) -> Unit,
) {
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val playlistGridCells = playlistGridColumns(LocalRootWindowSizeClass.current.width)
    val scope = rememberCoroutineScope()
    var playlistBeingRenamedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val playlistBeingRenamed = playlists.findUserPlaylist(playlistBeingRenamedId)
    var selectedPlaylistIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    val playlistRows = remember(playlists, songsById) {
        buildPlaylistRowModels(
            playlists = playlists,
            songsById = songsById,
        )
    }
    val gridState = rememberElovaireLazyGridState("playlists_screen")
    val editMode = playlistsReady && selectedPlaylistIds.isNotEmpty()
    val selectionTopInset by animateDpAsState(
        targetValue = if (editMode) 50.dp else 0.dp,
        animationSpec = motionSpecs.contentSize(),
        label = "playlist_selection_top_inset",
    )
    BackHandler(enabled = editMode) {
        selectedPlaylistIds = emptySet()
    }
    LaunchedEffect(playlists, playlistsReady) {
        if (!playlistsReady) return@LaunchedEffect
        val existingUserIds = playlists.asSequence()
            .filterNot(Playlist::isSystem)
            .mapTo(mutableSetOf(), Playlist::id)
        val retainedSelection = selectedPlaylistIds.filterTo(linkedSetOf()) { it in existingUserIds }
        if (retainedSelection != selectedPlaylistIds) {
            selectedPlaylistIds = retainedSelection
        }
        if (playlistBeingRenamedId?.let { it !in existingUserIds } == true) {
            playlistBeingRenamedId = null
        }
    }
    LaunchedEffect(scrollToTopRequestVersion) {
        if (scrollToTopRequestVersion > 0L) {
            gridState.animateScrollToItem(0)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomPadding),
    ) {
        if (playlistRows.isEmpty() && smartPlaylists.isEmpty() && !smartLoading) {
            PlaylistEmptyContent(playlistsFailed, playlistsReady)
        } else {
            LazyVerticalGrid(
                state = gridState,
                overscrollEffect = null,
                columns = playlistGridCells,
                modifier = Modifier
                    .fillMaxSize()
                    .ensureSingleItemRubberBand(gridState),
                contentPadding = PaddingValues(
                    start = ElovaireSpacing.screenHorizontalPadding,
                    top = topPadding + selectionTopInset,
                    end = ElovaireSpacing.screenHorizontalPadding,
                    bottom = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
            ) {
                items(
                    items = playlistRows,
                    key = { it.playlist.id },
                    contentType = { "playlist_tile" },
                ) { row ->
                    PlaylistGridTile(
                        playlist = row.playlist,
                        previewSongs = row.previewSongs,
                        selected = row.playlist.id in selectedPlaylistIds,
                        selectionMode = editMode,
                        onClick = { origin ->
                            if (editMode && !row.playlist.isSystem) {
                                selectedPlaylistIds = selectedPlaylistIds.togglePlaylistSelection(row.playlist.id)
                            } else {
                                onOpenPlaylist(row.playlist, origin)
                            }
                        },
                        onLongPress = {
                            if (!row.playlist.isSystem) {
                                selectedPlaylistIds = selectedPlaylistIds.togglePlaylistSelection(row.playlist.id)
                            }
                        },
                    )
                }
                if (smartPlaylists.isNotEmpty()) {
                    if (playlistRows.isNotEmpty()) {
                        item(
                            key = "smart_mix_separator",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "playlist_section_separator",
                        ) {
                            SmartMixSeparator()
                        }
                    }
                    item(
                        key = "smart_mix_header",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "playlist_section_header",
                    ) {
                        PlaylistSectionHeader(playlistMainCopy(LocalAppLanguage.current).smartMixes)
                    }
                    item(
                        key = "smart_mix_rows",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "smart_mix_rows",
                    ) {
                        Column(Modifier.fillMaxWidth().groupedSurface()) {
                            smartPlaylists.forEachIndexed { index, row ->
                                if (index != 0) DividerLine(Modifier.padding(horizontal = ElovaireSpacing.moduleInset))
                                SmartPlaylistListRow(
                                    result = row,
                                    onClick = { origin -> onOpenSmartPlaylist(row, origin) },
                                )
                            }
                        }
                    }
                }
            }
            FastScrollbar(
                state = gridState,
                topInset = topPadding + selectionTopInset + 12.dp,
                bottomInset = 16.dp,
            )
        }

        AnimatedVisibility(
            visible = editMode,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .zIndex(3f),
            enter = motionTransitions.verticalRevealEnter(),
            exit = motionTransitions.verticalRevealExit(),
        ) {
            TopBarDualActionMenu(
                topBarHeight = topPadding,
                leadingAction = TopBarMenuAction(
                    iconResId = R.drawable.ic_lucide_square_pen,
                    label = uiPhrase(LocalAppLanguage.current, UiPhrase.Rename),
                    tint = if (selectedPlaylistIds.size == 1) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
                    },
                    enabled = selectedPlaylistIds.size == 1,
                    onClick = {
                        if (selectedPlaylistIds.size == 1) {
                            playlistBeingRenamedId = selectedPlaylistIds.firstOrNull()
                        }
                    },
                ),
                trailingAction = TopBarMenuAction(
                    iconResId = R.drawable.ic_lucide_trash_2,
                    label = uiPhrase(LocalAppLanguage.current, UiPhrase.RemoveFromList),
                    tint = MaterialTheme.colorScheme.error,
                    onClick = {
                        val ids = selectedPlaylistIds
                        scope.launch {
                            if (onDeletePlaylists(ids).await() is PlaylistMutationResult.Success) {
                                selectedPlaylistIds = emptySet()
                            }
                        }
                    },
                ),
            )
        }

        val playlistToRename = playlistBeingRenamed
        val copy = rootUiCopy(LocalAppLanguage.current)
        if (playlistBeingRenamedId == null || playlistToRename != null) PlaylistNameDialog(
            visible = playlistToRename != null,
            surfaceId = "playlists.rename_dialog",
            title = copy.renamePlaylistTitle,
            confirmLabel = copy.save,
            initialName = playlistToRename?.name.orEmpty(),
            onDismiss = { playlistBeingRenamedId = null },
            onConfirm = { name ->
                playlistToRename?.let { playlist ->
                    scope.launch {
                        if (onRenamePlaylist(playlist.id, name).await() is PlaylistMutationResult.Success) {
                            playlistBeingRenamedId = null
                            selectedPlaylistIds = emptySet()
                        }
                    }
                }
            },
        )
    }
}

private fun playlistGridColumns(width: RootWindowWidthClass): GridCells =
    if (width == RootWindowWidthClass.Compact) GridCells.Fixed(2) else GridCells.Adaptive(170.dp)

@Composable
private fun BoxScope.PlaylistEmptyContent(playlistsFailed: Boolean, playlistsReady: Boolean) {
    when {
        playlistsFailed -> Text(
            text = elovaire.music.droidbeauty.app.ui.i18n.playlistUserDataStoreFailure(LocalAppLanguage.current),
            style = MaterialTheme.typography.bodyLarge,
            color = readableSecondaryTextColor(),
            modifier = Modifier.align(Alignment.Center).padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
        )
        !playlistsReady -> androidx.compose.material3.CircularProgressIndicator(Modifier.align(Alignment.Center))
        else -> EmptyPlaylistState(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
        )
    }
}

@Composable
private fun SmartMixSeparator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
    )
}

@Composable
private fun PlaylistSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
    )
}

@Composable
private fun SmartPlaylistListRow(
    result: SmartPlaylistResult,
    onClick: (ExpandOrigin) -> Unit,
) {
    val language = LocalAppLanguage.current
    val title = result.playlist.builtInType?.let { builtInSmartPlaylistTitle(it, language) } ?: result.playlist.name
    val screenSizePx = screenContainerSizePx()
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val songs = result.songs
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .elovaireClickable {
                onClick(bounds.toExpandOrigin(screenSizePx.width.toFloat(), screenSizePx.height.toFloat()))
            }
            .padding(horizontal = ElovaireSpacing.moduleInset, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val playlistIcon = when (result.playlist.builtInType) {
            BuiltInSmartPlaylistType.RecentlyAdded -> R.drawable.ic_lucide_gallery_vertical_end
            BuiltInSmartPlaylistType.MostPlayed -> R.drawable.ic_lucide_audio_waveform
            BuiltInSmartPlaylistType.Favorites -> R.drawable.ic_lucide_star
            null -> R.drawable.ic_lucide_list_music
        }
        Icon(
            painter = painterResource(playlistIcon),
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (result.playlist.builtInType == null) {
                Text(
                    text = smartPlaylistSortLabel(language, result.playlist.sort.field),
                    style = MaterialTheme.typography.bodySmall,
                    color = readableSecondaryTextColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = localizedCountLabel(songs.size, "song", language),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = readableSecondaryTextColor(),
            modifier = Modifier.widthIn(max = 120.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PlaylistGridTile(
    playlist: Playlist,
    previewSongs: List<Song>,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: (ExpandOrigin) -> Unit,
    onLongPress: () -> Unit,
) {
    val screenSizePx = screenContainerSizePx()
    val screenWidthPx = screenSizePx.width.toFloat()
    val screenHeightPx = screenSizePx.height.toFloat()
    val language = LocalAppLanguage.current
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    Column(
        modifier = Modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .mediaContextClick(onOpen = onLongPress)
            .elovaireCombinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = { onClick(bounds.toExpandOrigin(screenWidthPx, screenHeightPx)) },
                onLongClick = onLongPress,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            PlaylistArtworkPreview(
                songs = previewSongs,
                title = playlist.name,
                cornerRadius = ElovaireRadii.artwork,
                modifier = Modifier.fillMaxWidth(),
            )
            if (selectionMode && !playlist.isSystem) {
                PlaylistSelectionIndicator(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizedCountLabel(playlist.songIds.size, "song", language),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun List<Playlist>.findUserPlaylist(id: Long?): Playlist? =
    if (id == null) null else firstOrNull { it.id == id && !it.isSystem }

private fun Set<Long>.togglePlaylistSelection(playlistId: Long): Set<Long> {
    return if (playlistId in this) this - playlistId else this + playlistId
}

@Composable
internal fun PlaylistSelectionIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = MaterialTheme.colorScheme.onSurface
    val motionSpecs = rememberMotionSpecs()
    val background by animateColorAsState(
        targetValue = if (selected) tint.copy(alpha = 0.3f) else Color.Transparent,
        animationSpec = motionSpecs.tween(MotionDuration.Standard),
        label = "playlist_selection_background",
    )
    val border by animateColorAsState(
        targetValue = tint.copy(alpha = if (selected) 0f else 0.64f),
        animationSpec = motionSpecs.tween(MotionDuration.Standard),
        label = "playlist_selection_border",
    )
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(background)
            .border(
                width = 1.dp,
                color = border,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        InlineActionMotionHost(visible = selected, surfaceId = "playlist_selection_check") {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_check),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
internal fun EmptyPlaylistState(
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    Column(
        modifier = modifier.fillMaxWidth(0.74f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = miscPhrase(language, MiscPhrase.NothingInHere),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = miscPhrase(language, MiscPhrase.TapPlusToCreatePlaylist),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
            color = readableSecondaryTextColor(),
        )
    }
}
