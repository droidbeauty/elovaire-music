package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import elovaire.music.droidbeauty.app.ui.motion.elovaireContentChangeMotion
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgress
import elovaire.music.droidbeauty.app.data.playback.resolveAudiobookProgress
import elovaire.music.droidbeauty.app.data.playback.audiobookPartPrefixDurations
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkBitmap
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.audiobookUnavailableCopy
import elovaire.music.droidbeauty.app.ui.i18n.viewModeAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.audiobookCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookPartsCount
import elovaire.music.droidbeauty.app.ui.i18n.audiobookDescriptionCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookFinishedLabel
import elovaire.music.droidbeauty.app.ui.i18n.audiobookSortCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedAudiobookAuthor
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedVisibility
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.screens.common.ModuleCard
import elovaire.music.droidbeauty.app.ui.screens.common.MutedSectionHeader
import elovaire.music.droidbeauty.app.ui.screens.common.SortOptionsPopup
import elovaire.music.droidbeauty.app.ui.screens.common.readableMutedIconColor
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
import elovaire.music.droidbeauty.app.ui.screens.tags.audiobookTagEditorCopy
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun AudiobookMiniGallery(
    books: List<Audiobook>,
    progressByBookKey: Map<String, AudiobookProgress> = emptyMap(),
    currentSongId: Long? = null,
    onOpenCollection: () -> Unit,
    onBookSelected: (Audiobook) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (books.isEmpty()) return
    val copy = audiobookCopy(LocalAppLanguage.current)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    ModuleCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            MutedSectionHeader(
                title = copy.title,
                iconResId = R.drawable.ic_lucide_book_audio,
                onClick = onOpenCollection,
            )
            LazyRow(
                state = listState,
                overscrollEffect = null,
                modifier = Modifier.ensureHorizontalRubberBand(listState),
                contentPadding = PaddingValues(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(
                    items = books,
                    key = Audiobook::stableKey,
                    contentType = { "audiobook_mini_card" },
                ) { book ->
                    AudiobookMiniCard(
                        book = book,
                        progress = progressByBookKey[book.stableKey],
                        isCurrentlyPlaying = currentSongId != null && book.parts.any { it.song.id == currentSongId },
                        onClick = { onBookSelected(book) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AudiobookMiniCard(
    book: Audiobook,
    progress: AudiobookProgress?,
    isCurrentlyPlaying: Boolean,
    onClick: () -> Unit,
) {
    val copy = audiobookCopy(LocalAppLanguage.current)
    val partPrefixDurations = remember(book) { audiobookPartPrefixDurations(book.parts) }
    val resolvedProgress = remember(book, progress) {
        resolveAudiobookProgress(
            book = book,
            savedProgress = progress,
            currentSongId = null,
            currentPositionMs = 0L,
            partPrefixDurations = partPrefixDurations,
        )
    }
    Column(
        modifier = Modifier
            .width(124.dp)
            .elovaireClickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ArtworkImage(
            uri = book.artUri,
            title = book.title,
            placeholderIconResId = R.drawable.ic_lucide_book_headphones,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f),
            cornerRadius = ElovaireRadii.artwork,
            requestedSizePx = 320,
            showArtworkGlow = true,
        )
        Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizedAudiobookAuthor(book.author, LocalAppLanguage.current),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = readableSecondaryTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (book.parts.size == 1) {
                    formatDuration(book.durationMs)
                } else {
                    "${audiobookPartsCount(book.parts.size, LocalAppLanguage.current)}  •  ${formatDuration(book.durationMs)}"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = readableSecondaryTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            isCurrentlyPlaying -> Text(copy.listening, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            resolvedProgress.completed -> Text(copy.completed, style = MaterialTheme.typography.labelSmall, color = readableSecondaryTextColor())
            resolvedProgress.progressFraction > 0f -> {
                LinearProgressIndicator(
                    progress = { resolvedProgress.progressFraction },
                    modifier = Modifier.fillMaxWidth(),
                    drawStopIndicator = {},
                )
                Text(copy.continueListening, style = MaterialTheme.typography.labelSmall, color = readableSecondaryTextColor())
            }
        }
    }
}

private data class AudiobookSortEntry(
    val book: Audiobook,
    val title: String,
    val author: String,
    val priority: Int,
)

internal fun sortAudiobooksForDisplay(
    books: List<Audiobook>,
    progressByBookKey: Map<String, AudiobookProgress>,
    sortMode: AudiobookSortMode,
): List<Audiobook> {
    if (books.size < 2) return books
    val entries = books.map { book ->
        AudiobookSortEntry(
            book = book,
            title = book.title.lowercase(Locale.ROOT),
            author = if (sortMode == AudiobookSortMode.Author || sortMode == AudiobookSortMode.Title) {
                book.author.lowercase(Locale.ROOT)
            } else "",
            priority = when (sortMode) {
                AudiobookSortMode.AlreadyListened -> if (progressByBookKey[book.stableKey]?.completed == true) 0 else 1
                AudiobookSortMode.NeverListened -> if ((progressByBookKey[book.stableKey]?.positionMs ?: 0L) == 0L) 0 else 1
                else -> 0
            },
        )
    }
    val comparator = when (sortMode) {
        AudiobookSortMode.Author -> compareBy<AudiobookSortEntry> { it.author }.thenBy { it.title }
        AudiobookSortMode.Title -> compareBy<AudiobookSortEntry> { it.title }.thenBy { it.author }
        AudiobookSortMode.AlreadyListened, AudiobookSortMode.NeverListened ->
            compareBy<AudiobookSortEntry> { it.priority }.thenBy { it.title }
    }
    return entries.sortedWith(comparator).map(AudiobookSortEntry::book)
}

@Composable
internal fun rememberSortedAudiobooksForDisplay(
    books: List<Audiobook>,
    progressByBookKey: Map<String, AudiobookProgress>,
    sortMode: AudiobookSortMode,
): List<Audiobook> {
    val sortProgress = remember(books, progressByBookKey, sortMode) {
        when (sortMode) {
            AudiobookSortMode.AlreadyListened -> books.map { progressByBookKey[it.stableKey]?.completed == true }
            AudiobookSortMode.NeverListened -> books.map { (progressByBookKey[it.stableKey]?.positionMs ?: 0L) == 0L }
            else -> null
        }
    }
    return remember(books, sortProgress, sortMode) {
        sortAudiobooksForDisplay(books, progressByBookKey, sortMode)
    }
}

@Composable
internal fun AudiobooksScreen(
    books: List<Audiobook>,
    progressByBookKey: Map<String, AudiobookProgress>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onBookSelected: (Audiobook) -> Unit,
    playlists: List<Playlist>,
    playlistSongsById: Map<Long, Song>,
    onAddSongsToPlaylist: (Long, List<Long>) -> PlaylistMutationRequest,
    onCreatePlaylist: PlaylistCreateAction,
    onDeleteSongsFromDevice: (List<Song>) -> Unit,
) {
    val copy = audiobookCopy(LocalAppLanguage.current)
    var layoutModeName by rememberSaveable { mutableStateOf(AlbumLayoutMode.Compact.name) }
    var sortModeName by rememberSaveable { mutableStateOf(AudiobookSortMode.Title.name) }
    var showSortOptions by rememberSaveable { mutableStateOf(false) }
    var selectedBookKeys by rememberSaveable { mutableStateOf(setOf<String>()) }
    var showPlaylistPicker by rememberSaveable { mutableStateOf(false) }
    val layoutMode = remember(layoutModeName) {
        AlbumLayoutMode.entries.firstOrNull { it.name == layoutModeName } ?: AlbumLayoutMode.Compact
    }
    val sortMode = remember(sortModeName) {
        AudiobookSortMode.entries.firstOrNull { it.name == sortModeName } ?: AudiobookSortMode.Title
    }
    val sortedBooks = rememberSortedAudiobooksForDisplay(books, progressByBookKey, sortMode)
    val selectionModeActive = selectedBookKeys.isNotEmpty()
    val (selectedBooks, selectedSongs) = remember(books, selectedBookKeys) {
        summarizeAudiobookSelection(books, selectedBookKeys)
    }
    val motionTransitions = rememberMotionTransitions()
    val selectionHazeState = rememberHazeState()
    val selectionTopInset by rememberAudiobookSelectionTopInset(selectionModeActive)
    val bookKeys = remember(books) { books.map(Audiobook::stableKey) }
    LaunchedEffect(bookKeys) {
        selectedBookKeys = pruneAudiobookSelection(selectedBookKeys, books)
        if (selectedBookKeys.isEmpty()) showPlaylistPicker = false
    }
    BackHandler(enabled = selectionModeActive) {
        selectedBookKeys = emptySet()
        showPlaylistPicker = false
    }
    fun onBookClick(book: Audiobook) {
        if (selectedBookKeys.isNotEmpty()) {
            selectedBookKeys = toggleAudiobookSelection(selectedBookKeys, book.stableKey)
        } else {
            onBookSelected(book)
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(selectionHazeState, zIndex = -1f)
                .background(MaterialTheme.colorScheme.background),
        ) {
            AudiobookCollectionContent(
                books = sortedBooks,
                progressByBookKey = progressByBookKey,
                layoutMode = layoutMode,
                bottomPadding = bottomPadding,
                selectionTopInset = selectionTopInset,
                selectionModeActive = selectionModeActive,
                selectedBookKeys = selectedBookKeys,
                onLayoutModeChanged = { layoutModeName = it.name },
                sortMode = sortMode,
                sortOptionsExpanded = showSortOptions,
                onSortOptionsToggle = { showSortOptions = !showSortOptions },
                onSortModeChanged = {
                    sortModeName = it.name
                    showSortOptions = false
                },
                onBookClick = ::onBookClick,
                onBookLongPress = { selectedBookKeys = selectedBookKeys + it.stableKey },
            )
        }
        DetailListTopBar(
            title = copy.allAudiobooks,
            subtitle = null,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        AudiobookSelectionOverlay(
            visible = selectionModeActive,
            motionTransitions = motionTransitions,
            hazeState = selectionHazeState,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .zIndex(3f),
            onAddToPlaylist = { showPlaylistPicker = true },
            onDelete = {
                if (selectedSongs.isNotEmpty()) onDeleteSongsFromDevice(selectedSongs)
                selectedBookKeys = emptySet()
            },
        )
    }
    PlaylistSelectionDialog(
        visible = showPlaylistPicker && selectionModeActive,
        title = uiPhrase(LocalAppLanguage.current, UiPhrase.AddToPlaylist),
        subtitle = selectedBooks.joinToString(" • ") { it.title },
        playlists = playlists.filterNot(Playlist::isSystem),
        playlistSongsById = playlistSongsById,
        onDismiss = { showPlaylistPicker = false },
        onPlaylistSelected = { playlistId ->
            val result = onAddSongsToPlaylist(playlistId, selectedSongs.map(Song::id)).await()
            if (result is PlaylistMutationResult.Success) {
                showPlaylistPicker = false
                selectedBookKeys = emptySet()
            }
            result
        },
        onCreatePlaylist = onCreatePlaylist,
    )
}

@Composable
private fun rememberAudiobookSelectionTopInset(active: Boolean): androidx.compose.runtime.State<Dp> {
    val motionSpecs = rememberMotionSpecs()
    return androidx.compose.animation.core.animateDpAsState(
        targetValue = if (active) 50.dp else 0.dp,
        animationSpec = motionSpecs.contentSize(),
        label = "audiobook_selection_top_inset",
    )
}

@Composable
internal fun AudiobookCollectionContent(
    books: List<Audiobook>,
    progressByBookKey: Map<String, AudiobookProgress>,
    layoutMode: AlbumLayoutMode,
    bottomPadding: Dp,
    selectionTopInset: Dp,
    selectionModeActive: Boolean,
    selectedBookKeys: Set<String>,
    onLayoutModeChanged: (AlbumLayoutMode) -> Unit,
    sortMode: AudiobookSortMode,
    sortOptionsExpanded: Boolean,
    onSortOptionsToggle: () -> Unit,
    onSortModeChanged: (AudiobookSortMode) -> Unit,
    onBookClick: (Audiobook) -> Unit,
    onBookLongPress: (Audiobook) -> Unit,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val gridState = rememberElovaireLazyGridState("audiobooks_screen_grid")
    val motionSpecs = rememberMotionSpecs()
    val widthClass = LocalRootWindowSizeClass.current.width
    val audiobookGridCells = if (widthClass == RootWindowWidthClass.Compact) GridCells.Fixed(2) else GridCells.Adaptive(170.dp)
    val denseAudiobookGridCells = if (widthClass == RootWindowWidthClass.Compact) GridCells.Fixed(3) else GridCells.Adaptive(130.dp)
    @Composable
    fun CollectionControls() {
        AudiobookCollectionControls(
            sortMode = sortMode,
            sortOptionsExpanded = sortOptionsExpanded,
            layoutMode = layoutMode,
            onSortOptionsToggle = onSortOptionsToggle,
            onSortModeChanged = onSortModeChanged,
            onLayoutModeChanged = onLayoutModeChanged,
        )
    }
    Box(modifier = Modifier.fillMaxSize().elovaireContentChangeMotion(layoutMode)) {
        when (layoutMode) {
        AlbumLayoutMode.Compact -> {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(listState),
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    start = 20.dp,
                    top = detailTopBarOccupiedHeight() + 8.dp + selectionTopInset,
                    end = 20.dp,
                    bottom = bottomPadding,
                ),
            ) {
                item(key = "audiobooks_view_switcher") {
                    CollectionControls()
                }
                itemsIndexed(
                    items = books,
                    key = { _, book -> book.stableKey },
                    contentType = { _, _ -> "audiobook_row" },
                ) { index, book ->
                    AudiobookCollectionRow(
                        book = book,
                        progress = progressByBookKey[book.stableKey],
                        selectionMode = selectionModeActive,
                        selected = book.stableKey in selectedBookKeys,
                        modifier = Modifier.animateItem(placementSpec = motionSpecs.listPlacement()),
                        onClick = { onBookClick(book) },
                        onLongPress = { onBookLongPress(book) },
                    )
                    if (index != books.lastIndex) DividerLine()
                }
            }
            FastScrollbar(
                state = listState,
                topInset = detailTopBarOccupiedHeight() + 16.dp + selectionTopInset,
                bottomInset = bottomPadding + 16.dp,
            )
        }

        AlbumLayoutMode.Grid, AlbumLayoutMode.DenseGrid -> {
            val dense = layoutMode == AlbumLayoutMode.DenseGrid
            LazyVerticalGrid(
                state = gridState,
                columns = if (dense) denseAudiobookGridCells else audiobookGridCells,
                modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(gridState),
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    start = if (dense) 16.dp else 20.dp,
                    top = detailTopBarOccupiedHeight() + 8.dp + selectionTopInset,
                    end = if (dense) 16.dp else 20.dp,
                    bottom = bottomPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (dense) 10.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (dense) 12.dp else 16.dp),
            ) {
                item(key = "audiobooks_view_switcher", span = { GridItemSpan(maxLineSpan) }) {
                    CollectionControls()
                }
                items(
                    items = books,
                    key = Audiobook::stableKey,
                    contentType = { if (dense) "audiobook_dense_grid_card" else "audiobook_grid_card" },
                ) { book ->
                    AudiobookGridCard(
                        book = book,
                        selectionMode = selectionModeActive,
                        selected = book.stableKey in selectedBookKeys,
                        modifier = Modifier.animateItem(placementSpec = motionSpecs.listPlacement()),
                        onClick = { onBookClick(book) },
                        onLongPress = { onBookLongPress(book) },
                    )
                }
            }
            FastScrollbar(
                state = gridState,
                topInset = detailTopBarOccupiedHeight() + 16.dp + selectionTopInset,
                bottomInset = bottomPadding + 16.dp,
            )
        }
        }
    }
}

@Composable
private fun AudiobookSelectionOverlay(
    visible: Boolean,
    motionTransitions: elovaire.music.droidbeauty.app.ui.motion.MotionTransitions,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier,
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit,
) {
    ElovaireAnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = motionTransitions.verticalRevealEnter(),
        exit = motionTransitions.verticalRevealExit(),
        label = "audiobook_selection_menu",
    ) {
        TopBarSelectionMenu(
            topBarHeight = detailTopBarOccupiedHeight(),
            hazeState = hazeState,
            onAddToPlaylist = onAddToPlaylist,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun AudiobooksViewSwitcher(
    layoutMode: AlbumLayoutMode,
    onLayoutModeChanged: (AlbumLayoutMode) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { viewModeAccessibilityCopy(language) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ToggleIconChip(
            iconResId = R.drawable.ic_lucide_list,
            selected = layoutMode == AlbumLayoutMode.Compact,
            contentDescription = copy.list,
            onClick = { onLayoutModeChanged(AlbumLayoutMode.Compact) },
        )
        ToggleIconChip(
            iconResId = R.drawable.ic_lucide_grid_2x2,
            selected = layoutMode == AlbumLayoutMode.Grid,
            contentDescription = copy.grid,
            onClick = { onLayoutModeChanged(AlbumLayoutMode.Grid) },
        )
        ToggleIconChip(
            iconResId = R.drawable.ic_lucide_grid_3x3,
            selected = layoutMode == AlbumLayoutMode.DenseGrid,
            contentDescription = copy.denseGrid,
            onClick = { onLayoutModeChanged(AlbumLayoutMode.DenseGrid) },
        )
    }
}

@Composable
private fun AudiobookCollectionControls(
    sortMode: AudiobookSortMode,
    sortOptionsExpanded: Boolean,
    layoutMode: AlbumLayoutMode,
    onSortOptionsToggle: () -> Unit,
    onSortModeChanged: (AudiobookSortMode) -> Unit,
    onLayoutModeChanged: (AlbumLayoutMode) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AudiobookSortControl(
            selected = sortMode,
            expanded = sortOptionsExpanded,
            onToggleExpanded = onSortOptionsToggle,
            onSelect = onSortModeChanged,
        )
        AudiobooksViewSwitcher(layoutMode, onLayoutModeChanged)
    }
}

@Composable
private fun AudiobookSortControl(
    selected: AudiobookSortMode,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelect: (AudiobookSortMode) -> Unit,
) {
    val language = LocalAppLanguage.current
    val motionSpecs = rememberMotionSpecs()
    val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motionSpecs.mediaRelease(),
        label = "audiobook_sort_chevron",
    )
    val interactionSource = rememberElovaireInteractionSource()
    Box {
        Surface(
            modifier = Modifier.elovaireActionBump(
                interactionSource = interactionSource,
                label = "audiobook_sort_bump",
            ),
            onClick = onToggleExpanded,
            interactionSource = interactionSource,
            shape = RoundedCornerShape(ElovaireRadii.pill),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_arrow_down_up),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = audiobookSortLabel(language, selected),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).rotate(chevronRotation),
                )
            }
        }
        SortOptionsPopup(
            expanded = expanded,
            onDismissRequest = { if (expanded) onToggleExpanded() },
        ) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                AudiobookSortMode.entries.forEachIndexed { index, mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .elovaireClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = { onSelect(mode) },
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = audiobookSortLabel(language, mode),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (mode == selected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        )
                        if (mode == selected) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_check),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (index != AudiobookSortMode.entries.lastIndex) DividerLine()
                }
            }
        }
    }
}

