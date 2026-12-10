package elovaire.music.droidbeauty.app.core

import elovaire.music.droidbeauty.app.data.library.LibraryActionController
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.LibraryTagUpdateWriter
import elovaire.music.droidbeauty.app.data.library.DeviceDeleteHandler
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkProbeResult
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackStatus
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistListing
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistPreview
import elovaire.music.droidbeauty.app.data.library.network.JellyfinLibrary
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspection
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.flow.Flow
import elovaire.music.droidbeauty.app.data.lyrics.LyricsReader
import elovaire.music.droidbeauty.app.data.lyrics.LyricsWriter
import elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
import elovaire.music.droidbeauty.app.data.playback.PlaybackReader
import elovaire.music.droidbeauty.app.data.playback.PlaybackUiState
import elovaire.music.droidbeauty.app.data.settings.AppearanceSettingsStore
import elovaire.music.droidbeauty.app.data.settings.AppearanceSettingsWriter
import elovaire.music.droidbeauty.app.data.settings.InitialConfigurationSettings
import elovaire.music.droidbeauty.app.data.settings.CollectionSettingsStore
import elovaire.music.droidbeauty.app.data.settings.EqualizerSettingsStore
import elovaire.music.droidbeauty.app.data.settings.LibrarySettingsWriter
import elovaire.music.droidbeauty.app.data.settings.NowPlayingSettingsStore
import elovaire.music.droidbeauty.app.data.settings.PlaybackSettingsWriter
import elovaire.music.droidbeauty.app.data.settings.PlaybackHistoryStore
import elovaire.music.droidbeauty.app.data.settings.SearchHistoryStore
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditor
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditor
import kotlinx.coroutines.flow.StateFlow

internal interface RootDeleteDependencies {
    val deleteHandler: DeviceDeleteHandler
}

internal interface RootViewModelDependencies {
    val libraryReader: LibraryReader
    val appearanceSettings: AppearanceSettingsStore
    val userData: CollectionSettingsStore
    val playbackState: StateFlow<PlaybackUiState>
}

internal interface SearchViewModelDependencies {
    val libraryReader: LibraryReader
    val playbackHistory: PlaybackHistoryStore
    val searchHistory: SearchHistoryStore
    val playbackReader: PlaybackReader
}

internal interface NowPlayingViewModelDependencies {
    val playback: NowPlayingPlayback
    val settings: NowPlayingSettingsStore
    val lyricsReader: LyricsReader
    val lyricsWriter: LyricsWriter
}

internal interface EqualizerViewModelDependencies {
    val settings: EqualizerSettingsStore
}

internal interface AlbumTagEditorViewModelDependencies {
    val libraryReader: LibraryReader
    val libraryTagUpdates: LibraryTagUpdateWriter
    val editor: AlbumTagEditor
}

internal interface AudiobookTagEditorViewModelDependencies {
    val libraryReader: LibraryReader
    val libraryTagUpdates: LibraryTagUpdateWriter
    val editor: AudiobookTagEditor
    val remapProgressKey: suspend (String, String) -> Unit
}

internal interface ElovaireViewModelDependencies {
    val dispatchers: AppDispatchers
    val root: RootViewModelDependencies
    val search: SearchViewModelDependencies
    val nowPlaying: NowPlayingViewModelDependencies
    val equalizer: EqualizerViewModelDependencies
    val albumTagEditor: AlbumTagEditorViewModelDependencies
    val audiobookTagEditor: AudiobookTagEditorViewModelDependencies
}

internal interface OfflineTrackActions {
    fun supports(song: Song): Boolean
    fun observe(song: Song): Flow<OfflineTrackStatus?>
    suspend fun download(song: Song)
    suspend fun pause(itemKey: String): Boolean
    suspend fun retry(itemKey: String): Boolean
    suspend fun removeExplicitPin(itemKey: String): Boolean
}

/** Transfer counts are durable database state, not a verification of the retained files. */
internal data class OfflineCollectionStatus(
    val pinned: Int,
    val transferred: Int,
    val active: Int,
    val needsAttention: Int,
)

internal interface OfflineCollectionActions {
    fun supports(song: Song): Boolean
    fun observe(kind: String, id: Long): Flow<OfflineCollectionStatus>
    suspend fun download(kind: String, id: Long, songs: List<Song>): Int
    suspend fun retry(kind: String, id: Long): Int
    suspend fun remove(kind: String, id: Long): Int
}

internal interface LibraryActionDependencies {
    val libraryController: LibraryActionController
    val offlineTrackActions: OfflineTrackActions
    val offlineCollectionActions: OfflineCollectionActions
    val serverPlaylistActions: ServerPlaylistActions
    val networkSources: StateFlow<List<NetworkLibrarySource>>
    val networkProbeResults: StateFlow<Map<String, NetworkProbeResult>>
    suspend fun jellyfinLibraries(sourceId: String, server: String, username: String, password: String): List<JellyfinLibrary>
    suspend fun inspectSftpHost(sourceId: String, server: String): SftpHostInspection
    suspend fun supportsOpenSubsonicApiKey(server: String): Boolean
    suspend fun resolveOpenSubsonicApiKey(sourceId: String, server: String, key: String, username: String): String
    fun saveNetworkSource(source: NetworkLibrarySource, credentials: NetworkCredentials)
    fun removeNetworkSource(source: NetworkLibrarySource)
}

internal interface ServerPlaylistActions {
    suspend fun list(sourceId: String): ServerPlaylistListing
    suspend fun preview(listing: ServerPlaylistListing, playlistId: String, songs: List<Song>): ServerPlaylistPreview
    suspend fun import(preview: ServerPlaylistPreview): PlaylistMutationResult
}

internal interface SettingsActionDependencies {
    val appearanceSettings: AppearanceSettingsWriter
    val appearanceSettingsReader: AppearanceSettingsStore
    val librarySettings: LibrarySettingsWriter
    val playbackSettings: PlaybackSettingsWriter
    val initialConfigurationSettings: InitialConfigurationSettings
    val serverSettings: ServerSettingsActions
}

internal interface ServerSettingsActions {
    val cacheEnabled: StateFlow<Boolean>
    val cacheSizeMiB: StateFlow<Int>
    fun setCacheEnabled(enabled: Boolean)
    fun setCacheSizeMiB(sizeMiB: Int)
    suspend fun cacheUsageBytes(): Long
    suspend fun clearCache()
}
