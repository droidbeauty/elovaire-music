package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveAlbumGridTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun dualSelectionActionsAvoidHingeAndRemainUsable() {
        val rtl = mutableStateOf(false)
        var firstClicks = 0
        var secondClicks = 0
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalRootWindowHinges provides RootWindowHinges(book = hinge, bookSeparating = true),
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(840.dp).height(200.dp)) {
                        TopBarDualActionMenu(
                            topBarHeight = 80.dp,
                            leadingAction = TopBarMenuAction(R.drawable.ic_lucide_list_plus, "First action", Color.White, onClick = { firstClicks++ }),
                            trailingAction = TopBarMenuAction(R.drawable.ic_lucide_trash_2, "Second action", Color.White, onClick = { secondClicks++ }),
                        )
                    }
                }
            }
        }
        fun actionBounds(label: String) = rule.onNode(hasClickAction() and hasAnyDescendant(hasText(label)), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("First action must stay left of the hinge", actionBounds("First action").right.value <= 420f)
        assertTrue("Second action must stay right of the hinge", actionBounds("Second action").left.value >= 430f)
        rule.onNodeWithText("First action").performClick()
        rule.onNodeWithText("Second action").performClick()
        rule.runOnIdle { assertTrue(firstClicks == 1 && secondClicks == 1); rtl.value = true }
        assertTrue("RTL first action must stay right of the hinge", actionBounds("First action").left.value >= 430f)
        assertTrue("RTL second action must stay left of the hinge", actionBounds("Second action").right.value <= 420f)
    }

    @Test
    fun albumDetailSeparatesSummaryAndTracksAndKeepsActionsOnResize() {
        val width = mutableStateOf(840.dp)
        val height = mutableStateOf(800.dp)
        val book = mutableStateOf(false)
        val rtl = mutableStateOf(false)
        var playedSongId: Long? = null
        val songs = (1L..20L).map { id ->
            Song(id = id, title = "Track $id", isExplicit = false, artist = "Artist", album = "Album",
                releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
                fileName = "$id.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = id.toInt(),
                discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://album-test/$id"), artUri = null)
        }
        val album = Album(1L, "Album", "Artist", null, songs.size, 3_600_000L, songs)
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 1000.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Expanded, RootWindowHeightClass.Expanded),
                LocalRootWindowHinges provides if (book.value) RootWindowHinges(book = hinge, bookSeparating = true) else RootWindowHinges(),
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(height.value)) {
                        AlbumScreen(
                            album = album, removingSongIds = emptySet(), favoriteSongIds = emptySet(),
                            currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp,
                            collapsedTopBarTitle = "Albums", playlists = emptyList(), playlistSongsById = emptyMap(),
                            onBack = {}, onOpenTagEditor = {}, onPlayAlbum = {}, onShuffleAlbum = {},
                            onSongSelected = { song, _ -> playedSongId = song.id }, onArtistSelected = {},
                            onAddSongsToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onDeleteSongsFromDevice = {}, onToggleFavorite = {}, onSetAlbumFavorite = { _, _ -> },
                        )
                    }
                }
            }
        }
        val artwork = rule.onNodeWithTag("album_detail_artwork").getUnclippedBoundsInRoot()
        val firstTrack = rule.onNodeWithText("Track 1").getUnclippedBoundsInRoot()
        assertTrue("Expanded album tracks should appear beside the artwork", firstTrack.left > artwork.right)
        rule.onNodeWithText("Track 1").performClick()
        rule.runOnIdle { assertTrue(playedSongId == 1L) }
        rule.runOnIdle { book.value = true }
        val bookArtwork = rule.onNodeWithTag("album_detail_artwork").getUnclippedBoundsInRoot()
        val bookTrack = rule.onNodeWithText("Track 1").getUnclippedBoundsInRoot()
        assertTrue("Artwork should stay on the start side of the hinge", bookArtwork.right.value <= 420f)
        assertTrue("Tracks should stay on the end side of the hinge", bookTrack.left.value >= 430f)
        rule.onNodeWithText("Track 1").performTouchInput { longClick() }
        val addBounds = rule.onNode(hasClickAction() and hasAnyDescendant(hasText("Add to playlist")), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val deleteBounds = rule.onNode(hasClickAction() and hasAnyDescendant(hasText("Delete")), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Add action must not cross the hinge: $addBounds", addBounds.right.value <= 420f)
        assertTrue("Delete action must not cross the hinge: $deleteBounds", deleteBounds.left.value >= 430f)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.activity.cacheDir.resolve("adaptive-album-panes.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { rtl.value = true }
        val rtlArtwork = rule.onNodeWithTag("album_detail_artwork").getUnclippedBoundsInRoot()
        val rtlTrack = rule.onNodeWithText("Track 1").getUnclippedBoundsInRoot()
        assertTrue("RTL artwork should stay to the right of the hinge", rtlArtwork.left.value >= 430f)
        assertTrue("RTL tracks should stay to the left of the hinge", rtlTrack.right.value <= 420f)
        rule.onNodeWithText("Track 1").performTouchInput { longClick() }
        val rtlAddBounds = rule.onNode(hasClickAction() and hasAnyDescendant(hasText("Add to playlist")), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val rtlDeleteBounds = rule.onNode(hasClickAction() and hasAnyDescendant(hasText("Delete")), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("RTL add action must remain right of the hinge", rtlAddBounds.left.value >= 430f)
        assertTrue("RTL delete action must remain left of the hinge", rtlDeleteBounds.right.value <= 420f)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { book.value = false; rtl.value = false; width.value = 400.dp }
        val compactArtwork = rule.onNodeWithTag("album_detail_artwork").getUnclippedBoundsInRoot()
        val compactTrack = rule.onNodeWithText("Track 1").getUnclippedBoundsInRoot()
        assertTrue("Compact album tracks should remain below the artwork", compactTrack.top > compactArtwork.bottom)
        rule.runOnIdle { width.value = 840.dp }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(12)
        rule.onNodeWithText("Track 13").assertIsDisplayed()
        rule.runOnIdle { width.value = 400.dp }
        rule.onNodeWithText("Track 13").assertIsDisplayed()
        // The summary is now offscreen in a recycled lazy slot. Repeatedly move it
        // between a short split window and a full-height supporting pane.
        repeat(3) {
            rule.runOnIdle { width.value = 840.dp; height.value = 300.dp }
            rule.onNodeWithText("Track 13").assertIsDisplayed()
            rule.runOnIdle { height.value = 800.dp }
            rule.onNodeWithTag("album_detail_artwork").assertIsDisplayed()
            rule.onNodeWithText("Track 13").assertIsDisplayed()
        }
    }

    @Test
    fun gridReflowsWithinSameWidthClass() {
        val width = mutableStateOf(650.dp)
        val albums = (1L..8L).map { id -> Album(id, "Album $id", "Artist", null, 0, 0L, emptyList()) }
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Medium, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(800.dp)) {
                        AlbumCollectionContent(
                            albums = albums, playlists = emptyList(), layoutMode = AlbumLayoutMode.Grid,
                            sortMode = AlbumSortMode.Album, topPadding = 0.dp, bottomPadding = 0.dp,
                            onLayoutModeChanged = {}, onSortModeChanged = {}, onAlbumSelected = { _, _ -> },
                            onAddAlbumToQueue = {}, onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            playlistSongsById = emptyMap(), favoriteSongIds = emptySet(),
                            onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = {},
                        )
                    }
                }
            }
        }
        val firstTop = rule.onNodeWithText("Album 1").getUnclippedBoundsInRoot().top
        val fourthTop = rule.onNodeWithText("Album 4").getUnclippedBoundsInRoot().top
        assertTrue("At 650dp the fourth album should start a second row", fourthTop > firstTop)
        rule.runOnIdle { width.value = 780.dp }
        val widerFirstTop = rule.onNodeWithText("Album 1").getUnclippedBoundsInRoot().top
        val widerFourthTop = rule.onNodeWithText("Album 4").getUnclippedBoundsInRoot().top
        assertTrue("At 780dp four albums should fit in the first row", widerFourthTop == widerFirstTop)
        rule.activity.cacheDir.resolve("adaptive-album-grid.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test
    fun albumBrowserKeepsSelectionAcrossFoldAndLayoutChanges() {
        val width = mutableStateOf(840.dp)
        val mode = mutableStateOf(AlbumLayoutMode.Grid)
        val rtl = mutableStateOf(false)
        val albums = (1L..6L).map { id ->
            val song = Song(id, "Song $id", false, "Artist", "Album $id", null, "", "FLAC", null,
                "$id.flac", id, 1000L, 1, 1, 0L, uri = Uri.parse("content://test/$id"), artUri = null)
            Album(id, "Album $id", "Artist", null, 1, 1000L, listOf(song))
        }
        lateinit var navigation: RootNavigationState
        val density = rule.activity.adaptiveFixtureDensity()
        val hinge = with(density) { Rect(410.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (width.value == 840.dp)
                    RootWindowHinges(book = hinge, bookSeparating = true)
                    else RootWindowHinges(),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    val controller = rememberNavController()
                    val state = rememberRootNavigationState(controller)
                    androidx.compose.runtime.SideEffect { navigation = state }
                    @androidx.compose.runtime.Composable
                    fun collection(id: Long?) {
                        AlbumCollectionContent(
                            albums = albums, openedAlbumId = id, playlists = emptyList(), layoutMode = mode.value,
                            title = "Adaptive album browser",
                            sortMode = AlbumSortMode.Album, topPadding = 0.dp, bottomPadding = 0.dp,
                            onLayoutModeChanged = { mode.value = it }, onSortModeChanged = {},
                            onAlbumSelected = { album, origin -> state.openAlbum(album, origin, AlbumOpenSource.LibraryAlbums) },
                            onAddAlbumToQueue = {}, onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            playlistSongsById = emptyMap(), favoriteSongIds = emptySet(),
                            onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = {},
                        )
                    }
                    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        NavHost(controller, "collection", Modifier.width(width.value).height(800.dp)) {
                            composable("collection") { collection(null) }
                            composable(RootRouteRegistry.ALBUM, arguments = listOf(
                                androidx.navigation.navArgument("albumId") { type = androidx.navigation.NavType.LongType },
                            )) { entry ->
                                val album = albums.single { it.id == entry.albumRouteId() }
                                BrowseDetailRoute(browser = { collection(album.id) }) { paired ->
                                    AlbumScreen(
                                        album = album, paired = paired, removingSongIds = emptySet(), favoriteSongIds = emptySet(),
                                        currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp,
                                        collapsedTopBarTitle = "Albums", playlists = emptyList(), playlistSongsById = emptyMap(),
                                        onBack = state::navigateUp, onOpenTagEditor = {}, onPlayAlbum = {}, onShuffleAlbum = {},
                                        onSongSelected = { _, _ -> }, onArtistSelected = {},
                                        onAddSongsToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                                        onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                                        onDeleteSongsFromDevice = {}, onToggleFavorite = {}, onSetAlbumFavorite = { _, _ -> },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("Album 1").performClick()
        assertTrue(rule.onNodeWithTag("browse_pane").getUnclippedBoundsInRoot().right <= 410.dp)
        assertTrue(rule.onNodeWithTag("detail_pane").getUnclippedBoundsInRoot().left >= 430.dp)
        rule.onNodeWithContentDescription("Album 3").performClick()
        rule.onNodeWithText("Song 3").assertIsDisplayed()
        val selected = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)
        rule.onNode(selected).assertIsDisplayed()
        rule.activity.cacheDir.resolve("album-browser.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { width.value = 390.dp }
        rule.onNodeWithTag("browse_pane").assertDoesNotExist()
        rule.onNodeWithText("Song 3").assertIsDisplayed()
        rule.runOnIdle { rtl.value = true; mode.value = AlbumLayoutMode.Compact; width.value = 840.dp }
        assertTrue(rule.onNodeWithTag("browse_pane").getUnclippedBoundsInRoot().left >= 430.dp)
        rule.onNode(selected).assertIsDisplayed()
        rule.onNodeWithText("Song 3").assertIsDisplayed()
        rule.runOnIdle { navigation.navigateUp() }
        rule.onNodeWithTag("detail_pane").assertDoesNotExist()
        rule.onNodeWithText("Album 3").assertIsDisplayed()
    }

    @Test
    fun albumGridModesKeepColumnsAndOpenTheSelectedAlbum() {
        val mode = mutableStateOf(AlbumLayoutMode.Grid)
        val albums = (1L..6L).map { id ->
            val song = Song(id, "Song $id", false, "Artist", "Album $id", null, "", "FLAC", null,
                "$id.flac", id, 1000L, 1, 1, 0L, uri = Uri.parse("content://test/$id"), artUri = null)
            Album(id, "Album $id", "Artist", null, 1, 1000L, listOf(song))
        }
        var opened: Long? = null
        var deleted = emptyList<Long>()
        rule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Compact, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(360.dp).height(800.dp)) {
                        AlbumCollectionContent(
                            albums = albums, playlists = emptyList(), layoutMode = mode.value,
                            sortMode = AlbumSortMode.Album, topPadding = 0.dp, bottomPadding = 0.dp,
                            onLayoutModeChanged = {}, onSortModeChanged = {}, onAlbumSelected = { album, _ -> opened = album.id },
                            onAddAlbumToQueue = {}, onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            playlistSongsById = emptyMap(), favoriteSongIds = emptySet(),
                            onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = { deleted = it.songs.map(Song::id) },
                        )
                    }
                }
            }
        }
        val firstTop = rule.onNodeWithContentDescription("Album 1").getUnclippedBoundsInRoot().top
        assertTrue(rule.onNodeWithContentDescription("Album 3").getUnclippedBoundsInRoot().top > firstTop)
        rule.runOnIdle { mode.value = AlbumLayoutMode.DenseGrid }
        rule.waitForIdle()
        val denseFirstTop = rule.onNodeWithContentDescription("Album 1").getUnclippedBoundsInRoot().top
        assertTrue(rule.onNodeWithContentDescription("Album 3").getUnclippedBoundsInRoot().top == denseFirstTop)
        rule.onNodeWithContentDescription("Album 3").performClick()
        rule.runOnIdle { assertTrue(opened == 3L) }
        rule.onNodeWithContentDescription("Album 1").performTouchInput { longClick() }
        rule.onNodeWithText("Add to playlist").assertIsDisplayed()
        rule.onNodeWithContentDescription("Album 2").performClick()
        rule.runOnIdle { assertTrue(opened == 3L) }
        rule.onNodeWithText("Delete").performClick()
        rule.runOnIdle { assertTrue(deleted == listOf(1L, 2L)) }
        rule.runOnIdle { mode.value = AlbumLayoutMode.Compact }
        rule.waitForIdle()
        rule.onNodeWithText("Album 4").performClick()
        rule.runOnIdle { assertTrue(opened == 4L) }
        rule.onNodeWithText("Album 4").performTouchInput { longClick() }
        rule.onNodeWithText("Delete").performClick()
        rule.runOnIdle { assertTrue(deleted == listOf(4L)) }
    }

    @Test
    fun resizedGridKeepsScrolledAlbumVisible() {
        val width = mutableStateOf(650.dp)
        val albums = (1L..50L).map { id -> Album(id, "Album %02d".format(id), "Artist", null, 0, 0L, emptyList()) }
        rule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Medium, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(600.dp)) {
                        AlbumCollectionContent(
                            albums = albums, playlists = emptyList(), layoutMode = AlbumLayoutMode.Grid,
                            sortMode = AlbumSortMode.Album, topPadding = 0.dp, bottomPadding = 0.dp,
                            onLayoutModeChanged = {}, onSortModeChanged = {}, onAlbumSelected = { _, _ -> },
                            onAddAlbumToQueue = {}, onAddAlbumToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            playlistSongsById = emptyMap(), favoriteSongIds = emptySet(),
                            onSetAlbumFavorite = { _, _ -> }, onDeleteAlbumFromDevice = {},
                        )
                    }
                }
            }
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        rule.onNodeWithText("Album 20").assertIsDisplayed()
        rule.runOnIdle { width.value = 780.dp }
        rule.onNodeWithText("Album 20").assertIsDisplayed()
        rule.runOnIdle { width.value = 650.dp }
        rule.onNodeWithText("Album 20").assertIsDisplayed()
    }

    @Test
    fun audiobookGridReflowsWithinSameWidthClass() {
        val width = mutableStateOf(650.dp)
        val books = (1..8).map { id -> Audiobook("book-$id", "Book $id", "Author", null, 0L, emptyList()) }
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Medium, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(800.dp)) {
                        AudiobookCollectionContent(
                            books = books, progressForBook = { null }, layoutMode = AlbumLayoutMode.Grid,
                            bottomPadding = 0.dp, selectionTopInset = androidx.compose.runtime.rememberUpdatedState(0.dp), selectionModeActive = false,
                            selectedBookKeys = emptySet(), onLayoutModeChanged = {}, sortMode = AudiobookSortMode.Title,
                            sortOptionsExpanded = false, onSortOptionsToggle = {}, onSortModeChanged = {},
                            onBookClick = {}, onBookLongPress = {},
                        )
                    }
                }
            }
        }
        val firstTop = rule.onNodeWithText("Book 1").getUnclippedBoundsInRoot().top
        val fourthTop = rule.onNodeWithText("Book 4").getUnclippedBoundsInRoot().top
        assertTrue("At 650dp the fourth book should start a second row", fourthTop > firstTop)
        rule.runOnIdle { width.value = 780.dp }
        val widerFirstTop = rule.onNodeWithText("Book 1").getUnclippedBoundsInRoot().top
        val widerFourthTop = rule.onNodeWithText("Book 4").getUnclippedBoundsInRoot().top
        assertTrue("At 780dp four books should fit in the first row", widerFourthTop == widerFirstTop)
        rule.activity.cacheDir.resolve("adaptive-audiobook-grid.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test
    fun audiobookGridModesKeepTheirColumnsAndClickTargets() {
        val mode = mutableStateOf(AlbumLayoutMode.Grid)
        val books = (1..6).map { id -> Audiobook("book-$id", "Book $id", "Author", null, 0L, emptyList()) }
        var clicked: String? = null
        rule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Compact, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(360.dp).height(800.dp)) {
                        AudiobookCollectionContent(
                            books = books, progressForBook = { null }, layoutMode = mode.value,
                            bottomPadding = 0.dp, selectionTopInset = androidx.compose.runtime.rememberUpdatedState(0.dp), selectionModeActive = false,
                            selectedBookKeys = emptySet(), onLayoutModeChanged = {}, sortMode = AudiobookSortMode.Title,
                            sortOptionsExpanded = false, onSortOptionsToggle = {}, onSortModeChanged = {},
                            onBookClick = { clicked = it.stableKey }, onBookLongPress = {},
                        )
                    }
                }
            }
        }
        val firstTop = rule.onNodeWithText("Book 1").getUnclippedBoundsInRoot().top
        assertTrue(rule.onNodeWithText("Book 3").getUnclippedBoundsInRoot().top > firstTop)
        rule.runOnIdle { mode.value = AlbumLayoutMode.DenseGrid }
        rule.waitForIdle()
        val denseFirstTop = rule.onNodeWithText("Book 1").getUnclippedBoundsInRoot().top
        assertTrue(rule.onNodeWithText("Book 3").getUnclippedBoundsInRoot().top == denseFirstTop)
        rule.onNodeWithText("Book 3").performClick()
        rule.runOnIdle { assertTrue(clicked == "book-3") }
    }

    @Test
    fun playlistGridReflowsWithinSameWidthClass() {
        val width = mutableStateOf(650.dp)
        val playlists = (1L..8L).map { id -> Playlist(id, "Playlist $id") }
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(RootWindowWidthClass.Medium, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(800.dp)) {
                        PlaylistsScreen(
                            playlists = playlists, smartPlaylists = emptyList(), songsById = emptyMap(),
                            topPadding = 0.dp, bottomPadding = 0.dp, scrollToTopRequestVersion = 0L,
                            onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onDeletePlaylists = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onOpenPlaylist = { _, _ -> }, onOpenSmartPlaylist = { _, _ -> },
                        )
                    }
                }
            }
        }
        val firstTop = rule.onNodeWithText("Playlist 1").getUnclippedBoundsInRoot().top
        val fourthTop = rule.onNodeWithText("Playlist 4").getUnclippedBoundsInRoot().top
        assertTrue("At 650dp the fourth playlist should start a second row", fourthTop > firstTop)
        rule.runOnIdle { width.value = 780.dp }
        val widerFirstTop = rule.onNodeWithText("Playlist 1").getUnclippedBoundsInRoot().top
        val widerFourthTop = rule.onNodeWithText("Playlist 4").getUnclippedBoundsInRoot().top
        assertTrue("At 780dp four playlists should fit in the first row", widerFourthTop == widerFirstTop)
        rule.activity.cacheDir.resolve("adaptive-playlist-grid.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test
    fun wideningShortWindowKeepsLastTrackInView() {
        val width = mutableStateOf(340.dp)
        val song = Song(
            id = 1L, title = "Final track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "end.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.EMPTY, artUri = null,
        )
        val album = Album(1L, "Album", "Artist", null, 1, song.durationMs, listOf(song))
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides rootContentPaneSizeClass(width.value, 400.dp),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(400.dp)) {
                        AlbumScreen(
                            album = album, removingSongIds = emptySet(), favoriteSongIds = emptySet(),
                            currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp,
                            collapsedTopBarTitle = "Albums", playlists = emptyList(), playlistSongsById = emptyMap(),
                            onBack = {}, onOpenTagEditor = {}, onPlayAlbum = {}, onShuffleAlbum = {},
                            onSongSelected = { _, _ -> }, onArtistSelected = {},
                            onAddSongsToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onDeleteSongsFromDevice = {}, onToggleFavorite = {}, onSetAlbumFavorite = { _, _ -> },
                        )
                    }
                }
            }
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        rule.onNodeWithText("Final track").assertIsDisplayed()
        rule.runOnIdle { width.value = 590.dp }
        rule.onNodeWithText("Final track").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        rule.runOnIdle { width.value = 340.dp }
        rule.onNodeWithTag("album_detail_artwork").assertIsDisplayed()
    }

    @Test
    fun albumDetailArtworkIsBoundedOnWideWindows() {
        val width = mutableStateOf(780.dp)
        val sizeClass = mutableStateOf(RootWindowWidthClass.Medium)
        val album = Album(1L, "Album", "Artist", null, 0, 0L, emptyList())
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowSizeClass provides RootWindowSizeClass(sizeClass.value, RootWindowHeightClass.Expanded),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(width.value).height(800.dp)) {
                        AlbumScreen(
                            album = album, removingSongIds = emptySet(), favoriteSongIds = emptySet(),
                            currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp,
                            collapsedTopBarTitle = "Albums", playlists = emptyList(), playlistSongsById = emptyMap(),
                            onBack = {}, onOpenTagEditor = {}, onPlayAlbum = {}, onShuffleAlbum = {},
                            onSongSelected = { _, _ -> }, onArtistSelected = {},
                            onAddSongsToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                            onDeleteSongsFromDevice = {}, onToggleFavorite = {}, onSetAlbumFavorite = { _, _ -> },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("--").assertDoesNotExist()
        val wideArt = rule.onNodeWithTag("album_detail_artwork").getUnclippedBoundsInRoot()
        assertTrue("Wide artwork should be bounded to 400dp", wideArt.right.value - wideArt.left.value <= 401f)
        val titlePixels = rule.onNodeWithText("Album").captureToImage().toPixelMap()
        assertTrue("Album title must be visible against the dark background", (0 until titlePixels.height).any { y ->
            (0 until titlePixels.width).any { x -> titlePixels[x, y].luminance() > 0.3f }
        })
        rule.activity.cacheDir.resolve("adaptive-album-detail.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { width.value = 400.dp; sizeClass.value = RootWindowWidthClass.Compact }
        val compactArt = rule.onNodeWithTag("album_detail_artwork").getUnclippedBoundsInRoot()
        assertTrue("Compact artwork should retain the phone width", compactArt.right.value - compactArt.left.value > 350f)
    }

    @Test
    fun albumDetailWaitsForAuthoritativeLibraryBeforeNavigatingBack() {
        val album = mutableStateOf<Album?>(null)
        val lookupComplete = mutableStateOf(false)
        val lookupFailed = mutableStateOf(false)
        var backCount = 0
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                AlbumScreen(
                    album = album.value, albumLookupComplete = lookupComplete.value, albumLookupFailed = lookupFailed.value,
                    removingSongIds = emptySet(), favoriteSongIds = emptySet(), currentSongId = null,
                    isCurrentSongPlaying = false, bottomPadding = 0.dp, collapsedTopBarTitle = "Albums",
                    playlists = emptyList(), playlistSongsById = emptyMap(), onBack = { backCount++ },
                    onOpenTagEditor = {}, onPlayAlbum = {}, onShuffleAlbum = {}, onSongSelected = { _, _ -> },
                    onArtistSelected = {}, onAddSongsToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                    onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                    onDeleteSongsFromDevice = {}, onToggleFavorite = {}, onSetAlbumFavorite = { _, _ -> },
                )
            }
        }
        rule.runOnIdle { assertTrue("Loading must not navigate away", backCount == 0) }
        rule.runOnIdle { album.value = Album(1L, "Restored album", "Artist", null, 0, 0L, emptyList()) }
        assertTrue(rule.onAllNodesWithText("Restored album").fetchSemanticsNodes().isNotEmpty())
        rule.runOnIdle { assertTrue("Restored album must remain open", backCount == 0) }
        rule.runOnIdle { album.value = null; lookupComplete.value = true; lookupFailed.value = true }
        rule.onNodeWithText("Refresh your library and try again").assertIsDisplayed()
        rule.runOnIdle { assertTrue("Library failure must not close the album", backCount == 0) }
        rule.runOnIdle { lookupFailed.value = false }
        rule.runOnIdle { assertTrue("Confirmed missing album should navigate back", backCount == 1) }
    }

    @Test
    fun audiobookShowsLoadingUntilLibraryLookupCompletes() {
        val loading = mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    AudiobookUnavailableScreen(bottomPadding = 0.dp, onBack = {}, isLoading = loading.value)
                }
            }
        }
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertIsDisplayed()
        rule.onNodeWithText("This audiobook is no longer available").assertDoesNotExist()
        rule.runOnIdle { loading.value = false }
        rule.onNodeWithText("This audiobook is no longer available").assertIsDisplayed()
    }
}
