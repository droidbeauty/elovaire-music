package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnostics
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.EqCustomPreset
import elovaire.music.droidbeauty.app.domain.model.normalizeEqPresetName
import elovaire.music.droidbeauty.app.domain.model.stableEqPresetId
import elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.CrossfadeDurationPolicy
import elovaire.music.droidbeauty.app.data.playback.CrossfadeSilencePolicy
import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.data.playback.normalizeReverbDurationMs
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelectionResolver
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgressStore
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistSettingsPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.EmptyCoroutineContext

internal fun resolveSavedAppLanguage(saved: String?, deviceLanguage: () -> AppLanguage): AppLanguage =
    AppLanguage.entries.firstOrNull { it.name == saved } ?: deviceLanguage()

internal object NetworkPlaybackCacheSizePolicy {
    const val DEFAULT_MIB = 512
    const val MIN_MIB = 256
    const val MAX_MIB = 4_096
    private const val STEP_MIB = 256
    val sliderValues: List<Int> = (MIN_MIB..MAX_MIB step STEP_MIB).toList()

    fun normalize(value: Int): Int {
        val bounded = value.coerceIn(MIN_MIB, MAX_MIB)
        return ((bounded + STEP_MIB / 2) / STEP_MIB) * STEP_MIB
    }

    fun sliderIndex(current: Int): Int = (normalize(current) - MIN_MIB) / STEP_MIB
}