private fun audiobookSortLabel(language: elovaire.music.droidbeauty.app.domain.model.AppLanguage, mode: AudiobookSortMode): String {
    val copy = audiobookCopy(language)
    val sortCopy = audiobookSortCopy(language)
    return when (mode) {
        AudiobookSortMode.Author -> copy.author
        AudiobookSortMode.Title -> audiobookTagEditorCopy(language).bookTitle
        AudiobookSortMode.AlreadyListened -> sortCopy.alreadyListened
        AudiobookSortMode.NeverListened -> sortCopy.neverListened
    }
}

@Composable
internal fun AudiobookUnavailableScreen(
    bottomPadding: Dp,
    onBack: () -> Unit,
    isLoading: Boolean = false,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { audiobookUnavailableCopy(language) }
    Column(modifier = Modifier.fillMaxSize()) {
        DetailListTopBar(title = if (isLoading) audiobookCopy(language).title else copy.title, subtitle = null, onBack = onBack)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomPadding),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                androidx.compose.material3.CircularProgressIndicator()
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = copy.message,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = copy.retry,
                    style = MaterialTheme.typography.bodyMedium,
                    color = readableSecondaryTextColor(),
                )
            }
        }
    }
}

@Composable
private fun AudiobookCollectionRow(
    book: Audiobook,
    progress: AudiobookProgress?,
    selectionMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val artworkAspectRatio = audiobookArtworkAspectRatio(book)
    val resolvedProgress = remember(book, progress) {
        resolveAudiobookProgress(book, progress, currentSongId = null, currentPositionMs = 0L)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .elovaireCombinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
                onLongClick = onLongPress,
            )
            .padding(vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                uri = book.artUri,
                title = book.title,
                placeholderIconResId = R.drawable.ic_lucide_book_headphones,
                modifier = Modifier
                    .width(80.dp)
                    .aspectRatio(artworkAspectRatio),
                cornerRadius = ElovaireRadii.artworkSmall,
                requestedSizePx = 384,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localizedAudiobookAuthor(book.author, LocalAppLanguage.current),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = readableSecondaryTextColor(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${audiobookPartsCount(book.parts.size, LocalAppLanguage.current)}  •  ${formatDuration(book.durationMs)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = readableSecondaryTextColor(),
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (resolvedProgress.completed) {
                        Box(
                            modifier = Modifier.size(16.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_check),
                                contentDescription = audiobookFinishedLabel(LocalAppLanguage.current),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(10.dp),
                            )
                        }
                    } else {
                        CircularProgressIndicator(
                            progress = { resolvedProgress.progressFraction },
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                        )
                    }
                }
            }
            if (selectionMode) {
                SelectionIndicatorIcon(
                    selected = selected,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_lucide_chevron_left),
                contentDescription = null,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(180f),
            )
        }
    }
}

