package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.data.playback.EqualizerDspModel
import elovaire.music.droidbeauty.app.data.playback.normalizeReverbDurationMs
import elovaire.music.droidbeauty.app.data.settings.EqualizerSettingsStore
import elovaire.music.droidbeauty.app.domain.model.EqCustomPreset
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import elovaire.music.droidbeauty.app.domain.model.normalizeEqPresetName
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlin.math.roundToInt

@Immutable
internal data class EqBandUiState(
    val id: String,
    val frequencyHz: Int,
    val label: String,
    val gainDb: Float,
)

@Immutable
internal data class EqualizerUiState(
    val enabled: Boolean = false,
    val bands: List<EqBandUiState> = defaultEqBandUiStates(),
    val preampDb: Float = 0f,
    val bassBoost: Float = 0f,
    val midrange: Float = 0f,
    val treble: Float = 0f,
    val reverbDurationMs: Int = 0,
    val reverbProfile: ReverbProfile = ReverbProfile.Dry,
    val spaciousness: Float = 0f,
    val spaciousnessMode: SpaciousnessMode = SpaciousnessMode.Off,
    val harmonicEnabled: Boolean = false,
    val harmonicAmount: Float = 0.5f,
    val presetName: String? = null,
    val isDirty: Boolean = false,
    val isBitPerfectBlocked: Boolean = false,
) {
    fun toEqSettings(): EqSettings = EqValuePolicy.sanitize(
        EqSettings(
            bands = bands.map { EqValuePolicy.dbToNormalized(it.gainDb) },
            preampDb = preampDb,
            bass = bassBoost,
            midrange = midrange,
            treble = treble,
            spaciousness = spaciousness,
            spaciousnessMode = spaciousnessMode,
            reverbDurationMs = reverbDurationMs,
            reverbProfile = reverbProfile,
            harmonicEnabled = harmonicEnabled,
            harmonicAmount = harmonicAmount,
        ),
    )
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal class EqualizerViewModel(
    private val preferenceStore: EqualizerSettingsStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(preferenceStore.eqSettings.value.toEqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()
    val customPresets: StateFlow<List<EqCustomPreset>> = preferenceStore.eqCustomPresets
    private val pendingSettings = MutableSharedFlow<EqSettings>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        preferenceStore.eqSettings
            .onEach { settings ->
                val sanitized = EqValuePolicy.sanitize(settings)
                if (sanitized != _uiState.value.toEqSettings()) {
                    val matchingCustomPreset = preferenceStore.eqCustomPresets.value
                        .firstOrNull { EqValuePolicy.sanitize(it.settings) == sanitized }
                        ?.name
                    _uiState.value = sanitized.toEqualizerUiState(presetName = matchingCustomPreset)
                }
            }
            .launchIn(viewModelScope)

        pendingSettings
            .debounce(40L)
            .distinctUntilChanged()
            .onEach(preferenceStore::setEqSettings)
            .launchIn(viewModelScope)
    }

    fun updateBand(index: Int, normalizedValue: Float) {
        val band = _uiState.value.bands.getOrNull(index) ?: return
        val gainDb = EqValuePolicy.normalizedToDb(EqValuePolicy.clampBandNormalized(normalizedValue))
        if (band.gainDb == gainDb) return
        updateState { state ->
            val bands = state.bands.toMutableList()
            bands[index] = band.copy(gainDb = gainDb)
            state.copy(bands = bands)
        }
    }

    fun updatePreamp(valueDb: Float) = updateState {
        it.copy(preampDb = EqValuePolicy.snapPreamp(valueDb))
    }

    fun updateBass(value: Float) = updateState { it.copy(bassBoost = EqValuePolicy.clampPositiveMacro(value)) }

    fun updateMidrange(value: Float) = updateState { it.copy(midrange = EqValuePolicy.clampMacro(value)) }

    fun updateTreble(value: Float) = updateState { it.copy(treble = EqValuePolicy.clampMacro(value)) }

    fun updateHarmonicEnabled(enabled: Boolean) = updateState { it.copy(harmonicEnabled = enabled) }

    fun updateHarmonicAmount(value: Float) = updateState {
        it.copy(harmonicAmount = EqValuePolicy.clampPositiveMacro(value))
    }

    fun updateSpaciousness(value: Float) = updateState {
        it.copy(spaciousness = EqValuePolicy.clampPositiveMacro(value))
    }

    fun updateSpaciousnessMode(mode: SpaciousnessMode) = updateState {
        when {
            mode == SpaciousnessMode.Off -> it.copy(spaciousnessMode = SpaciousnessMode.Off, spaciousness = 0f)
            it.spaciousnessMode == mode && it.spaciousness > 0.001f ->
                it.copy(spaciousnessMode = SpaciousnessMode.Off, spaciousness = 0f)
            else -> it.copy(spaciousnessMode = mode, spaciousness = 0.5f)
        }
    }

    fun updateReverbDuration(valueMs: Int) = updateState {
        it.copy(reverbDurationMs = normalizeReverbDurationMs(valueMs))
    }

    fun updateReverbProfile(profile: ReverbProfile) = updateState { it.copy(reverbProfile = profile) }

    fun resetReverb() = updateState {
        it.copy(reverbDurationMs = 0, reverbProfile = ReverbProfile.Dry)
    }

    fun applyPreset(name: String, settings: EqSettings) {
        val next = EqValuePolicy.sanitize(settings).toEqualizerUiState(presetName = name, isDirty = true)
        publish(next)
    }

    fun saveCustomPreset(name: String) {
        val normalizedName = normalizeEqPresetName(name).take(EqCustomPreset.MAX_NAME_LENGTH)
        if (normalizedName.isBlank()) return
        val presets = customPresets.value
        if (presets.size >= EqCustomPreset.MAX_COUNT && presets.none { it.name.equals(normalizedName, ignoreCase = true) }) return
        preferenceStore.saveEqCustomPreset(normalizedName, _uiState.value.toEqSettings())
        _uiState.value = _uiState.value.copy(presetName = normalizedName)
    }

    fun renameCustomPreset(name: String, newName: String) {
        preferenceStore.renameEqCustomPreset(name, newName)
        if (_uiState.value.presetName == name && customPresets.value.none { it.name == name }) {
            _uiState.value = _uiState.value.copy(presetName = newName)
        }
    }

    fun deleteCustomPreset(name: String) {
        preferenceStore.deleteEqCustomPreset(name)
        if (_uiState.value.presetName.equals(normalizeEqPresetName(name), ignoreCase = true)) {
            _uiState.value = _uiState.value.copy(presetName = null)
        }
    }

    fun resetEffects() {
        publish(EqSettings().toEqualizerUiState(presetName = null, isDirty = true))
    }

    private fun updateState(
        transform: (EqualizerUiState) -> EqualizerUiState,
    ) {
        val current = _uiState.value
        val next = transform(current)
        if (next == current) return
        val settings = next.toEqSettings()
        if (settings == current.toEqSettings()) return
        publish(next.copy(presetName = null, isDirty = true), settings)
    }

    private fun publish(state: EqualizerUiState, settings: EqSettings = state.toEqSettings()) {
        val active = EqValuePolicy.hasSignalAlteringEffects(settings)
        _uiState.value = state.copy(enabled = active, isBitPerfectBlocked = active)
        pendingSettings.tryEmit(settings)
    }

    override fun onCleared() {
        if (_uiState.value.isDirty) preferenceStore.setEqSettings(_uiState.value.toEqSettings())
    }
}

private fun defaultEqBandUiStates(): List<EqBandUiState> {
    return List(EqualizerDspModel.BAND_COUNT) { index ->
        val frequency = EqualizerDspModel.bandDefinition(index).frequencyHz.roundToInt()
        EqBandUiState(
            id = "eq_$frequency",
            frequencyHz = frequency,
            label = if (frequency >= 1_000) "${frequency / 1_000f}k" else frequency.toString(),
            gainDb = 0f,
        )
    }
}

private fun EqSettings.toEqualizerUiState(
    presetName: String? = null,
    isDirty: Boolean = false,
): EqualizerUiState {
    val sanitized = EqValuePolicy.sanitize(this)
    val effectsActive = EqValuePolicy.hasSignalAlteringEffects(sanitized)
    return EqualizerUiState(
        enabled = effectsActive,
        bands = defaultEqBandUiStates().mapIndexed { index, band ->
            band.copy(gainDb = EqValuePolicy.normalizedToDb(sanitized.bands[index]))
        },
        preampDb = sanitized.preampDb,
        bassBoost = sanitized.bass,
        midrange = sanitized.midrange,
        treble = sanitized.treble,
        reverbDurationMs = sanitized.reverbDurationMs,
        reverbProfile = sanitized.reverbProfile,
        spaciousness = sanitized.spaciousness,
        spaciousnessMode = sanitized.spaciousnessMode,
        harmonicEnabled = sanitized.harmonicEnabled,
        harmonicAmount = sanitized.harmonicAmount,
        presetName = presetName,
        isDirty = isDirty,
        isBitPerfectBlocked = effectsActive,
    )
}