@Suppress("TooManyFunctions")
class PreferenceStore internal constructor(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ownerScope: CoroutineScope? = null,
    private val initialSettings: SettingsSnapshot = SettingsSnapshot(emptyMap<String, Any?>()),
    private val portableSettingsBackup: PortableSettingsBackup? = null,
    private val diagnostics: BackendDiagnosticsRuntime? = null,
    private val settingsDataStore: DataStore<Preferences> = context.applicationContext.elovaireSettingsDataStore(),
) :
    AppearanceSettingsStore,
    AppearanceSettingsWriter,
    LibrarySettingsWriter,
    PlaybackSettingsWriter,
    EqualizerSettingsStore,
    NowPlayingSettingsStore,
    UpdatePreferencesStore,
    PlaybackIntegrationSettings,
    InitialConfigurationSettings {
    private val appContext = context.applicationContext
    private var currentSettings = initialSettings
    private var bootSettingsInitialized = false
    private val persistence = SettingsPersistenceLifecycle(ownerScope, ioDispatcher, diagnostics)
    private val persistenceScope = persistence.scope
    private val settingsWriteSequencer = persistence.sequencer
    private val settingsPublication = SettingsPublicationGuard()
    private var preferences: SettingsSnapshot
        get() = currentSettings
        set(value) {
            currentSettings = value
        }
    private val legacyPreferences: SharedPreferences = allowStrictModeDiskReads {
        PreferenceStorage(appContext).preferences
    }
    private val legacyAudiobookPreferences: SharedPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        allowStrictModeDiskReads {
            appContext.getSharedPreferences(AudiobookProgressStore.LEGACY_FILE_NAME, Context.MODE_PRIVATE)
        }
    }
    private val audiobookSpeedMigrationLock = Any()
    private var audiobookSpeedWasChanged = false

    private val _dismissedUpdateVersion = MutableStateFlow(
        preferences.getString(KEY_DISMISSED_UPDATE_VERSION, null)
            ?: runCatching { legacyPreferences.getString(KEY_DISMISSED_UPDATE_VERSION, null) }.getOrNull(),
    )
    override val dismissedUpdateVersion: StateFlow<String?> = _dismissedUpdateVersion.asStateFlow()
    private val lastUpdateCheckAtMs = AtomicLong(
        if (preferences.contains(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS)
        ) {
            preferences.getLong(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS, 0L)
        } else {
            runCatching {
                legacyPreferences.getLong(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS, 0L)
            }.getOrDefault(0L)
        }.coerceAtLeast(0L),
    )

    private val _themeMode = MutableStateFlow(preferences.loadThemeMode())
    override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _textSizePreset = MutableStateFlow(preferences.loadTextSizePreset())
    override val textSizePreset: StateFlow<TextSizePreset> = _textSizePreset.asStateFlow()

    private val _appLanguage = MutableStateFlow(loadAppLanguage())
    override val appLanguage: StateFlow<AppLanguage> = _appLanguage.asStateFlow()

    private val _eqSettings = MutableStateFlow(preferences.loadEqSettings())
    override val eqSettings: StateFlow<EqSettings> = _eqSettings.asStateFlow()
    private val _eqCustomPresets = MutableStateFlow(preferences.loadEqCustomPresets())
    override val eqCustomPresets: StateFlow<List<EqCustomPreset>> = _eqCustomPresets.asStateFlow()
    private val equalizerPersistence = EqualizerSettingsPersistence(
        _eqSettings, _eqCustomPresets, settingsDataStore, settingsWriteSequencer,
    ) { changes -> checkpointBootSettings(*changes) }

    private val _playbackVolume = MutableStateFlow(preferences.loadPlaybackVolume())

    private val _audiobookPlaybackSpeed = MutableStateFlow(preferences.loadAudiobookPlaybackSpeed())
    override val audiobookPlaybackSpeed: StateFlow<Float> = _audiobookPlaybackSpeed.asStateFlow()

    private val _crossfadeEnabled = MutableStateFlow(loadCrossfadeEnabled())
    override val crossfadeEnabled: StateFlow<Boolean> = _crossfadeEnabled.asStateFlow()

    private val _crossfadeDurationMs = MutableStateFlow(preferences.loadCrossfadeDurationMs())
    override val crossfadeDurationMs: StateFlow<Long> = _crossfadeDurationMs.asStateFlow()

    private val _crossfadeSilenceThresholdDb = MutableStateFlow(preferences.loadCrossfadeSilenceThresholdDb())
    override val crossfadeSilenceThresholdDb: StateFlow<Float> = _crossfadeSilenceThresholdDb.asStateFlow()
    private val crossfadeSettings = CrossfadePreferenceUpdates(
        _crossfadeEnabled, _crossfadeDurationMs, _crossfadeSilenceThresholdDb,
        settingsDataStore, settingsWriteSequencer, ::enqueueSettingsEdit,
        SettingsCheckpoint { changes -> checkpointBootSettings(*changes) }, settingsPublication,
    )

    private val _upscalerSettings = MutableStateFlow(preferences.loadUpscalerSettings())
    override val upscalerSettings: StateFlow<UpscalerSettings> = _upscalerSettings.asStateFlow()

    private val _audiobookSettings = MutableStateFlow(preferences.loadAudiobookSettings())
    override val audiobookSettings: StateFlow<AudiobookSettings> = _audiobookSettings.asStateFlow()
    private val audiobookUpdates = AudiobookPreferenceUpdates(
        _audiobookSettings, ::enqueueSettingsEdit, SettingsCheckpoint { changes -> checkpointBootSettings(*changes) },
        settingsPublication,
    )

    private val _smartPlaylistEnabledTypes = MutableStateFlow(preferences.loadSmartPlaylistEnabledTypes())
    override val smartPlaylistEnabledTypes: StateFlow<Set<BuiltInSmartPlaylistType>> =
        _smartPlaylistEnabledTypes.asStateFlow()

    private val _smartPlaylistMaxSongs = MutableStateFlow(preferences.loadSmartPlaylistMaxSongs())
    override val smartPlaylistMaxSongs: StateFlow<Int> = _smartPlaylistMaxSongs.asStateFlow()
    private val smartPlaylistUpdates = SmartPlaylistPreferenceUpdates(
        _smartPlaylistEnabledTypes, _smartPlaylistMaxSongs, ::enqueueSettingsEdit,
        SettingsCheckpoint { changes -> checkpointBootSettings(*changes) },
    )

    private val _keepScreenAwake = MutableStateFlow(preferences.getBoolean(KEY_KEEP_SCREEN_AWAKE, false))
    override val keepScreenAwake: StateFlow<Boolean> = _keepScreenAwake.asStateFlow()

    private val _volumeNormalizationEnabled = MutableStateFlow(preferences.loadVolumeNormalizationEnabled())
    override val volumeNormalizationEnabled: StateFlow<Boolean> = _volumeNormalizationEnabled.asStateFlow()

    private val _onlineLyricsEnabled = MutableStateFlow(preferences.getBoolean(KEY_ONLINE_LYRICS_ENABLED, true))
    override val onlineLyricsEnabled: StateFlow<Boolean> = _onlineLyricsEnabled.asStateFlow()
    private val _onlineServicesEnabled = MutableStateFlow(preferences.getBoolean(KEY_ONLINE_SERVICES_ENABLED, true))
    override val onlineServicesEnabled: StateFlow<Boolean> = _onlineServicesEnabled.asStateFlow()
    private val _networkPlaybackCacheEnabled = MutableStateFlow(preferences.getBoolean(KEY_NETWORK_CACHE_ENABLED, true))
    val networkPlaybackCacheEnabled: StateFlow<Boolean> = _networkPlaybackCacheEnabled.asStateFlow()
    private val _networkPlaybackCacheSizeMiB = MutableStateFlow(
        NetworkPlaybackCacheSizePolicy.normalize(
            preferences.getInt(KEY_NETWORK_CACHE_SIZE_MIB, NetworkPlaybackCacheSizePolicy.DEFAULT_MIB),
        ),
    )
    val networkPlaybackCacheSizeMiB: StateFlow<Int> = _networkPlaybackCacheSizeMiB.asStateFlow()
    private val _initialConfigurationPending = MutableStateFlow(
        if (preferences.contains(KEY_INITIAL_CONFIGURATION_PENDING)) {
            preferences.getBoolean(KEY_INITIAL_CONFIGURATION_PENDING, false)
        } else {
            null
        },
    )
    override val initialConfigurationPending: StateFlow<Boolean?> = _initialConfigurationPending.asStateFlow()
    private val _initialConfigurationOnlineChoiceMade = MutableStateFlow(
        preferences.getBoolean(KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE, false),
    )
    override val initialConfigurationOnlineChoiceMade: StateFlow<Boolean> =
        _initialConfigurationOnlineChoiceMade.asStateFlow()
    private val initialConfiguration = InitialConfigurationUpdates(
        _initialConfigurationPending, _initialConfigurationOnlineChoiceMade, _onlineServicesEnabled,
        ::enqueueSettingsEdit, SettingsCheckpoint { changes -> checkpointBootSettings(*changes) },
    )

    private val _nowPlayingBarStyle = MutableStateFlow(preferences.loadNowPlayingBarStyle())
    override val nowPlayingBarStyle: StateFlow<NowPlayingBarStyle> = _nowPlayingBarStyle.asStateFlow()

    private val _albumCollectionLayoutMode = MutableStateFlow(loadAlbumCollectionLayoutMode())
    override val albumCollectionLayoutMode: StateFlow<String> = _albumCollectionLayoutMode.asStateFlow()

    private val _songCollectionGridEnabled = MutableStateFlow(preferences.loadSongCollectionGridEnabled())
    override val songCollectionGridEnabled: StateFlow<Boolean> = _songCollectionGridEnabled.asStateFlow()

    private val _albumCollectionSortMode = MutableStateFlow(preferences.loadAlbumCollectionSortMode())
    override val albumCollectionSortMode: StateFlow<String> = _albumCollectionSortMode.asStateFlow()

    private val _songCollectionSortMode = MutableStateFlow(preferences.loadSongCollectionSortMode())
    override val songCollectionSortMode: StateFlow<String> = _songCollectionSortMode.asStateFlow()

    private val _libraryFolders = MutableStateFlow(loadLibraryFolders())
    override val libraryFolders: StateFlow<List<LibraryFolderSelection>> = _libraryFolders.asStateFlow()
    private val librarySettings = LibraryPreferenceUpdates(
        _albumCollectionLayoutMode, _songCollectionGridEnabled, _albumCollectionSortMode,
        _songCollectionSortMode, _libraryFolders, ::enqueueSettingsEdit,
        SettingsCheckpoint { changes -> checkpointBootSettings(*changes) },
    )

    init {
        migrateLegacyUpdatePreferencesIfNeeded()
        migrateLegacyAudiobookPlaybackSpeed()
        persistence.observeSettings(settingsDataStore, settingsPublication, ::applyDataStoreSettings)
    }

    override fun setDismissedUpdateVersion(versionName: String?) = settingsPublication.mutate {
        val normalized = versionName?.trim()?.takeIf { it.isNotBlank() }
        if (_dismissedUpdateVersion.value == normalized) return@mutate
        _dismissedUpdateVersion.value = normalized
        checkpointBootSettings(KEY_DISMISSED_UPDATE_VERSION to normalized)
        enqueueSettingsWrite {
            settingsDataStore.editSettings {
                remove(KEY_DISMISSED_UPDATE_VERSION)
                normalized?.let { putString(KEY_DISMISSED_UPDATE_VERSION, it) }
            }
        }
    }

    override fun lastAutomaticUpdateCheckAtMs(): Long = lastUpdateCheckAtMs.get()

    override fun setLastAutomaticUpdateCheckAtMs(timestampMs: Long) = settingsPublication.mutate {
        val normalized = timestampMs.coerceAtLeast(0L)
        lastUpdateCheckAtMs.set(normalized)
        checkpointBootSettings(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS to normalized)
        enqueueSettingsWrite {
            settingsDataStore.editSettings {
                putLong(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS, normalized)
            }
        }
    }

    override fun setThemeMode(themeMode: ThemeMode) {
        updateStateAndPreference(_themeMode, themeMode, KEY_THEME_MODE to themeMode.name) {
            putString(KEY_THEME_MODE, themeMode.name)
        }
    }

    override fun setTextSizePreset(textSizePreset: TextSizePreset) {
        updateStateAndPreference(_textSizePreset, textSizePreset, KEY_TEXT_SIZE_PRESET to textSizePreset.name) {
            putString(KEY_TEXT_SIZE_PRESET, textSizePreset.name)
        }
    }

    override fun setAppLanguage(language: AppLanguage) {
        updateStateAndPreference(_appLanguage, language, KEY_APP_LANGUAGE to language.name) {
            putString(KEY_APP_LANGUAGE, language.name)
        }
    }

    override fun setNowPlayingBarStyle(style: NowPlayingBarStyle) {
        updateStateAndPreference(_nowPlayingBarStyle, style, KEY_NOW_PLAYING_BAR_STYLE to style.name) {
            putString(KEY_NOW_PLAYING_BAR_STYLE, style.name)
        }
    }

    fun updateBand(index: Int, value: Float) = settingsPublication.mutate { equalizerPersistence.updateBand(index, value) }
    override fun updateBass(value: Float) = settingsPublication.mutate { equalizerPersistence.updateBass(value) }
    override fun updateMidrange(value: Float) = settingsPublication.mutate { equalizerPersistence.updateMidrange(value) }
    override fun updateTreble(value: Float) = settingsPublication.mutate { equalizerPersistence.updateTreble(value) }
    fun updateSpaciousness(value: Float) = settingsPublication.mutate { equalizerPersistence.updateSpaciousness(value) }
    fun updateSpaciousnessMode(mode: SpaciousnessMode) = settingsPublication.mutate { equalizerPersistence.updateSpaciousnessMode(mode) }
    fun updateReverbDurationMs(valueMs: Int) = settingsPublication.mutate { equalizerPersistence.updateReverbDurationMs(valueMs) }
    fun updateReverbProfile(profile: ReverbProfile) = settingsPublication.mutate { equalizerPersistence.updateReverbProfile(profile) }
    override fun setEqSettings(settings: EqSettings) = settingsPublication.mutate { equalizerPersistence.setEqSettings(settings) }
    override fun saveEqCustomPreset(name: String, settings: EqSettings) = settingsPublication.mutate { equalizerPersistence.saveEqCustomPreset(name, settings) }
    override fun deleteEqCustomPreset(name: String) = settingsPublication.mutate { equalizerPersistence.deleteEqCustomPreset(name) }
    fun resetEqSettings() = settingsPublication.mutate { equalizerPersistence.resetEqSettings() }

    override fun setPlaybackVolume(value: Float) {
        val volume = value.coerceIn(0f, 1f)
        updateStateAndPreference(_playbackVolume, volume, KEY_PLAYBACK_VOLUME to volume) {
            putFloat(KEY_PLAYBACK_VOLUME, volume)
        }
    }

    override fun setAudiobookPlaybackSpeed(value: Float) {
        val normalized = value.takeIf(Float::isFinite)?.let { kotlin.math.round(it.coerceIn(0.5f, 2f) * 4f) / 4f } ?: 1f
        synchronized(audiobookSpeedMigrationLock) {
            audiobookSpeedWasChanged = true
            updateStateAndPreference(
                _audiobookPlaybackSpeed,
                normalized,
                KEY_AUDIOBOOK_PLAYBACK_SPEED to normalized,
            ) {
                putFloat(KEY_AUDIOBOOK_PLAYBACK_SPEED, normalized)
            }
        }
    }

    override fun setCrossfadeEnabled(enabled: Boolean) = settingsPublication.mutate { crossfadeSettings.setCrossfadeEnabled(enabled) }
    override fun setCrossfadeDurationMs(value: Long) = settingsPublication.mutate { crossfadeSettings.setCrossfadeDurationMs(value) }
    override fun setCrossfadeSilenceThresholdDb(value: Float) = settingsPublication.mutate { crossfadeSettings.setCrossfadeSilenceThresholdDb(value) }

    override fun setUpscalerSettings(settings: UpscalerSettings) {
        val value = settings.sanitized()
        updateStateAndPreference(
            _upscalerSettings, value,
            KEY_UPSCALER_ENABLED to value.enabled,
            KEY_UPSCALER_MULTIPLIER to value.multiplier,
            KEY_UPSCALER_HIGH_PRECISION to value.highPrecision,
            KEY_UPSCALER_HEADROOM_DB to value.headroomDb,
        ) {
            putBoolean(KEY_UPSCALER_ENABLED, value.enabled)
            putInt(KEY_UPSCALER_MULTIPLIER, value.multiplier)
            putBoolean(KEY_UPSCALER_HIGH_PRECISION, value.highPrecision)
            putInt(KEY_UPSCALER_HEADROOM_DB, value.headroomDb)
        }
    }

    override fun setAudiobookRewindSeconds(value: Int) = audiobookUpdates.setAudiobookRewindSeconds(value)
    override fun setAudiobookForwardSeconds(value: Int) = audiobookUpdates.setAudiobookForwardSeconds(value)
    override fun setAudiobookResumePlayback(enabled: Boolean) = audiobookUpdates.setAudiobookResumePlayback(enabled)
    override fun setAudiobookRewindOnResume(enabled: Boolean) = audiobookUpdates.setAudiobookRewindOnResume(enabled)
    override fun setSmartPlaylistEnabled(type: BuiltInSmartPlaylistType, enabled: Boolean) =
        settingsPublication.mutate { smartPlaylistUpdates.setSmartPlaylistEnabled(type, enabled) }
    override fun setSmartPlaylistMaxSongs(value: Int) = settingsPublication.mutate { smartPlaylistUpdates.setSmartPlaylistMaxSongs(value) }

    override fun setKeepScreenAwake(enabled: Boolean) {
        updateStateAndPreference(_keepScreenAwake, enabled, KEY_KEEP_SCREEN_AWAKE to enabled) {
            putBoolean(KEY_KEEP_SCREEN_AWAKE, enabled)
        }
    }

    override fun setVolumeNormalizationEnabled(enabled: Boolean) {
        updateStateAndPreference(
            _volumeNormalizationEnabled,
            enabled,
            KEY_VOLUME_NORMALIZATION_ENABLED to enabled,
        ) {
            putBoolean(KEY_VOLUME_NORMALIZATION_ENABLED, enabled)
        }
    }

    override fun setOnlineLyricsEnabled(enabled: Boolean) {
        updateStateAndPreference(_onlineLyricsEnabled, enabled, KEY_ONLINE_LYRICS_ENABLED to enabled) {
            putBoolean(KEY_ONLINE_LYRICS_ENABLED, enabled)
        }
    }

    override fun setOnlineServicesEnabled(enabled: Boolean) {
        updateStateAndPreference(_onlineServicesEnabled, enabled, KEY_ONLINE_SERVICES_ENABLED to enabled) {
            putBoolean(KEY_ONLINE_SERVICES_ENABLED, enabled)
        }
    }

    fun setNetworkPlaybackCacheEnabled(enabled: Boolean) {
        updateStateAndPreference(_networkPlaybackCacheEnabled, enabled, KEY_NETWORK_CACHE_ENABLED to enabled) {
            putBoolean(KEY_NETWORK_CACHE_ENABLED, enabled)
        }
    }

    fun setNetworkPlaybackCacheSizeMiB(sizeMiB: Int) {
        val normalized = NetworkPlaybackCacheSizePolicy.normalize(sizeMiB)
        updateStateAndPreference(_networkPlaybackCacheSizeMiB, normalized, KEY_NETWORK_CACHE_SIZE_MIB to normalized) {
            putInt(KEY_NETWORK_CACHE_SIZE_MIB, normalized)
        }
    }

    override fun beginInitialConfiguration() = settingsPublication.mutate { initialConfiguration.beginInitialConfiguration() }
    override fun chooseOnlineServices(enabled: Boolean) = settingsPublication.mutate { initialConfiguration.chooseOnlineServices(enabled) }
    override fun finishInitialConfiguration() = settingsPublication.mutate { initialConfiguration.finishInitialConfiguration() }

    override fun setAlbumCollectionLayoutMode(mode: String) = settingsPublication.mutate { librarySettings.setAlbumCollectionLayoutMode(mode) }
    override fun setSongCollectionGridEnabled(enabled: Boolean) = settingsPublication.mutate { librarySettings.setSongCollectionGridEnabled(enabled) }
    override fun setAlbumCollectionSortMode(sortMode: String) = settingsPublication.mutate { librarySettings.setAlbumCollectionSortMode(sortMode) }
    override fun setSongCollectionSortMode(sortMode: String) = settingsPublication.mutate { librarySettings.setSongCollectionSortMode(sortMode) }
    override fun addLibraryFolder(selection: LibraryFolderSelection) = settingsPublication.mutate { librarySettings.addLibraryFolder(selection) }
    override fun removeLibraryFolder(selection: LibraryFolderSelection) = settingsPublication.mutate { librarySettings.removeLibraryFolder(selection) }
    override fun setLibraryFolders(selections: List<LibraryFolderSelection>) = settingsPublication.mutate { librarySettings.setLibraryFolders(selections) }
    override fun restoreDefaultLibraryFolderIfEmpty() = settingsPublication.mutate { librarySettings.restoreDefaultLibraryFolderIfEmpty() }

    internal fun release(): Deferred<SettingsDrainResult> = persistence.release()

    private inline fun <T> updateStateAndPreference(
        state: MutableStateFlow<T>,
        value: T,
        vararg bootChanges: Pair<String, Any?>,
        crossinline write: MutablePreferences.() -> Unit,
    ) {
        settingsPublication.mutate {
            if (state.value != value) {
                state.value = value
                checkpointBootSettings(*bootChanges)
                enqueueSettingsWrite {
                    settingsDataStore.editSettings { write() }
                }
            }
        }
    }

    private fun <T> publishState(state: MutableStateFlow<T>, value: T, revision: Long) {
        settingsPublication.publish(revision) { state.value = value }
    }

    private fun applyDataStoreSettings(next: Preferences, settingsRevision: Long, force: Boolean): Boolean {
        val nextSettings = SettingsSnapshot(next)
        val current = settingsPublication.read { preferences.asMap() }
        if (nextSettings.asMap().isEmpty() && current.isNotEmpty()) return true
        if (!force && nextSettings.asMap() == current) return true
        if (
            settingsWriteSequencer.hasPendingWork() ||
                crossfadeSettings.hasPendingChanges
        ) return false

        if (!settingsPublication.publish(settingsRevision) { preferences = nextSettings }) return false
        publishState(_dismissedUpdateVersion, nextSettings.getString(
            KEY_DISMISSED_UPDATE_VERSION,
            runCatching { legacyPreferences.getString(KEY_DISMISSED_UPDATE_VERSION, null) }.getOrNull(),
        ), settingsRevision)
        val lastCheck =
            nextSettings.getLong(
                KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS,
                runCatching { legacyPreferences.getLong(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS, 0L) }
                    .getOrDefault(0L),
            ).coerceAtLeast(0L)
        settingsPublication.publish(settingsRevision) { lastUpdateCheckAtMs.set(lastCheck) }
        publishState(_themeMode, nextSettings.loadThemeMode(), settingsRevision)
        publishState(_textSizePreset, nextSettings.loadTextSizePreset(), settingsRevision)
        publishState(_appLanguage, resolveSavedAppLanguage(nextSettings.getString(KEY_APP_LANGUAGE, null), ::resolveDeviceLanguage), settingsRevision)
        publishState(_eqSettings, nextSettings.loadEqSettings(), settingsRevision)
        publishState(_eqCustomPresets, nextSettings.loadEqCustomPresets(), settingsRevision)
        publishState(_playbackVolume, nextSettings.loadPlaybackVolume(), settingsRevision)
        publishState(_audiobookPlaybackSpeed, nextSettings.loadAudiobookPlaybackSpeed(), settingsRevision)
        if (nextSettings.contains(KEY_AUDIOBOOK_PLAYBACK_SPEED)) {
            legacyAudiobookPreferences.edit()
                .remove(AudiobookProgressStore.LEGACY_SPEED_KEY)
                .apply()
        }
        settingsPublication.publish(settingsRevision) { _crossfadeEnabled.value = loadCrossfadeEnabled() }
        publishState(_crossfadeDurationMs, nextSettings.loadCrossfadeDurationMs(), settingsRevision)
        publishState(_crossfadeSilenceThresholdDb, nextSettings.loadCrossfadeSilenceThresholdDb(), settingsRevision)
        publishState(_upscalerSettings, nextSettings.loadUpscalerSettings(), settingsRevision)
        audiobookUpdates.publish(nextSettings.loadAudiobookSettings(), settingsRevision)
        publishState(_smartPlaylistEnabledTypes, nextSettings.loadSmartPlaylistEnabledTypes(), settingsRevision)
        publishState(_smartPlaylistMaxSongs, nextSettings.loadSmartPlaylistMaxSongs(), settingsRevision)
        publishState(_keepScreenAwake, nextSettings.getBoolean(KEY_KEEP_SCREEN_AWAKE, false), settingsRevision)
        publishState(_volumeNormalizationEnabled, nextSettings.loadVolumeNormalizationEnabled(), settingsRevision)
        publishState(_onlineLyricsEnabled, nextSettings.getBoolean(KEY_ONLINE_LYRICS_ENABLED, true), settingsRevision)
        publishState(_onlineServicesEnabled, nextSettings.getBoolean(KEY_ONLINE_SERVICES_ENABLED, true), settingsRevision)
        publishState(_networkPlaybackCacheEnabled, nextSettings.getBoolean(KEY_NETWORK_CACHE_ENABLED, true), settingsRevision)
        publishState(_networkPlaybackCacheSizeMiB, NetworkPlaybackCacheSizePolicy.normalize(
            nextSettings.getInt(KEY_NETWORK_CACHE_SIZE_MIB, NetworkPlaybackCacheSizePolicy.DEFAULT_MIB),
        ), settingsRevision)
        val initialPending = if (nextSettings.contains(KEY_INITIAL_CONFIGURATION_PENDING)) {
            nextSettings.getBoolean(KEY_INITIAL_CONFIGURATION_PENDING, false)
        } else {
            null
        }
        publishState(_initialConfigurationPending, initialPending, settingsRevision)
        publishState(_initialConfigurationOnlineChoiceMade,
            nextSettings.getBoolean(KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE, false), settingsRevision)
        publishState(_nowPlayingBarStyle, nextSettings.loadNowPlayingBarStyle(), settingsRevision)
        settingsPublication.publish(settingsRevision) { _albumCollectionLayoutMode.value = loadAlbumCollectionLayoutMode() }
        publishState(_songCollectionGridEnabled, nextSettings.loadSongCollectionGridEnabled(), settingsRevision)
        publishState(_albumCollectionSortMode, nextSettings.loadAlbumCollectionSortMode(), settingsRevision)
        publishState(_songCollectionSortMode, nextSettings.loadSongCollectionSortMode(), settingsRevision)
        val savedFolders = nextSettings.loadSavedLibraryFolders()
        val folders = savedFolders ?: nextSettings.loadLegacyLibraryFolders()
        settingsPublication.publish(settingsRevision) {
            if (savedFolders == null) persistMigratedLibraryFolders(folders)
            _libraryFolders.value = folders
        }
        val backup = portableSettingsBackup
        val backupValues = backup?.let { currentSettingsValues(settingsPublication.read { preferences.asMap() }) }
        return settingsPublication.publish(settingsRevision) {
            if (backupValues != null) backup?.checkpointBootSettings(backupValues)
        }
    }

    private fun checkpointBootSettings(vararg changes: Pair<String, Any?>) {
        val values = if (!bootSettingsInitialized || changes.isEmpty()) {
            currentSettingsValues()
        } else {
            preferences.asMap().toMutableMap().apply {
                changes.forEach { (key, value) ->
                    if (value == null) remove(key) else this[key] = value
                }
            }.filterKeys { it in settingsPreferenceKeys }
        }
        currentSettings = SettingsSnapshot(values)
        bootSettingsInitialized = true
        portableSettingsBackup?.checkpointBootSettings(values)
    }

    private fun currentSettingsValues(base: Map<String, Any?> = preferences.asMap()): Map<String, Any?> {
        return base.toMutableMap().apply {
            _dismissedUpdateVersion.value?.let { this[KEY_DISMISSED_UPDATE_VERSION] = it }
                ?: remove(KEY_DISMISSED_UPDATE_VERSION)
            this[KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS] = lastUpdateCheckAtMs.get()
            this[KEY_THEME_MODE] = _themeMode.value.name
            this[KEY_TEXT_SIZE_PRESET] = _textSizePreset.value.name
            this[KEY_APP_LANGUAGE] = _appLanguage.value.name
            this[KEY_BANDS] = _eqSettings.value.bands.joinToString(",")
            this[KEY_PREAMP] = _eqSettings.value.preampDb
            this[KEY_BASS] = _eqSettings.value.bass
            this[KEY_MIDRANGE] = _eqSettings.value.midrange
            this[KEY_TREBLE] = _eqSettings.value.treble
            this[KEY_SPACIOUSNESS] = _eqSettings.value.spaciousness
            this[KEY_SPACIOUSNESS_MODE] = _eqSettings.value.spaciousnessMode.name
            this[KEY_REVERB_DURATION_MS] = _eqSettings.value.reverbDurationMs
            this[KEY_REVERB_PROFILE] = _eqSettings.value.reverbProfile.name
            this[KEY_HARMONIC_ENABLED] = _eqSettings.value.harmonicEnabled
            this[KEY_HARMONIC_AMOUNT] = _eqSettings.value.harmonicAmount
            this[KEY_EQ_CUSTOM_PRESETS] = EqPresetCodec.encode(_eqCustomPresets.value)
            this[KEY_PLAYBACK_VOLUME] = _playbackVolume.value
            this[KEY_AUDIOBOOK_PLAYBACK_SPEED] = _audiobookPlaybackSpeed.value
            this[KEY_CROSSFADE_ENABLED] = _crossfadeEnabled.value
            this[KEY_CROSSFADE_DURATION_MS] = _crossfadeDurationMs.value
            this[KEY_CROSSFADE_SILENCE_THRESHOLD_DB] = _crossfadeSilenceThresholdDb.value
            this[KEY_UPSCALER_ENABLED] = _upscalerSettings.value.enabled
            this[KEY_UPSCALER_MULTIPLIER] = _upscalerSettings.value.multiplier
            this[KEY_UPSCALER_HIGH_PRECISION] = _upscalerSettings.value.highPrecision
            this[KEY_UPSCALER_HEADROOM_DB] = _upscalerSettings.value.headroomDb
            this[KEY_AUDIOBOOK_REWIND_SECONDS] = _audiobookSettings.value.rewindSeconds
            this[KEY_AUDIOBOOK_FORWARD_SECONDS] = _audiobookSettings.value.forwardSeconds
            this[KEY_AUDIOBOOK_RESUME_PLAYBACK] = _audiobookSettings.value.resumePlayback
            this[KEY_AUDIOBOOK_REWIND_ON_RESUME] = _audiobookSettings.value.rewindOnResume
            this[KEY_SMART_PLAYLIST_ENABLED_TYPES] = _smartPlaylistEnabledTypes.value
                .joinToString(",") { it.name }
            this[KEY_SMART_PLAYLIST_MAX_SONGS] = _smartPlaylistMaxSongs.value
            this[KEY_KEEP_SCREEN_AWAKE] = _keepScreenAwake.value
            this[KEY_VOLUME_NORMALIZATION_ENABLED] = _volumeNormalizationEnabled.value
            this[KEY_ONLINE_LYRICS_ENABLED] = _onlineLyricsEnabled.value
            this[KEY_ONLINE_SERVICES_ENABLED] = _onlineServicesEnabled.value
            this[KEY_NETWORK_CACHE_ENABLED] = _networkPlaybackCacheEnabled.value
            this[KEY_NETWORK_CACHE_SIZE_MIB] = _networkPlaybackCacheSizeMiB.value
            _initialConfigurationPending.value?.let { this[KEY_INITIAL_CONFIGURATION_PENDING] = it }
                ?: remove(KEY_INITIAL_CONFIGURATION_PENDING)
            this[KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE] =
                _initialConfigurationOnlineChoiceMade.value
            this[KEY_NOW_PLAYING_BAR_STYLE] = _nowPlayingBarStyle.value.name
            this[KEY_ALBUM_COLLECTION_LAYOUT_MODE] = _albumCollectionLayoutMode.value
            this[KEY_SONG_COLLECTION_GRID_ENABLED] = _songCollectionGridEnabled.value
            this[KEY_ALBUM_COLLECTION_SORT_MODE] = _albumCollectionSortMode.value
            this[KEY_SONG_COLLECTION_SORT_MODE] = _songCollectionSortMode.value
            this[KEY_LIBRARY_FOLDERS] = _libraryFolders.value.joinToString(
                PreferenceCollectionCodec.RECORD_SEPARATOR,
            ) { PreferenceCollectionCodec.serializeLibraryFolder(it) }
            remove(KEY_GAPLESS_PLAYBACK_ENABLED)
        }.filterKeys { it in settingsPreferenceKeys }
    }

    private fun enqueueSettingsEdit(write: MutablePreferences.() -> Unit) {
        enqueueSettingsWrite {
            settingsDataStore.editSettings { write() }
        }
    }

    private fun enqueueSettingsWrite(write: suspend () -> Unit) {
        settingsWriteSequencer.enqueue("settings", write)
    }

    private fun migrateLegacyUpdatePreferencesIfNeeded() {
        val hasLegacyDismissed = legacyPreferences.contains(KEY_DISMISSED_UPDATE_VERSION)
        val hasLegacyCheck = legacyPreferences.contains(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS)
        if (!hasLegacyDismissed && !hasLegacyCheck) return
        enqueueSettingsWrite {
            settingsDataStore.editSettings {
                if (!preferences.contains(KEY_DISMISSED_UPDATE_VERSION)) {
                    runCatching { legacyPreferences.getString(KEY_DISMISSED_UPDATE_VERSION, null) }
                        .getOrNull()
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { putString(KEY_DISMISSED_UPDATE_VERSION, it) }
                }
                if (!preferences.contains(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS)) {
                    putLong(
                        KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS,
                        runCatching {
                            legacyPreferences.getLong(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS, 0L)
                        }.getOrDefault(0L).coerceAtLeast(0L),
                    )
                }
            }
            check(
                legacyPreferences.edit()
                    .remove(KEY_DISMISSED_UPDATE_VERSION)
                    .remove(KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS)
                    .commit(),
            ) { "Unable to retire legacy update preferences." }
        }
    }

    private fun loadAppLanguage(): AppLanguage {
        return resolveSavedAppLanguage(preferences.getString(KEY_APP_LANGUAGE, null), ::resolveDeviceLanguage)
    }

    private fun resolveDeviceLanguage(): AppLanguage =
        appLanguageForDeviceLocale(appContext.resources.configuration.locales[0])

    private fun migrateLegacyAudiobookPlaybackSpeed() {
        persistenceScope.launch {
            val speedExistsInDataStore = withContext(ioDispatcher) {
                settingsDataStore.data.first().contains(
                    androidx.datastore.preferences.core.floatPreferencesKey(KEY_AUDIOBOOK_PLAYBACK_SPEED),
                )
            }
            if (speedExistsInDataStore) return@launch
            val legacySpeed = withContext(ioDispatcher) {
                if (!legacyAudiobookPreferences.contains(AudiobookProgressStore.LEGACY_SPEED_KEY)) {
                    null
                } else {
                    try {
                        legacyAudiobookPreferences.getFloat(AudiobookProgressStore.LEGACY_SPEED_KEY, 1f)
                            .coerceIn(0.5f, 2f).let { kotlin.math.round(it * 4f) / 4f }
                    } catch (_: ClassCastException) {
                        null
                    }
                }
            } ?: return@launch
            synchronized(audiobookSpeedMigrationLock) {
                if (audiobookSpeedWasChanged) return@launch
                if (_audiobookPlaybackSpeed.value == legacySpeed) {
                    settingsPublication.mutate {
                        checkpointBootSettings(KEY_AUDIOBOOK_PLAYBACK_SPEED to legacySpeed)
                        enqueueSettingsWrite {
                            settingsDataStore.editSettings { putFloat(KEY_AUDIOBOOK_PLAYBACK_SPEED, legacySpeed) }
                        }
                    }
                } else {
                    setAudiobookPlaybackSpeed(legacySpeed)
                }
            }
        }
    }

    private fun loadCrossfadeEnabled(): Boolean {
        val enabled = if (preferences.contains(KEY_CROSSFADE_ENABLED)) {
            preferences.getBoolean(KEY_CROSSFADE_ENABLED, false)
        } else {
            preferences.getBoolean(KEY_GAPLESS_PLAYBACK_ENABLED, false)
        }
        if (preferences.contains(KEY_GAPLESS_PLAYBACK_ENABLED)) {
            enqueueSettingsEdit {
                putBoolean(KEY_CROSSFADE_ENABLED, enabled)
                remove(KEY_GAPLESS_PLAYBACK_ENABLED)
            }
        }
        return enabled
    }

    private fun loadAlbumCollectionLayoutMode(): String {
        val savedMode = preferences.getString(KEY_ALBUM_COLLECTION_LAYOUT_MODE, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (savedMode != null) {
            if (
                savedMode.equals("DenseGrid", ignoreCase = true) &&
                !preferences.getBoolean(KEY_ALBUM_COLLECTION_LAYOUT_MODE_USER_SELECTED, false)
            ) {
                enqueueSettingsEdit {
                    putString(KEY_ALBUM_COLLECTION_LAYOUT_MODE, DEFAULT_ALBUM_COLLECTION_LAYOUT_MODE)
                }
                return DEFAULT_ALBUM_COLLECTION_LAYOUT_MODE
            }
            return savedMode
        }
        return if (preferences.getBoolean(KEY_ALBUM_COLLECTION_GRID_ENABLED, true)) {
            "Grid"
        } else {
            "Compact"
        }
    }

    private fun loadLibraryFolders(): List<LibraryFolderSelection> {
        preferences.loadSavedLibraryFolders()?.let { return it }
        val normalized = preferences.loadLegacyLibraryFolders()
        persistMigratedLibraryFolders(normalized)
        return normalized
    }

    private fun persistMigratedLibraryFolders(normalized: List<LibraryFolderSelection>) {
        enqueueSettingsEdit {
            putString(
                KEY_LIBRARY_FOLDERS,
                normalized.joinToString(PreferenceCollectionCodec.RECORD_SEPARATOR) {
                    PreferenceCollectionCodec.serializeLibraryFolder(it)
                },
            )
        }
    }

}

