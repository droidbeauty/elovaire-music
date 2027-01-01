package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.core.SettingsActionDependencies
import elovaire.music.droidbeauty.app.core.ServerSettingsActions
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.settings.AppearanceSettingsStore
import elovaire.music.droidbeauty.app.data.settings.AppearanceSettingsWriter
import elovaire.music.droidbeauty.app.data.settings.InitialConfigurationSettings
import elovaire.music.droidbeauty.app.data.settings.FavoritesStore
import elovaire.music.droidbeauty.app.data.settings.LibrarySettingsWriter
import elovaire.music.droidbeauty.app.data.settings.PlaybackSettingsWriter
import elovaire.music.droidbeauty.app.data.settings.PlaylistStore
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.testing.testSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RootActionsTest {
    @Test
    fun playbackKeepsTheFirstSongForEachChapterSourceInBookOrder() {
        val first = testSong(-2L)
        val second = testSong(1L)
        val chapters = listOf(first, second, first.copy(title = "Duplicate"), second)
            .mapIndexed { index, song -> AudiobookPart(song, index + 1) }
        assertEquals(listOf(first, second), audiobookPlaybackSongs(chapters))
    }

    @Test
    fun playlistActions_delegateThroughNarrowDependencies() = runBlocking {
        val store = FakePlaylistStore()
        val favorites = FakeFavoritesStore()
        val actions = RootPlaylistActions(
            playlistStore = store,
            favoritesStore = favorites,
        )

        val created = actions.createPlaylist("Road").await()
        assertEquals(PlaylistMutationResult.Success(42L), created)
        val result = actions.addSongsToPlaylist(42L, listOf(7L, 9L)).await()
        actions.toggleFavorite(7L)
        actions.setSongsFavorite(listOf(7L, 9L), true)

        assertEquals(PlaylistMutationResult.Success(42L), result)
        assertEquals("Road", store.createdName)
        assertEquals(42L to listOf(7L, 9L), store.addedSongs)
        assertEquals(7L, favorites.toggledSongId)
        assertEquals(listOf(7L, 9L) to true, favorites.favoriteBatch)
    }

    @Test
    fun settingsActions_delegateThroughFeatureScopedWriters() {
        val appearance = FakeAppearanceSettingsWriter()
        val playback = FakePlaybackSettingsWriter()
        val actions = SettingsRouteActions(
            object : SettingsActionDependencies {
                override val appearanceSettings = appearance
                override val appearanceSettingsReader = FakeAppearanceSettingsStore()
                override val librarySettings = FakeLibrarySettingsWriter()
                override val playbackSettings = playback
                override val serverSettings = object : ServerSettingsActions {
                    override val cacheEnabled = MutableStateFlow(true)
                    override val cacheSizeMiB = MutableStateFlow(512)
                    override fun setCacheEnabled(enabled: Boolean) { cacheEnabled.value = enabled }
                    override fun setCacheSizeMiB(sizeMiB: Int) { cacheSizeMiB.value = sizeMiB }
                    override suspend fun cacheUsageBytes() = 0L
                    override suspend fun clearCache() = Unit
                }
                override val initialConfigurationSettings = object : InitialConfigurationSettings {
                    override val initialConfigurationPending = MutableStateFlow<Boolean?>(null)
                    override val initialConfigurationOnlineChoiceMade = MutableStateFlow(false)
                    override fun beginInitialConfiguration() = Unit
                    override fun chooseOnlineServices(enabled: Boolean) = Unit
                    override fun finishInitialConfiguration() = Unit
                }
            },
        )

        actions.setAppLanguage(AppLanguage.Polish)
        actions.updateTreble(0.75f)
        actions.setAudiobookPlaybackSpeed(1.3f)
        actions.setAudiobookRewindOnResume(true)
        actions.setOnlineLyricsEnabled(false)

        assertEquals(AppLanguage.Polish, appearance.language)
        assertEquals(0.75f, playback.treble)
        assertEquals(1.3f, playback.audiobookSpeed)
        assertEquals(true, playback.rewindOnResume)
        assertEquals(false, playback.onlineLyricsEnabled)
        assertEquals(false, playback.onlineServicesEnabled)

        actions.setOnlineLyricsEnabled(true)
        assertEquals(true, playback.onlineLyricsEnabled)
        assertEquals(true, playback.onlineServicesEnabled)
    }
}

private class FakePlaylistStore : PlaylistStore {
    var createdName: String? = null
    var addedSongs: Pair<Long, List<Long>>? = null

    override fun createPlaylist(name: String): CompletableDeferred<PlaylistMutationResult> {
        createdName = name
        return CompletableDeferred(PlaylistMutationResult.Success(42L))
    }

    override fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>): CompletableDeferred<PlaylistMutationResult> {
        addedSongs = playlistId to songIds
        return CompletableDeferred(PlaylistMutationResult.Success(playlistId))
    }

    override fun renamePlaylist(playlistId: Long, name: String) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(playlistId))
    override fun updatePlaylistSongIds(playlistId: Long, songIds: List<Long>) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(playlistId))
    override fun importPlaylists(playlists: List<Playlist>) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success())
    override fun deletePlaylists(playlistIds: Set<Long>) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success())
    override fun removeSongReferences(songIds: Set<Long>) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success())
    override fun createSmartPlaylist(name: String) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(42L))
    override fun createSmartPlaylist(playlist: SmartPlaylist) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(42L))
    override fun updateSmartPlaylist(playlist: SmartPlaylist) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success(playlist.id))
    override fun deleteSmartPlaylists(playlistIds: Set<Long>) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success())
}

