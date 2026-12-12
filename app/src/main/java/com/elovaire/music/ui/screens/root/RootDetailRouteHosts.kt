package elovaire.music.droidbeauty.app.ui.screens


import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import elovaire.music.droidbeauty.app.data.artist.ArtistBackdropState
import elovaire.music.droidbeauty.app.data.artist.ArtistImageReader
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.library.AudiobookDescriptionReader
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgress
import kotlinx.coroutines.CancellationException

@Composable
internal fun LibraryHubRouteHost(
    navState: RootNavigationState,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val audiobookProgressRevision by routeActions.playback.audiobookProgressRevision.collectAsStateWithLifecycle()
    val audiobookProgressByKey = remember(routeState.appState.library.audiobooks, audiobookProgressRevision) {
        routeState.appState.library.audiobooks.mapNotNull { book ->
            routeActions.playback.audiobookProgress(book.stableKey)?.let { progress ->
                book.stableKey to progress
            }
        }.toMap()
    }
    LibraryHubScreen(
        libraryState = routeState.appState.library,
        audiobookProgressByKey = audiobookProgressByKey,
        currentSongId = routeState.appState.playback.currentSong?.id.takeIf { routeState.isPlaybackActuallyPlaying },
        topPadding = padding.topContent,
        bottomPadding = padding.bottomContent,
        scrollToTopRequestVersion = navState.libraryScrollRequestVersion,
        onOpenCollection = routeActions::openLibraryCollection,
        onOpenRecentlyAdded = routeActions::openRecentlyAdded,
        onOpenAudiobooks = routeActions::openAudiobooks,
        onAudiobookSelected = { book -> routeActions.openAudiobook(book.stableKey) },
        onAlbumSelected = { album, origin ->
            routeActions.openAlbum(album, origin, AlbumOpenSource.LibraryAlbums)
        },
    )
}

@Composable
internal fun AudiobooksRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
    browserState: androidx.lifecycle.SavedStateHandle,
    openedBookKey: String? = null,
) {
    val audiobookProgressRevision by routeActions.playback.audiobookProgressRevision.collectAsStateWithLifecycle()
    val progressByBookKey = remember(routeState.appState.library.audiobooks, audiobookProgressRevision) {
        routeState.appState.library.audiobooks.mapNotNull { book ->
            routeActions.playback.audiobookProgress(book.stableKey)?.let { book.stableKey to it }
        }.toMap()
    }
    AudiobooksScreen(
        books = routeState.appState.library.audiobooks,
        progressByBookKey = progressByBookKey,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        openedBookKey = openedBookKey,
        browserState = browserState,
        onBookSelected = { book ->
            if (book.stableKey != openedBookKey) routeActions.openAudiobook(book.stableKey)
        },
        playlists = routeState.appState.playlists,
        playlistSongsById = routeState.libraryDerivedState.songsById,
        onAddSongsToPlaylist = routeActions.playlists::addSongsToPlaylist,
        onCreatePlaylist = routeActions.playlists::createPlaylist,
        onDeleteSongsFromDevice = routeActions.delete::deleteSongsFromDevice,
    )
}