internal fun interface SettingsCheckpoint {
    fun save(vararg changes: Pair<String, Any?>)
}

internal class SettingsPublicationGuard {
    private val lock = Any()
    private val revision = AtomicLong()

    fun revision(): Long = revision.get()

    fun <T> read(block: () -> T): T = synchronized(lock) { block() }

    fun <T> mutate(block: () -> T): T = synchronized(lock) {
        revision.incrementAndGet()
        try {
            block()
        } finally {
            revision.incrementAndGet()
        }
    }

    fun publish(observedRevision: Long, block: () -> Unit): Boolean = synchronized(lock) {
        if (observedRevision and 1L != 0L || revision.get() != observedRevision) {
            false
        } else {
            block()
            true
        }
    }
}

internal class AudiobookPreferenceUpdates(
    private val _audiobookSettings: MutableStateFlow<AudiobookSettings>,
    private val enqueueSettingsEdit: (MutablePreferences.() -> Unit) -> Unit,
    private val checkpoint: SettingsCheckpoint,
    private val publication: SettingsPublicationGuard,
) {
    fun publish(settings: AudiobookSettings, observedRevision: Long) {
        publication.publish(observedRevision) { _audiobookSettings.value = settings }
    }

    fun setAudiobookRewindSeconds(value: Int) = publication.mutate {
        updateAudiobookSettings(_audiobookSettings.value.copy(rewindSeconds = value.sanitizeAudiobookSeekSeconds()))
    }

    fun setAudiobookForwardSeconds(value: Int) = publication.mutate {
        updateAudiobookSettings(_audiobookSettings.value.copy(forwardSeconds = value.sanitizeAudiobookSeekSeconds()))
    }

    fun setAudiobookResumePlayback(enabled: Boolean) = publication.mutate {
        updateAudiobookSettings(_audiobookSettings.value.copy(resumePlayback = enabled))
    }

    fun setAudiobookRewindOnResume(enabled: Boolean) = publication.mutate {
        updateAudiobookSettings(_audiobookSettings.value.copy(rewindOnResume = enabled))
    }

    private fun updateAudiobookSettings(settings: AudiobookSettings) {
        val normalized = settings.copy(
            rewindSeconds = settings.rewindSeconds.sanitizeAudiobookSeekSeconds(),
            forwardSeconds = settings.forwardSeconds.sanitizeAudiobookSeekSeconds(),
        )
        if (_audiobookSettings.value == normalized) return
        _audiobookSettings.value = normalized
        checkpoint.save(
            KEY_AUDIOBOOK_REWIND_SECONDS to normalized.rewindSeconds,
            KEY_AUDIOBOOK_FORWARD_SECONDS to normalized.forwardSeconds,
            KEY_AUDIOBOOK_RESUME_PLAYBACK to normalized.resumePlayback,
            KEY_AUDIOBOOK_REWIND_ON_RESUME to normalized.rewindOnResume,
        )
        enqueueSettingsEdit {
            putInt(KEY_AUDIOBOOK_REWIND_SECONDS, normalized.rewindSeconds)
            putInt(KEY_AUDIOBOOK_FORWARD_SECONDS, normalized.forwardSeconds)
            putBoolean(KEY_AUDIOBOOK_RESUME_PLAYBACK, normalized.resumePlayback)
            putBoolean(KEY_AUDIOBOOK_REWIND_ON_RESUME, normalized.rewindOnResume)
        }
    }

}