private class FakeFavoritesStore : FavoritesStore {
    var toggledSongId: Long? = null
    var favoriteBatch: Pair<List<Long>, Boolean>? = null

    override fun toggleFavoriteSong(songId: Long) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success()) .also {
        toggledSongId = songId
    }

    override fun setFavoriteSongs(songIds: List<Long>, favorite: Boolean) = CompletableDeferred<PlaylistMutationResult>(PlaylistMutationResult.Success()).also {
        favoriteBatch = songIds to favorite
    }
}

private class FakeAppearanceSettingsWriter : AppearanceSettingsWriter {
    var language: AppLanguage? = null

    override fun setThemeMode(themeMode: ThemeMode) = Unit
    override fun setNowPlayingBarStyle(style: NowPlayingBarStyle) = Unit

    override fun setAppLanguage(language: AppLanguage) {
        this.language = language
    }
}

private class FakeAppearanceSettingsStore : AppearanceSettingsStore {
    override val audiobookPlaybackSpeed = MutableStateFlow(1f)
    override val upscalerSettings = MutableStateFlow(elovaire.music.droidbeauty.app.domain.model.UpscalerSettings())
    override val eqSettings = MutableStateFlow(EqSettings())
    override val themeMode = MutableStateFlow(ThemeMode.System)
    override val appLanguage = MutableStateFlow(AppLanguage.English)
    override val albumCollectionLayoutMode = MutableStateFlow("List")
    override val songCollectionGridEnabled = MutableStateFlow(false)
    override val albumCollectionSortMode = MutableStateFlow("Title")
    override val songCollectionSortMode = MutableStateFlow("Title")
    override val keepScreenAwake = MutableStateFlow(false)
    override val volumeNormalizationEnabled = MutableStateFlow(false)
    override val onlineLyricsEnabled = MutableStateFlow(false)
    override val onlineServicesEnabled = MutableStateFlow(true)
    override val nowPlayingBarStyle = MutableStateFlow(NowPlayingBarStyle.Compact)
    override val crossfadeDurationMs = MutableStateFlow(2_500L)
    override val crossfadeSilenceThresholdDb = MutableStateFlow(-80f)
    override val audiobookSettings = MutableStateFlow(AudiobookSettings())
    override val smartPlaylistEnabledTypes = MutableStateFlow(BuiltInSmartPlaylistType.entries.toSet())
    override val smartPlaylistMaxSongs = MutableStateFlow(30)
}

private class FakeLibrarySettingsWriter : LibrarySettingsWriter {
    override val libraryFolders = MutableStateFlow(emptyList<LibraryFolderSelection>())

    override fun addLibraryFolder(selection: LibraryFolderSelection) = Unit
    override fun removeLibraryFolder(selection: LibraryFolderSelection) = Unit
    override fun setLibraryFolders(selections: List<LibraryFolderSelection>) = Unit
    override fun restoreDefaultLibraryFolderIfEmpty() = Unit
    override fun setAlbumCollectionLayoutMode(mode: String) = Unit
    override fun setSongCollectionGridEnabled(enabled: Boolean) = Unit
    override fun setAlbumCollectionSortMode(sortMode: String) = Unit
    override fun setSongCollectionSortMode(sortMode: String) = Unit
}

private class FakePlaybackSettingsWriter : PlaybackSettingsWriter {
    var treble: Float? = null
    var audiobookSpeed: Float? = null
    var rewindOnResume: Boolean? = null
    var onlineLyricsEnabled: Boolean? = null
    var onlineServicesEnabled: Boolean? = null

    override fun setUpscalerSettings(settings: elovaire.music.droidbeauty.app.domain.model.UpscalerSettings) = Unit
    override fun setPlaybackVolume(value: Float) = Unit
    override fun setAudiobookPlaybackSpeed(value: Float) { audiobookSpeed = value }
    override fun setCrossfadeEnabled(enabled: Boolean) = Unit
    override fun setCrossfadeDurationMs(value: Long) = Unit
    override fun setCrossfadeSilenceThresholdDb(value: Float) = Unit
    override fun setKeepScreenAwake(enabled: Boolean) = Unit
    override fun setVolumeNormalizationEnabled(enabled: Boolean) = Unit
    override fun setOnlineLyricsEnabled(enabled: Boolean) { onlineLyricsEnabled = enabled }
    override fun setOnlineServicesEnabled(enabled: Boolean) { onlineServicesEnabled = enabled }
    override fun setAudiobookRewindSeconds(value: Int) = Unit
    override fun setAudiobookForwardSeconds(value: Int) = Unit
    override fun setAudiobookResumePlayback(enabled: Boolean) = Unit
    override fun setAudiobookRewindOnResume(enabled: Boolean) { rewindOnResume = enabled }
    override fun setSmartPlaylistEnabled(type: BuiltInSmartPlaylistType, enabled: Boolean) = Unit
    override fun setSmartPlaylistMaxSongs(value: Int) = Unit
    override fun updateBass(value: Float) = Unit
    override fun updateMidrange(value: Float) = Unit

    override fun updateTreble(value: Float) {
        treble = value
    }

}