@Composable
internal fun AudiobookDetailRouteHost(
    stableKey: String,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
    chapterReader: AudiobookChapterReader,
    descriptionReader: AudiobookDescriptionReader,
    paired: Boolean,
) {
    val book = routeState.appState.library.audiobooks.firstOrNull { it.stableKey == stableKey }
    if (book == null) {
        AudiobookUnavailableScreen(
            bottomPadding = padding.detailBottom,
            onBack = routeActions::navigateUp,
            isLoading = !routeState.appState.library.isAuthoritative && routeState.appState.library.errorMessage == null,
        )
        return
    }
    val progress by routeActions.playback.progressState.collectAsStateWithLifecycle()
    val audiobookSettings by routeActions.settings.appearanceSettings.audiobookSettings.collectAsStateWithLifecycle()
    val audiobookProgressRevision by routeActions.playback.audiobookProgressRevision.collectAsStateWithLifecycle()
    val savedProgress: AudiobookProgress? = remember(book.stableKey, audiobookProgressRevision) {
        routeActions.playback.audiobookProgress(book.stableKey)
    }
    val chapterLoadState by androidx.compose.runtime.produceState<AudiobookChapterLoadState>(
        initialValue = AudiobookChapterLoadState.Loading,
        key1 = book.stableKey,
        key2 = book.parts,
    ) {
        try {
            val expandedParts = expandAudiobookParts(book.parts, chapterReader)
            value = if (expandedParts.isNotEmpty() && expandedParts != book.parts) {
                AudiobookChapterLoadState.Loaded(expandedParts)
            } else {
                AudiobookChapterLoadState.UnavailableFallback
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            value = AudiobookChapterLoadState.UnavailableFallback
        }
    }
    val descriptionState by androidx.compose.runtime.produceState<AudiobookDescriptionLoadState>(
        initialValue = AudiobookDescriptionLoadState.Loading,
        key1 = book.stableKey,
        key2 = book.title,
        key3 = book.author to book.description,
    ) {
        try {
            val embeddedDescription = book.description
                ?.trim()
                ?.takeIf(String::isNotBlank)
            value = (embeddedDescription ?: descriptionReader.description(book))
                ?.let(AudiobookDescriptionLoadState::Loaded)
                ?: AudiobookDescriptionLoadState.Unavailable
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            value = AudiobookDescriptionLoadState.Unavailable
        }
    }
    val displayedBook = remember(book, chapterLoadState) {
        (chapterLoadState as? AudiobookChapterLoadState.Loaded)
            ?.parts
            ?.let { book.copy(parts = it) }
            ?: book
    }
    AudiobookDetailScreen(
        book = displayedBook,
        paired = paired,
        currentSongId = routeState.appState.playback.currentSong?.id,
        isPlaying = routeState.appState.playback.isPlaying,
        progressMs = progress.positionMs,
        savedProgress = savedProgress,
        descriptionState = descriptionState,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onOpenTagEditor = { routeActions.openAudiobookTagEditor(book.stableKey) },
        onPlay = { part, resume ->
            routeActions.playback.playAudiobook(
                displayedBook,
                part,
                resume = resume && audiobookSettings.resumePlayback,
                rewindOnResumeSeconds = if (audiobookSettings.rewindOnResume) audiobookSettings.rewindSeconds else 0,
            )
        },
        onStartOver = {
            displayedBook.parts.firstOrNull()?.let { routeActions.playback.playAudiobook(displayedBook, it, resume = false) }
        },
    )
}

internal suspend fun expandAudiobookParts(
    parts: List<AudiobookPart>,
    chapterReader: AudiobookChapterReader,
): List<AudiobookPart> {
    return buildList {
        parts.forEach { part ->
            val chapters = chapterReader.chapters(part.song)
            if (chapters.isEmpty()) {
                add(part)
            } else {
                chapters.forEach { chapter ->
                    add(
                        AudiobookPart(
                            song = part.song,
                            number = size + 1,
                            titleOverride = chapter.title,
                            startMs = chapter.startMs,
                            endMs = chapter.endMs,
                        ),
                    )
                }
            }
        }
    }
}

private sealed interface AudiobookChapterLoadState {
    data object Loading : AudiobookChapterLoadState
    data class Loaded(val parts: List<AudiobookPart>) : AudiobookChapterLoadState
    data object UnavailableFallback : AudiobookChapterLoadState
}

internal sealed interface AudiobookDescriptionLoadState {
    data object Loading : AudiobookDescriptionLoadState
    data class Loaded(val text: String) : AudiobookDescriptionLoadState
    data object Unavailable : AudiobookDescriptionLoadState
}

@Composable
internal fun AlbumRouteHost(
    albumId: Long?,
    navState: RootNavigationState,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
    paired: Boolean = false,
) {
    val appState = routeState.appState
    val libraryState = routeState.appState.library
    val album = rememberRoutedAlbum(albumId, libraryState.albums, routeState.libraryDerivedState.albumsById)
    val previousRoute = navState.navController.previousBackStackEntry?.destination?.route
    AlbumScreen(
        album = album,
        paired = paired,
        albumLookupComplete = libraryState.isAuthoritative,
        albumLookupFailed = libraryState.errorMessage != null,
        removingSongIds = libraryState.removingSongIds,
        favoriteSongIds = appState.favoriteSongIds,
        currentSongId = routeState.appState.playback.currentSong?.id,
        isCurrentSongPlaying = routeState.isPlaybackActuallyPlaying,
        bottomPadding = padding.detailBottom,
        collapsedTopBarTitle = detailFallbackTitle(previousRoute, appState.appLanguage),
        onBack = routeActions::navigateUp,
        onOpenTagEditor = { selectedAlbum -> routeActions.openTagEditor(selectedAlbum.id) },
        onPlayAlbum = { selectedAlbum -> routeActions.playback.playAlbum(selectedAlbum) },
        onShuffleAlbum = { selectedAlbum -> routeActions.playback.playAlbum(selectedAlbum, shuffle = true) },
        onSongSelected = { selectedSong, songs ->
            routeActions.playback.playSongQueue(
                song = selectedSong,
                queue = songs,
                sourceLabel = album?.title ?: selectedSong.album,
            )
        },
        onArtistSelected = routeActions::openArtist,
        playlists = appState.playlists,
        onAddSongsToPlaylist = routeActions.playlists::addSongsToPlaylist,
        onCreatePlaylist = routeActions.playlists::createPlaylist,
        playlistSongsById = routeState.libraryDerivedState.songsById,
        onDeleteSongsFromDevice = routeActions.delete::deleteSongsFromDevice,
        onToggleFavorite = routeActions.playlists::toggleFavorite,
        onSetAlbumFavorite = routeActions.playlists::setSongsFavorite,
    )
}

@Composable
internal fun rememberRoutedAlbum(albumId: Long?, albums: List<Album>, albumsById: Map<Long, Album>): Album? {
    var routedSongIds by rememberSaveable(albumId) { mutableStateOf(arrayListOf<Long>()) }
    val routedIdSet = remember(routedSongIds) { routedSongIds.toSet() }
    val album = resolveRoutedAlbum(albumId, albums, albumsById, routedIdSet)
    LaunchedEffect(album?.id, album?.songs) {
        album?.songs?.mapTo(ArrayList(), Song::id)?.let { ids ->
            if (routedSongIds != ids) routedSongIds = ids
        }
    }
    return album
}

@Composable
internal fun LibraryCollectionRouteHost(
    kind: LibraryCollectionKind,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
    artistImageRepository: ArtistImageReader,
    openedAlbumId: Long? = null,
    openedArtist: String? = null,
) {
    val appState = routeState.appState
    LibraryCollectionScreen(
        kind = kind,
        openedAlbumId = openedAlbumId,
        openedArtist = openedArtist,
        libraryState = routeState.appState.library,
        playlists = appState.playlists,
        songPlayCounts = appState.songPlayCounts,
        favoriteSongIds = appState.favoriteSongIds,
        albumCollectionLayoutMode = routeState.albumCollectionLayoutMode,
        songCollectionLayoutMode = if (appState.songCollectionGridEnabled) AlbumLayoutMode.Grid else AlbumLayoutMode.Compact,
        albumSortMode = appState.albumCollectionSortModeName.toAlbumSortMode(),
        songSortMode = appState.songCollectionSortModeName.toSongSortMode(),
        artistImageRepository = artistImageRepository,
        currentSongId = routeState.appState.playback.currentSong?.id,
        isCurrentSongPlaying = routeState.isPlaybackActuallyPlaying,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onAlbumSelected = { album, origin ->
            routeActions.openAlbum(album, origin, AlbumOpenSource.LibraryAlbums)
        },
        onAddAlbumToQueue = routeActions::enqueueAlbum,
        onSongSelected = { song, queue ->
            if (kind == LibraryCollectionKind.Songs) {
                routeActions.playback.playAllSongs(song, queue)
            } else {
                routeActions.playback.playSongQueue(song, queue)
            }
        },
        onToggleFavorite = routeActions.playlists::toggleFavorite,
        onAddAlbumToPlaylist = routeActions.playlists::addAlbumToPlaylist,
        onCreatePlaylist = routeActions.playlists::createPlaylist,
        playlistSongsById = routeState.libraryDerivedState.songsById,
        onSetAlbumFavorite = routeActions.playlists::setSongsFavorite,
        onDeleteAlbumFromDevice = routeActions.delete::deleteAlbumFromDevice,
        onAlbumCollectionLayoutModeChanged = routeActions::setAlbumCollectionLayoutMode,
        onSongCollectionLayoutModeChanged = routeActions::setSongCollectionLayoutMode,
        onAlbumSortModeChanged = routeActions::setAlbumSortMode,
        onSongSortModeChanged = routeActions::setSongSortMode,
        onGenreSelected = routeActions::openGenre,
        onArtistSelected = routeActions::openArtist,
    )
}

@Composable
internal fun RecentlyAddedRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val library = routeState.appState.library
    val nowSeconds = System.currentTimeMillis() / 1_000L
    val recentAlbums = remember(library.albums, nowSeconds) {
        recentlyAddedAlbumsFor(library, nowSeconds = nowSeconds)
    }
    RecentlyAddedAlbumsScreen(
        albums = recentAlbums,
        playlists = routeState.appState.playlists,
        playlistSongsById = routeState.libraryDerivedState.songsById,
        favoriteSongIds = routeState.appState.favoriteSongIds,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onAlbumSelected = { album, origin -> routeActions.openAlbum(album, origin, AlbumOpenSource.LibraryAlbums) },
        onAddAlbumToQueue = routeActions::enqueueAlbum,
        onAddAlbumToPlaylist = routeActions.playlists::addAlbumToPlaylist,
        onCreatePlaylist = routeActions.playlists::createPlaylist,
        onSetAlbumFavorite = routeActions.playlists::setSongsFavorite,
        onDeleteAlbumFromDevice = routeActions.delete::deleteAlbumFromDevice,
    )
}

