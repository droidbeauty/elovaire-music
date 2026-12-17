package elovaire.music.droidbeauty.app.ui.screens

import android.os.Bundle
import android.os.Parcel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistRule
import elovaire.music.droidbeauty.app.data.smartplaylists.NumericOperator
import elovaire.music.droidbeauty.app.data.smartplaylists.TextRuleMode
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartPlaylistEditorRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun unavailableStoreShowsErrorForSmartPlaylistEditor() {
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                SmartPlaylistEditorLoadingGate(
                    playlistId = 42L, playlistAvailable = false,
                    lookupComplete = false, lookupFailed = true, onBack = {},
                ) { error("Editor must not open when its playlist is unavailable") }
            }
        }
        rule.onNodeWithText("Playlists are unavailable").assertIsDisplayed()
    }

    @Test
    fun editedRuleSurvivesReloadAndRestorationWhileLoading() {
        val playlist = SmartPlaylist(
            id = 42L, name = "Mix", rules = listOf(SmartPlaylistRule.TitleContains("Initial")),
            createdAtMs = 1L, updatedAtMs = 1L,
        )
        var available by mutableStateOf(true)
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                SmartPlaylistEditorLoadingGate(
                    playlistId = playlist.id, playlistAvailable = available,
                    lookupComplete = available, onBack = {},
                ) {
                    SmartPlaylistEditorScreen(
                        playlist = playlist, songs = emptyList(), favoriteSongIds = emptySet(),
                        songPlayCounts = emptyMap(), bottomPadding = 0.dp, onBack = {}, onSave = {},
                    )
                }
            }
        }
        rule.onNode(hasSetTextAction() and hasText("Initial"), useUnmergedTree = true)
            .performTextReplacement("Unfinished rule")
        rule.runOnIdle { available = false }
        rule.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        rule.runOnIdle { available = true }
        rule.onNode(hasSetTextAction() and hasText("Unfinished rule"), useUnmergedTree = true)
            .assertTextContains("Unfinished rule")
    }

    @Test
    fun editedRuleSurvivesRestoration() {
        val playlist = SmartPlaylist(
            id = 42L, name = "Mix", rules = listOf(SmartPlaylistRule.TitleContains("Initial")),
            createdAtMs = 1L, updatedAtMs = 1L,
        )
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                SmartPlaylistEditorScreen(
                    playlist = playlist, songs = emptyList(), favoriteSongIds = emptySet(),
                    songPlayCounts = emptyMap(), bottomPadding = 0.dp, onBack = {}, onSave = {},
                )
            }
        }
        rule.onNode(hasSetTextAction() and hasText("Initial"), useUnmergedTree = true)
            .performTextReplacement("Unfinished rule")
        restoration.emulateSavedInstanceStateRestore()
        rule.onNode(hasSetTextAction() and hasText("Unfinished rule"), useUnmergedTree = true)
            .assertTextContains("Unfinished rule")
    }

    @Test
    fun allRuleDraftsSurviveAndroidSavedStateParcel() {
        val drafts = arrayListOf<SmartPlaylistRule>(
            SmartPlaylistRule.TitleContains("", negate = true),
            SmartPlaylistRule.ArtistContains("Żółć"),
            SmartPlaylistRule.AlbumContains("Album", negate = true),
            SmartPlaylistRule.GenreMatches("", TextRuleMode.DoesNotContain),
            SmartPlaylistRule.FavoriteIs(false),
            SmartPlaylistRule.DurationBetween(minMs = null, maxMs = 42_000L),
            SmartPlaylistRule.PlayCount(NumericOperator.LessThan, 7),
            SmartPlaylistRule.FileFormatIs(""),
            SmartPlaylistRule.FolderContains("  draft  "),
        )
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(Bundle().apply { putSerializable("rules", drafts) })
            parcel.setDataPosition(0)
            val restored = requireNotNull(parcel.readBundle(SmartPlaylistRule::class.java.classLoader))
            @Suppress("DEPRECATION")
            assertEquals(drafts, restored.getSerializable("rules"))
        } finally {
            parcel.recycle()
        }
    }
}
