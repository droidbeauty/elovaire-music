package elovaire.music.droidbeauty.app.ui.screens.playlists

import android.net.Uri
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.ImageBitmap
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
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.screens.PlaylistDetailScreen
import elovaire.music.droidbeauty.app.ui.screens.LocalRootWindowHinges
import elovaire.music.droidbeauty.app.ui.screens.RootWindowHinges
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import elovaire.music.droidbeauty.app.ui.screens.rememberPlaylistCoverRequests
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistDetailComposeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun duplicatePlaylistActivityStateAcrossSizes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val songs = listOf(testSong(1L), testSong(2L))
        val byId = songs.associateBy(Song::id)
        val readOnlyBytes = mutableListOf<Int>()
        for (size in listOf(10, 1_000, 10_000)) {
            val playlist = Playlist(42L, "Repeated", List(size) { songs[it % 2].id })
            for (editing in listOf(false, true)) {
                ActivityScenario.launch(PlaylistTestActivity::class.java).use { scenario ->
                    scenario.onActivity { activity ->
                        activity.setContent {
                            MaterialTheme {
                                PlaylistDetailScreen(
                                    playlist = playlist, librarySongs = songs, songsById = byId,
                                    favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                                    bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                                    onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                                    onUpdateSongOrder = { error("Unexpected save") },
                                    onRenamePlaylist = { _, _ -> error("Unexpected rename") },
                                    onToggleFavorite = {},
                                )
                            }
                        }
                    }
                    val edit = composeRule.onNodeWithContentDescription("Edit playlist").assertIsDisplayed()
                    if (editing) {
                        edit.performClick()
                        composeRule.onNodeWithContentDescription("Save playlist changes").assertIsDisplayed()
                    }
                    composeRule.waitForIdle()
                    scenario.onActivity { activity ->
                        val state = Bundle()
                        instrumentation.callActivityOnSaveInstanceState(activity, state)
                        repeat(5) { sample ->
                            val parcel = Parcel.obtain()
                            try {
                                val start = System.nanoTime()
                                parcel.writeBundle(state)
                                val elapsed = System.nanoTime() - start
                                assertTrue(parcel.dataSize() > 0)
                                if (!editing && sample == 0) readOnlyBytes += parcel.dataSize()
                                android.util.Log.i("PlaylistStateScale", "size=$size editing=$editing sample=$sample " +
                                    "bytes=${parcel.dataSize()} marshalNs=$elapsed")
                            } finally {
                                parcel.recycle()
                            }
                        }
                    }
                }
            }
        }
        // Even one additional byte per occurrence would exceed this growth limit.
        assertTrue(readOnlyBytes.last() - readOnlyBytes.first() < 10_000 - 10)
    }

    @Test
    fun rearrangingCollageMovesExistingArtworkRequests() {
        var songs by mutableStateOf((1L..4L).map { id ->
            testSong(id).copy(albumId = id, artUri = Uri.parse("content://test/cover/$id"))
        })
        var requests = emptyList<State<ImageBitmap?>>()
        composeRule.setContent {
            val current = rememberPlaylistCoverRequests(songs)
            SideEffect { requests = current }
        }
        val original = composeRule.runOnIdle {
            assertEquals(4, requests.size)
            songs = songs.reversed()
            requests
        }
        composeRule.runOnIdle {
            assertEquals(4, requests.size)
            original.reversed().forEachIndexed { index, request -> assertSame(request, requests[index]) }
            songs = songs.take(1)
        }
        composeRule.runOnIdle { assertSame(original.last(), requests.single()) }
    }

    @Test
    fun longPlaylistKeepsVisibleSongWhenFoldingAndUnfolding() {
        val folded = mutableStateOf(false)
        val songs = (1L..40L).map(::testSong)
        val playlist = Playlist(81L, "Long playlist", songs.map { it.id })
        composeRule.setContent {
            val density = LocalDensity.current
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(
                LocalRootWindowHinges provides if (folded.value) RootWindowHinges() else RootWindowHinges(book = hinge, bookSeparating = true),
            ) {
                MaterialTheme {
                    Box(Modifier.width(if (folded.value) 600.dp else 840.dp).height(800.dp)) {
                        PlaylistDetailScreen(
                            playlist = playlist, librarySongs = songs, songsById = songs.associateBy { it.id },
                            favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                            bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                            onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                            onUpdateSongOrder = { CompletableDeferred(PlaylistMutationResult.Success(playlist.id)) },
                            onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(playlist.id)) },
                            onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithTag("playlist_detail_songs").performScrollToKey("20:0")
        composeRule.onNodeWithText("Song 20").assertIsDisplayed()
        val initialTop = composeRule.onNodeWithText("Song 20").getUnclippedBoundsInRoot().top.value
        composeRule.runOnIdle { folded.value = true }
        composeRule.onNodeWithText("Song 20").assertIsDisplayed()
        val foldedTop = composeRule.onNodeWithText("Song 20").getUnclippedBoundsInRoot().top.value
        assertTrue("Song anchor shifted while folding: $initialTop -> $foldedTop", kotlin.math.abs(initialTop - foldedTop) < 5f)
        composeRule.runOnIdle { folded.value = false }
        composeRule.onNodeWithText("Song 20").assertIsDisplayed()
        val unfoldedTop = composeRule.onNodeWithText("Song 20").getUnclippedBoundsInRoot().top.value
        assertTrue("Song anchor shifted while unfolding: $foldedTop -> $unfoldedTop", kotlin.math.abs(foldedTop - unfoldedTop) < 5f)
    }

    @Test
    fun bookPostureKeepsPlaylistAndSongsInSafePanesAndPreservesEditMode() {
        val display = composeRule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = composeRule.activity.resources.configuration.fontScale,
        )
        val song = testSong(1L)
        val rtl = mutableStateOf(false)
        val folded = mutableStateOf(false)
        var selected: Int? = null
        composeRule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (folded.value) RootWindowHinges() else RootWindowHinges(book = hinge, bookSeparating = true),
            ) {
                MaterialTheme {
                    Box(Modifier.width(if (folded.value) 600.dp else 840.dp).height(800.dp)) {
                        PlaylistDetailScreen(
                            playlist = Playlist(42L, "Foldable playlist", listOf(song.id)),
                            librarySongs = listOf(song), songsById = mapOf(song.id to song),
                            favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                            bottomPadding = 0.dp, onBack = {}, onPlayPlaylist = { _, _ -> },
                            onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, index -> selected = index },
                            onUpdateSongOrder = { CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                            onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                            onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        val summary = composeRule.onNodeWithTag("playlist_detail_summary").getUnclippedBoundsInRoot()
        val songs = composeRule.onNodeWithTag("playlist_detail_songs").getUnclippedBoundsInRoot()
        assertTrue("Summary overlaps hinge: $summary", summary.right.value <= 420f)
        assertTrue("Songs overlap hinge: $songs", songs.left.value >= 430f)
        composeRule.activity.cacheDir.resolve("playlist-book-layout.png").outputStream().use {
            assertTrue(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        composeRule.onNodeWithText("Song 1").performClick()
        composeRule.runOnIdle { assertEquals(0, selected) }
        composeRule.onNodeWithContentDescription("Edit playlist").performClick()
        composeRule.runOnIdle { folded.value = true }
        composeRule.onNodeWithContentDescription("Save playlist changes").assertIsDisplayed()
        composeRule.runOnIdle { folded.value = false; rtl.value = true }
        val rtlSummary = composeRule.onNodeWithTag("playlist_detail_summary").getUnclippedBoundsInRoot()
        val rtlSongs = composeRule.onNodeWithTag("playlist_detail_songs").getUnclippedBoundsInRoot()
        assertTrue("RTL summary overlaps hinge: $rtlSummary", rtlSummary.left.value >= 430f)
        assertTrue("RTL songs overlap hinge: $rtlSongs", rtlSongs.right.value <= 420f)
        composeRule.onNodeWithContentDescription("Save playlist changes").assertIsDisplayed()
    }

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
    fun emptyPlaylistOffersSongPickerAndOnlySavesOnConfirmation() {
        val song = testSong(1L)
        var submitted: List<Long>? = null
        composeRule.setContent {
            MaterialTheme {
                PlaylistDetailScreen(
                    playlist = Playlist(42L, "Evening", emptyList()), lookupComplete = true,
                    librarySongs = listOf(song), songsById = mapOf(song.id to song), favoriteSongIds = emptySet(),
                    currentSongId = null, isCurrentSongPlaying = false, bottomPadding = 0.dp,
                    onBack = {}, onPlayPlaylist = { _, _ -> }, onShufflePlaylist = { _, _ -> },
                    onSongSelected = { _, _, _ -> },
                    onUpdateSongOrder = { ids ->
                        submitted = ids
                        CompletableDeferred(PlaylistMutationResult.Success(42L))
                    },
                    onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.Success(42L)) },
                    onToggleFavorite = {},
                )
            }
        }
        composeRule.onNodeWithText("Play").assertDoesNotExist()
        composeRule.onNodeWithText("Add songs").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Song 1").performClick()
        composeRule.onNodeWithContentDescription("Confirm added songs").performClick()
        composeRule.runOnIdle { assertEquals(null, submitted) }
        composeRule.onNodeWithContentDescription("Save playlist changes").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { submitted != null }
        assertEquals(listOf(1L), submitted)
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
        composeRule.onNodeWithText("Playlists are unavailable").assertIsDisplayed()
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