private class SmartPlaylistPreferenceUpdates(
    private val _smartPlaylistEnabledTypes: MutableStateFlow<Set<BuiltInSmartPlaylistType>>,
    private val _smartPlaylistMaxSongs: MutableStateFlow<Int>,
    private val enqueueSettingsEdit: (MutablePreferences.() -> Unit) -> Unit,
    private val checkpoint: SettingsCheckpoint,
) {
    fun setSmartPlaylistEnabled(type: BuiltInSmartPlaylistType, enabled: Boolean) {
        val next = _smartPlaylistEnabledTypes.value.toMutableSet().apply {
            if (enabled) add(type) else remove(type)
        }.toSet()
        if (_smartPlaylistEnabledTypes.value == next) return
        _smartPlaylistEnabledTypes.value = next
        checkpoint.save(
            KEY_SMART_PLAYLIST_ENABLED_TYPES to next.joinToString(",") { it.name },
        )
        enqueueSettingsEdit {
            putString(KEY_SMART_PLAYLIST_ENABLED_TYPES, next.joinToString(",") { it.name })
        }
    }

    fun setSmartPlaylistMaxSongs(value: Int) {
        val next = SmartPlaylistSettingsPolicy.sanitizeSongLimit(value)
        if (_smartPlaylistMaxSongs.value == next) return
        _smartPlaylistMaxSongs.value = next
        checkpoint.save(KEY_SMART_PLAYLIST_MAX_SONGS to next)
        enqueueSettingsEdit { putInt(KEY_SMART_PLAYLIST_MAX_SONGS, next) }
    }

}

