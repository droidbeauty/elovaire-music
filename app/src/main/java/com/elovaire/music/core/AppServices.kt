package elovaire.music.droidbeauty.app.core

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.data.library.AudiobookCatalog
import elovaire.music.droidbeauty.app.data.library.LibraryRepository
import elovaire.music.droidbeauty.app.data.library.SongRelocationOutcome
import elovaire.music.droidbeauty.app.data.library.LibrarySnapshotStore
import elovaire.music.droidbeauty.app.data.library.LibraryScanCoordinator
import elovaire.music.droidbeauty.app.data.library.MediaStoreScanner
import elovaire.music.droidbeauty.app.data.library.SafTreeLibraryScanner
import elovaire.music.droidbeauty.app.data.library.MediaFailureRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryScanner
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkProbeResult
import elovaire.music.droidbeauty.app.data.library.network.NetworkInventoryStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceCoordinator
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceMutationJournal
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryBackend
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaFileStore
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaResolver
import elovaire.music.droidbeauty.app.data.library.network.OfflineTrackStatusReader
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.OfflineDownloadWork
import elovaire.music.droidbeauty.app.data.library.network.OfflineCollectionWork
import elovaire.music.droidbeauty.app.data.library.network.OfflineRemovalWork
import elovaire.music.droidbeauty.app.data.library.network.enqueueOfflineRemovalSweep
import elovaire.music.droidbeauty.app.data.library.network.enqueueOfflineFileReconciliation
import elovaire.music.droidbeauty.app.data.library.network.OfflineItemCoordination
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflineCollectionQueueItem
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import elovaire.music.droidbeauty.app.data.library.network.SmbNetworkFileSystem
import elovaire.music.droidbeauty.app.data.library.network.WebDavNetworkFileSystem
import elovaire.music.droidbeauty.app.data.audio.MediaMetadataRetrieverAdmission
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendEventSink
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCacheRuntime
import androidx.media3.datasource.DefaultDataSource
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.artist.ArtistImageRepository
import elovaire.music.droidbeauty.app.data.lyrics.LyricsService
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationJournal
import elovaire.music.droidbeauty.app.data.mutation.MediaFileMutationRunner
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationRuntime
import elovaire.music.droidbeauty.app.data.playback.PlaybackEffectsController
import elovaire.music.droidbeauty.app.data.playback.PlaybackManager
import elovaire.music.droidbeauty.app.data.playback.PlaybackSessionStore
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.playback.Media3AudiobookChapterReader
import elovaire.music.droidbeauty.app.data.library.AudiobookDescriptionReader
import elovaire.music.droidbeauty.app.data.library.GoogleBooksAudiobookDescriptionReader
import elovaire.music.droidbeauty.app.data.playback.DefaultPlaybackResumptionGateway
import elovaire.music.droidbeauty.app.data.playback.library.ElovaireMediaLibrarySessionCallback
import elovaire.music.droidbeauty.app.data.playback.library.PlaybackManagerMediaPlaybackPort
import elovaire.music.droidbeauty.app.data.playback.library.StartupReadinessPort
import elovaire.music.droidbeauty.app.data.playback.library.ElovaireMediaTree
import elovaire.music.droidbeauty.app.data.playback.library.MediaLibraryInvalidationCoordinator
import elovaire.music.droidbeauty.app.data.playback.library.MediaLibraryReadExecutor
import elovaire.music.droidbeauty.app.data.settings.PreferenceStore
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.settings.PortableSettingsBackup
import elovaire.music.droidbeauty.app.data.settings.PortableUserDataBackup
import elovaire.music.droidbeauty.app.data.settings.RoomUserDataStore
import elovaire.music.droidbeauty.app.data.settings.SettingsDrainResult
import elovaire.music.droidbeauty.app.data.settings.UserDataReadiness
import elovaire.music.droidbeauty.app.data.settings.UserDataRecoverySnapshot
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditorService
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditorService
import elovaire.music.droidbeauty.app.data.update.UpdateController
import elovaire.music.droidbeauty.app.data.update.GitHubUpdateController
import elovaire.music.droidbeauty.app.widget.AtomicWidgetSnapshotStore
import elovaire.music.droidbeauty.app.widget.WidgetProviderRegistry
import elovaire.music.droidbeauty.app.widget.WidgetUpdateRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID
import java.util.concurrent.ExecutionException

