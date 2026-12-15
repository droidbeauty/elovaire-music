package elovaire.music.droidbeauty.app.core

import android.app.Application
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.data.playback.PlaybackNotificationController
import elovaire.music.droidbeauty.app.data.settings.PortableSettingsBackup
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.artwork.invalidateArtworkCaches
import elovaire.music.droidbeauty.app.data.tags.AlbumTagArtworkInvalidator
import androidx.media3.common.Player
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.settings.AppearanceSettingsStore
import elovaire.music.droidbeauty.app.data.settings.FavoritesStore
import elovaire.music.droidbeauty.app.data.settings.PlaylistStore
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

enum class AppShortcutCommand {
    LastPlayed,
    Albums,
    Playlists,
    Search,
    Find,
}

@OptIn(UnstableApi::class)
class AppContainer internal constructor(
    appContext: Context,
    private val backendDiagnostics: BackendDiagnosticsRuntime,
) {
    private val applicationContext = appContext.applicationContext
    internal val backendDiagnosticsRuntime: BackendDiagnosticsRuntime
        get() = backendDiagnostics
    private val appForegroundTracker = ElovaireTrace.section("app_foreground_tracker_init") {
        AppForegroundTracker(
            application = applicationContext as Application,
            resourceTracker = backendDiagnostics.resources,
        )
    }
    private val backgroundWorkPolicy = AppBackgroundWorkPolicy(appForegroundTracker.isForeground)
    private val appDispatchers = AppDispatchers.production()
    private val appRuntimeScope = AppRuntimeScope(backendDiagnostics)
    private val appScope = appRuntimeScope.scope
    private val portableSettingsBackup = ElovaireTrace.section("portable_settings_init") {
        PortableSettingsBackup(
            context = applicationContext,
            ioDispatcher = appDispatchers.io,
            ownerScope = appScope,
        )
    }

    private val services = ElovaireTrace.section("app_services_init") {
        AppServices(
            applicationContext = applicationContext,
            appScope = appScope,
            appDispatchers = appDispatchers,
            backgroundWorkPolicy = backgroundWorkPolicy,
            portableSettingsBackup = portableSettingsBackup,
            backendDiagnostics = backendDiagnostics,
        )
    }
    private val releaseStarted = AtomicBoolean(false)
    private val releaseCompletion = CompletableDeferred<AppShutdownResult>()
    private val bridgeCoordinator = AppBridgeCoordinator(
        scope = appScope,
        applicationContext = services.applicationContext,
        playbackSettings = services.preferenceStore,
        librarySettings = services.preferenceStore,
        history = services.userDataStore,
        library = services.libraryRepository,
        setLibraryFolders = services.libraryRepository::setLibraryFolders,
        playback = services.playbackManager,
        effects = services.playbackEffectsController,
        sessionStore = services.playbackSessionStore,
        ioDispatcher = appDispatchers.io,
        diagnostics = backendDiagnostics,
    )
    private val dependencies = AppDependencies(
        applicationContext = applicationContext,
        services = services,
        appDispatchers = appDispatchers,
        artworkInvalidator = AlbumTagArtworkInvalidator { uris ->
            invalidateArtworkCaches(uris)
        },
    )
    internal fun offlineNetworkRegistry() = services.offlineNetworkRegistry()

    internal suspend fun <T> withOfflineTransfer(
        work: suspend (OfflineDownloadDao, NetworkFileSystemRegistry) -> T,
    ): T = services.offlineDownloadRuntime.withDownloadDao { dao ->
        work(dao, offlineNetworkRegistry())
    }

    internal fun observeOfflineTrack(uri: android.net.Uri) = services.observeOfflineTrack(uri)
    internal suspend fun pauseOfflineDownload(itemKey: String) = services.offlineDownloadRuntime.pauseOfflineDownload(itemKey)
    internal suspend fun retryOfflineDownload(itemKey: String) = services.offlineDownloadRuntime.retryOfflineDownload(itemKey)
    internal suspend fun queueOfflineDownload(sourceId: String, path: String, songId: Long, ownerKind: String, ownerId: String) =
        services.offlineDownloadRuntime.queueOfflineDownload(sourceId, path, songId, ownerKind, ownerId)
    internal suspend fun queueOfflineCollection(ownerKind: String, ownerId: Long, songs: List<elovaire.music.droidbeauty.app.domain.model.Song>) =
        services.offlineDownloadRuntime.queueOfflineCollection(ownerKind, ownerId, songs)
    internal suspend fun removeOfflinePin(itemKey: String, ownerKind: String, ownerId: String) =
        services.offlineDownloadRuntime.removeOfflinePin(itemKey, ownerKind, ownerId)
    internal val updateController get() = services.updateController
    internal val artistImageRepository get() = services.artistImageRepository
    internal val lyricsService get() = services.lyricsService
    internal val albumTagEditorService get() = services.albumTagEditorService
    val playbackManager: elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
        get() = services.playbackManager
    internal val playbackRuntime get() = services.playbackManager
    internal val externalIntentPlayback: (elovaire.music.droidbeauty.app.domain.model.Song) -> Unit
        get() = services.playbackManager::playExternalSong
    internal val playbackPlayer: Player get() = services.playbackManager.playerInstance
    internal val audiobookChapterReader get() = services.audiobookChapterReader
    internal val audiobookDescriptionReader get() = services.audiobookDescriptionReader
    internal val interactionWorkPolicy get() = backgroundWorkPolicy
    internal val dispatchers: AppDispatchers get() = appDispatchers
    internal val playbackResumptionGateway get() = services.playbackResumptionGateway
    internal val rootLibraryReader: LibraryReader get() = services.libraryRepository
    internal val rootSettingsReader: AppearanceSettingsStore get() = services.preferenceStore
    internal val rootDeleteDependencies get() = dependencies.rootDeleteDependencies
    internal val libraryActionDependencies get() = dependencies.libraryActionDependencies
    internal val settingsActionDependencies get() = dependencies.settingsActionDependencies
    internal val playlistStore: PlaylistStore get() = services.userDataStore
    internal val favoritesStore: FavoritesStore get() = services.userDataStore
    internal val viewModelDependencies get() = dependencies.viewModelDependencies
    internal fun exportPortableUserData(): ByteArray = services.exportPortableUserData()
    internal fun importPortableUserData(bytes: ByteArray): Deferred<PlaylistMutationResult> =
        services.importPortableUserData(bytes)
    private val notificationControllerHolder = NotificationControllerHolder {
        PlaybackNotificationController.ensureNotificationChannel(applicationContext)
        PlaybackNotificationController(
            context = applicationContext,
            playbackManager = services.playbackManager,
            scope = appScope,
            language = services.preferenceStore.appLanguage,
            resourceTracker = backendDiagnostics.resources,
        )
    }
    private val openNowPlayingChannel = Channel<Unit>(capacity = Channel.CONFLATED)
    // A shortcut is a navigation request, so only the newest request remains meaningful. Keeping
    // this conflated also prevents a burst of launcher taps from accumulating work behind UI.
    private val appShortcutChannel = Channel<AppShortcutCommand>(capacity = Channel.CONFLATED)
    private val coldStartHomeResetConsumed = AtomicBoolean(false)
    private val runtimeCoordinator = AppRuntimeCoordinator(
        startPlaybackAction = {
            services.startPlayback()
            bridgeCoordinator.startPlayback()
            notificationController().setNotificationsEnabled(true)
        },
        startAction = {
            services.start()
            bridgeCoordinator.start()
        },
        memoryPressureAction = services::onMemoryPressure,
        releaseAction = {
            val failures = mutableListOf<Throwable>()
            runCatching { openNowPlayingChannel.close() }.onFailure(failures::add)
            runCatching { appShortcutChannel.close() }.onFailure(failures::add)
            runCatching { notificationControllerHolder.release() }.onFailure(failures::add)
            val bridgeDrain = runCatching { bridgeCoordinator.release() }
                .onFailure(failures::add)
                .getOrNull()
            val servicesDrain = runCatching { services.release() }
                .onFailure(failures::add)
                .getOrNull()
            // Bound the caller's wait without tearing the database out from under a write.
            // Late cleanup stays owned by the application until the admitted work settles.
            val watchdog = appScope.launch {
                delay(SHUTDOWN_TIMEOUT_MS)
                val timeout = IllegalStateException("Shutdown timed out. Resource cleanup is still pending.")
                releaseCompletion.complete(AppShutdownResult(listOf(timeout)))
            }
            appScope.launch {
                when (val result = failures.awaitShutdown(bridgeDrain)) {
                    null, PlaybackSessionDrainResult.Drained -> Unit
                    is PlaybackSessionDrainResult.Failed -> failures += result.cause ?: IllegalStateException("Playback session drain failed")
                    is PlaybackSessionDrainResult.TimedOut -> failures += result.cause ?: IllegalStateException("Playback session drain timed out")
                }
                failures.awaitShutdown(servicesDrain)?.let { failures.addAll(it.failures) }
                failures.forEach { failure -> backendDiagnostics.recordWorkerFailure("app-shutdown", failure) }
                runCatching { appForegroundTracker.close() }.onFailure(failures::add)
                runCatching { backendDiagnostics.close() }.onFailure(failures::add)
                watchdog.cancel()
                runCatching { appRuntimeScope.close() }.onFailure(failures::add)
                releaseCompletion.complete(AppShutdownResult(failures.toList()))
            }
        },
    )
    val openNowPlayingCommands: Flow<Unit> = openNowPlayingChannel.receiveAsFlow()
    val appShortcutCommands: Flow<AppShortcutCommand> = appShortcutChannel.receiveAsFlow()

    fun start() {
        runtimeCoordinator.start()
    }

    internal fun startPlayback() {
        runtimeCoordinator.startPlayback()
    }

    internal fun onWidgetProvidersChanged() = services.onWidgetProvidersChanged()

    fun requestOpenNowPlaying() {
        openNowPlayingChannel.trySend(Unit)
    }

    fun requestAppShortcut(command: AppShortcutCommand) {
        appShortcutChannel.trySend(command)
    }

    fun consumeColdStartHomeReset(): Boolean {
        return coldStartHomeResetConsumed.compareAndSet(false, true)
    }

    fun scheduleDeferredStartupWork() {
        runtimeCoordinator.scheduleDeferredStartupWork(bridgeCoordinator::scheduleDeferredStartupWork)
    }

    internal fun onMemoryPressure(pressure: MemoryPressure) {
        runtimeCoordinator.onMemoryPressure(pressure)
    }

    internal fun release(): Deferred<AppShutdownResult> {
        if (!releaseStarted.compareAndSet(false, true)) return releaseCompletion
        runtimeCoordinator.release()
        return releaseCompletion
    }

    private fun notificationController(): PlaybackNotificationController {
        return notificationControllerHolder.get()
    }
}

private const val SHUTDOWN_TIMEOUT_MS = 45_000L

internal data class AppShutdownResult(
    val failures: List<Throwable>,
)
