package elovaire.music.droidbeauty.app.core

import android.content.Context
import elovaire.music.droidbeauty.app.data.library.DeviceDeleteCoordinator
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.LibraryActionController
import elovaire.music.droidbeauty.app.data.library.LibraryRefreshIntent
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistReader
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistListing
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistPreview
import elovaire.music.droidbeauty.app.data.library.network.JellyfinLibrarySelector
import elovaire.music.droidbeauty.app.data.library.network.OpenSubsonicCapabilitySelector
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspector
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.tags.AlbumTagArtworkInvalidator
import elovaire.music.droidbeauty.app.data.tags.AlbumTagMutationCoordinator
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagMutationCoordinator

internal class AppDependencies(
    applicationContext: Context,
    services: AppServices,
    appDispatchers: AppDispatchers,
    artworkInvalidator: AlbumTagArtworkInvalidator,
) {
    private val albumTagMutationCoordinator = AlbumTagMutationCoordinator(
        editor = services.albumTagEditorService,
        artworkInvalidator = artworkInvalidator,
    )
    private val audiobookTagMutationCoordinator = AudiobookTagMutationCoordinator(
        editor = services.audiobookTagEditorService,
        artworkInvalidator = artworkInvalidator,
    )

    val rootDeleteDependencies: RootDeleteDependencies by lazy(LazyThreadSafetyMode.NONE) {
        object : RootDeleteDependencies {
            override val deleteHandler = DeviceDeleteCoordinator(
                context = applicationContext,
                libraryDelete = services.libraryRepository,
                queueMutations = services.playbackManager,
                userDataStore = services.userDataStore,
                invalidateArtwork = artworkInvalidator::invalidate,
                ioDispatcher = appDispatchers.io,
            )
        }
    }

    val libraryActionDependencies: LibraryActionDependencies = object : LibraryActionDependencies {
        private val sftpHostInspector by lazy { SftpHostInspector(services.offlineNetworkRegistry()) }
        override suspend fun inspectSftpHost(sourceId: String, server: String) = sftpHostInspector.inspect(sourceId, server)
        private val jellyfinSelector by lazy { JellyfinLibrarySelector(services.offlineNetworkRegistry()) }
        private val openSubsonicSelector by lazy { OpenSubsonicCapabilitySelector(services.offlineNetworkRegistry()) }
        override suspend fun supportsOpenSubsonicApiKey(server: String) = openSubsonicSelector.supportsApiKey(server)
        override suspend fun resolveOpenSubsonicApiKey(sourceId: String, server: String, key: String, username: String) =
            openSubsonicSelector.resolveApiKeyAccount(sourceId, server, key, username)
        override suspend fun jellyfinLibraries(sourceId: String, server: String, username: String, password: String) =
            jellyfinSelector.libraries(sourceId, server, username, password)
        override val serverPlaylistActions: ServerPlaylistActions = object : ServerPlaylistActions {
            private val reader by lazy { ServerPlaylistReader(services.offlineNetworkRegistry()) }
            override suspend fun list(sourceId: String) = reader.list(sourceId)
            override suspend fun preview(listing: ServerPlaylistListing, playlistId: String, songs: List<Song>) =
                reader.preview(listing, playlistId, songs)
            override suspend fun import(preview: ServerPlaylistPreview) = reader.import(preview, services.userDataStore)
        }
        override val offlineCollectionActions = object : OfflineCollectionActions {
            override fun supports(song: Song) = NetworkResourceUri.isNetworkUri(song.uri) &&
                NetworkResourceUri.sourceId(song.uri) != null && NetworkResourceUri.resource(song.uri) != null
            override fun observe(kind: String, id: Long) = services.observeOfflineCollection(kind, id)
            override suspend fun download(kind: String, id: Long, songs: List<Song>) = services.offlineDownloadRuntime.queueOfflineCollection(kind, id, songs)
            override suspend fun retry(kind: String, id: Long) = services.offlineDownloadRuntime.retryOfflineCollection(kind, id)
            override suspend fun remove(kind: String, id: Long) = services.offlineDownloadRuntime.removeOfflineCollection(kind, id)
        }
        override val offlineTrackActions = object : OfflineTrackActions {
            override fun supports(song: Song): Boolean = NetworkResourceUri.isNetworkUri(song.uri) &&
                NetworkResourceUri.sourceId(song.uri) != null && NetworkResourceUri.resource(song.uri) != null

            override fun observe(song: Song) = services.observeOfflineTrack(song.uri)

            override suspend fun download(song: Song) {
                val sourceId = requireNotNull(NetworkResourceUri.sourceId(song.uri))
                val resource = requireNotNull(NetworkResourceUri.resource(song.uri))
                require(NetworkResourceUri.isNetworkUri(song.uri))
                services.offlineDownloadRuntime.queueOfflineResource(sourceId, resource, song.id, "track", "explicit")
            }

            override suspend fun pause(itemKey: String) = services.offlineDownloadRuntime.pauseOfflineDownload(itemKey)
            override suspend fun retry(itemKey: String) = services.offlineDownloadRuntime.retryOfflineDownload(itemKey)
            override suspend fun removeExplicitPin(itemKey: String) = services.offlineDownloadRuntime.removeOfflinePin(itemKey, "track", "explicit")
        }
        override val libraryController: LibraryActionController = object : LibraryActionController {
            override fun onPermissionChanged(granted: Boolean) {
                services.libraryRepository.onPermissionChanged(granted)
            }

            override fun setLibraryFolders(selections: List<LibraryFolderSelection>) {
                services.libraryRepository.setLibraryFolders(selections)
            }

            override fun refresh(intent: LibraryRefreshIntent) {
                services.libraryRepository.refresh(
                    forceMediaIndex = intent.forceMediaIndex,
                    enrichMetadata = intent.enrichMetadata,
                    showLoadingIndicator = intent.showLoadingIndicator,
                )
            }

        }
        override val networkSources get() = services.networkSources
        override val networkProbeResults get() = services.networkProbeResults
        override fun saveNetworkSource(source: NetworkLibrarySource, credentials: NetworkCredentials) {
            services.saveNetworkSource(source, credentials)
        }
        override fun removeNetworkSource(source: NetworkLibrarySource) {
            services.removeNetworkSource(source)
        }
    }
    val settingsActionDependencies: SettingsActionDependencies = object : SettingsActionDependencies {
        override val appearanceSettings get() = services.preferenceStore
        override val appearanceSettingsReader get() = services.preferenceStore
        override val librarySettings get() = services.preferenceStore
        override val playbackSettings get() = services.preferenceStore
        override val initialConfigurationSettings get() = services.preferenceStore
        override val serverSettings = object : ServerSettingsActions {
            override val cacheEnabled get() = services.preferenceStore.networkPlaybackCacheEnabled
            override val cacheSizeMiB get() = services.preferenceStore.networkPlaybackCacheSizeMiB
            override fun setCacheEnabled(enabled: Boolean) = services.preferenceStore.setNetworkPlaybackCacheEnabled(enabled)
            override fun setCacheSizeMiB(sizeMiB: Int) = services.setNetworkCacheSizeMiB(sizeMiB)
            override suspend fun cacheUsageBytes() = services.networkCacheUsageBytes()
            override suspend fun clearCache() = services.clearNetworkCache()
        }
    }
    val viewModelDependencies: ElovaireViewModelDependencies = object : ElovaireViewModelDependencies {
        override val dispatchers = appDispatchers
        override val root: RootViewModelDependencies = object : RootViewModelDependencies {
            override val libraryReader get() = services.libraryRepository
            override val appearanceSettings get() = services.preferenceStore
            override val userData get() = services.userDataStore
            override val playbackState get() = services.playbackManager.state
        }
        override val search: SearchViewModelDependencies = object : SearchViewModelDependencies {
            override val libraryReader get() = services.libraryRepository
            override val playbackHistory get() = services.userDataStore
            override val searchHistory get() = services.userDataStore
            override val playbackReader get() = services.playbackManager
        }
        override val nowPlaying: NowPlayingViewModelDependencies = object : NowPlayingViewModelDependencies {
            override val playback get() = services.playbackManager
            override val settings get() = services.preferenceStore
            override val lyricsReader get() = services.lyricsService
            override val lyricsWriter get() = services.lyricsService
        }
        override val equalizer: EqualizerViewModelDependencies = object : EqualizerViewModelDependencies {
            override val settings get() = services.preferenceStore
        }
        override val albumTagEditor: AlbumTagEditorViewModelDependencies =
            object : AlbumTagEditorViewModelDependencies {
                override val libraryReader get() = services.libraryRepository
                override val libraryTagUpdates get() = services.libraryRepository
                override val editor get() = albumTagMutationCoordinator
            }
        override val audiobookTagEditor: AudiobookTagEditorViewModelDependencies =
            object : AudiobookTagEditorViewModelDependencies {
                override val libraryReader get() = services.libraryRepository
                override val libraryTagUpdates get() = services.libraryRepository
                override val editor get() = audiobookTagMutationCoordinator
                override val remapProgressKey: suspend (String, String) -> Unit = services.playbackManager::remapAudiobookProgressKey
            }
    }
}
