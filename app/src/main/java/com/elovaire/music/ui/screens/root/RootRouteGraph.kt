package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import elovaire.music.droidbeauty.app.data.artist.ArtistImageReader
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.library.AudiobookDescriptionReader
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions

internal val LocalSearchSelection = staticCompositionLocalOf<String?> { null }

@Composable
@Suppress("LongMethod")
internal fun RootRouteGraph(
    navState: RootNavigationState,
    motionTransitions: MotionTransitions,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    overlayState: RootOverlayStateHolder,
    padding: RootRoutePadding,
    searchViewModel: Lazy<SearchViewModel>,
    viewModelFactory: ElovaireViewModelFactory,
    artistImageRepository: ArtistImageReader,
    audiobookChapterReader: AudiobookChapterReader,
    audiobookDescriptionReader: AudiobookDescriptionReader,
    modifier: Modifier = Modifier,
) {
    @Composable
    fun searchOrigin(entry: NavBackStackEntry) = remember(entry) {
        navState.navController.previousBackStackEntry?.destination?.route == SEARCH_ROUTE
    }

    @Composable
    fun SearchBrowser(entry: NavBackStackEntry, editing: Boolean = false) {
        CompositionLocalProvider(LocalSearchSelection provides entry.concreteNavigationRoute()) {
            SearchRouteHost(navState, routeState, routeActions, padding, searchViewModel.value, editing)
        }
    }

    RootNavigationHost(
        songs = routeState.appState.library.songs,
        navState = navState,
        motionTransitions = motionTransitions,
        modifier = modifier,
    ) {
        composable(RootRouteRegistry.HOME) {
            AlbumTransitionContent(this) {
                HomeRouteHost(navState, routeState, routeActions, padding)
            }
        }
        composable(RootRouteRegistry.ALBUMS) {
            AlbumTransitionContent(this) {
                LibraryHubRouteHost(navState, routeState, routeActions, padding)
            }
        }
        composable(RootRouteRegistry.RECENTLY_ADDED) {
            AlbumTransitionContent(this) {
                RecentlyAddedRouteHost(
                    routeState = routeState,
                    routeActions = routeActions,
                    padding = padding,
                )
            }
        }
        composable(RootRouteRegistry.AUDIOBOOKS) { entry ->
            AlbumTransitionContent(this) {
                AudiobooksRouteHost(routeState, routeActions, padding, entry.savedStateHandle)
            }
        }
        composable(
            route = RootRouteRegistry.AUDIOBOOK,
            arguments = listOf(navArgument("bookKey") { type = NavType.StringType }),
        ) { backStackEntry ->
            AlbumTransitionContent(this) {
                val bookKey = backStackEntry.audiobookRouteKey()
                val fromSearch = searchOrigin(backStackEntry)
                // Share the originating collection's preferences, but never borrow a search or home entry.
                val browserOwner = remember(backStackEntry) {
                    navState.navController.previousBackStackEntry
                        ?.takeIf { it.destination.route == RootRouteRegistry.AUDIOBOOKS }
                        ?: backStackEntry
                }
                BrowseDetailRoute(
                    browser = {
                        if (fromSearch) SearchBrowser(backStackEntry)
                        else AudiobooksRouteHost(routeState, routeActions, padding, browserOwner.savedStateHandle, bookKey)
                    },
                ) { paired ->
                    androidx.compose.runtime.key(bookKey) {
                        AudiobookDetailRouteHost(
                            stableKey = bookKey,
                            routeState = routeState,
                            routeActions = routeActions,
                            padding = padding,
                            chapterReader = audiobookChapterReader,
                            descriptionReader = audiobookDescriptionReader,
                            paired = paired,
                        )
                    }
                }
            }
        }
        composable(
            route = RootRouteRegistry.AUDIOBOOK_TAG_EDITOR,
            arguments = listOf(navArgument("bookKey") { type = NavType.StringType }),
        ) { backStackEntry ->
            AudiobookTagEditorRouteHost(
                bookKey = backStackEntry.audiobookRouteKey(),
                backStackEntry = backStackEntry,
                viewModelFactory = viewModelFactory,
                appLanguage = routeState.appState.appLanguage,
                onBack = routeActions::navigateUp,
                onSaveSucceeded = routeActions::completeAudiobookTagEdit,
            )
        }
        composable(RootRouteRegistry.PLAYLISTS) {
            PlaylistsRouteHost(navState, routeState, routeActions, padding)
        }
        composable(RootRouteRegistry.SEARCH) {
            AlbumTransitionContent(this) {
                SearchRouteHost(navState, routeState, routeActions, padding, searchViewModel.value)
            }
        }
        composable(
            route = RootRouteRegistry.PLAYLIST,
            arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.playlistRouteId()
            if (searchOrigin(backStackEntry)) {
                var editing by remember(backStackEntry) { mutableStateOf(false) }
                BrowseDetailRoute(browser = { SearchBrowser(backStackEntry, editing) }) { paired ->
                    PlaylistDetailRouteHost(id, routeState, routeActions, padding, paired) { editing = it }
                }
            } else {
                PlaylistBrowseRoute(backStackEntry, navState, routeState, padding) { paired, onEditing ->
                    PlaylistDetailRouteHost(id, routeState, routeActions, padding, paired, onEditing)
                }
            }
        }
        composable(
            route = RootRouteRegistry.SMART_PLAYLIST,
            arguments = listOf(navArgument("smartPlaylistId") { type = NavType.LongType }),
        ) { backStackEntry ->
            PlaylistBrowseRoute(backStackEntry, navState, routeState, padding) { paired, _ ->
                SmartPlaylistDetailRouteHost(backStackEntry.smartPlaylistRouteId(), routeState, routeActions, padding, paired)
            }
        }
        composable(RootRouteRegistry.SMART_PLAYLIST_EDITOR) {
            SmartPlaylistEditorRouteHost(null, routeState, routeActions, padding)
        }
        composable(
            route = RootRouteRegistry.SMART_PLAYLIST_EDITOR_EXISTING,
            arguments = listOf(navArgument("smartPlaylistId") { type = NavType.LongType }),
        ) { backStackEntry ->
            SmartPlaylistEditorRouteHost(backStackEntry.smartPlaylistRouteId(), routeState, routeActions, padding)
        }
        composable(
            route = RootRouteRegistry.ALBUM,
            arguments = listOf(navArgument("albumId") { type = NavType.LongType }),
        ) { backStackEntry ->
            AlbumTransitionContent(this, backStackEntry.detailOrigin().artworkToken) {
                val albumId = backStackEntry.albumRouteId()
                val fromAlbums = remember(backStackEntry) {
                    val previous = navState.navController.previousBackStackEntry
                    previous?.destination?.route == RootRouteRegistry.LIBRARY_COLLECTION &&
                        previous.libraryCollectionKindArg() == LibraryCollectionKind.Albums
                }
                val fromSearch = searchOrigin(backStackEntry)
                if (fromAlbums || fromSearch) {
                    BrowseDetailRoute(
                        browser = {
                            if (fromSearch) SearchBrowser(backStackEntry) else LibraryCollectionRouteHost(
                                LibraryCollectionKind.Albums, routeState, routeActions, padding,
                                artistImageRepository, openedAlbumId = albumId,
                            )
                        },
                    ) { paired ->
                        androidx.compose.runtime.key(albumId) {
                            AlbumRouteHost(albumId, navState, routeState, routeActions, padding, paired)
                        }
                    }
                } else {
                    AlbumRouteHost(albumId, navState, routeState, routeActions, padding)
                }
            }
        }
        composable(
            route = RootRouteRegistry.ALBUM_TAG_EDITOR,
            arguments = listOf(navArgument("albumId") { type = NavType.LongType }),
        ) { backStackEntry ->
            AlbumTagEditorRouteHost(
                albumId = backStackEntry.albumRouteId(),
                backStackEntry = backStackEntry,
                viewModelFactory = viewModelFactory,
                appLanguage = routeState.appState.appLanguage,
                onBack = routeActions::navigateUp,
            )
        }
        composable(
            route = RootRouteRegistry.LIBRARY_COLLECTION,
            arguments = listOf(navArgument("kind") { type = NavType.StringType }),
        ) { backStackEntry ->
            AlbumTransitionContent(this) {
                LibraryCollectionRouteHost(
                    kind = backStackEntry.libraryCollectionKindArg(),
                    routeState = routeState,
                    routeActions = routeActions,
                    padding = padding,
                    artistImageRepository = artistImageRepository,
                )
            }
        }
        composable(
            route = RootRouteRegistry.GENRE,
            arguments = listOf(navArgument("genre") { type = NavType.StringType }),
        ) { backStackEntry ->
            AlbumTransitionContent(this) {
                GenreRouteHost(backStackEntry.genreRouteArg(), routeState, routeActions, padding)
            }
        }
        composable(
            route = RootRouteRegistry.ARTIST,
            arguments = listOf(navArgument("artistName") { type = NavType.StringType }),
        ) { backStackEntry ->
            AlbumTransitionContent(this) {
                val artist = backStackEntry.artistRouteArg()
                val fromArtists = remember(backStackEntry) {
                    val previous = navState.navController.previousBackStackEntry
                    previous?.destination?.route == RootRouteRegistry.LIBRARY_COLLECTION &&
                        previous.libraryCollectionKindArg() == LibraryCollectionKind.Artists
                }
                val fromSearch = searchOrigin(backStackEntry)
                if (fromArtists || fromSearch) {
                    BrowseDetailRoute(
                        browser = {
                            if (fromSearch) SearchBrowser(backStackEntry) else LibraryCollectionRouteHost(
                                LibraryCollectionKind.Artists, routeState, routeActions, padding,
                                artistImageRepository, openedArtist = artist,
                            )
                        },
                    ) { paired ->
                        androidx.compose.runtime.key(artist) {
                            ArtistRouteHost(artist, routeState, routeActions, padding, artistImageRepository, overlayState, paired)
                        }
                    }
                } else {
                    ArtistRouteHost(artist, routeState, routeActions, padding, artistImageRepository, overlayState)
                }
            }
        }
        settingsPage(RootRouteRegistry.EQUALIZER, navState, padding.detailBottom) {
            EqualizerRouteHost(viewModelFactory, routeActions)
        }
        settingsPage(RootRouteRegistry.CROSSFADE, navState, padding.detailBottom) {
            CrossfadeRouteHost(routeActions, padding)
        }
        settingsPage(RootRouteRegistry.UPSCALER, navState, padding.detailBottom) {
            UpscalerRouteHost(routeActions, padding)
        }
        settingsPage(RootRouteRegistry.AUDIOBOOK_SETTINGS, navState, padding.detailBottom) {
            AudiobookSettingsRouteHost(routeActions, padding)
        }
        composable(RootRouteRegistry.SETTINGS) {
            SettingsRouteHost(routeState, routeActions, padding)
        }
        composable(RootRouteRegistry.MANAGE_PLAYLISTS) {
            ManagePlaylistsRouteHost(routeState, routeActions, padding)
        }
        composable(RootRouteRegistry.LIBRARY_FOLDERS) {
            LibraryFoldersRouteHost(routeState, routeActions, padding)
        }
        settingsPage(RootRouteRegistry.SERVER_SETTINGS, navState, padding.detailBottom) {
            ServerSettingsRouteHost(routeActions, padding)
        }
        settingsPage(RootRouteRegistry.NOW_PLAYING_BAR_STYLE, navState, padding.detailBottom) {
            NowPlayingBarStyleRouteHost(routeState, routeActions, padding)
        }
        settingsPage(RootRouteRegistry.HOME_LAYOUT, navState, padding.detailBottom) {
            HomeLayoutScreen(
                bottomPadding = padding.detailBottom,
                onBack = routeActions::navigateUp,
                albumMode = routeState.albumCollectionLayoutMode,
                onAlbumModeChanged = routeActions::setAlbumCollectionLayoutMode,
                barStyle = routeState.appState.nowPlayingBarStyle,
                onOpenBarStyle = routeActions::openNowPlayingBarStyle,
            )
        }
        settingsPage(RootRouteRegistry.SMART_PLAYLIST_SETTINGS, navState, padding.detailBottom) {
            SmartPlaylistSettingsRouteHost(routeActions, padding)
        }
        settingsPage(RootRouteRegistry.CHANGELOG, navState, padding.detailBottom) {
            ChangelogRouteHost(routeActions)
        }
        composable(RootRouteRegistry.ABOUT) {
            AboutRouteHost(routeActions, padding)
        }
        settingsPage(RootRouteRegistry.PRIVACY_POLICY, navState, padding.detailBottom) {
            PrivacyPolicyRouteHost(routeState, routeActions, padding)
        }
    }
}