private class InitialConfigurationUpdates(
    private val _initialConfigurationPending: MutableStateFlow<Boolean?>,
    private val _initialConfigurationOnlineChoiceMade: MutableStateFlow<Boolean>,
    private val _onlineServicesEnabled: MutableStateFlow<Boolean>,
    private val enqueueSettingsEdit: (MutablePreferences.() -> Unit) -> Unit,
    private val checkpoint: SettingsCheckpoint,
) {
    fun beginInitialConfiguration() {
        if (_initialConfigurationPending.value == true) return
        _initialConfigurationPending.value = true
        _initialConfigurationOnlineChoiceMade.value = false
        checkpoint.save(
            KEY_INITIAL_CONFIGURATION_PENDING to true,
            KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE to false,
        )
        enqueueSettingsEdit {
            putBoolean(KEY_INITIAL_CONFIGURATION_PENDING, true)
            putBoolean(KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE, false)
        }
    }

    fun chooseOnlineServices(enabled: Boolean) {
        _onlineServicesEnabled.value = enabled
        _initialConfigurationOnlineChoiceMade.value = true
        checkpoint.save(
            KEY_ONLINE_SERVICES_ENABLED to enabled,
            KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE to true,
        )
        enqueueSettingsEdit {
            putBoolean(KEY_ONLINE_SERVICES_ENABLED, enabled)
            putBoolean(KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE, true)
        }
    }

    fun finishInitialConfiguration() {
        if (_initialConfigurationPending.value == false) return
        _initialConfigurationPending.value = false
        checkpoint.save(KEY_INITIAL_CONFIGURATION_PENDING to false)
        enqueueSettingsEdit { putBoolean(KEY_INITIAL_CONFIGURATION_PENDING, false) }
    }

}

private class CrossfadePreferenceUpdates(
    private val _crossfadeEnabled: MutableStateFlow<Boolean>,
    private val _crossfadeDurationMs: MutableStateFlow<Long>,
    private val _crossfadeSilenceThresholdDb: MutableStateFlow<Float>,
    private val settingsDataStore: DataStore<Preferences>,
    private val settingsWriteSequencer: SettingsWriteSequencer,
    private val enqueueSettingsEdit: (MutablePreferences.() -> Unit) -> Unit,
    private val checkpoint: SettingsCheckpoint,
    private val publication: SettingsPublicationGuard,
) {
    private var pendingCrossfadeDurationMs: Long? = null
    private var pendingCrossfadeSilenceThresholdDb: Float? = null
    val hasPendingChanges: Boolean
        get() = publication.read { pendingCrossfadeDurationMs != null || pendingCrossfadeSilenceThresholdDb != null }

    fun setCrossfadeEnabled(enabled: Boolean) {
        if (_crossfadeEnabled.value == enabled) return
        _crossfadeEnabled.value = enabled
        checkpoint.save(KEY_CROSSFADE_ENABLED to enabled)
        enqueueSettingsEdit {
            putBoolean(KEY_CROSSFADE_ENABLED, enabled)
            remove(KEY_GAPLESS_PLAYBACK_ENABLED)
        }
    }

    fun setCrossfadeDurationMs(value: Long) {
        val durationMs = CrossfadeDurationPolicy.sanitizeSettingsDuration(value)
        if (_crossfadeDurationMs.value == durationMs && pendingCrossfadeDurationMs == null) return
        _crossfadeDurationMs.value = durationMs
        pendingCrossfadeDurationMs = durationMs
        checkpoint.save(KEY_CROSSFADE_DURATION_MS to durationMs)
        scheduleCrossfadePersistence()
    }

    fun setCrossfadeSilenceThresholdDb(value: Float) {
        val thresholdDb = CrossfadeSilencePolicy.sanitizeLevelDb(value)
        if (_crossfadeSilenceThresholdDb.value == thresholdDb && pendingCrossfadeSilenceThresholdDb == null) return
        _crossfadeSilenceThresholdDb.value = thresholdDb
        pendingCrossfadeSilenceThresholdDb = thresholdDb
        checkpoint.save(KEY_CROSSFADE_SILENCE_THRESHOLD_DB to thresholdDb)
        scheduleCrossfadePersistence()
    }

    private fun scheduleCrossfadePersistence() {
        settingsWriteSequencer.replaceLatest(
            key = "crossfade",
            debounceMs = CROSSFADE_SETTINGS_PERSIST_DEBOUNCE_MS,
        ) {
            flushCrossfadePersistence()
        }
    }

    private suspend fun flushCrossfadePersistence() {
        val (durationMs, thresholdDb) = publication.mutate {
            val values = pendingCrossfadeDurationMs to pendingCrossfadeSilenceThresholdDb
            pendingCrossfadeDurationMs = null
            pendingCrossfadeSilenceThresholdDb = null
            values
        }
        if (durationMs == null && thresholdDb == null) return
        settingsDataStore.editSettings {
            durationMs?.let { putLong(KEY_CROSSFADE_DURATION_MS, it) }
            thresholdDb?.let { putFloat(KEY_CROSSFADE_SILENCE_THRESHOLD_DB, it) }
        }
    }

}