@Composable
private fun AudiobookGridCard(
    book: Audiobook,
    selectionMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .elovaireCombinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
                onLongClick = onLongPress,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(audiobookArtworkAspectRatio(book)),
        ) {
            ArtworkImage(
                uri = book.artUri,
                title = book.title,
                placeholderIconResId = R.drawable.ic_lucide_book_headphones,
                modifier = Modifier.matchParentSize(),
                cornerRadius = ElovaireRadii.artwork,
                requestedSizePx = 384,
            )
            if (selectionMode) {
                SelectionIndicatorIcon(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizedAudiobookAuthor(book.author, LocalAppLanguage.current),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = readableSecondaryTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal data class AudiobookDetailLayout(val wide: Boolean, val summaryWidth: Dp, val paneGap: Dp)

internal fun audiobookDetailLayout(
    contentBounds: androidx.compose.ui.geometry.Rect?,
    windowHinges: RootWindowHinges?,
    isRtl: Boolean,
    density: androidx.compose.ui.unit.Density,
    maxWidth: Dp,
    maxHeight: Dp,
): AudiobookDetailLayout {
    val bounds = contentBounds
    val hinge = windowHinges?.book?.takeIf { windowHinges.bookSeparating }
    val separatingHinge = hinge?.takeIf {
        bounds != null && it.top < bounds.bottom && it.bottom > bounds.top &&
            it.left > bounds.left && it.right < bounds.right
    }
    val hingePaneWidths = separatingHinge?.let {
        val left = it.left - bounds!!.left
        val right = bounds.right - it.right
        val summary = if (isRtl) right else left
        val chapters = if (isRtl) left else right
        if (summary >= with(density) { 300.dp.toPx() } && chapters >= with(density) { 300.dp.toPx() }) {
            with(density) { summary.toDp() to chapters.toDp() }
        } else null
    }
    val wideBookLayout = if (separatingHinge != null) {
        hingePaneWidths != null
    } else {
        maxWidth >= 840.dp && maxHeight >= 480.dp
    }
    val summaryWidth = hingePaneWidths?.first ?: (maxWidth * 0.42f).coerceIn(320.dp, 420.dp)
    val paneGap = separatingHinge?.let { with(density) { it.width.toDp() } } ?: 20.dp
    return AudiobookDetailLayout(wideBookLayout, summaryWidth, paneGap)
}

@Suppress("LongMethod")
@Composable
internal fun AudiobookDetailScreen(
    book: Audiobook,
    currentSongId: Long?,
    isPlaying: Boolean,
    progressMs: Long,
    savedProgress: AudiobookProgress?,
    descriptionState: AudiobookDescriptionLoadState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenTagEditor: () -> Unit,
    onPlay: (AudiobookPart, Boolean) -> Unit,
    onStartOver: () -> Unit,
) {
    if (book.parts.isEmpty()) {
        AudiobookUnavailableScreen(bottomPadding = bottomPadding, onBack = onBack)
        return
    }
    val copy = audiobookCopy(LocalAppLanguage.current)
    val descriptionCopy = audiobookDescriptionCopy(LocalAppLanguage.current)
    var showDescriptionDialog by rememberSaveable(book.stableKey) { mutableStateOf(false) }
    val description = (descriptionState as? AudiobookDescriptionLoadState.Loaded)?.text
    val descriptionPreview = remember(description) { audiobookDescriptionPreview(description) }
    val partPrefixDurations = remember(book.parts) { audiobookPartPrefixDurations(book.parts) }
    val resolvedProgress = remember(book, savedProgress, currentSongId, progressMs, partPrefixDurations) {
        resolveAudiobookProgress(
            book = book,
            savedProgress = savedProgress,
            currentSongId = currentSongId,
            currentPositionMs = progressMs,
            partPrefixDurations = partPrefixDurations,
        )
    }
    val activeSongId = resolvedProgress.songId
    val currentPart = resolvedProgress.partIndex
    val isCompleted = resolvedProgress.completed && activeSongId != currentSongId
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(modifier = Modifier.fillMaxSize()) {
        var bookContentBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val windowHinges = LocalRootWindowHinges.current
        val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier.fillMaxSize().onGloballyPositioned { bookContentBounds = it.boundsInWindow() },
        ) {
            val (wideBookLayout, summaryWidth, paneGap) = audiobookDetailLayout(
                bookContentBounds, windowHinges, isRtl, density, maxWidth, maxHeight,
            )
            val heroContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                ArtworkImage(
                    uri = book.artUri,
                    title = book.title,
                    placeholderIconResId = R.drawable.ic_lucide_book_headphones,
                    modifier = Modifier
                            .width(80.dp)
                            .aspectRatio(audiobookArtworkAspectRatio(book)),
                        cornerRadius = ElovaireRadii.artworkSmall,
                        requestedSizePx = 384,
                        showArtworkGlow = true,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                    ) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = elovaireScaledSp(ALBUM_HEADER_TITLE_TEXT_SIZE_SP),
                                lineHeight = MaterialTheme.typography.displayLarge.lineHeight * 0.8f,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = localizedAudiobookAuthor(book.author, LocalAppLanguage.current),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = elovaireScaledSp(ALBUM_HEADER_ARTIST_TEXT_SIZE_SP),
                                fontWeight = FontWeight.Medium,
                            ),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            val controlsContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AudiobookActionButton(
                        text = if (isCompleted) copy.playAgain else if (currentPart != null) copy.resume else copy.play,
                        iconResId = R.drawable.ic_lucide_circle_play,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        backgroundColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val selectedPart = if (isCompleted) {
                                book.parts.firstOrNull()
                            } else {
                                book.parts.getOrNull(currentPart ?: 0) ?: book.parts.firstOrNull()
                            }
                            selectedPart?.let { onPlay(it, !isCompleted) }
                        },
                    )
                    AudiobookActionButton(
                        text = copy.startOver,
                        iconResId = R.drawable.ic_lucide_rotate_ccw,
                        tint = MaterialTheme.colorScheme.onSurface,
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f),
                        onClick = onStartOver,
                    )
                }
            }
            val descriptionContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 20.dp, end = 20.dp)
                        .then(
                            if (!description.isNullOrBlank()) {
                                Modifier.elovaireClickable { showDescriptionDialog = true }
                            } else {
                                Modifier
                            },
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AudiobookSectionHeader(
                        title = descriptionCopy.about,
                        iconResId = R.drawable.ic_lucide_info,
                    )
                    Text(
                        text = when (descriptionState) {
                            AudiobookDescriptionLoadState.Loading -> descriptionCopy.loading
                            AudiobookDescriptionLoadState.Unavailable -> descriptionCopy.unavailable
                            is AudiobookDescriptionLoadState.Loaded -> descriptionPreview.text.ifBlank {
                                descriptionCopy.unavailable
                            }
                        },
                        fontFamily = FontFamily.Serif,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = readableSecondaryTextColor(),
                    )
                    if (descriptionPreview.hasMore) {
                        Surface(
                            onClick = { showDescriptionDialog = true },
                            modifier = Modifier.elovaireActionBump(
                                interactionSource = rememberElovaireInteractionSource(),
                                label = "audiobook_description_more_bump",
                            ),
                            shape = RoundedCornerShape(percent = 50),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                            contentColor = readableSecondaryTextColor(),
                        ) {
                            Text(
                                text = descriptionCopy.more,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }
            val heroState = androidx.compose.runtime.rememberUpdatedState(heroContent)
            val controlsState = androidx.compose.runtime.rememberUpdatedState(controlsContent)
            val descriptionStateHolder = androidx.compose.runtime.rememberUpdatedState(descriptionContent)
            val movableHero = remember { androidx.compose.runtime.movableContentOf { heroState.value() } }
            val movableControls = remember { androidx.compose.runtime.movableContentOf { controlsState.value() } }
            val movableDescription = remember { androidx.compose.runtime.movableContentOf { descriptionStateHolder.value() } }
            val summaryScrollState = rememberScrollState()
            Row(Modifier.fillMaxSize()) {
                if (wideBookLayout) {
                    Column(
                        modifier = Modifier
                            .width(summaryWidth)
                            .fillMaxHeight()
                            .verticalScroll(summaryScrollState)
                            .padding(top = detailTopBarOccupiedHeight() + 20.dp, bottom = bottomPadding + 20.dp),
                    ) {
                        movableHero()
                        movableControls()
                        movableDescription()
                    }
                    Spacer(Modifier.width(paneGap))
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    LazyColumn(
                        state = listState,
                        overscrollEffect = null,
                        modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(listState),
                        contentPadding = PaddingValues(
                            top = detailTopBarOccupiedHeight() + 20.dp,
                            bottom = bottomPadding + 20.dp,
                        ),
                    ) {
                    if (!wideBookLayout) {
                        item(key = "audiobook_detail_hero") { movableHero() }
                        item(key = "audiobook_detail_controls") { movableControls() }
                        item(key = "audiobook_detail_description") { movableDescription() }
                    }
                    if (!wideBookLayout) item(key = "audiobook_detail_section_separator") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp)
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
                        )
                    }
                    item(key = "audiobook_detail_chapters") {
                        AudiobookSectionHeader(
                            title = copy.chapters,
                            iconResId = R.drawable.ic_lucide_book_open_text,
                            modifier = Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 8.dp),
                        )
                    }
                    itemsIndexed(
                        items = book.parts,
                        key = { _, part -> "${part.song.id}:${part.number}:${part.startMs ?: -1L}" },
                        contentType = { _, _ -> "audiobook_part" },
                    ) { index, part ->
                        AudiobookPartRow(
                            part = part,
                            number = part.number,
                            selected = index == currentPart,
                            progress = audiobookPartProgress(index, part, resolvedProgress, partPrefixDurations),
                            isPlaying = index == currentPart && isPlaying && currentSongId != null && activeSongId == currentSongId,
                            finishedLabel = audiobookFinishedLabel(LocalAppLanguage.current),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            onClick = { onPlay(part, false) },
                        )
                    }
                    }

                }
            }
        }
        DetailListTopBar(
            title = book.title,
            subtitle = localizedAudiobookAuthor(book.author, LocalAppLanguage.current),
            onBack = onBack,
            actions = listOf(
                TopBarActionSpec(
                    iconResId = R.drawable.ic_lucide_square_pen,
                    contentDescription = copy.editTags,
                    onClick = onOpenTagEditor,
                ),
            ),
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
    AudiobookDescriptionDialog(
        text = description,
        title = descriptionCopy.about,
        closeDescription = descriptionCopy.close,
        visible = showDescriptionDialog && description != null,
        onDismiss = { showDescriptionDialog = false },
    )
}

