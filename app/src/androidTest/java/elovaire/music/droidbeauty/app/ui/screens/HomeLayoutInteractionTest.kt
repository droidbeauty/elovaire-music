package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.state.ToggleableState
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.data.settings.elovaireSettingsDataStore
import elovaire.music.droidbeauty.app.data.playback.PlaybackUiState
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.homeCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeLayoutInteractionTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()
    private val key = stringPreferencesKey("home_module_order")
    private var saved: String? = null
    private var restore = false

    @After
    fun restorePreference() {
        if (!restore) return
        runBlocking {
            rule.activity.applicationContext.elovaireSettingsDataStore().edit { preferences ->
                saved?.let { preferences[key] = it } ?: preferences.remove(key)
            }
        }
    }

    @Test
    fun libraryShowsHomeFavoritesBelowCategoriesAndOpensTheSelectedAlbum() {
        val albums = (1L..6L).map { Album(it, "Album $it", "Artist $it", null, 0, 0L, emptyList()) }
        var opened = 0L
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    LibraryHubScreen(
                        libraryState = LibraryUiState(albums = albums),
                        favoriteAlbums = albums.reversed(),
                        topPadding = 0.dp, bottomPadding = 0.dp, scrollToTopRequestVersion = 0L,
                        onOpenCollection = {}, onOpenRecentlyAdded = {}, onOpenAudiobooks = {},
                        onAudiobookSelected = {}, onAlbumSelected = { album, _ -> opened = album.id },
                    )
                }
            }
        }
        val card = rule.onNodeWithTag("album_shortcuts").assertIsDisplayed().getUnclippedBoundsInRoot()
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(20f, (card.left - root.left).value, 0.5f)
        assertEquals(20f, (root.right - card.right).value, 0.5f)
        assertTrue(rule.onNodeWithText("Genres").getUnclippedBoundsInRoot().bottom < card.top)
        rule.onNode(hasText("Album 6") and hasAnyAncestor(hasTestTag("album_shortcuts")))
            .assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(6L, opened) }
        rule.activity.cacheDir.resolve("library-favorites.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test
    fun favoriteAlbumsFitInOneCompactCardAndOpenIndividually() {
        val albums = (1L..6L).map { Album(it, "Album $it", "Artist $it", null, 0, 0L, emptyList()) }
        var opened = 0L
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(344.dp).background(Color.Black)) {
                        FavoriteAlbumsModule(albums, homeCopy(AppLanguage.English).favoriteAlbumsTitle, { album, _ -> opened = album.id })
                    }
                }
            }
        }
        rule.onNodeWithText("Favorite albums", ignoreCase = true).assertIsDisplayed()
        val card = rule.onNodeWithTag("album_shortcuts")
        val bounds = card.getUnclippedBoundsInRoot()
        if (bounds.right - bounds.left >= 328.dp && rule.activity.resources.configuration.fontScale <= 1f) {
            assertTrue("A six-album card should fit in three compact rows", bounds.bottom - bounds.top <= 250.dp)
        }
        card.captureToImage().asAndroidBitmap().let { bitmap ->
            rule.activity.cacheDir.resolve("album-shortcuts.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        albums.forEach { album ->
            rule.onNodeWithText(album.title).assertIsDisplayed().performClick()
            rule.runOnIdle { assertEquals(album.id, opened) }
        }
    }

    @Test
    fun layoutChoicesPersistAndOpenThePlayerStylePicker() {
        val store = rule.activity.applicationContext.elovaireSettingsDataStore()
        val playlistKey = stringPreferencesKey("playlist_layout_mode")
        val original = runBlocking { store.data.first()[playlistKey] }
        var albumMode by mutableStateOf(AlbumLayoutMode.Grid)
        var opened = false
        var showPlaylists by mutableStateOf(false)
        var selectedPlaylist = 0L
        try {
            runBlocking { store.edit { it.remove(playlistKey) } }
            rule.setContent {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        if (showPlaylists) {
                            PlaylistsScreen(
                                playlists = (1L..6L).map { elovaire.music.droidbeauty.app.domain.model.Playlist(it, "Playlist $it") },
                                smartPlaylists = emptyList(), songsById = emptyMap(), topPadding = 0.dp,
                                bottomPadding = 0.dp, scrollToTopRequestVersion = 0L,
                                onRenamePlaylist = { _, _ -> error("Unexpected rename") },
                                onDeletePlaylists = { error("Unexpected delete") },
                                onOpenPlaylist = { playlist, _ -> selectedPlaylist = playlist.id },
                                onOpenSmartPlaylist = { _, _ -> },
                            )
                        } else {
                            HomeLayoutScreen(
                                0.dp, {}, albumMode, { albumMode = it },
                                elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle.Floating, { opened = true },
                            )
                        }
                    }
                }
            }
            rule.onNodeWithText("Layout settings").assertIsDisplayed()
            rule.onNodeWithContentDescription("Albums · Dense grid").performScrollTo().performClick().assertIsSelected()
            rule.onNodeWithContentDescription("Playlists · Compact list").performScrollTo().performClick()
            rule.waitUntil(5_000) { runBlocking { store.data.first()[playlistKey] == "Compact" } }
            rule.onNodeWithText("Floating").performScrollTo().performClick()
            rule.runOnIdle { assertTrue(opened) }
            fun capture(name: String) {
                val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
                rule.activity.cacheDir.resolve(name).outputStream().use {
                    assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            capture("layout-settings.png")
            rule.runOnIdle { showPlaylists = true }
            rule.waitUntil(5_000) {
                val first = rule.onNodeWithText("Playlist 1", useUnmergedTree = true).getUnclippedBoundsInRoot()
                val second = rule.onNodeWithText("Playlist 2", useUnmergedTree = true).getUnclippedBoundsInRoot()
                second.top > first.bottom && first.left == second.left
            }
            rule.onNodeWithText("Playlist 2").performClick()
            rule.runOnIdle { assertEquals(2L, selectedPlaylist) }
            capture("playlist-list.png")
        } finally {
            runBlocking { store.edit { prefs -> if (original == null) prefs.remove(playlistKey) else prefs[playlistKey] = original } }
        }
    }

    @Test
    fun longPressDragPersistsAndLastPlayedRemainsFixed() {
        val store = rule.activity.applicationContext.elovaireSettingsDataStore()
        runBlocking {
            saved = store.data.first()[key]
            restore = true
            store.edit { it.remove(key) }
        }
        var mounted by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    if (mounted) HomeLayoutScreen(
                        bottomPadding = 0.dp, onBack = {}, albumMode = AlbumLayoutMode.Grid,
                        onAlbumModeChanged = {}, onOpenBarStyle = {},
                        barStyle = elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle.Floating,
                    )
                }
            }
        }
        rule.onNodeWithText("Last played").assertIsDisplayed()
        rule.onNodeWithContentDescription("Reorder Recently added").performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(0f, 200f), delayMillis = 250)
            up()
        }
        rule.waitUntil(5_000) { runBlocking { store.data.first()[key] != null } }
        val persisted = runBlocking { parseHomeLayout(store.data.first()[key]) }
        assertEquals(HomeModule.LastPlayed, persisted.first())
        assertEquals(HomeModule.RecentlyPlayed, persisted[1])
        rule.runOnIdle { mounted = false }
        rule.runOnIdle { mounted = true }
        rule.waitUntil(5_000) {
            val first = rule.onNodeWithText("Recently played").getUnclippedBoundsInRoot().top
            val last = rule.onNodeWithText("Recently added").getUnclippedBoundsInRoot().top
            first < last
        }
        assertTrue(rule.onNodeWithText("Recently played").getUnclippedBoundsInRoot().top < rule.onNodeWithText("Recently added").getUnclippedBoundsInRoot().top)
        rule.onNodeWithText("Fixed position").assertIsDisplayed()
    }

    @Test
    fun audiobookSpeedAndResumeRewindControlsChangeTheirValues() {
        var speed by mutableFloatStateOf(1f)
        var settings by mutableStateOf(AudiobookSettings())
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    androidx.compose.material3.Surface(
                        color = androidx.compose.material3.MaterialTheme.colorScheme.background,
                        contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
                    ) {
                        AudiobookSettingsScreen(
                            settings, speed, 0.dp, {},
                            { settings = settings.copy(rewindSeconds = it) },
                            { settings = settings.copy(forwardSeconds = it) },
                            {}, { speed = it }, { settings = settings.copy(rewindOnResume = it) },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("1.0").assertIsDisplayed()
        val rewindIncrease = rule.onAllNodesWithText("+")[0]
        val minimumTouchWidth = with(rule.density) { 48.dp.roundToPx() }
        assertTrue(rewindIncrease.fetchSemanticsNode().size.width >= minimumTouchWidth)
        rewindIncrease.performClick()
        rule.runOnIdle { assertEquals(20, settings.rewindSeconds) }
        rule.onNodeWithText("20s").assertIsDisplayed()
        rule.onNodeWithText("15s").assertIsDisplayed()
        rule.onNodeWithContentDescription("Playback speed").performSemanticsAction(SemanticsActions.SetProgress) { it(1.25f) }
        rule.runOnIdle { assertEquals(1.25f, speed, 0.001f) }
        rule.onNodeWithContentDescription("Playback speed").performTouchInput { click(Offset(center.x * 1.9f, center.y)) }
        rule.runOnIdle { assertTrue(speed > 1.75f) }
        rule.onNodeWithContentDescription("Playback speed").performTouchInput { click(Offset(center.x * 0.1f, center.y)) }
        rule.runOnIdle { assertTrue(speed < 0.7f) }
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off)).performClick()
        rule.runOnIdle { assertTrue(settings.rewindOnResume) }
    }

    @Test
    fun sliderMarksMatchTheTrackWithoutOverlappingTransparency() {
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(Modifier.width(200.dp).background(Color.Black).testTag("slider_capture")) {
                    SteppedSlider(selectedIndex = 0, stepCount = 5, onSelectedIndexChanged = {})
                }
            }
        }
        val pixels = rule.onNodeWithTag("slider_capture").captureToImage().toPixelMap()
        val density = rule.density.density
        val middle = pixels.height / 2
        val track = pixels[(pixels.width * 0.375f).toInt(), middle]
        val mark = pixels[pixels.width / 4, middle - (3f * density).toInt()]
        val intersection = pixels[pixels.width / 4, middle]
        assertTrue("Track should be visible", track.red > 0.1f)
        assertTrue("Track and marks should have the same color", kotlin.math.abs(track.red - mark.red) < 0.04f)
        assertTrue("Track and marks should not darken at intersections", kotlin.math.abs(track.red - intersection.red) < 0.04f)
    }

    @Test
    fun steppedSliderKeepsTheWholeThumbVisibleAtBothEnds() {
        var index by mutableStateOf(0)
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(Modifier.width(200.dp).background(Color.Black).testTag("thumb_capture")) {
                    SteppedSlider(selectedIndex = index, stepCount = 5, onSelectedIndexChanged = { index = it })
                }
            }
        }
        val capture = rule.onNodeWithTag("thumb_capture")
        for (position in listOf(0, 4)) {
            rule.runOnIdle { index = position }
            val pixels = capture.captureToImage().toPixelMap()
            val middle = pixels.height / 2
            val visibleWidth = (0 until pixels.width).count { pixels[it, middle].red > 0.9f }
            assertTrue("Clipped slider thumb at $position", visibleWidth >= 14 * rule.density.density)
        }
    }

    @Test
    fun equalizerSliderMarksMatchTheTrackWithoutOverlappingTransparency() {
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(Modifier.width(200.dp).background(Color.Black).testTag("slider_capture")) {
                    ThinContinuousSlider(value = 0f, onValueChange = {}, valueRange = 0f..4f, visualStepSize = 1f)
                }
            }
        }
        val pixels = rule.onNodeWithTag("slider_capture").captureToImage().toPixelMap()
        val middle = pixels.height / 2
        val track = pixels[(pixels.width * 0.39f).toInt(), middle]
        val markX = (pixels.width * 0.275f).toInt()
        val mark = pixels[markX, middle - (3f * rule.density.density).toInt()]
        val intersection = pixels[markX, middle]
        assertTrue("Track should be visible", track.red > 0.1f)
        assertTrue("Track and marks should have the same color", kotlin.math.abs(track.red - mark.red) < 0.04f)
        assertTrue("Track and marks should not darken at intersections", kotlin.math.abs(track.red - intersection.red) < 0.04f)
    }

    @Test
    fun coldStartResetsScrollWhenHomeContentAppearsAfterLoading() {
        val album = Album(1L, "Test album", "Test artist", null, 0, 0L, emptyList())
        var loading by mutableStateOf(true)
        rule.runOnUiThread { lazyListPositionCache["home_screen"] = 2 to 80 }
        try {
            rule.setContent {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        HomeScreen(
                            lastPlayedAlbum = null, lastPlayedPlaylist = null, songsById = emptyMap(),
                            recentlyAddedAlbums = emptyList(), recentSongs = emptyList(), favoriteAlbums = emptyList(),
                            playbackState = PlaybackUiState(), isLibraryLoading = loading, isLibraryAuthoritative = false,
                            libraryScanProgress = 0f, favoriteSongIds = emptySet(), topPadding = 0.dp, bottomPadding = 0.dp,
                            scrollToTopRequestVersion = 0, resetScrollOnColdStart = true, playInitialReveal = false,
                            onInitialRevealFinished = {}, onAlbumSelected = { _, _ -> }, onPlaylistSelected = {},
                            onPlayAlbum = {}, onPlayPlaylist = { _, _ -> }, onShufflePlaylist = { _, _ -> },
                            onOpenRecentlyAdded = {}, onSongSelected = {}, onToggleFavorite = {},
                            albumOfDay = album, homeLayout = listOf(HomeModule.AlbumOfDay, HomeModule.RecentlyAdded,
                                HomeModule.RecentlyPlayed, HomeModule.FavoriteAlbums),
                        )
                    }
                }
            }
            rule.runOnIdle { loading = false }
            rule.onNodeWithText("Album of the day").assertIsDisplayed()
        } finally {
            rule.runOnUiThread { lazyListPositionCache.removeIf { it == "home_screen" } }
        }
    }

    @Test
    fun coldStartStaysAtTopWhenEarlierHomeModulesLoadAfterInitialLayout() {
        val album = Album(2L, "Late last played album", "Test artist", null, 0, 0L, emptyList())
        var lastPlayedAlbum by mutableStateOf<Album?>(null)
        var recentlyAdded by mutableStateOf(emptyList<Album>())
        rule.runOnUiThread { lazyListPositionCache.removeIf { it == "home_screen" } }
        try {
            rule.setContent {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        HomeScreen(
                            lastPlayedAlbum = lastPlayedAlbum, lastPlayedPlaylist = null, songsById = emptyMap(),
                            recentlyAddedAlbums = recentlyAdded, recentSongs = emptyList(), favoriteAlbums = emptyList(),
                            playbackState = PlaybackUiState(), isLibraryLoading = false, isLibraryAuthoritative = false,
                            libraryScanProgress = 0f, favoriteSongIds = emptySet(), topPadding = 0.dp, bottomPadding = 0.dp,
                            scrollToTopRequestVersion = 0, resetScrollOnColdStart = true, playInitialReveal = false,
                            onInitialRevealFinished = {}, onAlbumSelected = { _, _ -> }, onPlaylistSelected = {},
                            onPlayAlbum = {}, onPlayPlaylist = { _, _ -> }, onShufflePlaylist = { _, _ -> },
                            onOpenRecentlyAdded = {}, onSongSelected = {}, onToggleFavorite = {},
                            homeLayout = listOf(HomeModule.LastPlayed, HomeModule.RecentlyAdded, HomeModule.RecentlyPlayed),
                        )
                    }
                }
            }
            rule.onNodeWithText("Recently played").assertIsDisplayed()
            rule.runOnIdle {
                lastPlayedAlbum = album
                recentlyAdded = listOf(album.copy(id = 3L, title = "Recently added album"))
            }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Late last played album").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Last played album").assertIsDisplayed()
            rule.onNodeWithText("Late last played album").assertIsDisplayed()
            val lastPlayedTop = rule.onNodeWithText("Late last played album").getUnclippedBoundsInRoot().top
            val recentHeaderTop = rule.onNodeWithText("Recently played").getUnclippedBoundsInRoot().top
            assertTrue("Late-loaded leading module should remain above later modules", lastPlayedTop < recentHeaderTop)
        } finally {
            rule.runOnUiThread { lazyListPositionCache.removeIf { it == "home_screen" } }
        }
    }

    @Test
    fun recentShelfKeepsTheCollectionAndEachAlbumIndependentlyActionable() {
        val album = Album(1L, "Test album", "Test artist", null, 0, 0L, emptyList())
        var albums by mutableStateOf(listOf(album))
        var opened = 0L
        var openedCollection = false
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    HomeScreen(
                        lastPlayedAlbum = null, lastPlayedPlaylist = null, songsById = emptyMap(),
                        recentlyAddedAlbums = albums, recentSongs = emptyList(), favoriteAlbums = emptyList(),
                        playbackState = PlaybackUiState(), isLibraryLoading = false, isLibraryAuthoritative = false,
                        libraryScanProgress = 0f, favoriteSongIds = emptySet(), topPadding = 0.dp, bottomPadding = 0.dp,
                        scrollToTopRequestVersion = 0, resetScrollOnColdStart = false, playInitialReveal = false,
                        onInitialRevealFinished = {}, onAlbumSelected = { selected, _ -> opened = selected.id }, onPlaylistSelected = {},
                        onPlayAlbum = {}, onPlayPlaylist = { _, _ -> }, onShufflePlaylist = { _, _ -> },
                        onOpenRecentlyAdded = { openedCollection = true }, onSongSelected = {}, onToggleFavorite = {},
                        albumOfDay = null, homeLayout = listOf(HomeModule.RecentlyAdded),
                    )
                }
            }
        }
        rule.onNodeWithText("Test album").performClick()
        rule.runOnIdle {
            assertEquals(1L, opened)
            assertTrue(!openedCollection)
            albums = (1L..4L).map { album.copy(id = it, title = "Release $it") }
        }
        rule.onNodeWithText("Release 2").assertIsDisplayed().performClick()
        rule.onNodeWithText("Recently added", ignoreCase = true).performClick()
        rule.runOnIdle {
            assertEquals(2L, opened)
            assertTrue(openedCollection)
        }
    }

    @Test
    fun homeRendersModulesInConfiguredOrder() {
        val album = Album(1L, "Test album", "Test artist", null, 0, 0L, emptyList())
        val order = listOf(HomeModule.AlbumOfDay, HomeModule.RecentlyAdded, HomeModule.RecentlyPlayed, HomeModule.LastPlayed, HomeModule.FavoriteAlbums)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    HomeScreen(
                        lastPlayedAlbum = null, lastPlayedPlaylist = null, songsById = emptyMap(),
                        recentlyAddedAlbums = emptyList(), recentSongs = emptyList(), favoriteAlbums = emptyList(),
                        playbackState = PlaybackUiState(), isLibraryLoading = false, isLibraryAuthoritative = false,
                        libraryScanProgress = 0f, favoriteSongIds = emptySet(), topPadding = 0.dp, bottomPadding = 0.dp,
                        scrollToTopRequestVersion = 0, resetScrollOnColdStart = false, playInitialReveal = false,
                        onInitialRevealFinished = {}, onAlbumSelected = { _, _ -> }, onPlaylistSelected = {},
                        onPlayAlbum = {}, onPlayPlaylist = { _, _ -> }, onShufflePlaylist = { _, _ -> },
                        onOpenRecentlyAdded = {}, onSongSelected = {}, onToggleFavorite = {},
                        albumOfDay = album, homeLayout = order,
                    )
                }
            }
        }
        val daily = rule.onNodeWithText("Album of the day").getUnclippedBoundsInRoot().top
        val recentlyPlayed = rule.onNodeWithText("Recently played").getUnclippedBoundsInRoot().top
        assertTrue(daily < recentlyPlayed)
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        rule.onNodeWithText("Album of the day").assert(heading)
        rule.onNodeWithText("Recently played").assert(heading)
    }
}
