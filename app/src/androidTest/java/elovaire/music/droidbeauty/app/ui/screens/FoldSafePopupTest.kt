package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.activity.compose.BackHandler
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.data.changelog.ChangelogRepository
import org.junit.Assert.assertEquals
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyReader
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FoldSafePopupTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun changelogBackKeepsParentAndReleaseUntilExitCompletes() {
        val releases = ChangelogRepository(rule.activity.applicationContext).loadReleases()
        val change = (releases.firstOrNull { it.version == BuildConfig.VERSION_NAME } ?: releases.first()).changes.first()
        val visible = mutableStateOf(true)
        var parentBacks = 0
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                    BackHandler { parentBacks++ }
                    ChangelogSheet(visible.value, onDismiss = { visible.value = false })
                }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(change).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(change).assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(80)
        assertEquals(false, visible.value)
        assertEquals(0, parentBacks)
        rule.onNodeWithText(change).assertExists()
        rule.onNodeWithText("No changelog entries yet").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithTag("changelog_popup_card", useUnmergedTree = true).assertDoesNotExist()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { assertEquals(1, parentBacks) }
    }

    @Test
    fun sourceChooserCoversTheHeaderAndRestoresItAfterBackdropTap() {
        val controller = SharedTopBarController()
        var backs = 0
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.English,
                    LocalUseSharedTopBarBackdrop provides true,
                    LocalSharedTopBarController provides controller,
                ) {
                    LibraryFoldersScreen(
                        appLanguage = AppLanguage.English, folders = emptyList(), networkSources = emptyList(),
                        networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp,
                        onBack = { backs++ }, onAddFolder = {}, onAddNetworkSource = { _, _ -> },
                        onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    )
                }
            }
        }
        val back = rule.onNodeWithContentDescription("Back")
        val position = back.fetchSemanticsNode().boundsInRoot.center
        rule.onNodeWithText("Add source").performClick()
        rule.onNodeWithText("Network source").assertIsDisplayed()
        back.assertDoesNotExist()
        rule.onRoot().performTouchInput { click(position) }
        rule.onNodeWithText("Network source").assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, backs) }
        back.performClick()
        rule.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun changelogAndArtistCardsFollowBookAndTabletopRegions() {
        val mode = mutableStateOf(0)
        val rtl = mutableStateOf(false)
        val artist = mutableStateOf(false)
        var dismissCount = 0
        val reader = object : ArtistDiscographyReader {
            override suspend fun discography(artistName: String): ArtistDiscographyResult = ArtistDiscographyResult.NotFound
        }
        val display = rule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = rule.activity.resources.configuration.fontScale,
        )
        rule.setContent {
            val density = fixtureDensity
            val book = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            val tabletop = with(density) { Rect(0f, 400.dp.toPx(), 840.dp.toPx(), 410.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides when (mode.value) {
                    1 -> RootWindowHinges(book = book, bookSeparating = true)
                    2 -> RootWindowHinges(tabletop = tabletop)
                    else -> RootWindowHinges()
                },
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        Box(Modifier.width(840.dp).height(800.dp)) {
                            if (artist.value) ArtistDiscographyPopup("Artist", reader, true, onDismiss = { dismissCount++ })
                            else ChangelogSheet(true, onDismiss = { dismissCount++ })
                        }
                    }
                }
            }
        }
        fun verify(tag: String, closeLabel: String) {
            val flat = rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("Wide card must have a bounded width", with(fixtureDensity) {
                (flat.right - flat.left).toPx().roundToInt() <= 600.dp.roundToPx()
            })
            rule.runOnIdle { mode.value = 1 }
            assertTrue("Card must stay left of the book hinge", with(fixtureDensity) {
                rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().right.toPx().roundToInt() <= 420.dp.roundToPx()
            })
            rule.onNodeWithContentDescription(closeLabel).assertIsDisplayed()
            rule.mainClock.advanceTimeBy(500)
            rule.activity.cacheDir.resolve("$tag.png").outputStream().use {
                assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            rule.runOnIdle { rtl.value = true }
            assertTrue("RTL card must stay right of the book hinge", with(fixtureDensity) {
                rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().left.toPx().roundToInt() >= 430.dp.roundToPx()
            })
            rule.runOnIdle { rtl.value = false; mode.value = 2 }
            assertTrue("Card must stay below the tabletop hinge", with(fixtureDensity) {
                rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().top.toPx().roundToInt() >= 410.dp.roundToPx()
            })
            rule.onNodeWithContentDescription(closeLabel).assertIsDisplayed().performClick()
            rule.runOnIdle { mode.value = 0 }
        }
        verify("changelog_popup_card", "Close changelog")
        rule.runOnIdle { assertTrue(dismissCount == 1) }
        rule.runOnIdle { artist.value = true }
        verify("artist_discography_card", "Close artist information")
        rule.runOnIdle { assertTrue(dismissCount == 2) }
    }
}
