package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistEmptyStateInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun emptyAndFailureStatesFollowReadiness() {
        val ready = mutableStateOf(false)
        val failed = mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                PlaylistsScreen(
                    playlists = emptyList(), playlistsReady = ready.value, playlistsFailed = failed.value,
                    smartPlaylists = emptyList(), songsById = emptyMap(), topPadding = 0.dp, bottomPadding = 0.dp,
                    scrollToTopRequestVersion = 0L,
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                    onDeletePlaylists = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                    onOpenPlaylist = { _, _ -> }, onOpenSmartPlaylist = { _, _ -> },
                )
            }
        }
        rule.runOnIdle { failed.value = true }
        rule.onNodeWithText("Playlists are unavailable").assertIsDisplayed()
        rule.runOnIdle { failed.value = false; ready.value = true }
        rule.onNodeWithText("No playlists yet").assertIsDisplayed()
    }
}