@Composable
private fun audiobookArtworkAspectRatio(book: Audiobook): Float {
    val bitmap = rememberArtworkBitmap(uri = book.artUri, size = 384).value
    return remember(bitmap) {
        bitmap
            ?.let { image -> image.width.toFloat() / image.height.toFloat() }
            ?.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(0.6f, 1.6f)
            ?: 0.75f
    }
}

internal data class AudiobookDescriptionPreview(
    val text: String,
    val hasMore: Boolean,
)

internal fun audiobookDescriptionPreview(description: String?): AudiobookDescriptionPreview {
    val normalized = description.orEmpty().trim()
    if (normalized.isBlank()) return AudiobookDescriptionPreview("", false)
    val preview = AUDIOBOOK_SENTENCE_BREAK.splitToSequence(normalized)
        .filter(String::isNotBlank).take(5).joinToString(" ").ifBlank { normalized }
        .take(AUDIOBOOK_DESCRIPTION_PREVIEW_MAX_CHARACTERS)
        .trim()
    return AudiobookDescriptionPreview(
        text = preview,
        hasMore = preview.length < normalized.length,
    )
}

private const val AUDIOBOOK_DESCRIPTION_PREVIEW_MAX_CHARACTERS = 900
private val AUDIOBOOK_SENTENCE_BREAK = Regex("(?<=[.!?])\\s+")

