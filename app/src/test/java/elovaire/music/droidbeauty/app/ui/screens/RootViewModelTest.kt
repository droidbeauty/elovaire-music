package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.core.RootViewModelDependencies
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.playback.PlaybackUiState
import elovaire.music.droidbeauty.app.data.settings.UserDataReadiness
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.testing.FakeLibraryReader
import elovaire.music.droidbeauty.app.testing.FakeRootSettingsReader
import elovaire.music.droidbeauty.app.testing.MainDispatcherRule
import elovaire.music.droidbeauty.app.testing.testAlbum
import elovaire.music.droidbeauty.app.testing.testSong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RootViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun readyStateNeverPublishesStaleSmartPlaylistsDuringReload() = runTest(mainDispatcherRule.scheduler) {
        val settings = FakeRootSettingsReader().apply { userDataReadiness.value = UserDataReadiness.Initializing }
        val viewModel = RootViewModel(
            object : RootViewModelDependencies {
                override val libraryReader = FakeLibraryReader()
                override val appearanceSettings = settings
                override val userData = settings
                override val playbackState = MutableStateFlow(PlaybackUiState())
            },
        )
        val emitted = mutableListOf<RootAppState>()
        backgroundScope.launch { viewModel.appState.collect { emitted.add(it) } }
        runCurrent()
        val playlist = SmartPlaylist(id = 42L, name = "Mix", createdAtMs = 1L, updatedAtMs = 1L)
        settings.smartPlaylists.value = listOf(playlist)
        settings.userDataReadiness.value = UserDataReadiness.Ready
        runCurrent()

        val readyStates = emitted.filter { it.userDataReady }
        assertTrue(readyStates.isNotEmpty())
        assertTrue(readyStates.all { it.smartPlaylists == listOf(playlist) })
        settings.userDataReadiness.value = UserDataReadiness.Degraded
        runCurrent()
        assertTrue(viewModel.appState.value.userDataFailed)
        assertEquals(false, viewModel.appState.value.userDataReady)
    }

    @Test
    fun appStateAggregatesLibraryPlaybackAndAppearanceChanges() =
        runTest(mainDispatcherRule.scheduler) {
            val library = FakeLibraryReader()
            val playback = MutableStateFlow(PlaybackUiState())
            val settings = FakeRootSettingsReader()
            val viewModel = RootViewModel(
                object : RootViewModelDependencies {
                    override val libraryReader = library
                    override val appearanceSettings = settings
                    override val userData = settings
                    override val playbackState = playback
                },
            )
            backgroundScope.launch { viewModel.appState.collect {} }
            advanceUntilIdle()

            val song = testSong()
            library.mutableContentState.value = LibraryContentState(
                songs = listOf(song),
                albums = listOf(testAlbum(songs = listOf(song))),
                contentRevision = "revision-1",
            )
            playback.value = playback.value.copy(isPlaying = true)
            settings.onlineLyricsEnabled.value = false
            advanceUntilIdle()

            assertEquals(listOf(song), viewModel.appState.value.library.songs)
            assertTrue(viewModel.appState.value.playback.isPlaying)
            assertEquals(false, viewModel.appState.value.onlineLyricsEnabled)
        }
}
