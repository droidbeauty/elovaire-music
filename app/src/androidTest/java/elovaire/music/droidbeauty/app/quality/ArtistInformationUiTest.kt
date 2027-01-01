package elovaire.music.droidbeauty.app.quality

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import android.net.Uri
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.artist.AlbumTrack
import elovaire.music.droidbeauty.app.data.artist.AlbumDetails
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyAlbum
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyReader
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyResult
import elovaire.music.droidbeauty.app.data.artist.ArtistBackdropState
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.screens.ArtistDiscographyPopup
import elovaire.music.droidbeauty.app.ui.screens.ArtistDetailScreen
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.LayoutDirection
import elovaire.music.droidbeauty.app.ui.screens.LocalRootWindowHinges
import elovaire.music.droidbeauty.app.ui.screens.RootWindowHinges
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtistInformationUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun artistDetailSeparatesArtworkAndMusicAcrossBookHinge() {
        val display = rule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = rule.activity.resources.configuration.fontScale,
        )
        val rtl = mutableStateOf(false)
        val folded = mutableStateOf(false)
        val song = Song(
            id = 1, title = "Example song", isExplicit = false, artist = "Example artist",
            album = "Example album", releaseYear = 2020, genre = "Rock", audioFormat = "AAC",
            audioQuality = null, fileName = "example.m4a", albumId = 1, durationMs = 120_000,
            trackNumber = 1, discNumber = 1, dateAddedSeconds = 1, uri = Uri.EMPTY, artUri = null,
        )
        val album = Album(1, "Example album", "Example artist", null, 1, 120_000, listOf(song))
        var selected: Long? = null
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (folded.value) RootWindowHinges() else RootWindowHinges(book = hinge, bookSeparating = true),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.width(if (folded.value) 600.dp else 840.dp).height(800.dp)) {
                        ArtistDetailScreen(
                            artistName = "Example artist", artistSongs = listOf(song), artistAlbums = listOf(album),
                            artistBackdropState = ArtistBackdropState.Fallback(null, "example"),
                            onOpenArtistInfo = {}, songPlayCounts = emptyMap(), favoriteSongIds = emptySet(),
                            currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp, onBack = {},
                            onSongSelected = { chosen, _ -> selected = chosen.id }, onPlayArtist = {},
                            onShuffleArtist = {}, onAlbumSelected = { _, _ -> }, onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        val hero = rule.onNodeWithTag("artist_detail_hero").getUnclippedBoundsInRoot()
        val list = rule.onNodeWithTag("artist_detail_list").getUnclippedBoundsInRoot()
        assertTrue("Artwork must stay left of the hinge: $hero", hero.right.value <= 420f)
        assertTrue("Music must stay right of the hinge: $list", list.left.value >= 430f)
        rule.onNodeWithText("Example song").performClick()
        rule.runOnIdle { assertEquals(1L, selected) }
        capture("artist-book-layout.png")
        rule.runOnIdle { rtl.value = true }
        val rtlHero = rule.onNodeWithTag("artist_detail_hero").getUnclippedBoundsInRoot()
        val rtlList = rule.onNodeWithTag("artist_detail_list").getUnclippedBoundsInRoot()
        assertTrue("RTL artwork must stay right of the hinge: $rtlHero", rtlHero.left.value >= 430f)
        assertTrue("RTL music must stay left of the hinge: $rtlList", rtlList.right.value <= 420f)
        rule.onNodeWithText("Example song").assertIsDisplayed()
        rule.runOnIdle { rtl.value = false; folded.value = true }
        rule.onNodeWithTag("artist_detail_list").performScrollToKey("artist_information")
        rule.runOnIdle { folded.value = false }
        rule.onNodeWithText("Artist information").assertIsDisplayed()
    }

    @Test
    fun artistPreviewShowsLibrarySectionsAndOpensInformation() {
        val song = Song(
            id = 1, title = "Example song", isExplicit = false, artist = "Example artist",
            album = "Example album", releaseYear = 2020, genre = "Rock", audioFormat = "AAC",
            audioQuality = null, fileName = "example.m4a", albumId = 1, durationMs = 120_000,
            trackNumber = 1, discNumber = 1, dateAddedSeconds = 1, uri = Uri.EMPTY, artUri = null,
        )
        val album = Album(1, "Example album", "Example artist", null, 1, 120_000, listOf(song))
        var openedArtist: String? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ArtistDetailScreen(
                        artistName = "Example artist", artistSongs = listOf(song), artistAlbums = listOf(album),
                        artistBackdropState = ArtistBackdropState.Fallback(null, "example"),
                        onOpenArtistInfo = { openedArtist = it }, songPlayCounts = emptyMap(),
                        favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                        bottomPadding = 0.dp, onBack = {}, onSongSelected = { _, _ -> },
                        onPlayArtist = {}, onShuffleArtist = {}, onAlbumSelected = { _, _ -> }, onToggleFavorite = {},
                    )
                }
            }
        }
        rule.onAllNodesWithText("Example artist").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Example song").assertIsDisplayed()
        capture("artist-preview-test.png")
        rule.onNodeWithTag("artist_detail_list").performScrollToKey("artist_information")
        rule.onNodeWithText("Artist information").performClick()
        rule.runOnIdle { assertEquals("Example artist", openedArtist) }
    }

    @Test
    fun biographyAndExpandableDiscographyAreVisible() {
        val visible = mutableStateOf(true)
        var requests = 0
        val reader = object : ArtistDiscographyReader {
            override suspend fun albumDetails(releaseGroupId: String): AlbumDetails {
                requests++
                return AlbumDetails(
                    12, listOf("alternative r&b", "folk"), "A debut recorded live", null,
                    tracks = List(12) { AlbumTrack("Track ${it + 1}", 183_000L + it * 1000L) },
                    composers = listOf("Example writer"), producers = listOf("Example producer"),
                )
            }

            override suspend fun discography(artistName: String): ArtistDiscographyResult =
                ArtistDiscographyResult.Found(
                    albums = listOf(ArtistDiscographyAlbum("Example album", "2020", "release")),
                    description = "An example artist biography with a clear description",
                    genres = listOf("Rock"),
                    descriptionSourceUrl = "https://en.wikipedia.org/wiki/Example",
                )
        }
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    ArtistDiscographyPopup(
                        artistName = if (visible.value) "Example artist" else null,
                        reader = reader,
                        visible = visible.value,
                        onDismiss = { visible.value = false },
                    )
                }
            }
        }
        rule.waitUntil(5_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("An example artist biography with a clear description"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("An example artist biography with a clear description").assertIsDisplayed()
        rule.onNodeWithText("Rock").assertIsDisplayed()
        rule.onNodeWithText("Wikipedia · MusicBrainz").assertIsDisplayed()
        rule.onNodeWithText("About the artist").assertIsDisplayed()
        capture("artist-info-test.png")
        rule.onNodeWithText("Discography").performClick()
        rule.onNodeWithText("Example album").assertIsDisplayed()
        rule.onNodeWithText("2020").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, requests) }
        rule.onNodeWithText("Example album").performClick()
        rule.onNodeWithText("A debut recorded live").assertExists()
        rule.onNodeWithText("Example album").performClick()
        rule.onNodeWithText("A debut recorded live").assertDoesNotExist()
        rule.onNodeWithText("Example album").performClick()
        rule.onNodeWithText("A debut recorded live").assertExists()
        rule.runOnIdle { assertEquals(1, requests) }
        rule.onNodeWithText("Alternative R&B", substring = true).assertExists()
        rule.onNodeWithText("Example writer").assertExists()
        rule.onNodeWithText("Example producer").assertExists()
        rule.onNodeWithText("Track 1").assertIsDisplayed()
        rule.onNodeWithText("3:03").assertIsDisplayed()
        rule.onNodeWithText("Track 5").assertIsDisplayed()
        capture("artist-discography.png")
        rule.onNodeWithTag("album_tracks").performTouchInput { swipeLeft() }
        rule.onNodeWithText("Track 6").assertIsDisplayed()
        rule.onNodeWithTag("album_tracks").performTouchInput { swipeLeft() }
        rule.onNodeWithText("Track 12").assertIsDisplayed()
        rule.onNodeWithText("About the artist").performClick()
        rule.onNodeWithText("An example artist biography with a clear description").assertIsDisplayed()
        rule.onNodeWithText("Example album").assertDoesNotExist()
        rule.onNodeWithText("Discography").performClick()
        rule.onNodeWithText("Example album").assertIsDisplayed()
        rule.runOnIdle { assertEquals(1, requests) }
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { visible.value = false }
        rule.mainClock.advanceTimeBy(80)
        rule.onNodeWithText("Example artist").assertExists()
        rule.onNodeWithText("Example album").assertExists()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Example artist").assertDoesNotExist()
    }

    private fun capture(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve(name).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