@Composable
internal fun GenreRouteHost(
    genre: String,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val appState = routeState.appState
    GenreAlbumsScreen(
        genre = genre,
        libraryState = routeState.appState.library,
        playlists = appState.playlists,
        layoutMode = routeState.albumCollectionLayoutMode,
        sortMode = appState.albumCollectionSortModeName.toAlbumSortMode(),
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onLayoutModeChanged = routeActions::setAlbumCollectionLayoutMode,
        onSortModeChanged = routeActions::setAlbumSortMode,
        onAlbumSelected = { album, origin ->
            routeActions.openAlbum(album, origin, AlbumOpenSource.GenreDetail)
        },
        onAddAlbumToQueue = routeActions::enqueueAlbum,
        onAddAlbumToPlaylist = routeActions.playlists::addAlbumToPlaylist,
        onCreatePlaylist = routeActions.playlists::createPlaylist,
        playlistSongsById = routeState.libraryDerivedState.songsById,
        favoriteSongIds = appState.favoriteSongIds,
        onSetAlbumFavorite = routeActions.playlists::setSongsFavorite,
        onDeleteAlbumFromDevice = routeActions.delete::deleteAlbumFromDevice,
    )
}

@Composable
internal fun ArtistRouteHost(
    artistName: String,
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
    artistImageRepository: ArtistImageReader,
    overlayState: RootOverlayStateHolder,
    paired: Boolean = false,
) {
    val appState = routeState.appState
    val normalizedArtist = artistName.ifBlank { "Unknown Artist" }
    val artistSongs = remember(normalizedArtist, routeState.appState.library.songs) {
        routeState.appState.library.songs.filter { song ->
            song.mediaKind == AudioMediaKind.Music &&
            song.libraryArtistName().equals(normalizedArtist, ignoreCase = true)
        }
    }
    val artistAlbums = remember(normalizedArtist, routeState.appState.library.albums) {
        artistAlbumsFor(routeState.appState.library.albums, normalizedArtist)
    }
    val artistBackdropState by remember(normalizedArtist, artistSongs, artistAlbums, artistImageRepository) {
        artistImageRepository.backdropState(normalizedArtist, artistSongs, artistAlbums)
    }.collectAsStateWithLifecycle(
        initialValue = ArtistBackdropState.Fallback(
            localArtworkUri = artistAlbums.firstOrNull { it.artUri != null }?.artUri
                ?: artistSongs.firstOrNull { it.artUri != null }?.artUri,
            artistKey = normalizedArtist,
        ),
    )
    ArtistDetailScreen(
        artistName = artistName,
        paired = paired,
        artistSongs = artistSongs,
        artistAlbums = artistAlbums,
        artistBackdropState = artistBackdropState,
        onOpenArtistInfo = overlayState::openArtistInfo,
        songPlayCounts = appState.songPlayCounts,
        favoriteSongIds = appState.favoriteSongIds,
        currentSongId = routeState.appState.playback.currentSong?.id,
        isCurrentSongPlaying = routeState.isPlaybackActuallyPlaying,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onSongSelected = { song, queue ->
            routeActions.playback.playSongQueue(song, queue, sourceLabel = artistName)
        },
        onPlayArtist = { songs ->
            songs.firstOrNull()?.let { song ->
                routeActions.playback.playSongQueue(song, songs, sourceLabel = artistName)
            }
        },
        onShuffleArtist = { songs ->
            val shuffledSongs = songs.shuffled()
            shuffledSongs.firstOrNull()?.let { song ->
                routeActions.playback.playSongQueue(song, shuffledSongs, sourceLabel = artistName)
            }
        },
        onAlbumSelected = { album, origin ->
            routeActions.openAlbum(album, origin, AlbumOpenSource.ArtistDetail)
        },
        onToggleFavorite = routeActions.playlists::toggleFavorite,
    )
}