private class LibraryPreferenceUpdates(
    private val _albumCollectionLayoutMode: MutableStateFlow<String>,
    private val _songCollectionGridEnabled: MutableStateFlow<Boolean>,
    private val _albumCollectionSortMode: MutableStateFlow<String>,
    private val _songCollectionSortMode: MutableStateFlow<String>,
    private val _libraryFolders: MutableStateFlow<List<LibraryFolderSelection>>,
    private val enqueueSettingsEdit: (MutablePreferences.() -> Unit) -> Unit,
    private val checkpoint: SettingsCheckpoint,
) {
    fun setAlbumCollectionLayoutMode(mode: String) {
        val normalizedMode = mode.trim().ifBlank { DEFAULT_ALBUM_COLLECTION_LAYOUT_MODE }
        if (_albumCollectionLayoutMode.value == normalizedMode) return
        enqueueSettingsEdit {
            putString(KEY_ALBUM_COLLECTION_LAYOUT_MODE, normalizedMode)
            putBoolean(KEY_ALBUM_COLLECTION_LAYOUT_MODE_USER_SELECTED, true)
        }
        _albumCollectionLayoutMode.value = normalizedMode
        checkpoint.save(
            KEY_ALBUM_COLLECTION_LAYOUT_MODE to normalizedMode,
            KEY_ALBUM_COLLECTION_LAYOUT_MODE_USER_SELECTED to true,
        )
    }

    fun setSongCollectionGridEnabled(enabled: Boolean) {
        if (_songCollectionGridEnabled.value == enabled) return
        _songCollectionGridEnabled.value = enabled
        checkpoint.save(KEY_SONG_COLLECTION_GRID_ENABLED to enabled)
        enqueueSettingsEdit { putBoolean(KEY_SONG_COLLECTION_GRID_ENABLED, enabled) }
    }

    fun setAlbumCollectionSortMode(sortMode: String) {
        val normalizedSortMode = sortMode.trim().ifBlank { DEFAULT_ALBUM_COLLECTION_SORT_MODE }
        if (_albumCollectionSortMode.value == normalizedSortMode) return
        enqueueSettingsEdit {
            putString(KEY_ALBUM_COLLECTION_SORT_MODE, normalizedSortMode)
        }
        _albumCollectionSortMode.value = normalizedSortMode
        checkpoint.save(KEY_ALBUM_COLLECTION_SORT_MODE to normalizedSortMode)
    }

    fun setSongCollectionSortMode(sortMode: String) {
        val normalizedSortMode = sortMode.trim().ifBlank { DEFAULT_SONG_COLLECTION_SORT_MODE }
        if (_songCollectionSortMode.value == normalizedSortMode) return
        enqueueSettingsEdit {
            putString(KEY_SONG_COLLECTION_SORT_MODE, normalizedSortMode)
        }
        _songCollectionSortMode.value = normalizedSortMode
        checkpoint.save(KEY_SONG_COLLECTION_SORT_MODE to normalizedSortMode)
    }

    fun addLibraryFolder(selection: LibraryFolderSelection) {
        setLibraryFolders(_libraryFolders.value + selection)
    }

    fun removeLibraryFolder(selection: LibraryFolderSelection) {
        val targetUri = selection.uri?.toString()
        val targetPath = LibraryFolderSelectionResolver.normalizedPathKey(selection.path)
        setLibraryFolders(
            _libraryFolders.value.filterNot { current ->
                current.uri?.toString() == targetUri &&
                    LibraryFolderSelectionResolver.normalizedPathKey(current.path) == targetPath
            },
        )
    }

    fun setLibraryFolders(selections: List<LibraryFolderSelection>) {
        val normalized = LibraryFolderSelectionResolver.normalize(selections)
        if (_libraryFolders.value == normalized) return
        enqueueSettingsEdit {
            putString(
                KEY_LIBRARY_FOLDERS,
                normalized.joinToString(PreferenceCollectionCodec.RECORD_SEPARATOR) {
                    PreferenceCollectionCodec.serializeLibraryFolder(it)
                },
            )
        }
        _libraryFolders.value = normalized
        checkpoint.save(KEY_LIBRARY_FOLDERS to normalized.joinToString(
            PreferenceCollectionCodec.RECORD_SEPARATOR,
        ) { PreferenceCollectionCodec.serializeLibraryFolder(it) })
    }

    fun restoreDefaultLibraryFolderIfEmpty() {
        if (_libraryFolders.value.isNotEmpty()) return
        setLibraryFolders(listOf(LibraryFolderSelectionResolver.defaultMusicFolder()))
    }

}