@Composable
private fun SearchRouteHost(
    navState: RootNavigationState,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
    searchViewModel: SearchViewModel,
    editing: Boolean = false,
) {
    val paired = LocalSearchSelection.current != null
    fun select(route: String) {
        if (!editing) navState.selectSearchResultInPane(route)
    }
    val state by searchViewModel.uiState.collectAsStateWithLifecycle()
    SearchRoute(
        state = state,
        onFocusRequest = if (navState.focusSearchField && !paired) {
            { navState.focusSearchField = false }
        } else null,
        onQueryChange = searchViewModel::onQueryChange,
        onShowAllSongResultsChange = searchViewModel::onShowAllSongResultsChange,
        onSearchSongSortModeChange = searchViewModel::onSearchSongSortModeChange,
        onShowSearchSongSortOptionsChange = searchViewModel::onShowSearchSongSortOptionsChange,
        onClearSearchHistory = searchViewModel::clearSearchHistory,
        onClearQuery = searchViewModel::clearQuery,
        onResetSearchUi = searchViewModel::resetSearchUi,
        rememberArtistSearch = searchViewModel::rememberArtistSearch,
        rememberAlbumSearch = searchViewModel::rememberAlbumSearch,
        libraryAlbums = routeState.appState.library.albums,
        songsById = routeState.libraryDerivedState.songsById,
        playlists = routeState.appState.playlists,
        favoriteSongIds = routeState.appState.favoriteSongIds,
        topPadding = if (paired) 0.dp else padding.topContent,
        bottomPadding = if (paired) padding.detailBottom else padding.bottomContent,
        scrollToTopRequestVersion = if (paired) 0L else navState.searchScrollRequestVersion,
        onCloseDetail = if (paired && !editing) navState::navigateUp else null,
        onSearchActiveChanged = routeActions.onSearchActiveChanged,
        onPlaySong = { song, queue ->
            routeActions.playback.playSongQueue(
                song = song,
                queue = queue,
                sourceLabel = searchViewModel.playbackSourceLabelFor(queue, song.album),
            )
        },
        onAlbumSelected = { album, origin ->
            if (paired) select(Routes.album(album.id)) else routeActions.openAlbum(album, origin, AlbumOpenSource.SearchResults)
        },
        onArtistSelected = { if (paired) select(Routes.artist(it)) else routeActions.openArtist(it) },
        onAudiobookSelected = { if (paired) select(Routes.audiobook(it.stableKey)) else routeActions.openAudiobook(it.stableKey) },
        onPlaylistSelected = { if (paired) select(Routes.playlist(it.id)) else routeActions.openPlaylist(it.id) },
        onToggleFavorite = routeActions.playlists::toggleFavorite,
    )
}
