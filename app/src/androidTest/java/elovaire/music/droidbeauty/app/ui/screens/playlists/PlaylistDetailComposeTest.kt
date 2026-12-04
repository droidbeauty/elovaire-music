package elovaire.music.droidbeauty.app.ui.screens.playlists

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.screens.PlaylistDetailScreen
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistDetailComposeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun repeatedSongsRenderAndRemainInTheSavedOrder() {
        val first = testSong(1L)
        val second = testSong(2L)
        var saved: List<Long>? = null
        var selectedIndex: Int? = null
        composeRule.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = Playlist(42L, "Repeated", listOf(1L, 2L, 1L)),
                    librarySongs = listOf(first, second), songsById = mapOf(1L to first, 2L to second),
                    favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                    bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                    onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, index -> selectedIndex = index },
                    onUpdateSongOrder = { saved = it; CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }
        composeRule.onAllNodesWithText("Song 1").assertCountEquals(2)
        composeRule.onAllNodesWithText("Song 1")[1].performClick()
        composeRule.runOnIdle { assertEquals(2, selectedIndex) }
        composeRule.onNodeWithContentDescription("Edit playlist").performClick()
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { saved != null }
        assertEquals(listOf(1L, 2L, 1L), saved)
    }

    @Test
    fun unavailableStoreShowsErrorInsteadOfEndlessLoading() {
        composeRule.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = null, lookupComplete = false, lookupFailed = true,
                    librarySongs = emptyList(), songsById = emptyMap(), favoriteSongIds = emptySet(),
                    currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp,
                    onBack = {}, onPlayPlaylist = { _, _ -> }, onShufflePlaylist = { _, _ -> },
                    onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = { CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }
        composeRule.onNodeWithText("User-data store failed").assertIsDisplayed()
    }

    @Test
    fun editingSurvivesTemporaryPlaylistReload() {
        val song = testSong(1L)
        val playlist = Playlist(42L, "Interaction Test", listOf(song.id))
        var loaded by mutableStateOf(true)
        composeRule.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = playlist.takeIf { loaded }, lookupComplete = loaded,
                    librarySongs = listOf(song), songsById = mapOf(song.id to song),
                    favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                    bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                    onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = { CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }
        composeRule.onNodeWithContentDescription("Edit playlist").performClick()
        composeRule.runOnIdle { loaded = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { loaded = true }
        composeRule.onNodeWithContentDescription("Save playlist changes").assertIsDisplayed()
    }

    @Test
    fun savingPlaylistDisablesRepeatedSaveUntilMutationCompletes() {
        val pendingSave = CompletableDeferred<PlaylistMutationResult>()
        var saveCount = 0
        val song = testSong(1L)
        composeRule.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = Playlist(42L, "Interaction Test", listOf(song.id)),
                    librarySongs = listOf(song), songsById = mapOf(song.id to song),
                    favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                    bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                    onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = { saveCount++; pendingSave },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Edit playlist").performClick()
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()
        composeRule.onNodeWithContentDescription("Save playlist changes").assertIsNotEnabled()
        composeRule.runOnIdle {
            assertEquals(1, saveCount)
            pendingSave.complete(PlaylistMutationResult.Success(42L))
        }
        composeRule.onNodeWithContentDescription("Edit playlist").assertIsDisplayed()
    }

    @Test
    fun savingPlaylistSurvivesRestorationWithoutSubmittingTwice() {
        val pendingSave = CompletableDeferred<PlaylistMutationResult>()
        var saveCount = 0
        val song = testSong(1L)
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = Playlist(42L, "Interaction Test", listOf(song.id)),
                    librarySongs = listOf(song), songsById = mapOf(song.id to song),
                    favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                    bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                    onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = { saveCount++; pendingSave },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Edit playlist").performClick()
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithContentDescription("Save playlist changes").assertIsNotEnabled()
        composeRule.runOnIdle {
            assertEquals(1, saveCount)
            pendingSave.complete(PlaylistMutationResult.Success(42L))
        }
        composeRule.onNodeWithContentDescription("Edit playlist").assertIsDisplayed()
    }

    @Test
    fun failedSaveAfterRestorationAllowsRetry() {
        val pendingSave = CompletableDeferred<PlaylistMutationResult>()
        var saveCount = 0
        val song = testSong(1L)
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = Playlist(42L, "Interaction Test", listOf(song.id)),
                    librarySongs = listOf(song), songsById = mapOf(song.id to song),
                    favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                    bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                    onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = {
                        saveCount++
                        if (saveCount == 1) pendingSave else CompletableDeferred(PlaylistMutationResult.Success(42L))
                    },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Edit playlist").performClick()
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.runOnIdle { pendingSave.complete(PlaylistMutationResult.NotFound) }
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()
        composeRule.onNodeWithContentDescription("Edit playlist").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(2, saveCount) }
    }

    @Test
    fun addManySongsThenSaveSubmitsExactFinalDraft() {
        val initialIds = (1L..20L).toList()
        val librarySongs = (1L..80L).map(::testSong)
        var submittedSongIds: List<Long>? = null
        val playlist = Playlist(42L, "Interaction Test", initialIds)

        composeRule.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = playlist,
                    librarySongs = librarySongs,
                    songsById = librarySongs.associateBy(Song::id),
                    favoriteSongIds = emptySet(),
                    currentSongId = null,
                    isCurrentSongPlaying = false,
                    bottomPadding = 0.dp,
                    onBack = {},
                    onPlayPlaylist = { _, _ -> },
                    onShufflePlaylist = { _, _ -> },
                    onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = { ids ->
                        submittedSongIds = ids
                        CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(42L))
                    },
                    onRenamePlaylist = { _, _ ->
                        CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(42L))
                    },
                    onToggleFavorite = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Edit playlist").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Add songs").performClick()
        val searchField = composeRule.onNode(hasSetTextAction())
        (21L..80L).forEach { id ->
            searchField.performTextClearance()
            searchField.performTextInput("Song $id")
            composeRule.waitForIdle()
            composeRule.onNode(hasText("Song $id", substring = true) and hasSetTextAction().not()).performClick()
        }
        composeRule.onNodeWithContentDescription("Confirm added songs").performClick()
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) { submittedSongIds != null }
        assertEquals((1L..80L).toList(), submittedSongIds)
    }

    private fun testSong(id: Long) = Song(
        id = id,
        title = "Song $id",
        isExplicit = false,
        artist = "Artist",
        album = "Album",
        releaseYear = null,
        genre = "Genre",
        audioFormat = "mp3",
        audioQuality = null,
        fileName = "song-$id.mp3",
        albumId = 1L,
        durationMs = 1_000L,
        trackNumber = id.toInt(),
        discNumber = 1,
        dateAddedSeconds = id,
        uri = Uri.parse("content://test/song/$id"),
        artUri = null,
    )
}