@Composable
internal fun EqualizerRouteHost(
    viewModelFactory: ElovaireViewModelFactory,
    routeActions: RootRouteActions,
) {
    val equalizerViewModel: EqualizerViewModel = viewModel(factory = viewModelFactory)
    val equalizerUiState by equalizerViewModel.uiState.collectAsStateWithLifecycle()
    val customPresets by equalizerViewModel.customPresets.collectAsStateWithLifecycle()
    EqualizerScreen(
        settings = equalizerUiState.toEqSettings(),
        selectedPresetName = equalizerUiState.presetName,
        customPresets = customPresets,
        equalizerEnabled = equalizerUiState.enabled,
        onBack = routeActions::navigateUp,
        onBandChanged = equalizerViewModel::updateBand,
        onPreampChanged = equalizerViewModel::updatePreamp,
        onBassChanged = equalizerViewModel::updateBass,
        onMidrangeChanged = equalizerViewModel::updateMidrange,
        onTrebleChanged = equalizerViewModel::updateTreble,
        onHarmonicEnabledChanged = equalizerViewModel::updateHarmonicEnabled,
        onHarmonicAmountChanged = equalizerViewModel::updateHarmonicAmount,
        onSpaciousnessChanged = equalizerViewModel::updateSpaciousness,
        onSpaciousnessModeChanged = equalizerViewModel::updateSpaciousnessMode,
        onReverbDurationChanged = equalizerViewModel::updateReverbDuration,
        onReverbProfileChanged = equalizerViewModel::updateReverbProfile,
        onResetReverb = equalizerViewModel::resetReverb,
        onApplyPreset = equalizerViewModel::applyPreset,
        onSaveCustomPreset = equalizerViewModel::saveCustomPreset,
        onDeleteCustomPreset = equalizerViewModel::deleteCustomPreset,
        onReset = equalizerViewModel::resetEffects,
    )
}