@OptIn(UnstableApi::class)
@Suppress("TooGenericExceptionCaught")
internal class AppServices(
    val applicationContext: Context,
    private val appScope: CoroutineScope,
    private val appDispatchers: AppDispatchers,
    private val backgroundWorkPolicy: AppBackgroundWorkPolicy,
    private val portableSettingsBackup: PortableSettingsBackup,
    internal val backendDiagnostics: BackendDiagnosticsRuntime,
) {
    private val releaseStarted = AtomicBoolean(false)
    private val audiobookProgressKeyMigrationStarted = AtomicBoolean(false)
    private val networkCacheLifecycleStarted = AtomicBoolean(false)
    private val offlineRecoveryStarted = AtomicBoolean(false)
    private val releaseCompletion = CompletableDeferred<AppServicesShutdownResult>()
    private val serviceScopes = AppServiceScopes(appScope, backendDiagnostics)
    private val playbackScope = serviceScopes.playback
    private val libraryScope = serviceScopes.library
    private val optionalScope = serviceScopes.optional
    private val backendEventSink: BackendEventSink = backendDiagnostics
    private val mediaLibraryReadExecutor = MediaLibraryReadExecutor.bounded()
    private val database = ElovaireDatabase.create(applicationContext)
    private val databaseResource = backendDiagnostics.resources.acquire(BackendResourceKind.DatabaseInstance)
    private val libraryMediaFailureRegistry = MediaFailureRegistry()
    private val mediaMetadataRetrieverAdmission = MediaMetadataRetrieverAdmission()
    private val mediaMutationJournal = MediaMutationJournal(
        dao = database.mediaMutationDao(),
        backendEventSink = backendEventSink,
        resourceTracker = backendDiagnostics.resources,
        recoveryRunner = MediaFileMutationRunner(applicationContext,
            networkRegistryProvider = { networkFileSystemRegistryDelegate.value }),
    )
    private val mediaMutationRuntime = MediaMutationRuntime()
    internal val userDataStore = RoomUserDataStore(
        context = applicationContext,
        dao = database.userDataDao(),
        database = database,
        recoverySnapshot = UserDataRecoverySnapshot(applicationContext),
        ioDispatcher = appDispatchers.io,
        ownerScope = appScope,
        resourceTracker = backendDiagnostics.resources,
    )
    private val portableUserDataBackup = PortableUserDataBackup(applicationContext)
    val preferenceStore = PreferenceStore(
        context = applicationContext,
        ioDispatcher = appDispatchers.io,
        ownerScope = appScope,
        initialSettings = portableSettingsBackup.bootSettingsSnapshot(),
        portableSettingsBackup = portableSettingsBackup,
        diagnostics = backendDiagnostics,
    )
    private val networkCacheLifecycleLock = Any()
    private val networkPlaybackCacheDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NetworkPlaybackCache(
            context = applicationContext,
            maximumBytes = preferenceStore.networkPlaybackCacheSizeMiB.value.toLong() * MEBIBYTE,
            freeSpaceReserveBytes = NETWORK_CACHE_FREE_SPACE_RESERVE,
            cacheEnabled = { preferenceStore.networkPlaybackCacheEnabled.value },
        )
    }
    private val networkPlaybackCacheRuntimeDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NetworkPlaybackCacheRuntime(
            cache = networkPlaybackCacheDelegate.value,
            scope = optionalScope,
            ioDispatcher = appDispatchers.io,
            onCleanupFailure = { failure -> backendDiagnostics.recordWorkerFailure("network-cache-cleanup", failure) },
        )
    }
    private val networkSourceStore = NetworkLibrarySourceStore(applicationContext)
    private val networkSourceMutationJournal = NetworkSourceMutationJournal(applicationContext)
    private val networkInventoryStore = NetworkInventoryStore(
        applicationContext,
        database.networkInventoryDao(),
        networkSourceStore,
    )
    private val networkCredentialStoreDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NetworkCredentialStore(applicationContext)
    }
    private val networkRegistryLifecycleLock = Any()
    private val networkFileSystemRegistryDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NetworkFileSystemRegistry(
            sourceStore = networkSourceStore,
            credentialStore = networkCredentialStoreDelegate.value,
            fileSystems = mapOf(
                NetworkLibraryProtocol.Smb to SmbNetworkFileSystem(
                    scope = optionalScope,
                    resourceTracker = backendDiagnostics.resources,
                ),
                NetworkLibraryProtocol.WebDav to WebDavNetworkFileSystem(backendDiagnostics.resources),
            ),
            localNetworkAccessAllowed = { applicationContext.hasLocalNetworkPermission() },
            applicationContext = applicationContext,
            resourceTracker = backendDiagnostics.resources,
        )
    }
    internal fun offlineNetworkRegistry(): NetworkFileSystemRegistry = synchronized(networkRegistryLifecycleLock) {
        check(!releaseStarted.get()) { "Network registry is shutting down" }
        networkFileSystemRegistryDelegate.value
    }

    private val offlineMediaResolverDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OfflineMediaResolver(
            sources = networkSourceStore,
            credentials = networkCredentialStoreDelegate.value,
            dao = database.offlineDownloadDao(),
            files = OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1")),
            onUnavailableFile = { failure -> backendDiagnostics.recordWorkerFailure("offline-snapshot", failure) },
            ioDispatcher = appDispatchers.io,
        )
    }
    private val offlineTrackStatusReaderDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OfflineTrackStatusReader(
            sources = networkSourceStore,
            credentials = networkCredentialStoreDelegate.value,
            dao = database.offlineDownloadDao(),
            files = OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1")),
            ioDispatcher = appDispatchers.io,
        )
    }
    internal fun observeOfflineTrack(uri: Uri) = offlineTrackStatusReaderDelegate.value.observe(uri)
    internal fun observeOfflineCollection(kind: String, id: Long) =
        database.offlineDownloadDao().observeCollection(kind, id.toString()).map {
            OfflineCollectionStatus(it.pinned, it.completed, it.active, it.needsAttention)
        }

    private var networkLibraryBackend: NetworkLibraryBackend? = null
    private val networkScannerDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NetworkLibraryScanner(
            context = applicationContext,
            registry = networkFileSystemRegistryDelegate.value,
            inventory = networkInventoryStore,
            ioDispatcher = appDispatchers.io,
            failureRegistry = libraryMediaFailureRegistry,
            retrieverAdmission = mediaMetadataRetrieverAdmission,
            resourceTracker = backendDiagnostics.resources,
            onAvailabilityChanged = { sourceId, result ->
                networkLibraryBackend?.recordProbe(sourceId, result)
            },
        )
    }
    private val networkDataSourceFactory = NetworkDataSourceFactory(
        defaultFactory = DefaultDataSource.Factory(applicationContext),
        cacheProvider = { if (preferenceStore.networkPlaybackCacheEnabled.value) networkCacheOrNull() else null },
        offlineResolverProvider = { if (releaseStarted.get()) null else offlineMediaResolverDelegate.value },
        registryProvider = { networkFileSystemRegistryDelegate.value },
    )
    val audiobookChapterReader: AudiobookChapterReader = Media3AudiobookChapterReader(
        dataSourceFactory = networkDataSourceFactory,
        backendEventSink = backendEventSink,
    )
    val audiobookDescriptionReader: AudiobookDescriptionReader = GoogleBooksAudiobookDescriptionReader(
        transport = elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport(
            ioDispatcher = appDispatchers.io,
            resourceTracker = backendDiagnostics.resources,
        ),
        onlineServicesEnabled = { preferenceStore.onlineServicesEnabled.value },
    )
    private val networkSourceCoordinator = NetworkSourceCoordinator(
        sourceStore = networkSourceStore,
        credentialStoreProvider = { networkCredentialStoreDelegate.value },
        registryProvider = { networkFileSystemRegistryDelegate.value },
        inventoryStore = networkInventoryStore,
        mutationJournal = networkSourceMutationJournal,
        beginCacheMutation = { sourceId -> networkCacheRuntimeForMutation().beginSourceMutation(sourceId) },
        reconcileOfflineOwnership = ::reconcileOfflineOwnership,
    )
    private val updateControllerDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        GitHubUpdateController(
            context = applicationContext,
            scope = optionalScope,
            preferences = preferenceStore,
            backgroundWorkPolicy = backgroundWorkPolicy,
            resourceTracker = backendDiagnostics.resources,
        )
    }
    val updateController: UpdateController get() = updateControllerDelegate.value
    private val artistImageRepositoryDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ArtistImageRepository(
            resourceTracker = backendDiagnostics.resources,
            appContext = applicationContext,
            scope = optionalScope,
            ioDispatcher = appDispatchers.io,
            onlineServicesEnabled = { preferenceStore.onlineServicesEnabled.value },
        )
    }
    val artistImageRepository get() = artistImageRepositoryDelegate.value
    val albumTagEditorService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AlbumTagEditorService(
            applicationContext,
            mediaMutationJournal = mediaMutationJournal,
            mediaMutationRuntime = mediaMutationRuntime,
            ioDispatcher = appDispatchers.io,
            networkRegistryProvider = { networkFileSystemRegistryDelegate.value },
        )
    }

    val audiobookTagEditorService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AudiobookTagEditorService(albumTagEditorService)
    }
    val playbackEffectsController = PlaybackEffectsController()
    val playbackManager = PlaybackManager(
        context = applicationContext,
        scope = playbackScope,
        audiobookProgressRepository = userDataStore,
        audiobookPlaybackSpeedPreferences = preferenceStore.audiobookPlaybackSpeed,
        appLanguage = preferenceStore.appLanguage,
        onAudiobookPlaybackSpeedChanged = preferenceStore::setAudiobookPlaybackSpeed,
        audioProcessorsProvider = playbackEffectsController::audioProcessors,
        hasSignalAlteringEffects = playbackEffectsController::hasSignalAlteringEffects,
        upscalerSettingsProvider = { playbackEffectsController.upscalerSettings },
        initialRecentSongIds = userDataStore.recentSongIds.value,
        initialRecentAlbumIds = userDataStore.recentAlbumIds.value,
        initialLastPlayedCollectionKind = userDataStore.lastPlayedCollectionKind.value,
        initialLastPlayedCollectionId = userDataStore.lastPlayedCollectionId.value,
        onRecentPlaybackChanged = userDataStore::setRecentPlaybackIds,
        playbackDataSourceFactory = networkDataSourceFactory,
        resourceTracker = backendDiagnostics.resources,
    )
    private val widgetUpdateRuntimeDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WidgetUpdateRuntime(
            playbackReader = playbackManager,
            snapshotStore = AtomicWidgetSnapshotStore(applicationContext, appDispatchers.io),
            scope = appScope,
            providers = WidgetProviderRegistry.productionProviders(applicationContext),
            diagnostics = backendDiagnostics,
            language = preferenceStore.appLanguage,
        )
    }
    val playbackSessionStore = PlaybackSessionStore(applicationContext)
    private val librarySnapshotStore = LibrarySnapshotStore(applicationContext)
    val playbackResumptionGateway = DefaultPlaybackResumptionGateway(
        hasAudioReadPermission = { applicationContext.hasAudioReadPermission() },
        persistedSessionReader = playbackSessionStore::load,
        librarySongsReader = { librarySnapshotStore.loadSongs().orEmpty() },
        ioDispatcher = appDispatchers.io,
    )
    val libraryRepository = LibraryRepository(
        appContext = applicationContext,
        scanner = LibraryScanCoordinator(
            localScanner = MediaStoreScanner(
                context = applicationContext,
                ioDispatcher = appDispatchers.io,
                failureRegistry = libraryMediaFailureRegistry,
                retrieverAdmission = mediaMetadataRetrieverAdmission,
                resourceTracker = backendDiagnostics.resources,
            ),
            safScanner = SafTreeLibraryScanner(
                context = applicationContext,
                failureRegistry = libraryMediaFailureRegistry,
                retrieverAdmission = mediaMetadataRetrieverAdmission,
                resourceTracker = backendDiagnostics.resources,
            ),
            networkScannerProvider = { networkScannerDelegate.value },
        ).also { scanner ->
            scanner.setNetworkSources(networkSourceStore.sources.value)
        },
        scope = libraryScope,
        backgroundWorkPolicy = backgroundWorkPolicy,
        ioDispatcher = appDispatchers.io,
        defaultDispatcher = appDispatchers.default,
        backendEventSink = backendEventSink,
        resourceTracker = backendDiagnostics.resources,
        snapshotStore = librarySnapshotStore,
        onSongRelocations = { commitId, replacements ->
            when (val result = userDataStore.relocateSongReferences(commitId, replacements).await()) {
                is PlaylistMutationResult.Success -> {
                    SongRelocationOutcome.Applied
                }
                is PlaylistMutationResult.Failure -> SongRelocationOutcome.RetryableFailure
                else -> SongRelocationOutcome.UnrecoverableConflict
            }
        },
    ).also {
        it.setLibraryFolders(preferenceStore.libraryFolders.value)
    }
    private val networkBackend = NetworkLibraryBackend(
        optionalScope = optionalScope,
        sourceStore = networkSourceStore,
        registryProvider = { networkFileSystemRegistryDelegate.value },
        coordinator = networkSourceCoordinator,
        library = libraryRepository,
        ioDispatcher = appDispatchers.io,
        recoverNetworkEdits = { mediaMutationJournal.recoverNetworkIncomplete() },
    ).also { networkLibraryBackend = it }
    private val durableRecoveryRuntime = DurableRecoveryRuntime(
        mediaMutationJournal = mediaMutationJournal,
        networkSourceMutationJournal = networkSourceMutationJournal,
        networkSourceStore = networkSourceStore,
        networkCredentialStoreProvider = { networkCredentialStoreDelegate.value },
        networkInventoryStore = networkInventoryStore,
        invalidateNetworkSourceRuntime = { sourceId ->
            networkFileSystemRegistryDelegate.value.invalidate(sourceId)
        },
        beginNetworkCacheMutation = { sourceId -> networkCacheRuntimeForMutation().beginSourceMutation(sourceId) },
        reconcileOfflineOwnership = ::reconcileOfflineOwnership,
    )
    private val optionalStartupRuntime = OptionalStartupRuntime(
        scope = optionalScope,
        backgroundWorkPolicy = backgroundWorkPolicy,
        portableSettingsBackup = portableSettingsBackup,
        updateControllerProvider = { updateController },
        ioDispatcher = appDispatchers.io,
    )
    private val portableUserDataBackupRuntime = PortableUserDataBackupRuntime(
        appScope = appScope,
        portableUserDataBackup = portableUserDataBackup,
        userDataStore = userDataStore,
        libraryRepository = libraryRepository,
        ioDispatcher = appDispatchers.io,
    )
    private val lyricsServiceDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LyricsService(
            context = applicationContext,
            mediaMutationJournal = mediaMutationJournal,
            mediaMutationRuntime = mediaMutationRuntime,
            resourceTracker = backendDiagnostics.resources,
            onlineLyricsEnabled = {
                preferenceStore.onlineServicesEnabled.value && preferenceStore.onlineLyricsEnabled.value
            },
        )
    }
    val lyricsService get() = lyricsServiceDelegate.value
    val networkSources get() = networkBackend.sources
    val networkProbeResults: StateFlow<Map<String, NetworkProbeResult>> = networkBackend.probeResults

    fun saveNetworkSource(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
    ) {
        networkBackend.save(source, credentials)
    }

    fun removeNetworkSource(source: NetworkLibrarySource) {
        networkBackend.remove(source)
    }

    private val mediaTree = ElovaireMediaTree(libraryRepository, userDataStore) { preferenceStore.appLanguage.value }
    private val startupCoordinator = AppStartupCoordinator(
        applicationContext = applicationContext,
        appScope = appScope,
        backgroundWorkPolicy = backgroundWorkPolicy,
        libraryRepository = libraryRepository,
        durableRecoveryRuntime = durableRecoveryRuntime,
        optionalStartupRuntime = optionalStartupRuntime,
        updateControllerProvider = { updateController },
        backendDiagnostics = backendDiagnostics,
        ioDispatcher = appDispatchers.io,
    )
    private val mediaLibraryInvalidationCoordinator = MediaLibraryInvalidationCoordinator(
        session = playbackManager.mediaLibrarySession,
        libraryRepository = libraryRepository,
        settings = userDataStore,
        language = preferenceStore.appLanguage,
        scope = libraryScope,
        dispatcher = appDispatchers.default,
    )

    init {
        playbackManager.setMediaLibrarySessionCallback(
            ElovaireMediaLibrarySessionCallback(
                playback = PlaybackManagerMediaPlaybackPort(playbackManager),
                readExecutor = mediaLibraryReadExecutor,
                catalog = mediaTree,
                language = { preferenceStore.appLanguage.value },
                readiness = StartupReadinessPort(
                    ready = startupCoordinator.durableStartupReady,
                    operational = { startupCoordinator.durableStartupState.value.allowsMediaButton() },
                ),
            ),
        )
    }

    fun start() {
        startOfflineDownloadRecovery()
        startupCoordinator.start()
    }

    private suspend fun reconcileOfflineOwnership(sourceId: String, source: NetworkLibrarySource?) {
        val offlineDatabase = ElovaireDatabase.create(applicationContext)
        try {
            val keepScope = source?.let(OfflineMediaIdentity::sourceScope)
            if (offlineDatabase.offlineDownloadDao().removeObsoleteSourcePins(sourceId, keepScope) > 0) {
                try {
                    enqueueOfflineRemovalSweep(applicationContext).result.get()
                } catch (failure: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException("Offline cleanup scheduling interrupted").apply { initCause(failure) }
                } catch (failure: ExecutionException) {
                    throw IllegalStateException("Offline cleanup scheduling failed", failure.cause ?: failure)
                }
            }
        } finally {
            offlineDatabase.close()
        }
    }

    internal suspend fun queueOfflineDownload(
        sourceId: String, path: String, songId: Long, ownerKind: String, ownerId: String,
    ): String = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        val collectionOwner = ownerKind in setOf("album", "playlist")
        if (collectionOwner) require(ownerId.toLongOrNull()?.toString() == ownerId)
        OfflineItemCoordination.withSource(sourceId) {
            val source = networkSourceStore.sources.value.firstOrNull { it.id == sourceId && it.enabled }
                ?: throw IllegalArgumentException("Offline source is unavailable")
            val itemKey = OfflineMediaIdentity.itemKey(source, path)
            val offlineDatabase = ElovaireDatabase.create(applicationContext)
            try {
                val dao = offlineDatabase.offlineDownloadDao()
                OfflineItemCoordination.withOwnership(itemKey) {
                    dao.enqueue(
                        OfflineMediaEntity(itemKey, sourceId, OfflineMediaIdentity.sourceScope(source), path, songId),
                        OfflinePinEntity(itemKey, ownerKind, ownerId), UUID.randomUUID().toString(),
                    )
                }
                val download = checkNotNull(dao.download(itemKey))
                if (download.state in setOf(OfflineDownloadState.Queued.name, OfflineDownloadState.Downloading.name,
                        OfflineDownloadState.RetryableFailure.name)) {
                    if (collectionOwner) OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId).result.get()
                    else OfflineDownloadWork.enqueue(applicationContext, itemKey, download.requestId).result.get()
                }
                itemKey
            } finally {
                offlineDatabase.close()
            }
        }
    }

    internal suspend fun queueOfflineCollection(ownerKind: String, ownerId: Long, songs: List<Song>): Int =
        withContext(appDispatchers.io) {
            check(!releaseStarted.get()) { "App services are shutting down" }
            require(ownerKind in setOf("album", "playlist"))
            val remote = songs.filter { NetworkResourceUri.isNetworkUri(it.uri) }
            require(remote.isNotEmpty()) { "Collection has no remote tracks" }
            val sourceIds = remote.map { requireNotNull(NetworkResourceUri.sourceId(it.uri)) }
            OfflineItemCoordination.withSources(sourceIds) {
                val sources = networkSourceStore.sources.value.filter { it.enabled }.associateBy { it.id }
                val items = remote.map { song ->
                    val sourceId = requireNotNull(NetworkResourceUri.sourceId(song.uri))
                    val path = requireNotNull(NetworkResourceUri.path(song.uri))
                    val source = sources[sourceId] ?: throw IllegalArgumentException("Offline source is unavailable")
                    val itemKey = OfflineMediaIdentity.itemKey(source, path)
                    OfflineCollectionQueueItem(
                        OfflineMediaEntity(itemKey, sourceId, OfflineMediaIdentity.sourceScope(source), path, song.id),
                        UUID.randomUUID().toString(),
                    )
                }
                val offlineDatabase = ElovaireDatabase.create(applicationContext)
                try {
                    OfflineItemCoordination.withOwnerships(items.map { it.media.itemKey }) {
                        offlineDatabase.offlineDownloadDao().enqueueCollection(items, ownerKind, ownerId.toString())
                    }
                    OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId.toString()).result.get()
                    items.map { it.media.itemKey }.distinct().size
                } finally {
                    offlineDatabase.close()
                }
            }
        }

    internal suspend fun removeOfflinePin(itemKey: String, ownerKind: String, ownerId: String): Boolean =
        withContext(appDispatchers.io) {
            check(!releaseStarted.get()) { "App services are shutting down" }
            val offlineDatabase = ElovaireDatabase.create(applicationContext)
            try {
                val result = offlineDatabase.offlineDownloadDao().removePinWithResult(itemKey, ownerKind, ownerId)
                result.cleanupRequestId?.let { requestId ->
                    OfflineRemovalWork.enqueue(applicationContext, itemKey, requestId).result.get()
                }
                result.removed
            } finally {
                offlineDatabase.close()
            }
        }

    internal suspend fun removeOfflineCollection(ownerKind: String, ownerId: Long): Int = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        require(ownerKind in setOf("album", "playlist"))
        val database = ElovaireDatabase.create(applicationContext)
        try {
            val removed = database.offlineDownloadDao().removeCollection(ownerKind, ownerId.toString())
            if (removed > 0) enqueueOfflineRemovalSweep(applicationContext).result.get()
            removed
        } finally { database.close() }
    }

    internal suspend fun retryOfflineCollection(ownerKind: String, ownerId: Long): Int = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        require(ownerKind in setOf("album", "playlist"))
        val database = ElovaireDatabase.create(applicationContext)
        try {
            val queued = database.offlineDownloadDao().queueCollectionRetries(ownerKind, ownerId.toString(), UUID.randomUUID().toString())
            if (queued > 0) OfflineCollectionWork.enqueue(applicationContext, ownerKind, ownerId.toString()).result.get()
            queued
        } finally { database.close() }
    }

    internal suspend fun pauseOfflineDownload(itemKey: String): Boolean = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        val offlineDatabase = ElovaireDatabase.create(applicationContext)
        try {
            val requestId = offlineDatabase.offlineDownloadDao().pauseAndGetRequest(itemKey)
            if (requestId != null) OfflineDownloadWork.cancel(applicationContext, itemKey, requestId).result.get()
            requestId != null
        } finally {
            offlineDatabase.close()
        }
    }

    internal suspend fun retryOfflineDownload(itemKey: String): Boolean = withContext(appDispatchers.io) {
        check(!releaseStarted.get()) { "App services are shutting down" }
        val offlineDatabase = ElovaireDatabase.create(applicationContext)
        try {
            val requestId = UUID.randomUUID().toString()
            val dao = offlineDatabase.offlineDownloadDao()
            if (!dao.hasNonCollectionPin(itemKey)) return@withContext false
            val queued = dao.queueRetry(itemKey, requestId) == 1 || dao.queueRefresh(itemKey, requestId) == 1
            if (queued) OfflineDownloadWork.enqueue(applicationContext, itemKey, requestId).result.get()
            queued
        } finally {
            offlineDatabase.close()
        }
    }

    private fun startOfflineDownloadRecovery() {
        if (!offlineRecoveryStarted.compareAndSet(false, true)) return
        optionalScope.launch(appDispatchers.io) {
            var offlineDatabase: ElovaireDatabase? = null
            try {
                offlineDatabase = ElovaireDatabase.create(applicationContext)
                var afterItemKey = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingDownloads(afterItemKey)
                    if (page.isEmpty()) break
                    page.forEach { download ->
                        OfflineDownloadWork.enqueue(applicationContext, download.itemKey, download.requestId).result.get()
                    }
                    afterItemKey = page.last().itemKey
                }
                var afterKind = ""
                var afterOwnerId = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingCollectionOwners(afterKind, afterOwnerId)
                    if (page.isEmpty()) break
                    page.forEach { owner ->
                        OfflineCollectionWork.enqueue(applicationContext, owner.ownerKind, owner.ownerId).result.get()
                    }
                    afterKind = page.last().ownerKind
                    afterOwnerId = page.last().ownerId
                }
                afterItemKey = ""
                while (true) {
                    val page = offlineDatabase.offlineDownloadDao().pendingRemovals(afterItemKey)
                    if (page.isEmpty()) break
                    page.forEach { removal ->
                        OfflineRemovalWork.enqueue(applicationContext, removal.itemKey, removal.requestId).result.get()
                    }
                    afterItemKey = page.last().itemKey
                }
                enqueueOfflineFileReconciliation(applicationContext).result.get()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                offlineRecoveryStarted.set(false)
                if (!releaseStarted.get()) backendDiagnostics.recordWorkerFailure("offline-download-recovery", failure)
            } finally {
                offlineDatabase?.close()
            }
        }
    }

    fun startPlayback() {
        startAudiobookProgressKeyMigration()
        startNetworkCacheLifecycle()
        appScope.launch(appDispatchers.io) {
            widgetUpdateRuntimeDelegate.value.onProviderLifecycleChanged()
        }
        networkBackend.start()
        mediaLibraryInvalidationCoordinator.start()
        startupCoordinator.startPlayback()
        portableUserDataBackupRuntime.start()
    }

    private fun networkCacheOrNull(): NetworkPlaybackCache? = synchronized(networkCacheLifecycleLock) {
        if (releaseStarted.get()) return null
        try {
            networkPlaybackCacheDelegate.value
        } catch (failure: Exception) {
            backendDiagnostics.recordWorkerFailure("network-cache-initialization", failure)
            null
        }
    }

    private fun networkCacheRuntimeForMutation(): NetworkPlaybackCacheRuntime = synchronized(networkCacheLifecycleLock) {
        check(!releaseStarted.get()) { "Network cache is shutting down" }
        networkPlaybackCacheRuntimeDelegate.value
    }

    internal suspend fun networkCacheUsageBytes(): Long = withContext(appDispatchers.io) {
        networkCacheForSettings().usageBytes()
    }

    internal suspend fun clearNetworkCache() = withContext(appDispatchers.io) {
        networkCacheForSettings().clearWhenIdle()
    }

    private fun networkCacheForSettings(): NetworkPlaybackCache = synchronized(networkCacheLifecycleLock) {
        check(!releaseStarted.get()) { "Network cache is shutting down" }
        networkPlaybackCacheDelegate.value
    }

    internal fun setNetworkCacheSizeMiB(sizeMiB: Int) {
        preferenceStore.setNetworkPlaybackCacheSizeMiB(sizeMiB)
        startNetworkCacheLifecycle()
    }

    private fun startNetworkCacheLifecycle() {
        if (!networkCacheLifecycleStarted.compareAndSet(false, true)) return
        optionalScope.launch(appDispatchers.io) {
            try {
                networkCacheRuntimeForMutation().requestCleanup()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!releaseStarted.get()) backendDiagnostics.recordWorkerFailure("network-cache-startup", failure)
            }
            preferenceStore.networkPlaybackCacheSizeMiB.collectLatest { sizeMiB ->
                val cache = networkCacheOrNull() ?: return@collectLatest
                try {
                    cache.resizeWhenIdle(sizeMiB.toLong() * MEBIBYTE)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    backendDiagnostics.recordWorkerFailure("network-cache-resize", failure)
                }
            }
        }
    }

    internal fun onWidgetProvidersChanged() {
        if (widgetUpdateRuntimeDelegate.isInitialized()) {
            widgetUpdateRuntimeDelegate.value.onProviderLifecycleChanged()
        }
    }

    private fun startAudiobookProgressKeyMigration() {
        if (!audiobookProgressKeyMigrationStarted.compareAndSet(false, true)) return
        appScope.launch(appDispatchers.io) {
            combine(userDataStore.userDataReadiness, libraryRepository.contentState) { readiness, content ->
                if (readiness == UserDataReadiness.Ready || readiness == UserDataReadiness.Degraded) {
                    content.audiobooks.mapNotNull { book ->
                        AudiobookCatalog.legacyStableKey(book)
                            ?.takeUnless { it == book.stableKey }
                            ?.let { it to book.stableKey }
                    }
                } else {
                    emptyList()
                }
            }
                .map(List<Pair<String, String>>::distinct)
                .distinctUntilChanged()
                .collect { mappings ->
                    mappings.forEach { (legacyKey, stableKey) ->
                        try {
                            playbackManager.remapAudiobookProgressKey(legacyKey, stableKey)
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: RuntimeException) {
                            backendDiagnostics.recordWorkerFailure("audiobook-progress-key-migration", failure)
                        }
                    }
                }
        }
    }

    internal fun exportPortableUserData(): ByteArray {
        check(userDataStore.userDataReadiness.value == UserDataReadiness.Ready) {
            "User data is not ready for export."
        }
        check(libraryRepository.scanState.value.isAuthoritative) {
            "The library is not ready for portable user-data export."
        }
        val content = libraryRepository.contentState.value
        val revisionedUserData = userDataStore.revisionedUserDataSnapshot.value
        return portableUserDataBackup.encode(
            snapshot = revisionedUserData.snapshot,
            songs = content.songs,
            createdAtMs = AndroidAppClock.wallTimeMs(),
            appVersion = BuildConfig.VERSION_NAME,
            userDataRevision = revisionedUserData.revision,
            contentRevision = content.portableMediaIdentityRevision,
        )
    }

    internal fun importPortableUserData(bytes: ByteArray): kotlinx.coroutines.Deferred<PlaylistMutationResult> {
        if (
            userDataStore.userDataReadiness.value != UserDataReadiness.Ready ||
            !libraryRepository.scanState.value.isAuthoritative
        ) {
            return kotlinx.coroutines.CompletableDeferred(
                PlaylistMutationResult.Failure("The library is not ready for portable user-data import."),
            )
        }
        return userDataStore.restorePortableUserData(bytes, libraryRepository.contentState.value.songs)
    }

    fun onMemoryPressure(pressure: MemoryPressure) {
        if (lyricsServiceDelegate.isInitialized()) lyricsService.onMemoryPressure(pressure)
        if (artistImageRepositoryDelegate.isInitialized()) artistImageRepository.onMemoryPressure(pressure)
        audiobookChapterReader.onMemoryPressure(pressure)
        libraryRepository.onMemoryPressure(pressure)
        mediaTree.onMemoryPressure(pressure)
    }

    fun release(): Deferred<AppServicesShutdownResult> {
        if (!releaseStarted.compareAndSet(false, true)) return releaseCompletion
        val databaseClosed = AtomicBoolean(false)
        val closeDatabase = {
            if (databaseClosed.compareAndSet(false, true)) {
                try {
                    database.close()
                } finally {
                    databaseResource.close()
                }
            }
        }
        val failures = mutableListOf<Throwable>()
        try {
            releaseBestEffort(
                { if (widgetUpdateRuntimeDelegate.isInitialized()) widgetUpdateRuntimeDelegate.value.release() },
                { startupCoordinator.release() },
                { portableUserDataBackupRuntime.release() },
                { networkBackend.close() },
                { mediaLibraryInvalidationCoordinator.close() },
                { serviceScopes.cancelOptional() },
                { playbackManager.release() },
                { serviceScopes.cancelPlayback() },
                { if (updateControllerDelegate.isInitialized()) updateController.release() },
                { if (artistImageRepositoryDelegate.isInitialized()) artistImageRepository.release() },
                { libraryRepository.release() },
                { serviceScopes.cancelLibrary() },
                {
                    synchronized(networkRegistryLifecycleLock) {
                        if (networkFileSystemRegistryDelegate.isInitialized()) {
                            networkFileSystemRegistryDelegate.value.release()
                        }
                    }
                },
                { mediaMutationRuntime.close() },
                { mediaMutationJournal.close() },
                { portableSettingsBackup.release() },
                { mediaLibraryReadExecutor.close() },
            )
        } catch (failure: Throwable) {
            failures += failure
        }

        var settingsDrain: Deferred<SettingsDrainResult>? = null
        var userDataDrain: Deferred<Unit>? = null
        try {
            settingsDrain = preferenceStore.release()
        } catch (failure: Throwable) {
            failures += failure
        }
        try {
            userDataDrain = userDataStore.release(closeDatabase)
        } catch (failure: Throwable) {
            failures += failure
            runCatching { closeDatabase() }.onFailure(failures::add)
        }
        appScope.launch {
            try {
                val (runtime, cache) = synchronized(networkCacheLifecycleLock) {
                    (if (networkPlaybackCacheRuntimeDelegate.isInitialized()) networkPlaybackCacheRuntimeDelegate.value else null) to
                        (if (networkPlaybackCacheDelegate.isInitialized()) networkPlaybackCacheDelegate.value else null)
                }
                withContext(appDispatchers.io) {
                    if (runtime != null) runtime.closeWhenIdle() else cache?.closeWhenIdle()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failures += failure
            }
            settingsDrain?.let { drain ->
                runCatching { drain.await() }.onFailure(failures::add)
            }
            userDataDrain?.let { drain ->
                runCatching { drain.await() }.onFailure(failures::add)
            }
            failures.forEach { failure -> backendDiagnostics.recordWorkerFailure("app-shutdown", failure) }
            releaseCompletion.complete(AppServicesShutdownResult(failures.toList()))
        }
        return releaseCompletion
    }

    private companion object {
        const val MEBIBYTE = 1024L * 1024L
        const val NETWORK_CACHE_FREE_SPACE_RESERVE = 256L * MEBIBYTE
    }
}

internal data class AppServicesShutdownResult(
    val failures: List<Throwable>,
)
