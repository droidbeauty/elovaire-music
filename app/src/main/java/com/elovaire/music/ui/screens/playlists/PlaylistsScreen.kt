package elovaire.music.droidbeauty.app.ui.screens
import elovaire.music.droidbeauty.app.ui.screens.common.SectionHeading
import androidx.compose.foundation.layout.widthIn
import elovaire.music.droidbeauty.app.ui.screens.common.MediaEmptyState
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.mediaTitle
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import elovaire.music.droidbeauty.app.ui.interaction.mediaContextClick
import elovaire.music.droidbeauty.app.ui.interaction.elovairePressScale
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import elovaire.music.droidbeauty.app.ui.motion.InlineActionMotionHost
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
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
    val layout = rememberPlaylistLayout()
    val compact = layout == AlbumLayoutMode.Compact
    val playlistGridCells = if (compact) GridCells.Fixed(1)
        else collectionGridCells(LocalRootWindowSizeClass.current.width, dense = layout == AlbumLayoutMode.DenseGrid)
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
    val gridState = rememberElovaireLazyGridState("playlists_screen", scrollRequestVersion = scrollToTopRequestVersion)
    val editMode = playlistsReady && selectedPlaylistIds.isNotEmpty()
    val selectionTopInset = animateDpAsState(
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
                    top = topPadding,
                    end = ElovaireSpacing.screenHorizontalPadding,
                    bottom = 16.dp,
                ).withAnimatedTop(selectionTopInset),
                verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else ElovaireSpacing.moduleInset),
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
                        compact = compact,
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
                    item(
                        key = "smart_mix_header",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "playlist_section_header",
                    ) {
                        SectionHeading(
                            title = playlistMainCopy(LocalAppLanguage.current).smartMixes,
                            iconResId = R.drawable.ic_lucide_list_music,
                            modifier = Modifier.padding(
                                top = if (playlistRows.isEmpty()) 4.dp else if (compact) 18.dp else ElovaireSpacing.itemGap,
                                bottom = if (compact) ElovaireSpacing.sectionHeaderGap else 0.dp,
                            ),
                        )
                    }
                    item(
                        key = "smart_mix_rows",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "smart_mix_rows",
                    ) {
                        Column(Modifier.fillMaxWidth().groupedSurface()) {
                            smartPlaylists.forEach { row ->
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
                topInset = topPadding + 12.dp,
                animatedTopInset = selectionTopInset,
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
private fun SmartPlaylistListRow(
    result: SmartPlaylistResult,
    onClick: (ExpandOrigin) -> Unit,
) {
    val language = LocalAppLanguage.current
    val title = result.playlist.builtInType?.let { builtInSmartPlaylistTitle(it, language) } ?: result.playlist.name
    val screenSizePx = screenContainerSizePx()
    val placement = remember { ExpandOriginPlacement() }
    val songs = result.songs
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(placement.modifier)
            .elovaireClickable {
                onClick(placement.bounds().toExpandOrigin(screenSizePx.width.toFloat(), screenSizePx.height.toFloat()))
            }
            .heightIn(min = 52.dp)
            .padding(horizontal = ElovaireSpacing.moduleInset, vertical = ElovaireSpacing.mediaRowInset),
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
                style = MaterialTheme.typography.mediaTitle,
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
            style = MaterialTheme.typography.bodySmall,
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
    compact: Boolean = false,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: (ExpandOrigin) -> Unit,
    onLongPress: () -> Unit,
) {
    val screenSizePx = screenContainerSizePx()
    val screenWidthPx = screenSizePx.width.toFloat()
    val screenHeightPx = screenSizePx.height.toFloat()
    val language = LocalAppLanguage.current
    val placement = remember { ExpandOriginPlacement() }

    val source = rememberElovaireInteractionSource()
    val interaction = Modifier
        .then(placement.modifier)
        .elovairePressScale(interactionSource = source, label = "playlist_press")
        .mediaContextClick(onOpen = onLongPress)
        .elovaireCombinedClickable(
            interactionSource = source,
            onClick = { onClick(placement.bounds().toExpandOrigin(screenWidthPx, screenHeightPx)) },
            onLongClick = onLongPress,
        )
        .semantics { if (selectionMode && !playlist.isSystem) this.selected = selected }
    @Composable
    fun Labels(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.mediaTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizedCountLabel(playlist.songIds.size, "song", language),
                style = MaterialTheme.typography.bodySmall,
                color = readableSecondaryTextColor(),
            )
        }
    }
    if (compact) {
        Row(
            interaction.fillMaxWidth().padding(vertical = ElovaireSpacing.mediaRowInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        ) {
            PlaylistArtworkPreview(previewSongs, playlist.name, Modifier.size(ElovaireSpacing.mediaRowArtwork))
            Labels(Modifier.weight(1f))
            if (selectionMode && !playlist.isSystem) PlaylistSelectionIndicator(selected)
        }
        return
    }
    Column(
        modifier = interaction,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            PlaylistArtworkPreview(
                songs = previewSongs,
                title = playlist.name,
                cornerRadius = ElovaireRadii.gridArtwork,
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
        Labels(Modifier.fillMaxWidth())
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
    val progress = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = motionSpecs.refinedEnter(MotionDuration.TabSelection),
        label = "playlist_selection",
    )
    Box(
        modifier = modifier.size(26.dp).drawBehind {
            val fraction = progress.value
            val stroke = 1.dp.toPx()
            drawCircle(tint, alpha = 0.3f * fraction)
            drawCircle(
                color = tint,
                radius = (size.minDimension - stroke).coerceAtLeast(0f) / 2f,
                alpha = 0.64f * (1f - fraction),
                style = Stroke(stroke),
            )
        },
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
    MediaEmptyState(
        icon = R.drawable.ic_lucide_list_music,
        title = miscPhrase(language, MiscPhrase.NothingInHere),
        message = miscPhrase(language, MiscPhrase.TapPlusToCreatePlaylist),
        modifier = modifier,
    )
}
