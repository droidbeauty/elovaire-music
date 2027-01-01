package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.test.click

import android.net.Uri
import android.graphics.Bitmap
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import elovaire.music.droidbeauty.app.data.artwork.invalidateArtworkCaches
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.localizedPlaylistCreateError
import elovaire.music.droidbeauty.app.ui.i18n.playlistAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionInteractionsTest {
    @Test
    fun gridStopsAtFourthAlbumWhilePickerAndDetailKeepAllOccurrences() {
        val catalog = songs.associateBy(Song::id)
        var reads = 0
        val counted = object : Map<Long, Song> by catalog {
            override fun get(key: Long): Song? {
                reads++
                return catalog[key]
            }
        }
        val early = List(10_000) { it % 4 + 1L }
        val late = listOf(0L, 3L, 3L, 2L, 0L, 1L, 4L)
        for (ids in listOf(late.dropLast(1), late, early)) {
            val playlist = Playlist(42L, "Ordered", ids)
            val playable = ids.mapNotNull(catalog::get)
            val artwork = playable.distinctBy(Song::albumId).take(4)
            reads = 0
            val row = buildPlaylistRowModels(listOf(playlist), counted).single()
            val gridReads = reads
            assertEquals(artwork, row.previewSongs)
            reads = 0
            val picker = buildPlaylistPickerRowModels(listOf(playlist), counted).single()
            assertEquals(ids.size, reads)
            assertEquals(artwork, picker.previewSongs)
            assertEquals(playable.sumOf(Song::durationMs), picker.durationMs)
            val detail = buildPlaylistDetailState(playlist, catalog)
            assertEquals(playable, detail.songs)
            assertEquals(ids.filterNot(catalog::containsKey), detail.missingSongIds)
            assertEquals(if (ids === early) 4 else ids.size, gridReads)
        }
    }

    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()
    private val songs = (1L..60L).map { id ->
        Song(
            id = id, title = "Track ${id.toString().padStart(2, '0')}", isExplicit = false,
            artist = "Artist ${id.toString().padStart(2, '0')}", album = "Album ${id.toString().padStart(2, '0')}",
            releaseYear = null, genre = "", audioFormat = "mp3", audioQuality = null,
            fileName = "$id.mp3", albumId = id, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = id, uri = Uri.parse("content://collection-fixture/$id"), artUri = null,
        )
    }

    @Test
    fun interruptedEditRestoresSongClickAndRemovesHandle() {
        val editing = mutableStateOf(false)
        var plays = 0
        setContent {
            PlaylistSongRow(
                song = songs.first(),
                isFavorite = false,
                editMode = editing.value,
                onClick = { plays++ },
                onToggleFavorite = {},
            )
        }
        val handle = rule.onNodeWithContentDescription("Reorder song")
        handle.assertDoesNotExist()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { editing.value = true }
        rule.mainClock.advanceTimeBy(48)
        rule.runOnIdle { editing.value = false }
        rule.mainClock.advanceTimeBy(16)
        rule.runOnIdle { editing.value = true }
        rule.mainClock.autoAdvance = true
        handle.assertIsDisplayed()
        rule.runOnIdle { editing.value = false }
        handle.assertDoesNotExist()
        rule.onNodeWithText(songs.first().title).performClick()
        rule.runOnIdle { assertEquals(1, plays) }
    }

    @Test
    fun artistGalleryOpensCorrectAlbumAfterScrollingToEitherEnd() {
        val albums = songs.map(::album)
        val opened = mutableListOf<Long>()
        setContent {
            ArtistAlbumGallery(albums, onAlbumSelected = { album, _ -> opened.add(album.id) })
        }
        for (index in listOf(albums.lastIndex, 0)) {
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
            rule.onNodeWithText(albums[index].title).assertIsDisplayed().performClick()
        }
        rule.runOnIdle { assertEquals(listOf(albums.last().id, albums.first().id), opened) }
    }

    @Test
    fun hiddenPickerSkipsSongLookupsAndOnlyBuildsEditablePreviewsWhenOpened() {
        val visible = mutableStateOf(false)
        val catalog = songs.associateBy(Song::id)
        val reads = mutableListOf<Long>()
        val counted = object : Map<Long, Song> by catalog {
            override fun get(key: Long): Song? {
                reads.add(key)
                return catalog[key]
            }
        }
        val playlists = listOf(
            Playlist(1L, "System", listOf(1L), isSystem = true),
            Playlist(2L, "User", listOf(2L, 3L)),
        )
        setContent {
            AddToPlaylistPickerDialog(
                visible = visible.value,
                playlists = playlists,
                playlistSongsById = counted,
                onDismiss = {},
                onPlaylistSelected = { PlaylistMutationResult.Success(it) },
            )
        }
        rule.runOnIdle {
            assertTrue(reads.isEmpty())
            visible.value = true
        }
        rule.onNodeWithText("User").assertIsDisplayed()
        rule.onNodeWithText("System").assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf(2L, 3L), reads) }
    }

    @Test
    fun playlistPickerHasOneCreateActionAndOnlyOffersAddForAnAvailablePlaylist() {
        val playlists = mutableStateOf(emptyList<Playlist>())
        var addedTo: Long? = null
        setContent {
            AddToPlaylistPickerDialog(
                visible = true,
                playlists = playlists.value,
                playlistSongsById = emptyMap(),
                onDismiss = {},
                onPlaylistSelected = {
                    addedTo = it
                    PlaylistMutationResult.Success(it)
                },
                onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
            )
        }
        val add = rule.onNode(hasClickAction() and hasText("Add to playlist"))
        rule.onNodeWithText("No playlists yet").assertIsDisplayed()
        rule.onNodeWithText("New playlist").assertIsEnabled()
        add.assertDoesNotExist()
        rule.runOnIdle { playlists.value = listOf(Playlist(42L, "Evening", emptyList())) }
        rule.onNodeWithText("No playlists yet").assertDoesNotExist()
        add.assertIsDisplayed()
        val playlist = rule.onNodeWithText("Evening")
        playlist.assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        playlist.assertIsSelected()
        add.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { assertEquals(42L, addedTo) }
    }

    @Test
    fun playlistCreationExceptionDisplaysLocalizedFailure() {
        var submitted: String? = null
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    PlaylistCreateFullScreenLayer(
                        visible = true,
                        surfaceId = "failure-test",
                        onDismiss = {},
                        onCreatePlaylist = {
                            submitted = it
                            CompletableDeferred<PlaylistMutationResult>().apply {
                                completeExceptionally(IllegalStateException())
                            }
                        },
                        onCreated = {},
                    )
                }
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("Test playlist")
        // The keyboard moves the bottom action independently of the Compose clock.
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).waitForIdle()
        rule.onNodeWithText(rootUiCopy(AppLanguage.Polish).createPlaylistButton)
            .assertIsDisplayed().assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals("Test playlist", submitted) }
        rule.onNodeWithText(localizedPlaylistCreateError("User-data operation failed.", AppLanguage.Polish))
            .assertIsDisplayed()
    }

    @Test
    fun recentlyAddedLongPressEntersSelectionAndDeletesOnlySelectedAlbums() {
        var opened = 0
        var deletedIds = emptyList<Long>()
        setContent {
            RecentlyAddedAlbumsScreen(
                albums = songs.map(::album), playlists = emptyList(), playlistSongsById = songs.associateBy(Song::id),
                favoriteSongIds = emptySet(), bottomPadding = 0.dp, onBack = {},
                onAlbumSelected = { _, _ -> opened++ }, onAddAlbumToQueue = {},
                onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = { deletedIds = it.songs.map(Song::id) },
            )
        }
        // The list can restore a previous visit when these scenarios share a process.
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        rule.onNodeWithText("Album 01").performTouchInput { longClick() }
        rule.onNodeWithText("Add to playlist").assertIsDisplayed()
        rule.onNodeWithText("Album 02").performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.runOnIdle {
            assertEquals(listOf(1L, 2L), deletedIds)
            assertEquals(0, opened)
        }
        rule.onNodeWithText("Album 01").performClick()
        rule.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun recentlyAddedSearchRemainsUsableAfterScrolling() {
        setContent {
            RecentlyAddedAlbumsScreen(
                albums = songs.map(::album), playlists = emptyList(), playlistSongsById = songs.associateBy(Song::id),
                favoriteSongIds = emptySet(), bottomPadding = 0.dp, onBack = {}, onAlbumSelected = { _, _ -> },
                onAddAlbumToQueue = {}, onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = {},
            )
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        rule.onNode(hasSetTextAction()).performTextInput("42")
        rule.onNodeWithText("Album 42").assertIsDisplayed()
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.onNodeWithText("60 albums").assertIsDisplayed()
    }

    @Test
    fun recentlyAddedSelectionUsesPolishPluralInPlaylistDialog() {
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.Polish) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    RecentlyAddedAlbumsScreen(
                        albums = songs.take(5).map(::album), playlists = emptyList(),
                        playlistSongsById = songs.associateBy(Song::id), favoriteSongIds = emptySet(),
                        bottomPadding = 0.dp, onBack = {}, onAlbumSelected = { _, _ -> }, onAddAlbumToQueue = {},
                        onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                        onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = {},
                    )
                }
            }
        }
        rule.onNodeWithText("Album 01").performTouchInput { longClick() }
        (1..4).forEach { index ->
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
            rule.onNodeWithText("Album ${(index + 1).toString().padStart(2, '0')}").performClick()
        }
        rule.onNodeWithText(uiPhrase(AppLanguage.Polish, UiPhrase.AddToPlaylist)).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("5 albumów wybranych • 5 utworów", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun songPickerScrollsItsLastTrackAboveThePlayerAndNavigation() {
        val reserved = 184.dp
        setContent {
            AddSongsToPlaylistOverlay(
                songs, emptySet(), bottomPadding = reserved, onDismiss = {}, onAddSongs = {},
            )
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(songs.lastIndex)
        val bottom = rule.onNodeWithTag("collection_fixture").getUnclippedBoundsInRoot().bottom
        val lastTrack = rule.onNodeWithText("Track 60", useUnmergedTree = true)
        lastTrack.assertIsDisplayed()
        assertTrue(lastTrack.getUnclippedBoundsInRoot().bottom <= bottom - reserved)
    }

    @Test
    fun pickerSearchAndClearResetSongsAlbumsAndArtistsToTheTop() {
        setContent {
            AddSongsToPlaylistOverlay(songs, emptySet(), onDismiss = {}, onAddSongs = {})
        }
        listOf("Songs" to "Track", "Albums" to "Album", "Artists" to "Artist").forEach { (tab, term) ->
            rule.onNodeWithText(tab, useUnmergedTree = true).performClick()
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(30)
            rule.onNode(hasSetTextAction()).performTextInput(term)
            rule.onNodeWithText("$term 01", useUnmergedTree = true).assertIsDisplayed()
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
            rule.onNodeWithContentDescription("Clear search").performClick()
            rule.onNodeWithText("$term 01", useUnmergedTree = true).assertIsDisplayed()
        }
    }

    @Test
    fun pickerKeepsSearchAndSelectionWhenSwitchingTabs() {
        var added = emptyList<Long>()
        setContent {
            AddSongsToPlaylistOverlay(songs, emptySet(), onDismiss = {}, onAddSongs = { added = it })
        }
        rule.onNode(hasSetTextAction()).performTextInput("01")
        rule.onNodeWithText("Track 01", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Albums", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Album 01", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Artists", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Artist 01", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Songs", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Track 01", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription(playlistAccessibilityCopy(AppLanguage.English).confirmSongs).performClick()
        rule.runOnIdle { assertEquals(listOf(1L), added) }
    }

    @Test
    fun pickerAlbumSelectionPreservesOrderAndUnrelatedSongs() {
        val fixture = songs.take(4).mapIndexed { index, song ->
            if (index < 3) song.copy(albumId = 1L, album = "Album 01") else song
        }
        var added = emptyList<Long>()
        setContent {
            AddSongsToPlaylistOverlay(fixture, emptySet(), onDismiss = {}, onAddSongs = { added = it })
        }
        rule.onNodeWithText("Track 01", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Track 04", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Albums", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("playlist_picker_album_selection_1", useUnmergedTree = true).performClick()
        rule.onNodeWithContentDescription(playlistAccessibilityCopy(AppLanguage.English).confirmSongs).performClick()
        rule.runOnIdle { assertEquals(listOf(1L, 4L, 2L, 3L), added) }
        rule.onNodeWithTag("playlist_picker_album_selection_1", useUnmergedTree = true).performClick()
        rule.onNodeWithContentDescription(playlistAccessibilityCopy(AppLanguage.English).confirmSongs).performClick()
        rule.runOnIdle { assertEquals(listOf(4L), added) }
    }

    @Test
    fun pickerArtistSearchRefreshesWhenAvailableSongsChange() {
        val available = mutableStateOf(songs.take(2))
        setContent {
            AddSongsToPlaylistOverlay(available.value, emptySet(), onDismiss = {}, onAddSongs = {})
        }
        rule.onNodeWithText("Artists", useUnmergedTree = true).performClick()
        rule.onNode(hasSetTextAction()).performTextInput("01")
        rule.onNodeWithText("Artist 01", useUnmergedTree = true).assertIsDisplayed()
        rule.runOnIdle { available.value = listOf(songs[1]) }
        rule.onNodeWithText("Artist 01", useUnmergedTree = true).assertDoesNotExist()
        rule.runOnIdle { available.value = listOf(songs[0].copy(artist = "Artist 01 New")) }
        rule.onNodeWithText("Artist 01 New", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun dailyAlbumCardOpensTheAlbumAndHasIndependentPlayback() {
        var opened = 0
        var played = 0
        var shuffled = 0
        setContent {
            AlbumOfDayModule(album(songs.first()), onOpen = { opened++ }, onPlay = { played++ }, onShuffle = { shuffled++ })
        }
        rule.onNodeWithContentDescription("Shuffle album").performClick()
        rule.runOnIdle { assertEquals(1, shuffled) }
        rule.onNodeWithContentDescription("Play album").performClick()
        rule.runOnIdle {
            assertEquals(1, played)
            assertEquals(0, opened)
        }
        rule.onNodeWithText("Album of the day", ignoreCase = true).performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun playlistCollageExpandsAndClosesWithoutStartingPlayback() {
        val tracks = songs.take(4).map { it.copy(artUri = Uri.parse("content://collection-fixture/cover/${it.id}")) }
        val uris = tracks.mapNotNull { it.artUri }
        val backdrop = PopupBackdrop()
        try {
            uris.forEachIndexed { index, uri ->
                val key = requireNotNull(artworkRequestKey(uri, 512, ArtworkPurpose.UiLarge))
                val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.rgb(50 + index * 45, 80, 120))
                ArtworkBitmapCache.put(key.cacheKey, bitmap)
            }
            setContent {
                CompositionLocalProvider(LocalPopupBackdrop provides backdrop) {
                    PlaylistDetailHeader("Evening", "4 tracks", tracks, "Shuffle",
                        onPlay = { error("Unexpected play") }, onShuffle = { error("Unexpected shuffle") })
                }
            }
            rule.onNodeWithTag("playlist_cover").performClick()
            val cover = rule.onNodeWithTag("playlist_cover_expanded").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals((cover.right - cover.left).value, (cover.bottom - cover.top).value, 1f)
            rule.runOnIdle { assertTrue(backdrop.covered) }
            rule.onNodeWithTag("playlist_cover_close").performClick()
            rule.onNodeWithTag("playlist_cover_expanded").assertDoesNotExist()
            rule.runOnIdle { assertTrue(!backdrop.covered) }
            rule.onNodeWithTag("playlist_cover").assertIsDisplayed().performClick()
            rule.onNodeWithTag("playlist_cover_viewer").performTouchInput {
                click(androidx.compose.ui.geometry.Offset(8f, 8f))
            }
            rule.onNodeWithTag("playlist_cover_expanded").assertDoesNotExist()
            rule.runOnIdle { assertTrue(!backdrop.covered) }
        } finally {
            invalidateArtworkCaches(uris)
        }
    }

    @Test
    fun playlistPreviewKeepsPlaybackBelowTheCompactHeader() {
        var played = 0
        var shuffled = 0
        setContent {
            PlaylistDetailScreen(
                playlist = Playlist(42L, "Evening listening", songs.map(Song::id)),
                librarySongs = songs, songsById = songs.associateBy(Song::id), favoriteSongIds = emptySet(),
                currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp, onBack = {},
                onPlayPlaylist = { _, _ -> played++ }, onShufflePlaylist = { _, _ -> shuffled++ },
                onSongSelected = { _, _, _ -> }, onUpdateSongOrder = { CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) }, onToggleFavorite = {},
            )
        }
        rule.onNodeWithText("Play").performClick()
        rule.onNodeWithContentDescription("Shuffle playlist").performClick()
        rule.runOnIdle {
            assertEquals(1, played)
            assertEquals(1, shuffled)
        }
        rule.onNodeWithText("Evening listening").assertIsDisplayed()
        val list = rule.onNodeWithTag("playlist_detail_songs")
        list.performScrollToIndex(20)
        rule.onNodeWithText("Evening listening").assertIsDisplayed()
        list.performScrollToIndex(0)
        rule.onNodeWithText("Play").assertIsDisplayed()
    }

    private fun setContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.fillMaxSize().testTag("collection_fixture")) { content() }
                }
            }
        }
    }

    private fun album(song: Song) = Album(song.albumId, song.album, song.artist, null, 1, song.durationMs, listOf(song))
}