@Composable
internal fun SettingsRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val settings = routeActions.settings.appearanceSettings
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val textSizePreset by settings.textSizePreset.collectAsStateWithLifecycle()
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle()
    val eqSettings by settings.eqSettings.collectAsStateWithLifecycle()
    val keepScreenAwake by settings.keepScreenAwake.collectAsStateWithLifecycle()
    val volumeNormalizationEnabled by settings.volumeNormalizationEnabled.collectAsStateWithLifecycle()
    val onlineLyricsPreferenceEnabled by settings.onlineLyricsEnabled.collectAsStateWithLifecycle()
    val onlineServicesEnabled by settings.onlineServicesEnabled.collectAsStateWithLifecycle()
    val onlineLyricsEnabled = onlineLyricsPreferenceEnabled && onlineServicesEnabled
    val upscalerSettings by settings.upscalerSettings.collectAsStateWithLifecycle()
    val playbackOutput by routeActions.playback.nowPlayingState.collectAsStateWithLifecycle()
    val crossfadeDurationMs by settings.crossfadeDurationMs.collectAsStateWithLifecycle()
    val crossfadeSilenceThresholdDb by settings.crossfadeSilenceThresholdDb.collectAsStateWithLifecycle()
    SettingsScreen(
        themeMode = themeMode,
        textSizePreset = textSizePreset,
        appLanguage = appLanguage,
        eqSettings = eqSettings,
        libraryScanIsLoading = routeState.appState.library.isLoading,
        libraryScanProgress = routeState.appState.library.scanProgress,
        libraryScanError = routeState.appState.library.errorMessage,
        libraryScanPermissionGranted = routeState.appState.library.permissionGranted,
        libraryContentRevision = routeState.appState.library.contentRevision,
        keepScreenAwake = keepScreenAwake,
        volumeNormalizationEnabled = volumeNormalizationEnabled,
        onlineLyricsEnabled = onlineLyricsEnabled,
        crossfadeDurationMs = crossfadeDurationMs,
        crossfadeSilenceThresholdDb = crossfadeSilenceThresholdDb,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onThemeModeSelected = routeActions.settings::setThemeMode,
        onTextSizePresetSelected = routeActions.settings::setTextSizePreset,
        onAppLanguageSelected = routeActions.settings::setAppLanguage,
        onKeepScreenAwakeChanged = routeActions.settings::setKeepScreenAwake,
        onVolumeNormalizationChanged = routeActions.settings::setVolumeNormalizationEnabled,
        onOnlineLyricsChanged = routeActions.settings::setOnlineLyricsEnabled,
        onOpenEqualizer = routeActions::openEqualizer,
        onOpenCrossfade = routeActions::openCrossfade,
        onOpenUpscaler = routeActions::openUpscaler,
        upscalerSettings = upscalerSettings,
        upscalerUnavailableAfterSinkError = playbackOutput.upscalerUnavailableAfterSinkError,
        effectiveUpscalerFactor = playbackOutput.effectiveUpscalerFactor,
        onOpenAudiobookSettings = routeActions::openAudiobookSettings,
        onOpenLibraryFolders = routeActions::openLibraryFolders,
        onOpenServerSettings = routeActions::openServerSettings,
        onOpenManagePlaylists = routeActions::openManagePlaylists,
        onOpenSmartPlaylistSettings = routeActions::openSmartPlaylistSettings,
        onOpenNowPlayingBarStyle = routeActions::openNowPlayingBarStyle,
        onOpenHomeLayout = routeActions::openHomeLayout,
        onOpenPrivacyPolicy = routeActions::openPrivacyPolicy,
        onOpenChangelog = routeActions::openChangelog,
        onScanLibrary = routeActions::refreshLibrary,
        updateController = routeActions.updateController,
    )
}

