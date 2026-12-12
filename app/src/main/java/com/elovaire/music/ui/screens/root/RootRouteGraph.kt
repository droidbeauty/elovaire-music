package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import elovaire.music.droidbeauty.app.data.artist.ArtistImageReader
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.library.AudiobookDescriptionReader
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions

@Composable
@Suppress("LongMethod")
internal fun RootRouteGraph(
    navState: RootNavigationState,
    motionTransitions: MotionTransitions,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    overlayState: RootOverlayStateHolder,
    padding: RootRoutePadding,
    searchViewModel: SearchViewModel,
    viewModelFactory: ElovaireViewModelFactory,
    artistImageRepository: ArtistImageReader,
    audiobookChapterReader: AudiobookChapterReader,
    audiobookDescriptionReader: AudiobookDescriptionReader,
    modifier: Modifier = Modifier,
) {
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
                // Share the originating collection's preferences, but never borrow a search or home entry.
                val browserOwner = remember(backStackEntry) {
                    navState.navController.previousBackStackEntry
                        ?.takeIf { it.destination.route == RootRouteRegistry.AUDIOBOOKS }
                        ?: backStackEntry
                }
                BrowseDetailRoute(
                    browser = { AudiobooksRouteHost(routeState, routeActions, padding, browserOwner.savedStateHandle, bookKey) },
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
                SearchRouteHost(navState, routeState, routeActions, padding, searchViewModel)
            }
        }
        composable(
            route = RootRouteRegistry.PLAYLIST,
            arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.playlistRouteId()
            PlaylistBrowseRoute(backStackEntry, navState, routeState, padding) { paired, onEditing ->
                PlaylistDetailRouteHost(id, routeState, routeActions, padding, paired, onEditing)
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
            AlbumTransitionContent(this) {
                val albumId = backStackEntry.albumRouteId()
                val fromAlbums = remember(backStackEntry) {
                    val previous = navState.navController.previousBackStackEntry
                    previous?.destination?.route == RootRouteRegistry.LIBRARY_COLLECTION &&
                        previous.libraryCollectionKindArg() == LibraryCollectionKind.Albums
                }
                if (fromAlbums) {
                    BrowseDetailRoute(
                        browser = {
                            LibraryCollectionRouteHost(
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
                if (fromArtists) {
                    BrowseDetailRoute(
                        browser = {
                            LibraryCollectionRouteHost(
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
        composable(RootRouteRegistry.EQUALIZER) {
            EqualizerRouteHost(viewModelFactory, routeActions)
        }
        composable(RootRouteRegistry.CROSSFADE) {
            CrossfadeRouteHost(routeActions, padding)
        }
        composable(RootRouteRegistry.UPSCALER) {
            UpscalerRouteHost(routeActions, padding)
        }
        composable(RootRouteRegistry.AUDIOBOOK_SETTINGS) {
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
        composable(RootRouteRegistry.SERVER_SETTINGS) {
            ServerSettingsRouteHost(routeActions, padding)
        }
        composable(RootRouteRegistry.NOW_PLAYING_BAR_STYLE) {
            NowPlayingBarStyleRouteHost(routeState, routeActions, padding)
        }
        composable(RootRouteRegistry.HOME_LAYOUT) {
            HomeLayoutScreen(bottomPadding = padding.detailBottom, onBack = routeActions::navigateUp)
        }
        composable(RootRouteRegistry.SMART_PLAYLIST_SETTINGS) {
            SmartPlaylistSettingsRouteHost(routeActions, padding)
        }
        composable(RootRouteRegistry.CHANGELOG) {
            ChangelogRouteHost(routeActions)
        }
        composable(RootRouteRegistry.ABOUT) {
            AboutRouteHost(routeActions, padding)
        }
        composable(RootRouteRegistry.PRIVACY_POLICY) {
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
) {
    SearchRoute(
        viewModel = searchViewModel,
        libraryState = routeState.appState.library,
        playlists = routeState.appState.playlists,
        favoriteSongIds = routeState.appState.favoriteSongIds,
        topPadding = padding.topContent,
        bottomPadding = padding.bottomContent,
        scrollToTopRequestVersion = navState.searchScrollRequestVersion,
        onSearchActiveChanged = routeActions.onSearchActiveChanged,
        onPlaySong = { song, queue ->
            routeActions.playback.playSongQueue(
                song = song,
                queue = queue,
                sourceLabel = searchViewModel.playbackSourceLabelFor(queue, song.album),
            )
        },
        onAlbumSelected = { album, origin ->
            routeActions.openAlbum(album, origin, AlbumOpenSource.SearchResults)
        },
        onArtistSelected = routeActions::openArtist,
        onAudiobookSelected = { book -> routeActions.openAudiobook(book.stableKey) },
        onPlaylistSelected = { playlist -> routeActions.openPlaylist(playlist.id) },
        onToggleFavorite = routeActions.playlists::toggleFavorite,
    )
}
