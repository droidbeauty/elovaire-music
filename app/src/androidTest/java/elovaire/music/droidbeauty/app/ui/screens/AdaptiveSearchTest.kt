package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.search.SearchArtistResult
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdaptiveSearchTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun replacingArtistWithPlaylistPreservesQueryThroughResizeAndBack() {
        val width = mutableStateOf(900.dp)
        val query = mutableStateOf("Blue")
        val density = rule.activity.adaptiveFixtureDensity(widthDp = 900, fontScale = 1f)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides density, LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    val controller = rememberNavController()
                    val nav = rememberRootNavigationState(controller)
                    @Composable
                    fun Results(selection: String?) {
                        fun open(route: String) {
                            if (selection == null) nav.navigateTo(route) else nav.selectSearchResultInPane(route)
                        }
                        CompositionLocalProvider(LocalSearchSelection provides selection) {
                            SearchRoute(
                                libraryState = LibraryUiState(permissionGranted = true),
                                onCloseDetail = if (selection != null) nav::navigateUp else null,
                                playlists = listOf(Playlist(7, "Blue nights", listOf(1L))),
                                state = SearchUiState(
                                    query = query.value, resultQuery = query.value, contentMode = SearchContentMode.Results,
                                    matchingArtists = listOf(SearchArtistResult("Blue sky", 2, null)),
                                ),
                                favoriteSongIds = emptySet(), topPadding = 0.dp,
                                bottomPadding = 0.dp, scrollToTopRequestVersion = 0L,
                                onQueryChange = { query.value = it }, onShowAllSongResultsChange = {},
                                onSearchSongSortModeChange = {}, onShowSearchSongSortOptionsChange = {},
                                onSearchActiveChanged = {}, onPlaySong = { _, _ -> },
                                rememberArtistSearch = {}, rememberAlbumSearch = {},
                                onAlbumSelected = { _, _ -> }, onArtistSelected = { open(Routes.artist(it)) },
                                onAudiobookSelected = {}, onPlaylistSelected = { open(Routes.playlist(it.id)) },
                                onToggleFavorite = {}, onClearSearchHistory = {}, onClearQuery = { query.value = "" },
                                onResetSearchUi = { query.value = "" },
                            )
                        }
                    }
                    NavHost(controller, SEARCH_ROUTE, Modifier.width(width.value).height(800.dp)
                        .background(MaterialTheme.colorScheme.background)) {
                        composable(SEARCH_ROUTE) { Results(null) }
                        listOf(RootRouteRegistry.ARTIST, RootRouteRegistry.PLAYLIST).forEach { route ->
                            val artist = route == RootRouteRegistry.ARTIST
                            val arg = if (artist) "artistName" else "playlistId"
                            composable(route, arguments = listOf(navArgument(arg) {
                                type = if (artist) NavType.StringType else NavType.LongType
                            })) { entry ->
                                BrowseDetailRoute(browser = { Results(entry.concreteNavigationRoute()) }) {
                                    Text(if (artist) "Artist detail" else "Playlist detail", color = MaterialTheme.colorScheme.onBackground)
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Blue sky").performClick()
        rule.onNodeWithText("Blue sky").assertIsSelected()
        rule.onNodeWithText("Blue nights").performClick()
        rule.onNodeWithText("Blue nights").assertIsSelected()
        val header = rule.onNodeWithText("Search").fetchSemanticsNode().boundsInRoot
        val field = rule.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("Header overlaps search input: $header / $field", header.bottom <= field.top)
        rule.activity.cacheDir.resolve("search-browser.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { width.value = 390.dp }
        rule.onNodeWithTag("browse_pane").assertDoesNotExist()
        rule.onNodeWithText("Playlist detail").assertExists()
        rule.runOnIdle { width.value = 900.dp }
        rule.onNodeWithText("Blue nights").assertIsSelected()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("browse_pane").assertDoesNotExist()
        rule.onNodeWithText("Blue").assertExists()
    }
}