@Composable
internal fun ServerSettingsRouteHost(routeActions: RootRouteActions, padding: RootRoutePadding) {
    ServerSettingsScreen(routeActions.settings.serverSettings, padding.detailBottom, routeActions::navigateUp)
}

@Composable
internal fun NowPlayingBarStyleRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val settings = routeActions.settings.appearanceSettings
    val nowPlayingBarStyle by settings.nowPlayingBarStyle.collectAsStateWithLifecycle()
    NowPlayingBarStyleScreen(
        selectedStyle = nowPlayingBarStyle,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onStyleSelected = routeActions.settings::setNowPlayingBarStyle,
    )
}

@Composable
internal fun CrossfadeRouteHost(
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val settings = routeActions.settings.appearanceSettings
    val durationMs by settings.crossfadeDurationMs.collectAsStateWithLifecycle()
    val silenceThresholdDb by settings.crossfadeSilenceThresholdDb.collectAsStateWithLifecycle()
    CrossfadeScreen(
        durationMs = durationMs,
        silenceThresholdDb = silenceThresholdDb,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onDurationChanged = routeActions.settings::setCrossfadeDurationMs,
        onSilenceThresholdChanged = routeActions.settings::setCrossfadeSilenceThresholdDb,
    )
}

@Composable
internal fun UpscalerRouteHost(routeActions: RootRouteActions, padding: RootRoutePadding) {
    val settings by routeActions.settings.appearanceSettings.upscalerSettings.collectAsStateWithLifecycle()
    val playbackOutput by routeActions.playback.nowPlayingState.collectAsStateWithLifecycle()
    UpscalerScreen(
        settings, padding.detailBottom, routeActions::navigateUp, routeActions.settings::setUpscalerSettings,
        unavailableAfterSinkError = playbackOutput.upscalerUnavailableAfterSinkError,
        appliedFactor = playbackOutput.effectiveUpscalerFactor,
    )
}