@Composable
private fun AudiobookSectionHeader(
    title: String,
    iconResId: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(iconResId),
                contentDescription = null,
                tint = readableMutedIconColor(),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
            )
        }
    }
}

@Composable
private fun AudiobookActionButton(
    text: String,
    iconResId: Int,
    tint: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    Surface(
        modifier = modifier.elovaireActionBump(
            interactionSource = interactionSource,
            label = "audiobook_${text}_button_bump",
        ),
        onClick = onClick,
        shape = RoundedCornerShape(ElovaireRadii.pill),
        color = backgroundColor,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(iconResId),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                modifier = Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = elovaireScaledSp(16f),
                    fontWeight = FontWeight.SemiBold,
                ),
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AudiobookDescriptionDialog(
    text: String?,
    title: String,
    closeDescription: String,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (text == null) return
    val scrollState = rememberScrollState()
    BackHandler(enabled = visible, onBack = onDismiss)
    val motionTransitions = rememberMotionTransitions()
    ElovaireAnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f),
        enter = motionTransitions.overlayFadeEnter(initialAlpha = 0.86f),
        exit = motionTransitions.overlayFadeExit(targetAlpha = 0.94f),
        label = "AudiobookDescriptionDialogOverlay",
    ) {
        var overlayBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val windowHinges = LocalRootWindowHinges.current
        val hinge = windowHinges?.book?.takeIf { windowHinges.bookSeparating }
        val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        val safePane = hinge?.let { fold ->
            overlayBounds?.takeIf { bounds ->
                fold.top < bounds.bottom && fold.bottom > bounds.top &&
                    fold.left > bounds.left && fold.right < bounds.right
            }?.let { bounds ->
                val left = bounds.left to fold.left
                val right = fold.right to bounds.right
                val preferred = if (isRtl) right else left
                val other = if (isRtl) left else right
                if (preferred.second - preferred.first >= with(density) { 300.dp.toPx() } ||
                    preferred.second - preferred.first >= other.second - other.first
                ) preferred else other
            }
        }
        val paneOffset = safePane?.let { pane ->
            overlayBounds?.let { bounds -> ((pane.first + pane.second) / 2f - bounds.center.x).roundToInt() }
        } ?: 0
        Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { overlayBounds = it.boundsInWindow() }) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.46f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            if (hinge == null || overlayBounds != null) PopupCardMotionHost(
                surfaceId = "audiobooks.description_dialog",
                visible = visible,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .absoluteOffset {
                        IntOffset(paneOffset, 0)
                    }
                    .then(
                        safePane?.let { pane ->
                            val safeWidth = (pane.second - pane.first - with(density) { 2.dp.toPx() }).coerceAtLeast(0f)
                            Modifier.width(with(density) { minOf(safeWidth, 600.dp.toPx()).toDp() })
                        } ?: Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                    )
                    .fillMaxHeight(0.72f)
                    .testTag("audiobook_description_card"),
            ) {
                DynamicBackdropSurface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(topStart = ElovaireRadii.card, topEnd = ElovaireRadii.card),
                    overlayAlpha = 0.6f,
                    borderColor = null,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 20.dp, top = 18.dp, end = 16.dp, bottom = navigationBarInsetDp() + 20.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                            )
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                                    .elovaireClickable(onClick = onDismiss),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_x),
                                    contentDescription = closeDescription,
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp)
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
                        )
                        Text(
                            text = text,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(top = 20.dp)
                                .ensureSingleItemRubberBand(scrollState)
                                .verticalScroll(scrollState, overscrollEffect = null),
                            fontFamily = FontFamily.Serif,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudiobookPartRow(
    part: AudiobookPart,
    number: Int,
    selected: Boolean,
    progress: Float,
    isPlaying: Boolean,
    finishedLabel: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ElovaireRadii.card))
            .elovaireClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = number.toString(), style = MaterialTheme.typography.labelLarge, color = readableSecondaryTextColor())
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
        ) {
            Text(
                text = part.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatDuration(part.durationMs),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = readableSecondaryTextColor(),
            )
        }
        when {
            isPlaying -> AnimatedAudioLinesIcon(
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                animate = true,
                modifier = Modifier.size(16.dp),
            )
            progress >= 1f -> Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_lucide_check),
                    contentDescription = finishedLabel,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(10.dp),
                )
            }
            else -> CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurface,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
            )
        }
    }
}

private fun audiobookPartProgress(
    index: Int,
    part: AudiobookPart,
    resolvedProgress: elovaire.music.droidbeauty.app.data.playback.ResolvedAudiobookProgress,
    partPrefixDurations: LongArray,
): Float {
    val durationMs = part.durationMs.coerceAtLeast(0L)
    if (durationMs == 0L) return 0f
    val startMs = partPrefixDurations.getOrNull(index) ?: return 0f
    val elapsedMs = resolvedProgress.bookElapsedMs
    return when {
        elapsedMs >= startMs + durationMs -> 1f
        index == resolvedProgress.partIndex -> {
            ((elapsedMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        }
        else -> 0f
    }
}