private class SettingsPersistenceLifecycle(
    ownerScope: CoroutineScope?,
    ioDispatcher: CoroutineDispatcher,
    diagnostics: BackendDiagnosticsRuntime?,
) {
    val scope = CoroutineScope(
        (ownerScope?.coroutineContext ?: EmptyCoroutineContext) +
            SupervisorJob(ownerScope?.coroutineContext?.get(Job)) +
            ioDispatcher + CoroutineName("settings-persistence-owner"),
    )
    val sequencer = SettingsWriteSequencer(
        ownerScope = scope,
        dispatcher = ioDispatcher,
        persist = ::persistSettings,
        onWriteFailure = { key, failure ->
            (diagnostics ?: BackendDiagnostics).recordWorkerFailure("settings-persistence:$key", failure)
        },
    )
    private val released = AtomicBoolean(false)
    private val releaseLock = Any()
    private var releaseDrain: Deferred<SettingsDrainResult>? = null

    fun observeSettings(
        dataStore: DataStore<Preferences>,
        publication: SettingsPublicationGuard,
        apply: (Preferences, Long, Boolean) -> Boolean,
    ) {
        scope.launch {
            dataStore.data.collect {
                var retry = false
                while (true) {
                    sequencer.awaitIdle()
                    val revision = publication.revision()
                    if (sequencer.hasPendingWork()) continue
                    // A delivered emission can have waited while a newer local edit was persisted.
                    val latest = dataStore.data.first()
                    if (sequencer.hasPendingWork()) continue
                    if (apply(latest, revision, retry)) break
                    retry = true
                }
            }
        }
    }

    fun release(): Deferred<SettingsDrainResult> {
        synchronized(releaseLock) {
            releaseDrain?.let { return it }
            check(released.compareAndSet(false, true)) { "Settings store release state is inconsistent." }
            val drain = sequencer.close()
            releaseDrain = drain
            scope.launch {
                when (val result = drain.await()) {
                    SettingsDrainResult.Drained -> Unit
                    is SettingsDrainResult.Failed,
                    is SettingsDrainResult.TimedOut,
                    -> Log.w(TAG, "Settings persistence did not fully drain: $result")
                }
                scope.cancel()
            }
            return drain
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun persistSettings(kind: String, write: suspend () -> Unit) {
        try {
            write()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            Log.w(TAG, safePrivacyFailureMessage("Unable to persist $kind settings.", failure))
            throw failure
        } catch (failure: IllegalStateException) {
            Log.w(TAG, safePrivacyFailureMessage("Unable to persist $kind settings.", failure))
            throw failure
        } catch (failure: RuntimeException) {
            throw failure
        }
    }

}

private class EqualizerSettingsPersistence(
    private val _eqSettings: MutableStateFlow<EqSettings>,
    private val _eqCustomPresets: MutableStateFlow<List<EqCustomPreset>>,
    private val settingsDataStore: DataStore<Preferences>,
    private val settingsWriteSequencer: SettingsWriteSequencer,
    private val checkpoint: (Array<out Pair<String, Any?>>) -> Unit,
) {
    fun updateBand(index: Int, value: Float) {
        if (index !in 0 until BAND_COUNT) return

        val updatedBands = _eqSettings.value.bands.toMutableList().apply {
            set(index, EqValuePolicy.clampBandNormalized(value))
        }
        persistEqSettings(_eqSettings.value.copy(bands = updatedBands))
    }

    fun updateBass(value: Float) {
        persistEqSettings(_eqSettings.value.copy(bass = EqValuePolicy.clampPositiveMacro(value)))
    }

    fun updateMidrange(value: Float) {
        persistEqSettings(_eqSettings.value.copy(midrange = EqValuePolicy.clampMacro(value)))
    }

    fun updateTreble(value: Float) {
        persistEqSettings(_eqSettings.value.copy(treble = EqValuePolicy.clampMacro(value)))
    }

    fun updateSpaciousness(value: Float) {
        persistEqSettings(_eqSettings.value.copy(spaciousness = EqValuePolicy.clampPositiveMacro(value)))
    }

    fun updateSpaciousnessMode(mode: SpaciousnessMode) {
        val current = _eqSettings.value
        val normalizedMode = if (mode == SpaciousnessMode.Off) {
            SpaciousnessMode.Off
        } else {
            mode
        }
        val nextSettings = when {
            normalizedMode == SpaciousnessMode.Off -> {
                current.copy(
                    spaciousnessMode = SpaciousnessMode.Off,
                    spaciousness = 0f,
                )
            }
            current.spaciousnessMode == normalizedMode && current.spaciousness > 0.001f -> {
                current.copy(
                    spaciousnessMode = SpaciousnessMode.Off,
                    spaciousness = 0f,
                )
            }
            else -> {
                current.copy(
                    spaciousnessMode = normalizedMode,
                    spaciousness = 0.5f,
                )
            }
        }
        persistEqSettings(nextSettings)
    }

    fun updateReverbDurationMs(valueMs: Int) {
        persistEqSettings(
            _eqSettings.value.copy(
                reverbDurationMs = normalizeReverbDurationMs(valueMs),
            ),
        )
    }

    fun updateReverbProfile(profile: ReverbProfile) {
        persistEqSettings(_eqSettings.value.copy(reverbProfile = profile))
    }

    fun setEqSettings(settings: EqSettings) {
        persistEqSettings(EqValuePolicy.sanitize(settings))
    }

    fun saveEqCustomPreset(name: String, settings: EqSettings) {
        val normalizedName = normalizeEqPresetName(name).take(EqCustomPreset.MAX_NAME_LENGTH)
        if (normalizedName.isBlank()) return
        val preset = EqCustomPreset(
            id = stableEqPresetId(normalizedName),
            name = normalizedName,
            settings = EqValuePolicy.sanitize(settings),
        )
        val next = _eqCustomPresets.value
            .filterNot { it.name.equals(normalizedName, ignoreCase = true) }
            .plus(preset)
            .takeLast(EqCustomPreset.MAX_COUNT)
        persistEqCustomPresets(next)
    }

    fun deleteEqCustomPreset(name: String) {
        val normalizedName = normalizeEqPresetName(name)
        val next = _eqCustomPresets.value.filterNot { it.name.equals(normalizedName, ignoreCase = true) }
        if (next.size == _eqCustomPresets.value.size) return
        persistEqCustomPresets(next)
    }

    fun resetEqSettings() {
        persistEqSettings(EqSettings())
    }

    fun persistEqSettings(
        settings: EqSettings,
    ) {
        val normalizedSettings = EqValuePolicy.sanitize(settings)
        if (_eqSettings.value == normalizedSettings) return
        _eqSettings.value = normalizedSettings
        checkpoint(arrayOf(
            KEY_BANDS to normalizedSettings.bands.joinToString(","),
            KEY_PREAMP to normalizedSettings.preampDb,
            KEY_BASS to normalizedSettings.bass,
            KEY_MIDRANGE to normalizedSettings.midrange,
            KEY_TREBLE to normalizedSettings.treble,
            KEY_SPACIOUSNESS to normalizedSettings.spaciousness,
            KEY_SPACIOUSNESS_MODE to normalizedSettings.spaciousnessMode.name,
            KEY_REVERB_DURATION_MS to normalizedSettings.reverbDurationMs,
            KEY_REVERB_PROFILE to normalizedSettings.reverbProfile.name,
            KEY_HARMONIC_ENABLED to normalizedSettings.harmonicEnabled,
            KEY_HARMONIC_AMOUNT to normalizedSettings.harmonicAmount,
        ))
        check(
            settingsWriteSequencer.replaceLatest("equalizer", write = { writeEqSettings(normalizedSettings) }) ==
                SettingsWriteAdmission.Accepted,
        ) { "EQ settings persistence is closed." }
    }

    private suspend fun writeEqSettings(settings: EqSettings) {
        settingsDataStore.editSettings {
            putString(KEY_BANDS, settings.bands.joinToString(","))
            putFloat(KEY_PREAMP, settings.preampDb)
            putFloat(KEY_BASS, settings.bass)
            putFloat(KEY_MIDRANGE, settings.midrange)
            putFloat(KEY_TREBLE, settings.treble)
            putFloat(KEY_SPACIOUSNESS, settings.spaciousness)
            putString(KEY_SPACIOUSNESS_MODE, settings.spaciousnessMode.name)
            putInt(KEY_REVERB_DURATION_MS, settings.reverbDurationMs)
            putString(KEY_REVERB_PROFILE, settings.reverbProfile.name)
            putBoolean(KEY_HARMONIC_ENABLED, settings.harmonicEnabled)
            putFloat(KEY_HARMONIC_AMOUNT, settings.harmonicAmount)
        }
    }

    fun persistEqCustomPresets(presets: List<EqCustomPreset>) {
        val normalized = presets
            .mapNotNull { preset ->
                val name = normalizeEqPresetName(preset.name).take(EqCustomPreset.MAX_NAME_LENGTH)
                name.takeIf { it.isNotBlank() }?.let {
                    EqCustomPreset(
                        id = preset.id.ifBlank { stableEqPresetId(it) },
                        name = it,
                        settings = EqValuePolicy.sanitize(preset.settings),
                    )
                }
            }
            .takeLast(EqCustomPreset.MAX_COUNT)
        val serialized = EqPresetCodec.encode(normalized)
        _eqCustomPresets.value = normalized
        checkpoint(arrayOf(KEY_EQ_CUSTOM_PRESETS to serialized))
        settingsWriteSequencer.replaceLatest("equalizer-presets") {
            settingsDataStore.editSettings {
                putString(KEY_EQ_CUSTOM_PRESETS, serialized)
            }
        }
    }

}

private fun SettingsSnapshot.loadSavedLibraryFolders(): List<LibraryFolderSelection>? {
    val stored = getString(KEY_LIBRARY_FOLDERS, null) ?: return null
    return stored.takeIf { it.isNotBlank() }
        ?.split(PreferenceCollectionCodec.RECORD_SEPARATOR)
        ?.mapNotNull(PreferenceCollectionCodec::deserializeLibraryFolder)
        ?.let(LibraryFolderSelectionResolver::normalize)
        .orEmpty()
}

private fun SettingsSnapshot.loadLegacyLibraryFolders(): List<LibraryFolderSelection> {
    val migratedPath = getString(KEY_LIBRARY_FOLDER_PATH, null)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
    val migratedUri = getString(KEY_LIBRARY_FOLDER_URI, null)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let(Uri::parse)
    val migrated = if (migratedPath != null || migratedUri != null) {
        LibraryFolderSelection(
            uri = migratedUri,
            path = migratedPath ?: migratedUri.toString(),
            displayName = migratedPath?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Library folder",
            isDefaultMusicFolder = false,
        )
    } else {
        LibraryFolderSelectionResolver.defaultMusicFolder()
    }
    return LibraryFolderSelectionResolver.normalize(listOf(migrated))
}

private fun SettingsSnapshot.loadThemeMode(): ThemeMode {
    return this.getString(KEY_THEME_MODE, ThemeMode.System.name)
        ?.let { saved -> ThemeMode.entries.firstOrNull { it.name == saved } }
        ?: ThemeMode.System
}

private fun SettingsSnapshot.loadEqSettings(): EqSettings {
    val parsedBands = this.getString(KEY_BANDS, null)
        ?.split(",")
        ?.mapNotNull { it.toFloatOrNull() }
        .orEmpty()
    val bands = List(BAND_COUNT) { index -> parsedBands.getOrNull(index) ?: 0f }
    return EqValuePolicy.sanitize(EqSettings(
        bands = bands,
        preampDb = this.getFloat(KEY_PREAMP, 0f),
        bass = this.getFloat(KEY_BASS, 0f),
        midrange = this.getFloat(KEY_MIDRANGE, 0f),
        treble = this.getFloat(KEY_TREBLE, 0f),
        spaciousness = this.getFloat(KEY_SPACIOUSNESS, 0f),
        spaciousnessMode = this.getString(KEY_SPACIOUSNESS_MODE, SpaciousnessMode.StereoWidth.name)
            ?.let { saved -> SpaciousnessMode.entries.firstOrNull { it.name == saved } }
            ?: SpaciousnessMode.StereoWidth,
        reverbDurationMs = normalizeReverbDurationMs(this.getInt(KEY_REVERB_DURATION_MS, 0)),
        reverbProfile = this.getString(KEY_REVERB_PROFILE, ReverbProfile.Dry.name)
            ?.let { saved -> ReverbProfile.entries.firstOrNull { it.name == saved } }
            ?: ReverbProfile.Dry,
        harmonicEnabled = this.getBoolean(KEY_HARMONIC_ENABLED, false),
        harmonicAmount = this.getFloat(KEY_HARMONIC_AMOUNT, 0.5f),
    ))
}

private fun SettingsSnapshot.loadEqCustomPresets(): List<EqCustomPreset> =
    EqPresetCodec.decode(this.getString(KEY_EQ_CUSTOM_PRESETS, null), BAND_COUNT)

private fun SettingsSnapshot.loadTextSizePreset(): TextSizePreset {
    return this.getString(KEY_TEXT_SIZE_PRESET, TextSizePreset.Default.name)
        ?.let { saved -> TextSizePreset.entries.firstOrNull { it.name == saved } }
        ?: TextSizePreset.Default
}

private fun SettingsSnapshot.loadPlaybackVolume(): Float {
    return this.getFloat(KEY_PLAYBACK_VOLUME, 1f).coerceIn(0f, 1f)
}

private fun SettingsSnapshot.loadAudiobookPlaybackSpeed(): Float {
    val value = this.getFloat(KEY_AUDIOBOOK_PLAYBACK_SPEED, 1f)
    return value.takeIf(Float::isFinite)?.let { kotlin.math.round(it.coerceIn(0.5f, 2f) * 4f) / 4f } ?: 1f
}

private fun SettingsSnapshot.loadCrossfadeDurationMs(): Long {
    return CrossfadeDurationPolicy.sanitizeSettingsDuration(
        this.getLong(
            KEY_CROSSFADE_DURATION_MS,
            CrossfadeDurationPolicy.DEFAULT_DURATION_MS,
        ),
    )
}

private fun SettingsSnapshot.loadCrossfadeSilenceThresholdDb(): Float {
    return CrossfadeSilencePolicy.sanitizeLevelDb(
        this.getFloat(
            KEY_CROSSFADE_SILENCE_THRESHOLD_DB,
            CrossfadeSilencePolicy.BASE_LEVEL_DB,
        ),
    )
}

private fun SettingsSnapshot.loadUpscalerSettings() = UpscalerSettings(
    enabled = this.getBoolean(KEY_UPSCALER_ENABLED, false),
    multiplier = this.getInt(KEY_UPSCALER_MULTIPLIER, 2),
    highPrecision = this.getBoolean(KEY_UPSCALER_HIGH_PRECISION, false),
    headroomDb = this.getInt(KEY_UPSCALER_HEADROOM_DB, 3),
).sanitized()

private fun SettingsSnapshot.loadAudiobookSettings(): AudiobookSettings {
    return AudiobookSettings(
        rewindSeconds = this.getInt(KEY_AUDIOBOOK_REWIND_SECONDS, 15).sanitizeAudiobookSeekSeconds(),
        forwardSeconds = this.getInt(KEY_AUDIOBOOK_FORWARD_SECONDS, 15).sanitizeAudiobookSeekSeconds(),
        resumePlayback = this.getBoolean(KEY_AUDIOBOOK_RESUME_PLAYBACK, true),
        rewindOnResume = this.getBoolean(KEY_AUDIOBOOK_REWIND_ON_RESUME, false),
    )
}

private fun SettingsSnapshot.loadSmartPlaylistEnabledTypes(): Set<BuiltInSmartPlaylistType> {
    return this.getString(KEY_SMART_PLAYLIST_ENABLED_TYPES, null)
        ?.split(",")
        ?.mapNotNull { saved -> BuiltInSmartPlaylistType.entries.firstOrNull { it.name == saved } }
        ?.toSet()
        ?: BuiltInSmartPlaylistType.entries.toSet()
}

private fun SettingsSnapshot.loadSmartPlaylistMaxSongs(): Int {
    return SmartPlaylistSettingsPolicy.sanitizeSongLimit(
        this.getInt(KEY_SMART_PLAYLIST_MAX_SONGS, SmartPlaylistSettingsPolicy.MIN_SONG_LIMIT),
    )
}

private fun SettingsSnapshot.loadVolumeNormalizationEnabled(): Boolean {
    return this.getBoolean(KEY_VOLUME_NORMALIZATION_ENABLED, false)
}

private fun SettingsSnapshot.loadNowPlayingBarStyle(): NowPlayingBarStyle {
    return this.getString(KEY_NOW_PLAYING_BAR_STYLE, NowPlayingBarStyle.Floating.name)
        ?.let { saved -> NowPlayingBarStyle.entries.firstOrNull { it.name == saved } }
        ?: NowPlayingBarStyle.Floating
}

private fun SettingsSnapshot.loadSongCollectionGridEnabled(): Boolean {
    return this.getBoolean(KEY_SONG_COLLECTION_GRID_ENABLED, false)
}

private fun SettingsSnapshot.loadAlbumCollectionSortMode(): String {
    return this.getString(
        KEY_ALBUM_COLLECTION_SORT_MODE,
        DEFAULT_ALBUM_COLLECTION_SORT_MODE,
    )?.trim().takeUnless { it.isNullOrBlank() } ?: DEFAULT_ALBUM_COLLECTION_SORT_MODE
}

private fun SettingsSnapshot.loadSongCollectionSortMode(): String {
    return this.getString(
        KEY_SONG_COLLECTION_SORT_MODE,
        DEFAULT_SONG_COLLECTION_SORT_MODE,
    )?.trim().takeUnless { it.isNullOrBlank() } ?: DEFAULT_SONG_COLLECTION_SORT_MODE
}

private const val BAND_COUNT = 18
private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_TEXT_SIZE_PRESET = "text_size_preset"
internal const val KEY_APP_LANGUAGE = "app_language"
private const val KEY_PLAYBACK_VOLUME = "playback_volume"
private const val KEY_AUDIOBOOK_PLAYBACK_SPEED = "audiobook_playback_speed"
private const val KEY_UPSCALER_ENABLED = "upscaler_enabled"
private const val KEY_UPSCALER_MULTIPLIER = "upscaler_multiplier"
private const val KEY_UPSCALER_HIGH_PRECISION = "upscaler_high_precision"
private const val KEY_UPSCALER_HEADROOM_DB = "upscaler_headroom_db"
private const val KEY_CROSSFADE_ENABLED = "crossfade_enabled"
private const val KEY_CROSSFADE_DURATION_MS = "crossfade_duration_ms"
private const val KEY_CROSSFADE_SILENCE_THRESHOLD_DB = "crossfade_silence_threshold_db"
private const val KEY_AUDIOBOOK_REWIND_SECONDS = "audiobook_rewind_seconds"
private const val KEY_AUDIOBOOK_FORWARD_SECONDS = "audiobook_forward_seconds"
private const val KEY_AUDIOBOOK_RESUME_PLAYBACK = "audiobook_resume_playback"
private const val KEY_AUDIOBOOK_REWIND_ON_RESUME = "audiobook_rewind_on_resume"
private const val KEY_SMART_PLAYLIST_ENABLED_TYPES = "smart_playlist_enabled_types"
private const val KEY_SMART_PLAYLIST_MAX_SONGS = "smart_playlist_max_songs"
private const val CROSSFADE_SETTINGS_PERSIST_DEBOUNCE_MS = 250L
private const val KEY_GAPLESS_PLAYBACK_ENABLED = "gapless_playback_enabled"
private const val KEY_KEEP_SCREEN_AWAKE = "keep_screen_awake"
private const val KEY_VOLUME_NORMALIZATION_ENABLED = "volume_normalization_enabled"
private const val KEY_ONLINE_LYRICS_ENABLED = "online_lyrics_enabled"
private const val KEY_ONLINE_SERVICES_ENABLED = "online_services_enabled"
private const val KEY_NETWORK_CACHE_ENABLED = "network_playback_cache_enabled"
private const val KEY_NETWORK_CACHE_SIZE_MIB = "network_playback_cache_size_mib"
private const val KEY_INITIAL_CONFIGURATION_PENDING = "initial_configuration_pending"
private const val KEY_INITIAL_CONFIGURATION_ONLINE_CHOICE_MADE = "initial_configuration_online_choice_made"
private const val KEY_NOW_PLAYING_BAR_STYLE = "now_playing_bar_style"
private const val KEY_ALBUM_COLLECTION_GRID_ENABLED = "album_collection_grid_enabled"
private const val KEY_ALBUM_COLLECTION_LAYOUT_MODE = "album_collection_layout_mode"
private const val KEY_ALBUM_COLLECTION_LAYOUT_MODE_USER_SELECTED = "album_collection_layout_mode_user_selected"
private const val KEY_SONG_COLLECTION_GRID_ENABLED = "song_collection_grid_enabled"
private const val KEY_ALBUM_COLLECTION_SORT_MODE = "album_collection_sort_mode"
private const val KEY_SONG_COLLECTION_SORT_MODE = "song_collection_sort_mode"
private const val KEY_LIBRARY_FOLDER_URI = "library_folder_uri"
private const val KEY_LIBRARY_FOLDER_PATH = "library_folder_path"
private const val KEY_LIBRARY_FOLDERS = "library_folders"
private const val KEY_BANDS = "eq_bands"
private const val KEY_PREAMP = "eq_preamp_db"
private const val KEY_BASS = "eq_bass"
private const val KEY_MIDRANGE = "eq_midrange"
private const val KEY_TREBLE = "eq_treble"
private const val KEY_SPACIOUSNESS = "eq_spaciousness"
private const val KEY_SPACIOUSNESS_MODE = "eq_spaciousness_mode"
private const val KEY_REVERB_DURATION_MS = "eq_reverb_duration_ms"
private const val KEY_REVERB_PROFILE = "eq_reverb_profile"
private const val KEY_HARMONIC_ENABLED = "eq_harmonic_enabled"
private const val KEY_HARMONIC_AMOUNT = "eq_harmonic_amount"
private const val KEY_EQ_CUSTOM_PRESETS = "eq_custom_presets"
private const val KEY_DISMISSED_UPDATE_VERSION = "dismissed_update_version"
private const val KEY_LAST_AUTOMATIC_UPDATE_CHECK_AT_MS = "last_automatic_update_check_at_ms"
private const val DEFAULT_ALBUM_COLLECTION_LAYOUT_MODE = "Grid"
private const val DEFAULT_ALBUM_COLLECTION_SORT_MODE = "Artist"
private const val DEFAULT_SONG_COLLECTION_SORT_MODE = "Title"
private const val TAG = "PreferenceStore"

private fun Int.sanitizeAudiobookSeekSeconds(): Int = coerceIn(5, 30)

internal fun incrementPlayCount(current: Int?, increment: Int = 1): Int {
    val safeIncrement = increment.coerceAtLeast(0)
    return current?.coerceAtLeast(0)?.let { value ->
        (value.toLong() + safeIncrement).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    } ?: safeIncrement
}

internal fun normalizeFavoriteSongIds(songIds: Iterable<Long>): List<Long> {
    return songIds.asSequence().filter { it != 0L }.distinct().toList()
}
