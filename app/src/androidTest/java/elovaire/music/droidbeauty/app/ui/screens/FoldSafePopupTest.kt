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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
                            else ChangelogBottomSheetOverlay(emptyList(), true, onDismiss = { dismissCount++ })
                        }
                    }
                }
            }
        }
        fun verify(tag: String, closeLabel: String) {
            val flat = rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("Wide card must have a bounded width", (flat.right - flat.left).value <= 601f)
            rule.runOnIdle { mode.value = 1 }
            assertTrue("Card must stay left of the book hinge", rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().right.value <= 420f)
            rule.onNodeWithContentDescription(closeLabel).assertIsDisplayed()
            rule.mainClock.advanceTimeBy(500)
            rule.activity.cacheDir.resolve("$tag.png").outputStream().use {
                assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            rule.runOnIdle { rtl.value = true }
            assertTrue("RTL card must stay right of the book hinge", rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().left.value >= 430f)
            rule.runOnIdle { rtl.value = false; mode.value = 2 }
            assertTrue("Card must stay below the tabletop hinge", rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value >= 410f)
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
