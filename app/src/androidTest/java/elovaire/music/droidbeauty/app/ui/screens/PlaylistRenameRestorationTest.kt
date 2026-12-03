package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.runtime.CompositionLocalProvider
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistMissingCopy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistRenameRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun renameDraftAndTargetSurviveRestoration() {
        var saved: Pair<Long, String>? = null
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                PlaylistsScreen(
                    playlists = listOf(Playlist(id = 42L, name = "Original")),
                    smartPlaylists = emptyList(), songsById = emptyMap(),
                    topPadding = 64.dp, bottomPadding = 0.dp, scrollToTopRequestVersion = 0L,
                    onRenamePlaylist = { id, name ->
                        saved = id to name
                        CompletableDeferred(PlaylistMutationResult.Success(id))
                    },
                    onDeletePlaylists = { CompletableDeferred(PlaylistMutationResult.Success()) },
                    onOpenPlaylist = { _, _ -> }, onOpenSmartPlaylist = { _, _ -> },
                )
            }
        }

        rule.onNodeWithText("Original").performTouchInput { longClick() }
        rule.onNodeWithText("Rename").performClick()
        rule.onNode(hasSetTextAction(), useUnmergedTree = true).performTextReplacement("New name")
        restoration.emulateSavedInstanceStateRestore()
        rule.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("New name")
        rule.onNode(hasClickAction() and hasAnyDescendant(hasText("Save")), useUnmergedTree = true).performClick()
        rule.runOnIdle { assertEquals(42L to "New name", saved) }
    }

    @Test
    fun selectedPlaylistSurvivesTemporaryUnloadedState() {
        val playlists = mutableStateOf(listOf(Playlist(id = 42L, name = "Original")))
        val ready = mutableStateOf(true)
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                PlaylistsScreen(
                    playlists = playlists.value, playlistsReady = ready.value,
                    smartPlaylists = emptyList(), songsById = emptyMap(),
                    topPadding = 64.dp, bottomPadding = 0.dp, scrollToTopRequestVersion = 0L,
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success()) },
                    onDeletePlaylists = { CompletableDeferred(PlaylistMutationResult.Success()) },
                    onOpenPlaylist = { _, _ -> }, onOpenSmartPlaylist = { _, _ -> },
                )
            }
        }
        rule.onNodeWithText("Original").performTouchInput { longClick() }
        rule.onNodeWithText("Rename").assertExists()
        rule.runOnIdle { ready.value = false; playlists.value = emptyList() }
        rule.onNodeWithText("Rename").assertDoesNotExist()
        rule.runOnIdle { playlists.value = listOf(Playlist(id = 42L, name = "Original")); ready.value = true }
        rule.onNodeWithText("Rename").assertExists()
        rule.runOnIdle { playlists.value = emptyList() }
        rule.onNodeWithText("Rename").assertDoesNotExist()
    }

    @Test
    fun smartPlaylistMissingStateWaitsForLookup() {
        val ready = mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    SmartPlaylistUnavailableScreen(lookupComplete = ready.value, onBack = {})
                }
            }
        }
        val missingMessage = smartPlaylistMissingCopy(AppLanguage.English).message
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertIsDisplayed()
        rule.onNodeWithText(missingMessage).assertDoesNotExist()
        rule.runOnIdle { ready.value = true }
        rule.onNodeWithText(missingMessage).assertIsDisplayed()
    }
}
