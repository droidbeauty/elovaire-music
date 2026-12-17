package elovaire.music.droidbeauty.app.ui.screens
import elovaire.music.droidbeauty.app.ui.screens.common.InlineInputField
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.screens.common.secondaryBodyTextStyle
import elovaire.music.droidbeauty.app.ui.screens.common.readableMutedIconColor
import elovaire.music.droidbeauty.app.ui.screens.common.SortOptionsPopup

import androidx.annotation.DrawableRes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.search.searchPlaylists
import elovaire.music.droidbeauty.app.ui.components.SmallArtworkPlaceholderIconSize
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.rememberAudiobookArtworkUri
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedContent
import elovaire.music.droidbeauty.app.ui.motion.InlineActionMotionHost
import elovaire.music.droidbeauty.app.ui.motion.elovaireListReveal
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionRevealRegistry
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.localizedAudiobookAuthor
import elovaire.music.droidbeauty.app.ui.i18n.localizedArtistName
import elovaire.music.droidbeauty.app.ui.i18n.localizedAlbumTitle
import elovaire.music.droidbeauty.app.ui.i18n.viewModeAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.showAllSongResultsLabel
import elovaire.music.droidbeauty.app.ui.i18n.audiobookCopy
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.searchCopy
import elovaire.music.droidbeauty.app.ui.i18n.searchSortModeLabel
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import kotlin.math.min
import java.util.Locale



@Composable
internal fun SearchRoute(
    state: SearchUiState,
    onFocusRequest: (() -> Unit)? = null,
    onQueryChange: (String) -> Unit,
    onShowAllSongResultsChange: (Boolean) -> Unit,
    onSearchSongSortModeChange: (SearchSongSortMode) -> Unit,
    onShowSearchSongSortOptionsChange: (Boolean) -> Unit,
    onClearSearchHistory: () -> Unit,
    onClearQuery: () -> Unit,
    onResetSearchUi: () -> Unit,
    rememberArtistSearch: (Song) -> Unit,
    rememberAlbumSearch: (Album) -> Unit,
    onCloseDetail: (() -> Unit)?,
    libraryState: LibraryUiState,
    playlists: List<Playlist>,
    favoriteSongIds: Set<Long>,
    topPadding: Dp,
    bottomPadding: Dp,
    scrollToTopRequestVersion: Long,
    onSearchActiveChanged: (Boolean) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onAlbumSelected: (Album, ExpandOrigin) -> Unit,
    onArtistSelected: (String) -> Unit,
    onAudiobookSelected: (Audiobook) -> Unit,
    onPlaylistSelected: (Playlist) -> Unit,
    onToggleFavorite: (Long) -> Unit,
) {
    SearchScreen(
        libraryState = libraryState,
        onFocusRequest = onFocusRequest,
        onCloseDetail = onCloseDetail,
        playlists = playlists,
        state = state,
        favoriteSongIds = favoriteSongIds,
        topPadding = topPadding,
        bottomPadding = bottomPadding,
        scrollToTopRequestVersion = scrollToTopRequestVersion,
        onQueryChange = onQueryChange,
        onShowAllSongResultsChange = onShowAllSongResultsChange,
        onSearchSongSortModeChange = onSearchSongSortModeChange,
        onShowSearchSongSortOptionsChange = onShowSearchSongSortOptionsChange,
        onSearchActiveChanged = onSearchActiveChanged,
        onSongSelected = { song, queue ->
            rememberArtistSearch(song)
            onPlaySong(song, queue)
        },
        onAlbumSelected = { album, origin, rememberSearch ->
            if (rememberSearch) {
                rememberAlbumSearch(album)
            }
            onAlbumSelected(album, origin)
        },
        onArtistSelected = onArtistSelected,
        onAudiobookSelected = onAudiobookSelected,
        onPlaylistSelected = onPlaylistSelected,
        onToggleFavorite = onToggleFavorite,
        onClearSearchHistory = onClearSearchHistory,
        onClearQuery = onClearQuery,
        onResetSearchUi = onResetSearchUi,
    )
}