@Composable
internal fun AudiobookSettingsRouteHost(
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val settings = routeActions.settings.appearanceSettings
    val audiobookSettings by settings.audiobookSettings.collectAsStateWithLifecycle()
    val playbackSpeed by settings.audiobookPlaybackSpeed.collectAsStateWithLifecycle()
    AudiobookSettingsScreen(
        settings = audiobookSettings,
        playbackSpeed = playbackSpeed,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onRewindChanged = routeActions.settings::setAudiobookRewindSeconds,
        onForwardChanged = routeActions.settings::setAudiobookForwardSeconds,
        onResumePlaybackChanged = routeActions.settings::setAudiobookResumePlayback,
        onPlaybackSpeedChanged = routeActions.settings::setAudiobookPlaybackSpeed,
        onRewindOnResumeChanged = routeActions.settings::setAudiobookRewindOnResume,
    )
}

@Composable
internal fun SmartPlaylistSettingsRouteHost(
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val settings = routeActions.settings.appearanceSettings
    val enabledTypes by settings.smartPlaylistEnabledTypes.collectAsStateWithLifecycle()
    val maxSongs by settings.smartPlaylistMaxSongs.collectAsStateWithLifecycle()
    SmartPlaylistSettingsScreen(
        enabledTypes = enabledTypes,
        maxSongs = maxSongs,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onTypeEnabledChanged = routeActions.settings::setSmartPlaylistEnabled,
        onMaxSongsChanged = routeActions.settings::setSmartPlaylistMaxSongs,
    )
}

@Composable
internal fun LibraryFoldersRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val libraryFolders by routeActions.libraryFolders.collectAsStateWithLifecycle()
    val networkSources by routeActions.networkSources.collectAsStateWithLifecycle()
    val networkProbeResults by routeActions.networkProbeResults.collectAsStateWithLifecycle()
    LibraryFoldersScreen(
        appLanguage = routeState.appState.appLanguage,
        folders = libraryFolders,
        networkSources = networkSources,
        networkProbeResults = networkProbeResults,
        songs = routeState.appState.library.songs,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onAddFolder = routeActions::addLibraryFolder,
        onAddNetworkSource = routeActions::addNetworkSource,
        onRemoveFolder = routeActions::removeLibraryFolder,
        onRemoveNetworkSource = routeActions::removeNetworkSource,
        onRefresh = routeActions::refreshLibrary,
        onListJellyfinLibraries = routeActions::jellyfinLibraries,
        onInspectSftpHost = routeActions::inspectSftpHost,
        onCheckOpenSubsonicApiKey = routeActions::supportsOpenSubsonicApiKey,
        onResolveOpenSubsonicApiKey = routeActions::resolveOpenSubsonicApiKey,
    )
}

@Composable
internal fun ManagePlaylistsRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val networkSources by routeActions.networkSources.collectAsStateWithLifecycle()
    ManagePlaylistsScreen(
        appLanguage = routeState.appState.appLanguage,
        playlists = routeState.appState.playlists,
        songsById = routeState.libraryDerivedState.songsById,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onImportPlaylists = routeActions::importPlaylists,
        serverSources = networkSources,
        serverPlaylistActions = routeActions.serverPlaylistActions,
    )
}

@Composable
internal fun ChangelogRouteHost(
    routeActions: RootRouteActions,
) {
    ChangelogScreen(
        releases = rememberChangelogReleases(),
        onBack = routeActions::navigateUp,
    )
}

@Composable
internal fun AboutRouteHost(
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    AboutScreen(
        onBack = routeActions::navigateUp,
        bottomPadding = padding.detailBottom,
    )
}

@Composable
internal fun PrivacyPolicyRouteHost(
    routeState: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    PrivacyPolicyScreen(
        appLanguage = routeState.appState.appLanguage,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
    )
}
