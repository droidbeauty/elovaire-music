package elovaire.music.droidbeauty.app.ui.screens
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import elovaire.music.droidbeauty.app.ui.interaction.mediaContextClick
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.sumDurationMs
import elovaire.music.droidbeauty.app.ui.components.SmallArtworkPlaceholderIconSize
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.localizedArtistName
import elovaire.music.droidbeauty.app.ui.i18n.localizedAlbumTitle
import elovaire.music.droidbeauty.app.ui.i18n.playlistAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.shuffleAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.MiscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.formatCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.miscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedVisibility
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.elovaireListReveal
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionRevealRegistry
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.RoseAccent
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

@Composable
internal fun PlaylistDetailScreen(
    playlist: Playlist?,
    paired: Boolean = false,
    onEditing: (Boolean) -> Unit = {},
    lookupComplete: Boolean = true,
    lookupFailed: Boolean = false,
    libraryAuthoritative: Boolean = true,
    librarySongs: List<Song>,
    songsById: Map<Long, Song>,
    favoriteSongIds: Set<Long>,
    currentSongId: Long?,
    isCurrentSongPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlayPlaylist: (List<Song>, String) -> Unit,
    onShufflePlaylist: (List<Song>, String) -> Unit,
    onSongSelected: (Song, List<Song>, Int) -> Unit,
    onUpdateSongOrder: (List<Long>) -> PlaylistMutationRequest,
    onRenamePlaylist: (Long, String) -> PlaylistMutationRequest,
    onToggleFavorite: (Long) -> Unit,
) {
    val revealRegistry = rememberMotionRevealRegistry()
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val detailState = remember(playlist, songsById) {
        buildPlaylistDetailState(playlist, songsById)
    }
    val detailStateHolder = rememberSaveableStateHolder()
    if (detailState.playlist == null) {
        androidx.compose.runtime.SideEffect { onEditing(false) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            DetailListTopBar(
                title = commonUiCopy(LocalAppLanguage.current).playlists,
                showBack = !paired,
                subtitle = null,
                onBack = onBack,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 20.dp,
                        top = detailTopBarOccupiedHeight() + ElovaireSpacing.detailListTopGap,
                        end = 20.dp,
                        bottom = bottomPadding,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!lookupComplete && !lookupFailed) {
                    androidx.compose.material3.CircularProgressIndicator()
                } else Text(
                    text = if (lookupFailed) elovaire.music.droidbeauty.app.ui.i18n.playlistUserDataStoreFailure(LocalAppLanguage.current)
                    else rootUiCopy(LocalAppLanguage.current).playlistNotFound,
                    style = MaterialTheme.typography.bodyLarge,
                    color = readableSecondaryTextColor(),
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val playlistState = detailState.playlist
    detailStateHolder.SaveableStateProvider(playlistState.id) {
    val defaultSongMenuActions = LocalSongMenuActions.current
    var editMode by rememberSaveable(playlistState.id) { mutableStateOf(false) }
    var showAddSongsPicker by rememberSaveable(playlistState.id) { mutableStateOf(false) }
    val draftSaver = remember(playlistState.id) {
        listSaver<PlaylistEditDraft, Any>(
            save = { draft -> listOf(draft.playlistId, draft.originalSongIds, draft.songIds, draft.markedForRemoval.toList()) },
            restore = restore@{ values ->
                val playlistId = values.getOrNull(0) as? Long ?: return@restore null
                fun songIds(index: Int): List<Long>? {
                    val savedIds = values.getOrNull(index) as? List<*> ?: return null
                    return savedIds.filterIsInstance<Long>().takeIf { it.size == savedIds.size }
                }
                val originalSongIds = songIds(1) ?: return@restore null
                val songIds = songIds(2) ?: return@restore null
                val markedForRemoval = (values.getOrNull(3) as? List<*>)?.filterIsInstance<Int>() ?: return@restore null
                PlaylistEditDraft(
                    playlistId = playlistId,
                    originalSongIds = originalSongIds,
                    songIds = songIds,
                    markedForRemoval = markedForRemoval.toSet(),
                )
            },
        )
    }
    var editDraft by rememberSaveable(playlistState.id, stateSaver = draftSaver) {
        mutableStateOf(PlaylistEditDraft.fromPersisted(playlistState))
    }
    var activelyDraggedSongId by remember(playlistState.id) { mutableStateOf<String?>(null) }
    var showEditModeMenu by rememberSaveable(playlistState.id) { mutableStateOf(false) }
    var showRenameDialog by rememberSaveable(playlistState.id) { mutableStateOf(false) }
    val saveViewModel: PlaylistSaveViewModel = viewModel(key = "playlist-save-${playlistState.id}")
    val saveState = saveViewModel.state
    val isSaving = saveState != PlaylistSaveState.Idle
    androidx.compose.runtime.SideEffect { onEditing(editMode || showAddSongsPicker || isSaving) }
    var autoScrollJob by remember { mutableStateOf<Job?>(null) }
    val language = LocalAppLanguage.current
    val rootCopy = rootUiCopy(language)
    val scope = rememberCoroutineScope()
    LaunchedEffect(saveState) {
        val finished = saveState as? PlaylistSaveState.Finished ?: return@LaunchedEffect
        if (finished.result is PlaylistMutationResult.Success) {
            editDraft = editDraft.copy(
                originalSongIds = finished.songIds,
                songIds = finished.songIds,
                markedForRemoval = emptySet(),
            )
            activelyDraggedSongId = null
            editMode = false
            showEditModeMenu = false
        }
        saveViewModel.consumeResult()
    }
    LaunchedEffect(playlistState.id, editMode) {
        if (!editMode) {
            editDraft = PlaylistEditDraft.fromPersisted(playlistState)
            activelyDraggedSongId = null
        }
    }
    val displayedSongIds = if (editMode) editDraft.songIds else playlistState.songIds
    val playlistSongMenuActions = remember(defaultSongMenuActions) {
        defaultSongMenuActions.copy(deletePhrase = UiPhrase.RemoveFromList)
    }
    val playlistRows = remember(displayedSongIds, songsById) {
        val occurrences = mutableMapOf<Long, Int>()
        displayedSongIds.mapIndexedNotNull { index, id ->
            val occurrence = occurrences.getOrDefault(id, 0)
            occurrences[id] = occurrence + 1
            songsById[id]?.let { Triple(index, "$id:$occurrence", it) }
        }
    }
    val playlistSongs = remember(playlistRows) { playlistRows.map { it.third } }
    val playlistDurationMs = remember(playlistSongs) { playlistSongs.sumDurationMs() }
    val detailTopPadding = detailTopBarOccupiedHeight()
    val editMenuTopInset by animateDpAsState(
        targetValue = if (editMode && showEditModeMenu) 50.dp else 0.dp,
        animationSpec = motionSpecs.contentSize(),
        label = "playlist_edit_menu_top_inset",
    )
    val topBarActions = remember(
        editMode,
        editDraft,
        isSaving,
        playlistState.isSystem,
        rootCopy,
        onUpdateSongOrder,
    ) {
        buildList {
            if (editMode && !playlistState.isSystem) {
                add(
                    TopBarActionSpec(
                        iconResId = R.drawable.ic_lucide_plus,
                        contentDescription = rootCopy.addSongsTitle,
                        onClick = { showAddSongsPicker = true },
                    ),
                )
            }
            if (!playlistState.isSystem) {
                add(
                    TopBarActionSpec(
                        iconResId = if (editMode) R.drawable.ic_lucide_check else R.drawable.ic_lucide_square_pen,
                        contentDescription = if (editMode) rootCopy.savePlaylistChanges else rootCopy.editPlaylist,
                        enabled = !isSaving,
                        onClick = {
                            if (editMode) {
                                if (isSaving) return@TopBarActionSpec
                                saveViewModel.save(editDraft.finalSongIds, onUpdateSongOrder)
                            } else {
                                editDraft = PlaylistEditDraft.fromPersisted(playlistState)
                                editMode = true
                                showEditModeMenu = true
                            }
                        },
                    ),
                )
            }
        }
    }
    BackHandler(enabled = showAddSongsPicker || editMode) {
        if (showAddSongsPicker) {
            showAddSongsPicker = false
        } else if (editMode) {
            editDraft = PlaylistEditDraft.fromPersisted(playlistState)
            activelyDraggedSongId = null
            editMode = false
            showEditModeMenu = false
        }
    }
    CompositionLocalProvider(LocalSongMenuActions provides playlistSongMenuActions) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val listState = rememberElovaireLazyListState(playlistState.id, "playlist_detail")
            val density = androidx.compose.ui.platform.LocalDensity.current
            val summaryScrollState = rememberScrollState()
            val hinges = LocalRootWindowHinges.current
            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            var contentBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
            val playlistHeader: @Composable () -> Unit = {
                    Column(modifier = Modifier.testTag("playlist_detail_summary"), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val artworkWidth = (maxWidth * 0.38f) - 30.dp
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlaylistArtworkPreview(
                                    songs = playlistSongs,
                                    title = playlistState.name,
                                    modifier = Modifier.width(artworkWidth),
                                    placeholderIconSize = 30.dp,
                                    cornerRadius = 8.dp,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = playlistState.name,
                                        style = MaterialTheme.typography.displayLarge.copy(
                                            fontSize = elovaireScaledSp(NOW_PLAYING_TITLE_TEXT_SIZE_SP),
                                            fontWeight = FontWeight.SemiBold,
                                            lineHeight = elovaireScaledSp(28f),
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildAnnotatedString {
                                            withStyle(
                                                SpanStyle(
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                            ) {
                                                append(formatCountLabel(playlistSongs.size, "track", language))
                                            }
                                            append("  •  ")
                                            withStyle(
                                                SpanStyle(
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                            ) {
                                                append(formatPlaylistDuration(playlistDurationMs, language))
                                            }
                                        },
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontSize = elovaireScaledSp(NOW_PLAYING_ARTIST_TEXT_SIZE_SP),
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AlbumHeaderPlayButton(
                                tint = Color.White,
                                backgroundColor = RoseAccent,
                                onClick = { onPlayPlaylist(playlistSongs, playlistState.name) },
                            )
                            AlbumHeaderActionButton(
                                iconResId = R.drawable.ic_lucide_shuffle,
                                contentDescription = shuffleAccessibilityCopy(language).playlist,
                                tint = Color.White,
                                backgroundColor = RoseAccent,
                                iconSize = 18.dp,
                                onClick = { onShufflePlaylist(playlistSongs, playlistState.name) },
                            )
                            if (!editMode) OfflineCollectionControl("playlist", playlistState.id, playlistState.name,
                                playlistSongs, membershipComplete = libraryAuthoritative && lookupComplete &&
                                    !lookupFailed && detailState.missingSongIds.isEmpty())
                        }
                    }
            }
            BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { contentBounds = it.boundsInWindow() }) {
                val paneLayout = detailPaneLayout(maxWidth, maxHeight, contentBounds, hinges?.book,
                    hinges?.bookSeparating == true, rtl, density)
                val playlistContent: @Composable (Boolean) -> Unit = { includeHeader ->
            LazyColumn(
                state = listState,
                overscrollEffect = null,
                userScrollEnabled = true,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("playlist_detail_songs")
                    .navigationBarsPadding()
                    .ensureSingleItemRubberBand(listState),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    top = detailTopPadding + ElovaireSpacing.albumHeaderTopGap + editMenuTopInset,
                    end = 20.dp,
                    bottom = bottomPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (includeHeader) item(key = "playlist_header") { playlistHeader() }
                if (includeHeader && playlistSongs.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.size(18.dp))
                    }
                }

                if (playlistSongs.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 34.dp, bottom = 34.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = miscPhrase(LocalAppLanguage.current, MiscPhrase.NoSongsYet),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = miscPhrase(LocalAppLanguage.current, MiscPhrase.AddSongsViaEdit),
                                style = MaterialTheme.typography.bodyLarge,
                                color = readableSecondaryTextColor(),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = playlistRows,
                        key = { _, row -> row.second },
                        contentType = { _, _ -> "playlist_song_row" },
                    ) { index, row ->
                        val (sourceIndex, rowKey, song) = row
                        val rowMenuActions = remember(playlistSongMenuActions, playlistState.songIds, sourceIndex, onUpdateSongOrder) {
                            playlistSongMenuActions.copy(onDeleteFromLibrary = { selected ->
                                scope.launch {
                                    if (playlistState.songIds.getOrNull(sourceIndex) == selected.id) {
                                        onUpdateSongOrder(playlistState.songIds.toMutableList().apply { removeAt(sourceIndex) }).await()
                                    }
                                }
                            })
                        }
                        GroupedListRowContainer(
                            index = index,
                            lastIndex = playlistSongs.lastIndex,
                            modifier = Modifier
                                .animateItem(
                                    placementSpec = motionSpecs.listPlacement(),
                                )
                                .elovaireListReveal(
                                    itemKey = "${song.id}_$index",
                                    index = index,
                                    registry = revealRegistry,
                                    enabled = !editMode,
                                ),
                        ) {
                            CompositionLocalProvider(LocalSongMenuActions provides rowMenuActions) {
                                PlaylistSongRow(
                                    song = song,
                                    isFavorite = song.id in favoriteSongIds,
                                    isCurrentSong = song.id == currentSongId,
                                    isPlaybackActive = isCurrentSongPlaying,
                                    editMode = editMode,
                                    onClick = {
                                        if (!editMode) {
                                            onSongSelected(song, playlistSongs, index)
                                        }
                                    },
                                    markedForRemoval = sourceIndex in editDraft.markedForRemoval,
                                    onLongPress = {
                                        if (!playlistState.isSystem && playlistSongs.isNotEmpty() && !editMode) {
                                            editDraft = PlaylistEditDraft.fromPersisted(playlistState)
                                            editMode = true
                                            showEditModeMenu = true
                                        }
                                    },
                                    onToggleMarkedForRemoval = {
                                        editDraft = editDraft.toggleRemoval(sourceIndex)
                                    },
                                    isDragged = activelyDraggedSongId == rowKey,
                                    onDragActiveChanged = { isActive ->
                                        if (!isActive) {
                                            autoScrollJob?.cancel()
                                            autoScrollJob = null
                                        }
                                        activelyDraggedSongId = when {
                                            isActive -> rowKey
                                            activelyDraggedSongId == rowKey -> null
                                            else -> activelyDraggedSongId
                                        }
                                    },
                                    onToggleFavorite = { onToggleFavorite(song.id) },
                                    onMoveBy = { delta ->
                                        if (editMode && delta != 0) {
                                            editDraft = editDraft.move(sourceIndex, delta)
                                        }
                                    },
                                    onReorderDrag = { dragAmount ->
                                        if (editMode && editDraft.songIds.size > 1) {
                                            val layoutInfo = listState.layoutInfo
                                            val draggedItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == rowKey }
                                            if (draggedItem != null) {
                                                val edgeThresholdPx = with(density) { 84.dp.toPx() }
                                                val canScrollUp =
                                                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
                                                val canScrollDown =
                                                    layoutInfo.visibleItemsInfo.lastOrNull()?.index != layoutInfo.totalItemsCount - 1
                                                val nearTop = draggedItem.offset <= layoutInfo.viewportStartOffset + edgeThresholdPx
                                                val nearBottom = draggedItem.offset + draggedItem.size >=
                                                    layoutInfo.viewportEndOffset - edgeThresholdPx
                                                when {
                                                    dragAmount < 0f && nearTop && canScrollUp -> {
                                                        autoScrollJob?.cancel()
                                                        autoScrollJob = scope.launch {
                                                            listState.scrollBy((dragAmount * 0.72f).coerceAtLeast(-22f))
                                                        }
                                                    }
                                                    dragAmount > 0f && nearBottom && canScrollDown -> {
                                                        autoScrollJob?.cancel()
                                                        autoScrollJob = scope.launch {
                                                            listState.scrollBy((dragAmount * 0.72f).coerceAtMost(22f))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    showOverflowMenu = !editMode,
                                    showDivider = index != playlistSongs.lastIndex,
                                )
                            }
                        }
                    }
                }
            }
                }
                if (paneLayout != null) {
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.width(paneLayout.summaryWidth).fillMaxHeight()
                                .verticalScroll(summaryScrollState)
                                .padding(start = 20.dp, end = 20.dp,
                                    top = detailTopPadding + ElovaireSpacing.albumHeaderTopGap + editMenuTopInset,
                                    bottom = bottomPadding),
                        ) { playlistHeader() }
                        Spacer(Modifier.width(paneLayout.gap))
                        Box(Modifier.weight(1f).fillMaxHeight()) { playlistContent(false) }
                    }
                } else {
                    playlistContent(true)
                }
            }

            DetailListTopBar(
                title = playlistState.name,
                showBack = !paired || editMode || showAddSongsPicker,
                subtitle = localizedCountLabel(playlistSongs.size, "song", LocalAppLanguage.current),
                onBack = {
                    if (showAddSongsPicker) {
                        showAddSongsPicker = false
                    } else if (editMode) {
                        editDraft = PlaylistEditDraft.fromPersisted(playlistState)
                        activelyDraggedSongId = null
                        editMode = false
                        showEditModeMenu = false
                    } else {
                        onBack()
                    }
                },
                actions = topBarActions,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            AnimatedVisibility(
                visible = editMode && showEditModeMenu && !playlistState.isSystem,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .zIndex(3f),
                enter = motionTransitions.verticalRevealEnter(),
                exit = motionTransitions.verticalRevealExit(),
            ) {
                TopBarDualActionMenu(
                    topBarHeight = detailTopPadding,
                    leadingAction = TopBarMenuAction(
                        iconResId = R.drawable.ic_lucide_square_pen,
                        label = uiPhrase(LocalAppLanguage.current, UiPhrase.Rename),
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = { showRenameDialog = true },
                    ),
                    trailingAction = TopBarMenuAction(
                        iconResId = R.drawable.ic_lucide_trash_2,
                        label = uiPhrase(LocalAppLanguage.current, UiPhrase.RemoveFromList),
                        tint = MaterialTheme.colorScheme.error,
                        enabled = editDraft.markedForRemoval.isNotEmpty(),
                        onClick = {
                            if (editDraft.markedForRemoval.isNotEmpty()) {
                                editDraft = editDraft.removeMarked()
                                activelyDraggedSongId = null
                            }
                        },
                    ),
                )
            }
        }
    }

    if (showAddSongsPicker && !playlistState.isSystem) {
        AddSongsToPlaylistOverlay(
            availableSongs = librarySongs,
            existingSongIds = editDraft.songIds.toSet(),
            onDismiss = { showAddSongsPicker = false },
            onAddSongs = { selectedSongIds ->
                editDraft = editDraft.addSongs(selectedSongIds)
                showAddSongsPicker = false
            },
        )
    }
    PlaylistNameDialog(
        visible = showRenameDialog && !playlistState.isSystem,
        surfaceId = "playlists.rename_dialog",
        title = rootUiCopy(LocalAppLanguage.current).renamePlaylistTitle,
        confirmLabel = rootUiCopy(LocalAppLanguage.current).save,
        initialName = playlistState.name,
        onDismiss = { showRenameDialog = false },
        onConfirm = { name ->
            scope.launch {
                if (onRenamePlaylist(playlistState.id, name).await() is PlaylistMutationResult.Success) {
                    showRenameDialog = false
                }
            }
        },
    )
    }
}

@Composable
internal fun PlaylistSongRow(
    song: Song,
    isFavorite: Boolean,
    isCurrentSong: Boolean = false,
    isPlaybackActive: Boolean = false,
    editMode: Boolean = false,
    onClick: () -> Unit,
    markedForRemoval: Boolean = false,
    onLongPress: () -> Unit = {},
    onToggleMarkedForRemoval: () -> Unit = {},
    isDragged: Boolean = false,
    onDragActiveChanged: (Boolean) -> Unit = {},
    onToggleFavorite: () -> Unit,
    onMoveBy: (Int) -> Unit = {},
    onReorderDrag: (Float) -> Unit = {},
    showOverflowMenu: Boolean = false,
    showDivider: Boolean,
) {
    val motionSpecs = rememberMotionSpecs()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val reorderStepPx = remember(density) { with(density) { 18.dp.toPx() } }
    var reorderDragAccumulator by remember(song.id, editMode) { mutableFloatStateOf(0f) }
    var handleDragActive by remember(song.id, editMode) { mutableStateOf(false) }
    val visualDragOffsetY = reorderDragAccumulator.coerceIn(-20f, 20f)
    val trailingWidth by animateDpAsState(
        targetValue = if (editMode) 36.dp else mediaRowTrailingWidth(
            compactWidth = if (showOverflowMenu) 96.dp else 64.dp,
            showOverflow = showOverflowMenu,
        ),
        animationSpec = motionSpecs.contentSize(),
        label = "playlist_row_trailing_width",
    )
    val handleTint by animateColorAsState(
        targetValue = if (handleDragActive) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.94f)
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
        },
        animationSpec = motionSpecs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.SoftOut,
        ),
        label = "playlist_reorder_handle_tint",
    )
    val handleScale by animateFloatAsState(
        targetValue = if (handleDragActive) 1.1f else 1f,
        animationSpec = motionSpecs.spring(dampingRatio = 0.82f, stiffness = 560f),
        label = "playlist_reorder_handle_scale",
    )
    val rowScale by animateFloatAsState(
        targetValue = if (isDragged) 1.018f else 1f,
        animationSpec = if (isDragged) {
            motionSpecs.spring(
                dampingRatio = 0.5f,
                stiffness = 210f,
            )
        } else {
            motionSpecs.spring(dampingRatio = 0.82f, stiffness = 560f)
        },
        label = "playlist_drag_row_scale",
    )
    val rowTranslationY by animateFloatAsState(
        targetValue = if (isDragged) visualDragOffsetY else 0f,
        animationSpec = motionSpecs.spring(
            dampingRatio = 0.42f,
            stiffness = 250f,
        ),
        label = "playlist_drag_row_translation",
    )
    val dragHighlight by animateColorAsState(
        targetValue = if (handleDragActive) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            Color.Transparent
        },
        animationSpec = motionSpecs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.SoftOut,
        ),
        label = "playlist_reorder_drag_highlight",
    )
    val menu = remember(song.id, editMode, showOverflowMenu) { mutableStateOf(false) }
    val rowInteractionModifier = if (editMode) {
        Modifier
    } else {
        Modifier.mediaContextClick {
            if (showOverflowMenu) menu.value = true else onLongPress()
        }.elovaireCombinedClickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            onClick = onClick,
            onLongClick = onLongPress,
        )
    }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ElovaireRadii.tile))
                .background(dragHighlight)
                .graphicsLayer {
                    scaleX = rowScale
                    scaleY = rowScale
                    translationY = rowTranslationY
                }
                .then(rowInteractionModifier)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ElovaireAnimatedVisibility(
                visible = editMode,
                enter = fadeIn(animationSpec = motionSpecs.fadeIn()) +
                    slideInHorizontally(
                        initialOffsetX = { -it / 2 },
                        animationSpec = motionSpecs.tween(
                            durationMillis = MotionDuration.ScreenSlide,
                            easing = MotionEasing.SoftOut,
                        ),
                    ),
                exit = fadeOut(animationSpec = motionSpecs.fadeOut()) +
                    slideOutHorizontally(
                        targetOffsetX = { -it / 3 },
                        animationSpec = motionSpecs.tween(
                            durationMillis = MotionDuration.Micro,
                            easing = MotionEasing.SoftOut,
                        ),
                    ),
                label = "playlist_song_reorder_handle",
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer {
                            scaleX = handleScale
                            scaleY = handleScale
                        }
                        .pointerInput(song.id, editMode) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    reorderDragAccumulator = 0f
                                    handleDragActive = true
                                    onDragActiveChanged(true)
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    reorderDragAccumulator += dragAmount
                                    onReorderDrag(dragAmount)
                                    while (reorderDragAccumulator <= -reorderStepPx) {
                                        onMoveBy(-1)
                                        reorderDragAccumulator += reorderStepPx
                                    }
                                    while (reorderDragAccumulator >= reorderStepPx) {
                                        onMoveBy(1)
                                        reorderDragAccumulator -= reorderStepPx
                                    }
                                },
                                onDragEnd = {
                                    reorderDragAccumulator = 0f
                                    handleDragActive = false
                                    onDragActiveChanged(false)
                                },
                                onDragCancel = {
                                    reorderDragAccumulator = 0f
                                    handleDragActive = false
                                    onDragActiveChanged(false)
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_chevrons_up_down),
                        contentDescription = playlistAccessibilityCopy(LocalAppLanguage.current).reorderSong,
                        tint = handleTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                ArtworkImage(
                    uri = song.artUri,
                    title = localizedAlbumTitle(song.album, LocalAppLanguage.current),
                    modifier = Modifier.matchParentSize(),
                    cornerRadius = ElovaireRadii.artworkSmall,
                    placeholderIconSize = SmallArtworkPlaceholderIconSize,
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = isCurrentSong && isPlaybackActive,
                    enter = fadeIn(animationSpec = motionSpecs.tween(60)),
                    exit = fadeOut(animationSpec = motionSpecs.tween(60)),
                ) {
                    PlaybackActiveArtworkOverlay(
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExplicitTitleText(
                        title = song.title,
                        isExplicit = song.isExplicit,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = localizedArtistName(song.artist, LocalAppLanguage.current),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.width(trailingWidth),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ElovaireAnimatedVisibility(
                    visible = !editMode,
                    enter = fadeIn(animationSpec = motionSpecs.fadeIn()),
                    exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
                    label = "playlist_song_metadata_visibility",
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatDuration(song.durationMs),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                            maxLines = 1,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(40.dp),
                        )
                        InlineFavoriteSongButton(
                            isFavorite = isFavorite,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onToggleFavorite,
                        )
                        if (showOverflowMenu) {
                            SongOverflowMenuButton(
                                menuOpen = menu,
                                song = song,
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                ElovaireAnimatedVisibility(
                    visible = editMode,
                    enter = fadeIn(animationSpec = motionSpecs.fadeIn()) +
                        scaleIn(
                            initialScale = 0.92f,
                            animationSpec = motionSpecs.tween(easing = MotionEasing.SoftOut),
                        ),
                    exit = fadeOut(animationSpec = motionSpecs.fadeOut()) +
                        scaleOut(
                            targetScale = 0.92f,
                            animationSpec = motionSpecs.fadeOut(),
                        ),
                    label = "playlist_song_remove_toggle",
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .elovaireClickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                onClick = onToggleMarkedForRemoval,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        SelectionIndicatorIcon(selected = markedForRemoval)
                    }
                }
            }
        }
        if (showDivider) {
            DividerLine()
        }
    }
}