@Composable
private fun SearchScreen(
    libraryState: LibraryUiState,
    onFocusRequest: (() -> Unit)?,
    onCloseDetail: (() -> Unit)?,
    playlists: List<Playlist>,
    state: SearchUiState,
    favoriteSongIds: Set<Long>,
    topPadding: Dp,
    bottomPadding: Dp,
    scrollToTopRequestVersion: Long,
    onQueryChange: (String) -> Unit,
    onShowAllSongResultsChange: (Boolean) -> Unit,
    onSearchSongSortModeChange: (SearchSongSortMode) -> Unit,
    onShowSearchSongSortOptionsChange: (Boolean) -> Unit,
    onSearchActiveChanged: (Boolean) -> Unit,
    onSongSelected: (Song, List<Song>) -> Unit,
    onAlbumSelected: (Album, ExpandOrigin, Boolean) -> Unit,
    onArtistSelected: (String) -> Unit,
    onAudiobookSelected: (Audiobook) -> Unit,
    onPlaylistSelected: (Playlist) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onClearSearchHistory: () -> Unit,
    onClearQuery: () -> Unit,
    onResetSearchUi: () -> Unit,
) {
    val revealRegistry = rememberMotionRevealRegistry()
    val motionSpecs = rememberMotionSpecs()
    val motionTransitions = rememberMotionTransitions()
    val language = LocalAppLanguage.current
    val copy = searchCopy(language)
    val listState = rememberElovaireLazyListState("search_screen")
    LaunchedEffect(scrollToTopRequestVersion) {
        if (scrollToTopRequestVersion > 0L) {
            listState.animateScrollToItem(0)
        }
    }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val trimmedQuery = state.query.trim()
    val browsingContentMode = if (state.contentMode == SearchContentMode.AllSongs) {
        SearchContentMode.Results
    } else {
        state.contentMode
    }
    var isFieldFocused by remember { mutableStateOf(false) }
    val isSearchUiActive = trimmedQuery.isNotBlank() || isFieldFocused || state.showAllSongResults
    val collapseAllSongResults: () -> Unit = {
        onShowAllSongResultsChange(false)
    }
    val dismissSearchInput: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    val resetSearchToDiscover: () -> Unit = {
        onResetSearchUi()
        dismissSearchInput()
    }
    val selectSong: (Song, List<Song>) -> Unit = { song, queue ->
        dismissSearchInput()
        onSongSelected(song, queue)
    }
    val selectAlbum: (Album, ExpandOrigin, Boolean) -> Unit = { album, origin, rememberSearch ->
        dismissSearchInput()
        onAlbumSelected(album, origin, rememberSearch)
    }
    val selectArtist: (String) -> Unit = { artist ->
        dismissSearchInput()
        onArtistSelected(artist)
    }
    val selectPlaylist: (Playlist) -> Unit = { playlist ->
        dismissSearchInput()
        onPlaylistSelected(playlist)
    }
    val selectAudiobook: (Audiobook) -> Unit = { audiobook ->
        dismissSearchInput()
        onAudiobookSelected(audiobook)
    }
    val paired = LocalSearchSelection.current != null
    if (!paired && state.showAllSongResults && trimmedQuery.isNotBlank()) {
        RegisterSharedTopBar(
            SharedTopBarSpec.Back(
                title = commonUiCopy(language).search,
                onBack = collapseAllSongResults,
                centeredTitle = false,
            ),
            priority = 10,
        )
    }
    val keyboardVisible = isKeyboardVisible()
    val resultTail = when {
        keyboardVisible -> ElovaireSpacing.scrollTailPadding
        isSearchUiActive -> bottomPadding + ElovaireSpacing.scrollTailPadding
        else -> bottomPadding + ElovaireSpacing.itemGap
    }
    BackHandler(
        enabled = state.showSearchSongSortOptions ||
            state.showAllSongResults ||
            (!paired && trimmedQuery.isNotBlank() && !keyboardVisible),
    ) {
        when {
            state.showSearchSongSortOptions -> onShowSearchSongSortOptionsChange(false)
            state.showAllSongResults && trimmedQuery.isNotBlank() -> collapseAllSongResults()
            else -> resetSearchToDiscover()
        }
    }
    LaunchedEffect(isSearchUiActive) {
        onSearchActiveChanged(isSearchUiActive)
    }
    val matchingPlaylists = remember(playlists, state.resultQuery) {
        if (state.resultQuery.trim().isBlank()) {
            emptyList()
        } else {
            searchPlaylists(
                playlists = playlists.filterNot(Playlist::isSystem),
                rawQuery = state.resultQuery,
            ).take(6)
        }
    }
    val matchingArtists = remember(state.matchingArtists, language) {
        state.matchingArtists.map { artist ->
            SearchHistoryEntry(
                key = "artist:${artist.name.lowercase(Locale.ROOT)}",
                kind = SearchHistoryKind.Artist,
                title = localizedArtistName(artist.name, language),
                subtitle = localizedCountLabel(artist.songCount, "song", language),
                artUri = artist.artUri,
                query = artist.name,
            )
        }
    }

    val hasSearchResults = state.matchingAlbums.isNotEmpty() ||
        state.matchingSongs.isNotEmpty() ||
        state.matchingAudiobooks.isNotEmpty() ||
        matchingArtists.isNotEmpty() ||
        matchingPlaylists.isNotEmpty()

    val searchBar: @Composable () -> Unit = {
        val fieldFocus = remember { FocusRequester() }
        LaunchedEffect(onFocusRequest != null) {
            if (onFocusRequest != null && fieldFocus.requestFocus()) onFocusRequest()
        }
        InlineInputField(
            value = state.query,
            onValueChange = onQueryChange,
            placeholder = copy.placeholder,
            clearLabel = copy.clearSearch,
            onClear = onClearQuery,
            modifier = Modifier
                .semantics { testTagsAsResourceId = true }
                .testTag("search_query_input")
                .focusRequester(fieldFocus)
                .onFocusChanged { isFieldFocused = it.isFocused },
            keyboardActions = KeyboardActions(onSearch = { dismissSearchInput() }),
        )
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        if (paired) {
            DetailListTopBar(
                title = commonUiCopy(language).search,
                subtitle = null,
                onBack = if (state.showAllSongResults) collapseAllSongResults else onCloseDetail ?: {},
                showBack = state.showAllSongResults || onCloseDetail != null,
            )
        }
        ElovaireAnimatedContent(
            targetState = state.contentMode == SearchContentMode.AllSongs,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                when {
                    !initialState && targetState -> {
                        motionTransitions.fullScreenForwardEnter() togetherWith motionTransitions.fullScreenForwardExit()
                    }

                    initialState && !targetState -> {
                        motionTransitions.fullScreenBackEnter() togetherWith motionTransitions.fullScreenBackExit()
                    }

                    else -> motionTransitions.softContentTransform()
                }
            },
            label = "SearchScreenContent",
        ) { showAllSongs ->
            val isActiveContent = transition.targetState == EnterExitState.Visible
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (isActiveContent) 1f else 0f)
                    .then(
                        if (isActiveContent) {
                            Modifier
                        } else {
                            Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    do {
                                        val event = awaitPointerEvent()
                                        event.changes.forEach { change -> change.consume() }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                        },
                    ),
            ) {
                if (showAllSongs) {
                    val allSongsListState = rememberElovaireLazyListState(
                        "search_all_songs", trimmedQuery, state.searchSongSortMode,
                    )
                    LaunchedEffect(scrollToTopRequestVersion, state.contentMode) {
                        if (scrollToTopRequestVersion > 0L && state.contentMode == SearchContentMode.AllSongs) {
                            allSongsListState.animateScrollToItem(0)
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = ElovaireSpacing.screenHorizontalPadding,
                                top = topPadding + 8.dp,
                                end = ElovaireSpacing.screenHorizontalPadding,
                            ),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                    ) {
                SearchSongsResultsHeader(
                    resultCount = state.totalSongMatchCount,
                    selected = state.searchSongSortMode,
                    expanded = state.showSearchSongSortOptions,
                    onToggleExpanded = {
                        onShowSearchSongSortOptionsChange(!state.showSearchSongSortOptions)
                    },
                    onSelect = { selectedMode ->
                        onSearchSongSortModeChange(selectedMode)
                    },
                )
                Box(modifier = Modifier.weight(1f)) {
                    LazyColumn(
                        state = allSongsListState,
                        overscrollEffect = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .ensureSingleItemRubberBand(allSongsListState),
                        contentPadding = PaddingValues(bottom = bottomPadding + 20.dp),
                    ) {
                        itemsIndexed(
                            items = state.allMatchingSongs,
                            key = { _, song -> song.id },
                            contentType = { _, _ -> "search_song_row" },
                        ) { index, song ->
                            Box(
                                modifier = Modifier
                                    .animateItem(
                                        placementSpec = motionSpecs.listPlacement(),
                                    )
                                    .elovaireListReveal(
                                        itemKey = song.id,
                                        index = index,
                                        registry = revealRegistry,
                                    ),
                            ) {
                                HomeRecentSongRow(
                                    song = song,
                                    isFavorite = song.id in favoriteSongIds,
                                    isCurrentSong = song.id == state.currentSongId,
                                    isPlaybackActive = state.isPlaybackActive,
                                    onClick = {
                                        selectSong(song, state.allMatchingSongs)
                                    },
                                    onToggleFavorite = { onToggleFavorite(song.id) },
                                    showDivider = index != state.allMatchingSongs.lastIndex,
                                )
                            }
                        }
                    }
                    FastScrollbar(
                        state = allSongsListState,
                        topInset = 8.dp,
                        bottomInset = bottomPadding + 20.dp,
                        trackGesturesEnabled = false,
                    )
                }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topPadding + 8.dp),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
                        ) {
                            searchBar()
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                    LazyColumn(
                state = listState,
                overscrollEffect = null,
                modifier = Modifier
                    .fillMaxSize()
                    .ensureSingleItemRubberBand(listState),
                contentPadding = PaddingValues(
                    start = ElovaireSpacing.screenHorizontalPadding,
                    end = ElovaireSpacing.screenHorizontalPadding,
                    bottom = resultTail,
                ),
                verticalArrangement = if (browsingContentMode == SearchContentMode.Results) {
                    Arrangement.Top
                } else {
                    Arrangement.spacedBy(ElovaireSpacing.moduleInset)
                },
            ) {
                when (browsingContentMode) {
                    SearchContentMode.AllSongs -> Unit

                    SearchContentMode.Discover -> {
                        if (state.recentSearches.isNotEmpty()) {
                            item(
                                key = "search_recent",
                                contentType = "search_history",
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SearchHistorySectionHeader(
                                        showClearAction = true,
                                        onClearHistory = onClearSearchHistory,
                                    )
                                    SearchHistoryList(
                                        entries = state.recentSearches.take(6),
                                        onAlbumSelected = { albumId ->
                                            libraryState.albums.firstOrNull { it.id == albumId }?.let { album ->
                                                selectAlbum(album, ExpandOrigin(), false)
                                            }
                                        },
                                        onArtistSelected = selectArtist,
                                    )
                                }
                            }
                        } else if (state.suggestedAlbums.isEmpty()) {
                            item(
                                key = "search_nothing_searched",
                                contentType = "search_empty_state",
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp, bottom = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = searchCopy(language).nothingSearchedTitle,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = searchCopy(language).nothingSearchedMessage,
                                            style = secondaryBodyTextStyle(),
                                            color = readableSecondaryTextColor(),
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth(0.74f),
                                        )
                                    }
                                }
                            }
                        }
                        if (state.suggestedAlbums.isNotEmpty()) {
                            item(
                                key = "search_suggested_albums",
                                contentType = "search_album_module",
                            ) {
                                FavoriteAlbumsModule(
                                    albums = state.suggestedAlbums,
                                    title = searchCopy(language).suggestedAlbumsTitle,
                                    iconResId = R.drawable.ic_lucide_search,
                                    onAlbumSelected = { album, origin ->
                                        selectAlbum(album, origin, false)
                                    },
                                )
                            }
                        }
                    }

                    SearchContentMode.Results -> {
                        val hasArtists = matchingArtists.isNotEmpty()
                        val hasAlbums = state.matchingAlbums.isNotEmpty()
                        val hasSongs = state.matchingSongs.isNotEmpty()
                        val hasBooks = state.matchingAudiobooks.isNotEmpty()
                        if (hasArtists) {
                            item(
                                key = "search_artists",
                                contentType = "search_history",
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap)) {
                                    SearchResultsCategoryHeader(
                                        title = commonUiCopy(language).artists,
                                        count = matchingArtists.size,
                                        subtitle = searchCopy(language).matchingArtists(matchingArtists.size, language),
                                        iconResId = R.drawable.ic_lucide_mic_vocal,
                                    )
                                    SearchHistoryList(
                                        entries = matchingArtists,
                                        onAlbumSelected = { albumId ->
                                            libraryState.albums.firstOrNull { it.id == albumId }?.let { album ->
                                                selectAlbum(album, ExpandOrigin(), false)
                                            }
                                        },
                                        onArtistSelected = selectArtist,
                                    )
                                }
                            }
                        }

                        if (hasAlbums) {
                            item(
                                key = "search_albums",
                                contentType = "search_album_module",
                            ) {
                                if (hasArtists) Spacer(Modifier.size(ElovaireSpacing.moduleInset))
                                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap)) {
                                    SearchResultsCategoryHeader(
                                        title = commonUiCopy(language).albums,
                                        count = state.matchingAlbums.size,
                                        subtitle = copy.matchingAlbums(state.matchingAlbums.size, language),
                                        iconResId = R.drawable.ic_lucide_disc_album,
                                    )
                                    ArtistAlbumGallery(
                                        albums = state.matchingAlbums,
                                        onAlbumSelected = { album, origin ->
                                            selectAlbum(album, origin, true)
                                        },
                                    )
                                }
                            }
                        }

                        if (hasSongs) {
                            val previewCount = minOf(state.matchingSongs.size, 10)
                            item(key = "search_songs", contentType = "search_song_header") {
                                if (hasArtists || hasAlbums) Spacer(Modifier.size(ElovaireSpacing.moduleInset))
                                SearchSongsPreviewHeader(
                                    resultCount = state.totalSongMatchCount,
                                    showSeeAll = state.totalSongMatchCount > 10,
                                    onShowAll = {
                                        dismissSearchInput()
                                        onShowAllSongResultsChange(true)
                                    },
                                )
                                Spacer(Modifier.size(4.dp))
                            }
                            items(
                                count = previewCount,
                                key = { index -> state.matchingSongs[index].id },
                                contentType = { "search_song_row" },
                            ) { index ->
                                val song = state.matchingSongs[index]
                                Box(
                                    modifier = Modifier.elovaireListReveal(
                                        itemKey = song.id,
                                        index = index,
                                        registry = revealRegistry,
                                    ),
                                ) {
                                    HomeRecentSongRow(
                                        song = song,
                                        isFavorite = song.id in favoriteSongIds,
                                        onClick = { selectSong(song, state.matchingSongs) },
                                        onToggleFavorite = { onToggleFavorite(song.id) },
                                        showDivider = index != previewCount - 1,
                                    )
                                }
                            }
                        }

                        if (hasBooks) {
                            item(
                                key = "search_audiobooks",
                                contentType = "search_audiobook_results",
                            ) {
                                if (hasArtists || hasAlbums || hasSongs) Spacer(Modifier.size(ElovaireSpacing.moduleInset))
                                SearchAudiobooksResults(
                                    books = state.matchingAudiobooks,
                                    onBookSelected = selectAudiobook,
                                )
                            }
                        }

                        if (matchingPlaylists.isNotEmpty()) {
                            item(
                                key = "search_playlists",
                                contentType = "search_playlist_results",
                            ) {
                                if (hasArtists || hasAlbums || hasSongs || hasBooks) Spacer(Modifier.size(ElovaireSpacing.moduleInset))
                                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap)) {
                                    SearchResultsCategoryHeader(
                                        title = commonUiCopy(language).playlists,
                                        count = matchingPlaylists.size,
                                        subtitle = localizedCountLabel(
                                            matchingPlaylists.size,
                                            "playlist",
                                            language,
                                        ),
                                        iconResId = R.drawable.ic_lucide_list_music,
                                    )
                                    SearchPlaylistList(
                                        playlists = matchingPlaylists,
                                        songs = libraryState.songs,
                                        onPlaylistSelected = selectPlaylist,
                                    )
                                }
                            }
                        }

                        if (!state.isSearchPending && !hasSearchResults) {
                            item(
                                key = "search_no_results",
                                contentType = "search_empty_state",
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 48.dp, bottom = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = searchCopy(language).noResultsTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = searchCopy(language).noResultsMessage(trimmedQuery),
                                        style = secondaryBodyTextStyle(),
                                        color = readableSecondaryTextColor(),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth(0.74f),
                                    )
                                }
                            }
                        }
                    }
                }
                    }
                    FastScrollbar(
                        state = listState,
                        topInset = 0.dp,
                        bottomInset = resultTail,
                        trackGesturesEnabled = false,
                    )
                }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHistorySectionHeader(
    showClearAction: Boolean,
    onClearHistory: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = searchCopy(language)
    val interactionSource = rememberElovaireInteractionSource()
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = copy.recentlySearched,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        InlineActionMotionHost(
            visible = showClearAction,
            surfaceId = "search.history",
        ) {
            Surface(
                modifier = Modifier.elovaireActionBump(
                    interactionSource = interactionSource,
                    label = "search_clear_history_bump",
                ),
                onClick = onClearHistory,
                interactionSource = interactionSource,
                shape = RoundedCornerShape(ElovaireRadii.pill),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_trash_2),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = copy.clearHistory,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SearchAudiobooksResults(
    books: List<Audiobook>,
    onBookSelected: (Audiobook) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = audiobookCopy(language)
    val listState = rememberLazyListState()
    val selection = LocalSearchSelection.current
    LaunchedEffect(selection, books) {
        if (selection == null) return@LaunchedEffect
        val index = books.indexOfFirst { Routes.audiobook(it.stableKey) == selection }
        if (index >= 0) listState.scrollToItem(index)
    }
    Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap)) {
        SearchResultsCategoryHeader(
            title = copy.title,
            count = books.size,
            iconResId = R.drawable.ic_lucide_book_audio,
        )
        LazyRow(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier.ensureHorizontalRubberBand(listState),
            horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        ) {
            items(books, key = Audiobook::stableKey, contentType = { "search_audiobook_card" }) { book ->
                Column(
                    modifier = Modifier
                        .width(124.dp)
                        .openedCollectionRow(selection != null && selection == Routes.audiobook(book.stableKey))
                        .elovaireClickable { onBookSelected(book) },
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ArtworkImage(
                        uri = rememberAudiobookArtworkUri(book),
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
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = localizedAudiobookAuthor(book.author, LocalAppLanguage.current),
                            style = MaterialTheme.typography.labelLarge,
                            color = readableSecondaryTextColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsCategoryHeader(
    title: String,
    count: Int,
    @DrawableRes iconResId: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(count, locale) { java.text.NumberFormat.getIntegerInstance(locale).format(count) }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(iconResId), null, Modifier.size(17.dp), tint = readableMutedIconColor())
        Text(
            text = title,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = number,
            modifier = Modifier.clearAndSetSemantics { contentDescription = subtitle ?: number },
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = readableSecondaryTextColor(),
        )
    }
}

@Composable
private fun SearchSongsPreviewHeader(
    resultCount: Int,
    showSeeAll: Boolean,
    onShowAll: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = searchCopy(language)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchResultsCategoryHeader(
            title = commonUiCopy(language).songs,
            count = resultCount,
            subtitle = copy.matchingSongs(resultCount, language),
            iconResId = R.drawable.ic_lucide_music,
            modifier = Modifier.weight(1f),
        )
        InlineActionMotionHost(
            visible = showSeeAll,
            surfaceId = "search.category_grids",
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                onClick = onShowAll,
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
                        contentDescription = showAllSongResultsLabel(language),
                        tint = readableMutedIconColor().copy(alpha = 0.82f),
                        modifier = Modifier
                            .size(34.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), CircleShape)
                            .padding(9.dp)
                            .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSongsResultsHeader(
    resultCount: Int,
    selected: SearchSongSortMode,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelect: (SearchSongSortMode) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = searchCopy(language)
    val interactionSource = rememberElovaireInteractionSource()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchResultsCategoryHeader(
                title = commonUiCopy(language).songs,
                count = resultCount,
                subtitle = copy.matchingSongs(resultCount, language),
                iconResId = R.drawable.ic_lucide_music,
                modifier = Modifier.weight(1f),
            )
            Box {
                Surface(
                    modifier = Modifier.elovaireActionBump(
                        interactionSource = interactionSource,
                        label = "search_song_sort_bump",
                    ),
                    onClick = onToggleExpanded,
                    interactionSource = interactionSource,
                    shape = RoundedCornerShape(ElovaireRadii.pill),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_arrow_down_up),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = searchSortModeLabel(selected, language),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                SortOptionsPopup(
                    expanded = expanded,
                    onDismissRequest = { if (expanded) onToggleExpanded() },
                ) {
                    Surface(
                        shape = RoundedCornerShape(ElovaireRadii.card),
                        color = Color.Transparent,
                    ) {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            SearchSongSortMode.entries.forEachIndexed { index, mode ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .elovaireClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            onClick = { onSelect(mode) },
                                        )
                                        .padding(vertical = ElovaireSpacing.mediaRowInset),
                                ) {
                                    Text(
                                        text = searchSortModeLabel(mode, language),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (mode == selected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            readableSecondaryTextColor()
                                        },
                                    )
                                }
                                if (index != SearchSongSortMode.entries.lastIndex) {
                                    DividerLine(Modifier.padding(start = ElovaireSpacing.mediaRowArtwork + ElovaireSpacing.itemGap))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPlaylistList(
    playlists: List<Playlist>,
    songs: List<Song>,
    onPlaylistSelected: (Playlist) -> Unit,
) {
    val songsById = remember(songs) { songs.associateBy(Song::id) }
    Column {
        playlists.forEachIndexed { index, playlist ->
            SearchPlaylistListRow(
                playlist = playlist,
                songsById = songsById,
                onClick = { onPlaylistSelected(playlist) },
            )
            if (index != playlists.lastIndex) {
                DividerLine(Modifier.padding(start = ElovaireSpacing.mediaRowArtwork + ElovaireSpacing.itemGap))
            }
        }
    }
}

@Composable
private fun SearchPlaylistListRow(
    playlist: Playlist,
    songsById: Map<Long, Song>,
    onClick: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val previewSongs = remember(playlist.songIds, songsById) {
        playlistArtworkPreviewSongs(playlist.songIds, songsById)
    }
    val selection = LocalSearchSelection.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .openedCollectionRow(selection != null && selection == Routes.playlist(playlist.id))
            .elovaireClickable(onClick = onClick)
            .padding(vertical = ElovaireSpacing.mediaRowInset),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistArtworkPreview(
            songs = previewSongs,
            title = playlist.name,
            modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
            placeholderIconSize = SmallArtworkPlaceholderIconSize,
            cornerRadius = ElovaireRadii.artworkSmall,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
        ) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizedCountLabel(playlist.songIds.size, "track", language),
                style = MaterialTheme.typography.labelLarge,
                color = readableSecondaryTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
            contentDescription = null,
            tint = readableMutedIconColor().copy(alpha = 0.5f),
            modifier = Modifier
                .size(18.dp)
                .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
        )
    }
}

@Composable
private fun SearchHistoryList(
    entries: List<SearchHistoryEntry>,
    onAlbumSelected: (Long) -> Unit,
    onArtistSelected: (String) -> Unit,
) {
    Column {
        entries.forEachIndexed { index, entry ->
            SearchHistoryListRow(
                entry = entry,
                onClick = {
                    when (entry.kind) {
                        SearchHistoryKind.Album -> entry.albumId?.let(onAlbumSelected)
                        SearchHistoryKind.Artist -> onArtistSelected(entry.query ?: entry.title)
                    }
                },
            )
            if (index != entries.lastIndex) {
                DividerLine(Modifier.padding(start = ElovaireSpacing.mediaRowArtwork + ElovaireSpacing.itemGap))
            }
        }
    }
}

@Composable
private fun SearchHistoryListRow(
    entry: SearchHistoryEntry,
    onClick: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val title = when (entry.kind) {
        SearchHistoryKind.Album -> localizedAlbumTitle(entry.title, language)
        SearchHistoryKind.Artist -> localizedArtistName(entry.title, language)
    }
    val subtitle = when (entry.kind) {
        SearchHistoryKind.Album -> localizedArtistName(entry.subtitle, language)
        SearchHistoryKind.Artist -> localizedAlbumTitle(entry.subtitle, language)
    }
    val selection = LocalSearchSelection.current
    val active = selection != null && selection == when (entry.kind) {
        SearchHistoryKind.Album -> entry.albumId?.let(Routes::album)
        SearchHistoryKind.Artist -> Routes.artist(entry.query ?: entry.title)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .openedCollectionRow(active)
            .elovaireClickable(onClick = onClick)
            .padding(vertical = ElovaireSpacing.mediaRowInset),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(
            uri = entry.artUri,
            title = title,
            modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
            cornerRadius = if (entry.kind == SearchHistoryKind.Artist) ElovaireRadii.pill else ElovaireRadii.artworkSmall,
            placeholderIconSize = SmallArtworkPlaceholderIconSize,
            placeholderIconResId = if (entry.kind == SearchHistoryKind.Artist) R.drawable.ic_lucide_mic_vocal else R.drawable.ic_lucide_music,
            showArtworkGlow = false,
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
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (entry.kind == SearchHistoryKind.Artist) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
                contentDescription = null,
                tint = readableMutedIconColor().copy(alpha = 0.5f),
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
            )
        }
    }
}

@Composable
internal fun LibraryModeToggle(
    layoutMode: AlbumLayoutMode,
    onLayoutModeChanged: (AlbumLayoutMode) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { viewModeAccessibilityCopy(language) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleIconChip(
            iconResId = R.drawable.ic_lucide_list,
            selected = layoutMode == AlbumLayoutMode.Compact,
            contentDescription = copy.compactList,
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
internal fun ToggleIconChip(
    iconResId: Int,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    val interactionSource = rememberElovaireInteractionSource()
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
        },
        animationSpec = motionSpecs.tween(MotionDuration.Quick),
        label = "toggle_chip_content",
    )
    Surface(
        modifier = Modifier.elovaireActionBump(
            interactionSource = interactionSource,
            label = "toggle_chip_bump",
        ),
        onClick = onClick,
        shape = RoundedCornerShape(ElovaireRadii.button),
        color = Color.Transparent,
        contentColor = contentColor,
        shadowElevation = 0.dp,
        interactionSource = interactionSource,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = iconResId),
                contentDescription = contentDescription,
                modifier = Modifier
                    .size(15.dp),
            )
        }
    }
}
