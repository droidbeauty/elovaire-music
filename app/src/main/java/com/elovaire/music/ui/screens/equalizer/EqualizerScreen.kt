package elovaire.music.droidbeauty.app.ui.screens
import elovaire.music.droidbeauty.app.ui.screens.common.SectionHeading
import elovaire.music.droidbeauty.app.ui.screens.common.EditorTextField
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.screens.common.readableCardSurfaceColor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.playback.EqualizerDspConfig
import elovaire.music.droidbeauty.app.data.playback.EqualizerDspModel
import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.domain.model.EqCustomPreset
import elovaire.music.droidbeauty.app.domain.model.normalizeEqPresetName
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.navigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedEqualizerPreset
import elovaire.music.droidbeauty.app.ui.i18n.equalizerGainLabel
import elovaire.music.droidbeauty.app.ui.i18n.preampLabel
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.displayLabel
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.equalizerCopy
import elovaire.music.droidbeauty.app.ui.i18n.harmonicEnhancerLabel
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.equalizerAdjustment
import elovaire.music.droidbeauty.app.ui.screens.common.sectionHeadingStyle
import elovaire.music.droidbeauty.app.ui.i18n.appLocale
import elovaire.music.droidbeauty.app.ui.i18n.equalizerCustomLabel
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.elovairePillActionMotion
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.MotionScale
import elovaire.music.droidbeauty.app.ui.motion.elovaireContentChangeMotion
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.InkText
import elovaire.music.droidbeauty.app.ui.theme.LocalTextScale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun EqualizerScreen(
    settings: EqSettings,
    selectedPresetName: String?,
    customPresets: List<EqCustomPreset>,
    equalizerEnabled: Boolean,
    onBack: () -> Unit,
    onBandChanged: (Int, Float) -> Unit,
    onPreampChanged: (Float) -> Unit,
    onBassChanged: (Float) -> Unit,
    onMidrangeChanged: (Float) -> Unit,
    onTrebleChanged: (Float) -> Unit,
    onHarmonicEnabledChanged: (Boolean) -> Unit,
    onHarmonicAmountChanged: (Float) -> Unit,
    onSpaciousnessChanged: (Float) -> Unit,
    onSpaciousnessModeChanged: (SpaciousnessMode) -> Unit,
    onReverbDurationChanged: (Int) -> Unit,
    onReverbProfileChanged: (ReverbProfile) -> Unit,
    onResetReverb: () -> Unit,
    onApplyPreset: (String, EqSettings) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onRenameCustomPreset: (String, String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onReset: () -> Unit,
) {
    var presetExpanded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val graphScrollState = rememberScrollState()
    val language = LocalAppLanguage.current
    val copy = remember(language) { settingsCopy(language) }
    val sanitizedSettings = remember(settings) { EqValuePolicy.sanitize(settings) }
    val defaultSettings = remember { EqValuePolicy.sanitize(EqSettings()) }
    val hasEqSettingsChanges = sanitizedSettings != defaultSettings
    val labelScale = (LocalDensity.current.fontScale * LocalTextScale.current).coerceAtLeast(1f)
    val graphContentWidth = EQ_GRAPH_EDGE_PADDING * 2 +
        EQ_BAND_SPACING * labelScale * (EqualizerDspModel.BAND_COUNT - 1).coerceAtLeast(0).toFloat()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .semantics { testTagsAsResourceId = true },
    ) {
        val topInset = backTopBarInset(maxWidth, copy.equalizer, actionCount = if (hasEqSettingsChanges) 1 else 0)
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .testTag("eq_content")
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = topInset + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = navigationBarInsetDp() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "bands", contentType = "bands") {
                Column {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val presetSelectorMaxWidth = maxWidth * 0.68f
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val gain = equalizerGainLabel(language).uppercase(language.appLocale())
                            Text(
                                text = "$gain: ${formatPreampDb(settings.preampDb)}",
                                modifier = Modifier.weight(1f),
                                style = sectionHeadingStyle(gain),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                            )
                            EqPresetSelector(
                                expanded = presetExpanded,
                                onExpandedChange = { presetExpanded = it },
                                currentSettings = settings,
                                selectedPresetName = selectedPresetName,
                                customPresets = customPresets,
                                equalizerEnabled = equalizerEnabled,
                                onApplyPreset = onApplyPreset,
                                onSaveCustomPreset = onSaveCustomPreset,
                                onRenameCustomPreset = onRenameCustomPreset,
                                onDeleteCustomPreset = onDeleteCustomPreset,
                                modifier = Modifier.widthIn(max = presetSelectorMaxWidth),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(EQ_DB_SCALE_GAP),
                        verticalAlignment = Alignment.Top,
                    ) {
                        EqDbScale(
                            modifier = Modifier
                                .width(EQ_DB_SCALE_WIDTH * labelScale)
                                .height(EQ_BAND_PANEL_HEIGHT),
                        )
                        Column(
                            modifier = Modifier
                                .horizontalGestureSafe()
                                .ensureHorizontalRubberBand(graphScrollState)
                                .horizontalScroll(graphScrollState, overscrollEffect = null),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            EqResponseGraph(
                                settings = settings,
                                onBandChanged = onBandChanged,
                                modifier = Modifier
                                    .testTag("eq_band_graph")
                                    .width(graphContentWidth)
                                    .height(EQ_BAND_PANEL_HEIGHT),
                            )
                            EqBandFrequencyLabels(
                                contentWidth = graphContentWidth,
                                settings = settings,
                                onBandChanged = onBandChanged,
                            )
                        }
                    }
                    HorizontalContentScrollbar(
                        scrollState = graphScrollState,
                        contentWidth = graphContentWidth,
                        position = { graphScrollState.value },
                        scrollTo = { graphScrollState.scrollTo(it) },
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(vertical = 6.dp),
                    ) {
                        EqMiniResponseGraph(
                            settings = settings,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            item(key = "preamp", contentType = "slider") {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionHeading(
                            title = preampLabel(language),
                            iconResId = R.drawable.ic_lucide_volume_2,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatPreampDb(settings.preampDb),
                            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ThinContinuousSlider(
                        value = settings.preampDb,
                        onValueChange = { onPreampChanged(EqValuePolicy.snapPreamp(it, magnetizeCenter = true)) },
                        valueRange = EqValuePolicy.MIN_PREAMP_DB..EqValuePolicy.MAX_PREAMP_DB,
                        centerValue = 0f,
                        stepSize = EqValuePolicy.GAIN_STEP_DB,
                        visualStepSize = 1f,
                        modifier = Modifier.testTag("eq_preamp").semantics { contentDescription = preampLabel(language) },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("−6", "0", "+6").forEach { label ->
                            Text(label, style = MaterialTheme.typography.labelLarge,
                                color = readableSecondaryTextColor())
                        }
                    }
                }
            }
            item(key = "tone", contentType = "effects") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                ) {
                    SectionHeading(
                        title = uiPhrase(language, UiPhrase.ToneShaping),
                        iconResId = R.drawable.ic_lucide_audio_waveform,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.Top,
                    ) {
                        EqMacroKnob(
                            title = uiPhrase(language, UiPhrase.Bass),
                            value = settings.bass.coerceIn(0f, 1f),
                            valueRange = 0f..1f,
                            onValueChange = onBassChanged,
                            modifier = Modifier.weight(1f).testTag("eq_bass"),
                        )
                        EqMacroKnob(
                            title = uiPhrase(language, UiPhrase.Midrange),
                            value = settings.midrange.coerceIn(-1f, 1f),
                            valueRange = -1f..1f,
                            onValueChange = onMidrangeChanged,
                            modifier = Modifier.weight(1f).testTag("eq_midrange"),
                        )
                        EqMacroKnob(
                            title = uiPhrase(language, UiPhrase.Treble),
                            value = settings.treble.coerceIn(-1f, 1f),
                            valueRange = -1f..1f,
                            onValueChange = onTrebleChanged,
                            modifier = Modifier.weight(1f).testTag("eq_treble"),
                        )
                    }
                }
            }
            item(key = "harmonic", contentType = "effects") {
                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset)) {
                    SettingToggleRow(
                        title = harmonicEnhancerLabel(language),
                        subtitle = "",
                        enabled = settings.harmonicEnabled,
                        onEnabledChanged = onHarmonicEnabledChanged,
                        modifier = Modifier.fillMaxWidth().testTag("eq_harmonic_toggle"),
                    )
                    EqMacroSliderRow(
                        title = uiPhrase(language, UiPhrase.EffectStrength),
                        value = settings.harmonicAmount.coerceIn(0f, 1f),
                        valueText = "${(settings.harmonicAmount.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                        onValueChange = onHarmonicAmountChanged,
                        valueRange = 0f..1f,
                        enabled = settings.harmonicEnabled,
                        fullOpacityKnob = true,
                        accessibilityLabel = "${harmonicEnhancerLabel(language)}, ${uiPhrase(language, UiPhrase.EffectStrength)}",
                        modifier = Modifier.testTag("eq_harmonic_amount"),
                    )
                }
            }
            item(key = "spaciousness", contentType = "effects") {
                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset)) {
                    SectionHeading(
                        title = copy.spaciousness,
                        iconResId = R.drawable.ic_lucide_wind,
                    )
                    SpaciousnessModeMenu(
                        currentMode = settings.spaciousnessMode,
                        spaciousnessAmount = settings.spaciousness,
                        onModeSelected = onSpaciousnessModeChanged,
                        onReset = { onSpaciousnessModeChanged(SpaciousnessMode.Off) },
                    )
                    EqMacroSliderRow(
                        title = uiPhrase(language, UiPhrase.EffectStrength),
                        value = settings.spaciousness.coerceIn(0f, 1f),
                        valueText = "${(settings.spaciousness.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                        onValueChange = onSpaciousnessChanged,
                        valueRange = 0f..1f,
                        enabled = settings.spaciousnessMode != SpaciousnessMode.Off,
                        fullOpacityKnob = true,
                    )
                }
            }
            item(key = "reverb", contentType = "effects") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionHeading(
                            title = uiPhrase(language, UiPhrase.Reverb),
                            iconResId = R.drawable.ic_section_reverb,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text(
                            text = if (settings.reverbDurationMs <= 0) uiPhrase(language, UiPhrase.Off) else "${settings.reverbDurationMs} ms",
                            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EqPresetPill(
                            label = uiPhrase(language, UiPhrase.Reset),
                            selected = false,
                            emphasized = true,
                            enabled = settings.reverbDurationMs != 0 || settings.reverbProfile != ReverbProfile.Dry,
                            onClick = onResetReverb,
                        )
                        ReverbProfile.entries.forEach { profile ->
                            EqPresetPill(
                                label = when (profile) {
                                    ReverbProfile.Dry -> uiPhrase(language, UiPhrase.Dry)
                                    ReverbProfile.Wet -> uiPhrase(language, UiPhrase.Wet)
                                },
                                selected = settings.reverbDurationMs > 0 && settings.reverbProfile == profile,
                                onClick = { onReverbProfileChanged(profile) },
                            )
                        }
                    }
                    ReverbStepSlider(
                        valueMs = settings.reverbDurationMs,
                        onValueChange = onReverbDurationChanged,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        FastScrollbar(
            state = listState,
            topInset = topInset + 20.dp,
            bottomInset = navigationBarInsetDp() + 20.dp,
        )
        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.equalizer,
            onBack = onBack,
            actions = if (hasEqSettingsChanges) {
                listOf(
                    TopBarActionSpec(
                        iconResId = R.drawable.ic_lucide_rotate_ccw,
                        contentDescription = uiPhrase(language, UiPhrase.Reset) + " " + copy.equalizer,
                        onClick = onReset,
                    ),
                )
            } else {
                emptyList()
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun ReverbStepSlider(
    valueMs: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = uiPhrase(LocalAppLanguage.current, UiPhrase.Reverb)
    ThinContinuousSlider(
        value = valueMs.toFloat(),
        onValueChange = { onValueChange(it.roundToInt()) },
        valueRange = 0f..500f,
        stepSize = 50f,
        modifier = modifier.testTag("eq_reverb").semantics { contentDescription = label },
    )
}
internal fun circularKnobValueForOffset(
    offset: Offset,
    size: Size,
    startAngleDegrees: Float,
    sweepAngleDegrees: Float,
): Float {
    if (size.width <= 0f || size.height <= 0f) return 0f
    val centerX = size.width / 2f
    val centerY = size.height / 2f
    val angle = Math.toDegrees(
        atan2(
            (offset.y - centerY).toDouble(),
            (offset.x - centerX).toDouble(),
        ),
    ).toFloat().let { if (it < 0f) it + 360f else it }
    val relative = ((angle - startAngleDegrees) % 360f + 360f) % 360f
    return when {
        relative <= sweepAngleDegrees -> (relative / sweepAngleDegrees).coerceIn(0f, 1f)
        relative < (sweepAngleDegrees + ((360f - sweepAngleDegrees) / 2f)) -> 1f
        else -> 0f
    }
}

@Composable
private fun EqMacroSliderRow(
    title: String,
    value: Float,
    valueText: String,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fullOpacityKnob: Boolean = false,
    centerValue: Float? = null,
    visualStepSize: Float? = null,
    accessibilityLabel: String = title,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f).padding(end = ElovaireSpacing.itemGap),
                style = MaterialTheme.typography.bodyLarge,
                color = readableSecondaryTextColor(),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        ThinContinuousSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            centerValue = centerValue,
            visualStepSize = visualStepSize,
            enabled = enabled,
            fullOpacityKnob = fullOpacityKnob,
            modifier = modifier.semantics { contentDescription = accessibilityLabel },
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMacroKnobTicks(radius: Float, ink: Color) {
    repeat(31) { index ->
        val angle = Math.toRadians((135f + 9f * index).toDouble())
        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        val major = index % 5 == 0
        drawLine(
            ink.copy(alpha = if (major) 0.55f else 0.23f),
            center + direction * (radius + 4.dp.toPx()),
            center + direction * (radius + (if (major) 8.dp else 6.dp).toPx()),
            1.dp.toPx(),
        )
    }
}

private fun Modifier.eqAdjustmentKeys(enabled: Boolean, adjust: (Int) -> Boolean): Modifier =
    onKeyEvent { event ->
        if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
            Key.DirectionRight, Key.DirectionUp -> adjust(1)
            Key.DirectionLeft, Key.DirectionDown -> adjust(-1)
            else -> false
        }
    }.focusable(enabled)

@Composable
private fun EqMacroKnob(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeValue = value.takeIf(Float::isFinite)?.coerceIn(valueRange) ?: 0f.coerceIn(valueRange)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val range = valueRange.endInclusive - valueRange.start
    val normalized = ((safeValue - valueRange.start) / range).coerceIn(0f, 1f)
    val accent = MaterialTheme.colorScheme.equalizerAdjustment
    val currentValue by rememberUpdatedState(safeValue)
    var dragging by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val motion = rememberMotionSpecs()
    val emphasis = animateFloatAsState(
        if (dragging || focused) 1f else 0f,
        if (dragging) motion.pressDown() else motion.mediaRelease(),
        label = "tone_feedback",
    )
    val displayed = animateFloatAsState(
        normalized, if (dragging) snap() else motion.tween(MotionDuration.Quick), label = "tone_position",
    )
    val valueText = formatTonePercent(safeValue, signed = valueRange.start < 0f)
    val separateValue = LocalDensity.current.fontScale * LocalTextScale.current > 1.16f
    val valueStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

    Column(
        modifier = modifier.widthIn(max = 112.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .onFocusChanged { focused = it.isFocused }
                .eqAdjustmentKeys(true) { direction ->
                    val next = snapEqMacroValue(currentValue + direction * 0.01f, valueRange)
                    if (next != currentValue) currentOnValueChange(next)
                    next != currentValue
                }
                .semantics {
                    contentDescription = title
                    stateDescription = valueText
                    progressBarRangeInfo = ProgressBarRangeInfo(safeValue, valueRange, steps = (range * 100f).roundToInt() - 1)
                    setProgress { requested ->
                        if (!requested.isFinite()) return@setProgress false
                        currentOnValueChange(snapEqMacroValue(requested, valueRange))
                        true
                    }
                }
                .pointerInput(valueRange) {
                    // Lock the first drag axis so crossing the center never flips the dial.
                    var horizontal: Boolean? = null
                    var position = 0f
                    var lastValue = 0f
                    val travel = 160.dp.toPx() * range
                    detectDragGestures(
                        onDragStart = {
                            horizontal = null
                            position = currentValue
                            lastValue = position
                            dragging = true
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, delta ->
                        change.consume()
                        if (horizontal == null && delta != Offset.Zero) horizontal = abs(delta.x) > abs(delta.y)
                        val distance = if (horizontal == true) delta.x else -delta.y
                        position = (position + distance / travel).coerceIn(valueRange)
                        val next = snapEqMacroValue(position, valueRange)
                        if (next != lastValue) {
                            lastValue = next
                            currentOnValueChange(next)
                        }
                    }
                }
                .pointerInput(valueRange) {
                    detectTapGestures { offset ->
                        val bounds = Size(size.width.toFloat(), size.height.toFloat())
                        if ((offset - Offset(bounds.width / 2, bounds.height / 2)).getDistance() < bounds.minDimension * 0.3f) {
                            return@detectTapGestures
                        }
                        val fraction = circularKnobValueForOffset(offset, bounds, 135f, 270f)
                        currentOnValueChange(snapEqMacroValue(valueRange.start + fraction * range, valueRange))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val face = readableCardSurfaceColor()
            val ink = MaterialTheme.colorScheme.onSurface
            val zero = -valueRange.start / range
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f - 9.dp.toPx()
                val position = displayed.value.coerceIn(0f, 1f)
                val intensity = emphasis.value.coerceIn(0f, 1f)
                drawCircle(face, radius, center)
                drawCircle(ink.copy(alpha = 0.12f), radius, style = Stroke(1.dp.toPx()))
                drawMacroKnobTicks(radius, ink)
                drawArc(
                    accent, 135f + zero * 270f, (position - zero) * 270f, false,
                    topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2),
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round),
                )
                val angle = Math.toRadians((135f + 270f * position).toDouble())
                val marker = center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
                drawCircle(accent.copy(alpha = 0.18f * intensity), 8.dp.toPx(), marker)
                drawCircle(accent, (3f + intensity).dp.toPx(), marker)
            }
            if (!separateValue) Text(valueText, style = valueStyle, color = ink, maxLines = 1)
        }
        if (separateValue) Text(valueText, style = valueStyle, color = MaterialTheme.colorScheme.onSurface)
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = readableSecondaryTextColor(),
            textAlign = TextAlign.Center,
        )
    }
}

internal fun snapEqMacroValue(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
): Float {
    if (!value.isFinite()) return 0f.coerceIn(valueRange)
    val stepCount = ((valueRange.endInclusive - valueRange.start) * 100f).roundToInt().coerceAtLeast(1)
    val normalizedStep = ((value.coerceIn(valueRange) - valueRange.start) * 100f)
        .roundToInt()
        .coerceIn(0, stepCount)
    return (valueRange.start + normalizedStep / 100f).coerceIn(valueRange)
}

private fun formatTonePercent(value: Float, signed: Boolean): String {
    val percent = (value.coerceIn(-1f, 1f) * 100f).roundToInt()
    return if (signed && percent > 0) "+$percent%" else "$percent%"
}

private fun formatPreampDb(value: Float): String {
    val rounded = (value * 2f).roundToInt() / 2f
    val number = if (rounded == rounded.toInt().toFloat()) {
        rounded.toInt().toString()
    } else {
        rounded.toString()
    }
    return if (rounded > 0f) "+$number dB" else "$number dB"
}

private data class EqPresetDefinition(
    val name: String,
    val settings: EqSettings,
)

private fun matchingCustomPreset(
    current: EqSettings,
    selected: String?,
    presets: List<EqCustomPreset>,
): EqCustomPreset? {
    val sanitized = EqValuePolicy.sanitize(current)
    return presets.firstOrNull { it.name == selected && EqValuePolicy.sanitize(it.settings) == sanitized }
        ?: presets.firstOrNull { EqValuePolicy.sanitize(it.settings) == sanitized }
}

private enum class PresetPage { List, Edit, Remove }

@Composable
private fun EqPresetSelector(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    currentSettings: EqSettings,
    selectedPresetName: String?,
    customPresets: List<EqCustomPreset>,
    equalizerEnabled: Boolean,
    onApplyPreset: (String, EqSettings) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onRenameCustomPreset: (String, String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val copy = equalizerCopy(language)
    val presets = remember { eqPresetDefinitions() }
    val presetListState = rememberLazyListState()
    val selectedCustom = if (equalizerEnabled) {
        matchingCustomPreset(currentSettings, selectedPresetName, customPresets)
    } else null
    val activeBuiltIn = if (selectedCustom == null && equalizerEnabled) currentSettings.matchingEqPresetName(presets) else null
    val activeLabel = selectedCustom?.name ?: activeBuiltIn?.let { localizedEqualizerPreset(it, language) }
        ?: if (equalizerEnabled) equalizerCustomLabel(language) else "EQ: " + uiPhrase(language, UiPhrase.Off)
    Box(modifier = modifier) {
        EqPresetSelectorButton(expanded, activeLabel) { onExpandedChange(!expanded) }
    }
    var mounted by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        mounted = true
        val index = when {
            selectedCustom != null -> customPresets.indexOf(selectedCustom) + 1
            activeBuiltIn != null -> presets.indexOfFirst { it.name == activeBuiltIn } +
                if (customPresets.isEmpty()) 0 else customPresets.size + 2
            else -> 0
        }
        presetListState.scrollToItem((index - 1).coerceAtLeast(0))
    }
    if (!mounted) return
    var editorName by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteName by rememberSaveable { mutableStateOf<String?>(null) }
    var revealName by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(revealName, customPresets) {
        val name = revealName ?: return@LaunchedEffect
        val index = customPresets.indexOfFirst { it.name == name }
        if (index >= 0) {
            presetListState.scrollToItem(if (index == 0) 0 else index + 1)
            revealName = null
        }
    }
    fun returnToList() {
        editorName = null
        deleteName = null
    }
    val deleting = deleteName
    val page = when {
        deleting != null -> PresetPage.Remove
        editorName != null -> PresetPage.Edit
        else -> PresetPage.List
    }
    val motion = rememberMotionSpecs()
    FoldSafeDialog(
        onDismissRequest = {
            if (editorName != null || deleteName != null) returnToList() else onExpandedChange(false)
        },
        onBackdropClick = { onExpandedChange(false) },
        visible = expanded,
        surfaceId = "eq.preset",
        editor = true,
        onExitFinished = { mounted = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }
                .animateContentSize(animationSpec = motion.contentSize())
                .elovaireContentChangeMotion(page)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val renaming = editorName?.takeIf { it.isNotEmpty() }
            when (page) {
                PresetPage.Remove -> DeleteEqPresetDialog(requireNotNull(deleting), ::returnToList, { onExpandedChange(false) }, onDeleteCustomPreset)
                PresetPage.Edit -> SaveEqPresetDialog(
                    initialName = renaming ?: selectedCustom?.name.orEmpty(),
                    renaming = renaming,
                    customPresets = customPresets,
                    onDismiss = ::returnToList,
                    onClose = { onExpandedChange(false) },
                    onSave = {
                        if (renaming == null) onSaveCustomPreset(it) else onRenameCustomPreset(renaming, it)
                        revealName = it
                    },
                )
                PresetPage.List -> {
                    EqPresetPopupHeader(copy.presets, copy.savePreset, { editorName = "" }, { onExpandedChange(false) })
                    EqPresetList(
                        presetListState, customPresets, selectedCustom, activeBuiltIn, currentSettings,
                        onApplyPreset = { name, settings ->
                            onApplyPreset(name, settings)
                            onExpandedChange(false)
                        },
                        onRename = { editorName = it },
                        onDelete = { deleteName = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun EqPresetList(
    presetListState: androidx.compose.foundation.lazy.LazyListState,
    customPresets: List<EqCustomPreset>,
    selectedCustom: EqCustomPreset?,
    activeBuiltIn: String?,
    currentSettings: EqSettings,
    onApplyPreset: (String, EqSettings) -> Unit,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = equalizerCopy(language)
    val presets = remember { eqPresetDefinitions() }
    Box(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        LazyColumn(
            state = presetListState,
            modifier = Modifier.fillMaxWidth().testTag("eq_preset_list"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (customPresets.isNotEmpty()) {
                item(key = "custom_presets_header") {
                    Text(
                        text = copy.customPresets + " · " + customPresets.size + "/" + EqCustomPreset.MAX_COUNT,
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = readableSecondaryTextColor(),
                    )
                }
                items(customPresets, key = { "custom_" + it.id }) { preset ->
                    EqPresetMenuItem(
                        label = preset.name,
                        settings = preset.settings,
                        selected = preset.id == selectedCustom?.id,
                        onClick = { onApplyPreset(preset.name, preset.settings) },
                        onRename = { onRename(preset.name) },
                        onDelete = { onDelete(preset.name) },
                    )
                }
            }
            if (customPresets.isNotEmpty()) {
                item(key = "preset_divider") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)))
                }
            }
            items(presets, key = EqPresetDefinition::name) { preset ->
                EqPresetMenuItem(
                    label = localizedEqualizerPreset(preset.name, language),
                    settings = preset.settings,
                    selected = preset.name == activeBuiltIn,
                    onClick = {
                        onApplyPreset(preset.name, currentSettings.copy(bands = preset.settings.bands))
                    },
                )
            }
        }
        FastScrollbar(state = presetListState, topInset = 0.dp, bottomInset = 0.dp)
    }
}

@Composable
private fun EqPresetPopupHeader(title: String, saveLabel: String, onSave: () -> Unit, onClose: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 300.dp * LocalDensity.current.fontScale
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (compact) {
                PopupIconButton(
                    iconResId = R.drawable.ic_lucide_plus,
                    contentDescription = saveLabel,
                    modifier = Modifier.testTag("eq_save_preset"),
                    onClick = onSave,
                )
            } else {
                EqPresetPill(
                    label = saveLabel,
                    selected = false,
                    emphasized = true,
                    modifier = Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * 0.48f).testTag("eq_save_preset"),
                    onClick = onSave,
                )
            }
            PopupIconButton(R.drawable.ic_lucide_x, uiPhrase(LocalAppLanguage.current, UiPhrase.Cancel), onClick = onClose)
        }
    }
}

@Composable
private fun DeleteEqPresetDialog(
    name: String,
    onDismiss: () -> Unit,
    onClose: () -> Unit,
    onDelete: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    var confirmed by remember(name) { mutableStateOf(false) }
    EqPresetDialog(
        title = uiPhrase(language, UiPhrase.Delete),
        onDismiss = onDismiss,
        onClose = onClose,
    ) { close ->
        Text(name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
        PopupActions {
            EqPresetPill(label = uiPhrase(language, UiPhrase.Cancel), selected = false, onClick = onDismiss)
            PopupConfirmButton(
                label = uiPhrase(language, UiPhrase.Delete),
                destructive = true,
                modifier = Modifier.testTag("eq_confirm_delete"),
                enabled = !confirmed,
                onClick = {
                    if (!confirmed) {
                        confirmed = true
                        onDelete(name)
                        close()
                    }
                },
            )
        }
    }
}

@Composable
private fun EqPresetSelectorButton(expanded: Boolean, activeLabel: String, onClick: () -> Unit) {
    val motionSpecs = rememberMotionSpecs()
    val interactionSource = rememberElovaireInteractionSource()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motionSpecs.mediaRelease(),
        label = "eq_preset_chevron",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(ElovaireRadii.pill),
        color = readableCardSurfaceColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .animateContentSize(animationSpec = motionSpecs.contentSize())
            .elovaireActionBump(interactionSource = interactionSource, label = "eq_preset_selector")
            .testTag("eq_preset_selector"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_sliders_vertical),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = activeLabel,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_chevron_down),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotation },
            )
        }
    }
}

@Composable
private fun EqPresetMenuItem(
    label: String,
    settings: EqSettings,
    selected: Boolean,
    onClick: () -> Unit,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val deleteDescription = onDelete?.let {
        uiPhrase(LocalAppLanguage.current, UiPhrase.Delete) + " " + label
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ElovaireRadii.button))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
            )
            .elovaireActionBump(
                interactionSource = interactionSource,
                pressedScale = MotionScale.SelectionPressed,
                label = "eq_preset_row",
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = androidx.compose.ui.semantics.Role.RadioButton,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .heightIn(min = 52.dp)
            .padding(start = 12.dp, end = if (onRename == null) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(painterResource(R.drawable.ic_lucide_check), null, Modifier.size(16.dp))
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(vertical = 6.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f),
        )
        EqMiniResponseGraph(
            settings = settings,
            modifier = Modifier.width(if (onRename == null) 64.dp else 42.dp).height(30.dp),
        )
        if (onRename != null) {
            PopupIconButton(
                iconResId = R.drawable.ic_lucide_pencil_line,
                contentDescription = uiPhrase(LocalAppLanguage.current, UiPhrase.Rename) + " " + label,
                onClick = onRename,
            )
        }
        if (onDelete != null) {
            PopupIconButton(
                iconResId = R.drawable.ic_lucide_trash_2,
                contentDescription = deleteDescription.orEmpty(),
                destructive = true,
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun EqPresetDialog(
    title: String,
    onClose: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.(() -> Unit) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconButton(
                iconResId = R.drawable.ic_lucide_chevron_left,
                contentDescription = navigationAccessibilityCopy(LocalAppLanguage.current).back,
                showBackground = false,
                onClick = onDismiss,
            )
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            PopupIconButton(
                iconResId = R.drawable.ic_lucide_x,
                contentDescription = uiPhrase(LocalAppLanguage.current, UiPhrase.Cancel),
                modifier = Modifier.testTag("eq_close_presets"),
                onClick = onClose,
            )
        }
        content(onDismiss)
    }
}

@Composable
private fun SaveEqPresetDialog(
    initialName: String,
    renaming: String?,
    onClose: () -> Unit,
    customPresets: List<EqCustomPreset>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = equalizerCopy(language)
    var name by rememberSaveable { mutableStateOf(initialName) }
    var submitted by remember { mutableStateOf(false) }
    val normalized = normalizeEqPresetName(name)
    val replacing = customPresets.any { it.name != renaming && it.name.equals(normalized, ignoreCase = true) }
    val hasSpace = renaming != null || replacing || customPresets.size < EqCustomPreset.MAX_COUNT
    val conflict = renaming != null && replacing
    val canSave = normalized.isNotBlank() && normalized != renaming && !conflict && hasSpace && !submitted
    val title = if (renaming == null) copy.savePreset else uiPhrase(language, UiPhrase.Rename)
    EqPresetDialog(title = title, onDismiss = onDismiss, onClose = onClose) { close ->
        val focus = remember { FocusRequester() }
        LaunchedEffect(focus) { focus.requestFocus() }
        val save = {
            if (canSave && !submitted) {
                submitted = true
                onSave(normalized)
                close()
            }
        }
        EditorTextField(
            value = name,
            onValueChange = { name = it.take(EqCustomPreset.MAX_NAME_LENGTH) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("eq_preset_name"),
            isError = conflict,
            label = copy.presetName,
            singleLine = true,
            enabled = !submitted,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            onKeyboardAction = { performDefaultAction ->
                if (replacing) performDefaultAction() else save()
            },
        )
        when {
            conflict -> Text(
                "${copy.customPresets} · $normalized",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            replacing -> Text(copy.replaceWarning, style = MaterialTheme.typography.bodySmall)
            !hasSpace -> Text(
                "${copy.customPresets}: ${customPresets.size}/${EqCustomPreset.MAX_COUNT}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PopupConfirmButton(
                label = if (replacing && !conflict) copy.replace else rootUiCopy(language).save,
                enabled = canSave,
                modifier = Modifier.testTag("eq_confirm_save"),
                onClick = { save() },
            )
        }
    }
}
private fun eqPresetDefinitions(): List<EqPresetDefinition> =
    listOf(
        eqPreset("Electronic", 0.40f, 0.58f, 0.42f, 0.26f, 0.10f, 0.08f, 0.16f, 0.24f),
        eqPreset("Jazz", 0.18f, 0.26f, 0.14f, -0.08f, 0.10f, 0.22f, 0.18f, 0.12f),
        eqPreset("Classical", 0.12f, 0.16f, 0.08f, -0.04f, 0.06f, 0.18f, 0.24f, 0.18f),
        eqPreset("Acoustic", 0.10f, 0.14f, 0.06f, -0.12f, 0.14f, 0.20f, 0.18f, 0.10f),
        eqPreset("Pop", 0.22f, 0.28f, 0.16f, -0.06f, 0.18f, 0.24f, 0.18f, 0.10f),
        eqPreset("Rock", 0.28f, 0.22f, 0.10f, -0.12f, 0.08f, 0.18f, 0.28f, 0.22f),
        eqPreset("Metal", 0.22f, 0.18f, 0.08f, -0.14f, 0.12f, 0.24f, 0.30f, 0.26f),
        eqPreset("Vocal", -0.08f, -0.12f, -0.04f, -0.10f, 0.20f, 0.28f, 0.16f, 0.06f),
        eqPreset("R&B", 0.28f, 0.32f, 0.20f, -0.06f, 0.20f, 0.22f, 0.10f, 0.06f),
        eqPreset("Soul", 0.20f, 0.24f, 0.18f, -0.04f, 0.18f, 0.24f, 0.10f, 0.04f),
        eqPreset("Hip-Hop", 0.42f, 0.46f, 0.22f, -0.12f, 0.10f, 0.12f, 0.08f, 0.04f),
    )

internal fun EqSettings.matchingEqPresetName(): String? = matchingEqPresetName(eqPresetDefinitions())

private fun EqSettings.matchingEqPresetName(presets: List<EqPresetDefinition>): String? {
    val currentBands = EqValuePolicy.sanitize(this).normalizedBandValues()
    return presets.firstOrNull { EqValuePolicy.sanitize(it.settings).normalizedBandValues() == currentBands }?.name
}

@Composable
private fun SpaciousnessModeMenu(
    currentMode: SpaciousnessMode,
    spaciousnessAmount: Float,
    onModeSelected: (SpaciousnessMode) -> Unit,
    onReset: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val modes = remember {
        listOf(
            SpaciousnessMode.StereoWidth,
            SpaciousnessMode.CrossfeedDepth,
            SpaciousnessMode.EarlyReflectionRoom,
            SpaciousnessMode.Philharmony,
            SpaciousnessMode.HaasSpace,
            SpaciousnessMode.HarmonicAir,
        )
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EqPresetPill(
            label = uiPhrase(language, UiPhrase.Reset),
            selected = false,
            emphasized = true,
            enabled = spaciousnessAmount > 0.001f,
            onClick = onReset,
        )
        modes.forEach { mode ->
            EqPresetPill(
                label = mode.displayLabel(language),
                selected = spaciousnessAmount > 0.001f && mode == currentMode,
                onClick = {
                    onModeSelected(
                        if (spaciousnessAmount > 0.001f && mode == currentMode) {
                            SpaciousnessMode.Off
                        } else {
                            mode
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun EqPresetPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val backgroundColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.onSurface.copy(alpha = 0.05f)
            emphasized -> colors.primary
            selected -> colors.primary.copy(alpha = 0.16f)
            else -> colors.onSurface.copy(alpha = 0.08f)
        },
        animationSpec = rememberMotionSpecs().tween(MotionDuration.Fast),
        label = "eq_preset_selection",
    )
    val contentColor = when {
        !enabled -> readableSecondaryTextColor()
        emphasized -> colors.onPrimary
        else -> colors.onSurface
    }
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier.elovairePillActionMotion(
            interactionSource = interactionSource,
            pressedScale = 0.96f,
            label = "${label}_eq_preset_scale",
        ),
        shape = RoundedCornerShape(ElovaireRadii.pill),
        color = Color.Transparent,
    ) {
        Text(
            text = label,
            modifier = Modifier
                .drawBehind { drawRect(backgroundColor) }
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    role = androidx.compose.ui.semantics.Role.Button,
                    onClick = onClick,
                )
                .then(if (!emphasized) Modifier.semantics { this.selected = selected } else Modifier)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected || emphasized) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
        )
    }
}

@Composable
private fun EqResponseGraph(
    settings: EqSettings,
    onBandChanged: (Int, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionSpecs = rememberMotionSpecs()
    val eqGraphConfig = remember { EqualizerDspConfig() }
    val graphPointCount = EqualizerDspModel.BAND_COUNT
    var activeBand by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    val currentOnBandChanged by rememberUpdatedState(onBandChanged)
    val animatedBandValues = List(graphPointCount) { index ->
        val target = settings.bands.getOrElse(index) { 0f }.coerceIn(-1f, 1f)
        animateFloatAsState(
            targetValue = target,
            animationSpec = if (activeBand == index) {
                snap()
            } else {
                motionSpecs.tween(120, easing = FastOutSlowInEasing)
            },
            label = "eq_band_$index",
        )
    }
    val bandFractions = remember { eqBandFractions() }
    val dbLevels = remember { eqDbLevels() }
    val accentColor = MaterialTheme.colorScheme.equalizerAdjustment
    val guideColor = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(ElovaireRadii.module))
            .pointerInput(bandFractions) {
                detectTapGestures { offset ->
                    if (size.width == 0 || size.height == 0) return@detectTapGestures
                    val horizontalPadding = with(density) { EQ_GRAPH_EDGE_PADDING.toPx() }
                    val graphWidth = (size.width.toFloat() - horizontalPadding * 2f).coerceAtLeast(1f)
                    val bandIndex = nearestEqBandIndex(
                        fraction = ((offset.x - horizontalPadding) / graphWidth).coerceIn(0f, 1f),
                        bandFractions = bandFractions,
                    )
                    currentOnBandChanged(
                        bandIndex,
                        eqGraphYToNormalized(
                            y = offset.y,
                            height = size.height.toFloat(),
                            config = eqGraphConfig,
                        ),
                    )
                }
            }
            .pointerInput(bandFractions) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var active = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val delta = change.position - down.position
                            if (!active && kotlin.math.abs(delta.x) > viewConfiguration.touchSlop &&
                                kotlin.math.abs(delta.x) >= kotlin.math.abs(delta.y)
                            ) break
                            if (!active && kotlin.math.abs(delta.y) > viewConfiguration.touchSlop &&
                                kotlin.math.abs(delta.y) > kotlin.math.abs(delta.x)
                            ) {
                                if (size.width == 0 || size.height == 0) break
                                val horizontalPadding = with(density) { EQ_GRAPH_EDGE_PADDING.toPx() }
                                val graphWidth = (size.width.toFloat() - horizontalPadding * 2f).coerceAtLeast(1f)
                                activeBand = nearestEqBandIndex(
                                    fraction = ((down.position.x - horizontalPadding) / graphWidth).coerceIn(0f, 1f),
                                    bandFractions = bandFractions,
                                )
                                active = true
                            }
                            if (active) {
                                change.consume()
                                currentOnBandChanged(
                                    activeBand,
                                    eqGraphYToNormalized(
                                        y = change.position.y,
                                        height = size.height.toFloat(),
                                        config = eqGraphConfig,
                                    ),
                                )
                            }
                            if (!change.pressed) break
                        }
                    } finally {
                        activeBand = -1
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val topPadding = size.height * 0.08f
            val bottomPadding = size.height * 0.12f
            val graphHeight = size.height - topPadding - bottomPadding
            val horizontalPadding = EQ_GRAPH_EDGE_PADDING.toPx()
            val graphWidth = (size.width - horizontalPadding * 2f).coerceAtLeast(1f)
            val zeroDbFraction = ((0f - eqGraphConfig.minBandGainDb) / (eqGraphConfig.maxBandGainDb - eqGraphConfig.minBandGainDb))
                .coerceIn(0f, 1f)
            val midY = topPadding + (graphHeight * (1f - zeroDbFraction))

            val trackWidth = 2.dp.toPx()
            val activeWidth = 3.dp.toPx()
            val thumbWidth = 8.dp.toPx()
            val thumbHeight = 18.dp.toPx()
            dbLevels.forEach { levelDb ->
                val y = topPadding + (graphHeight * (1f - eqLevelFraction(levelDb, eqGraphConfig)))
                drawLine(
                    color = guideColor.copy(alpha = if (levelDb == 0f) 0.12f else 0.05f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            repeat(graphPointCount) { index ->
                val band = animatedBandValues[index].value.coerceIn(-1f, 1f)
                val x = horizontalPadding + graphWidth * bandFractions.getOrElse(index) { 0f }
                val y = topPadding + (graphHeight * (1f - EqualizerDspModel.bandGraphFraction(band, eqGraphConfig)))
                if (activeBand == index) {
                    drawCircle(accentColor.copy(alpha = 0.14f), 14.dp.toPx(), Offset(x, y))
                }
                val activeTop = min(y, midY)
                val activeHeight = max(2.dp.toPx(), kotlin.math.abs(y - midY))
                drawRoundRect(
                    color = guideColor.copy(alpha = 0.05f),
                    topLeft = Offset(x - trackWidth / 2f, topPadding),
                    size = Size(trackWidth, graphHeight),
                    cornerRadius = CornerRadius(trackWidth, trackWidth),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.58f),
                    topLeft = Offset(x - activeWidth / 2f, activeTop),
                    size = Size(activeWidth, activeHeight),
                    cornerRadius = CornerRadius(activeWidth, activeWidth),
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(x - thumbWidth / 2f, y - thumbHeight / 2f),
                    size = Size(thumbWidth, thumbHeight),
                    cornerRadius = CornerRadius(thumbWidth, thumbWidth),
                )
            }
        }
    }
}

private fun eqGraphYToNormalized(
    y: Float,
    height: Float,
    config: EqualizerDspConfig,
): Float {
    if (height <= 0f) return 0f
    val topPadding = height * 0.08f
    val bottomPadding = height * 0.12f
    val graphHeight = (height - topPadding - bottomPadding).coerceAtLeast(1f)
    val graphFraction = (1f - ((y - topPadding) / graphHeight)).coerceIn(0f, 1f)
    return EqualizerDspModel.graphFractionToNormalized(graphFraction, config)
}

@Composable
private fun EqMiniResponseGraph(
    settings: EqSettings,
    modifier: Modifier = Modifier,
) {
    val motionSpecs = rememberMotionSpecs()
    val eqGraphConfig = remember { EqualizerDspConfig() }
    val graphPointCount = EqualizerDspModel.BAND_COUNT
    val animatedBandValues = List(graphPointCount) { index ->
        val target = settings.bands.getOrElse(index) { 0f }.coerceIn(-1f, 1f)
        animateFloatAsState(
            targetValue = target,
            animationSpec = motionSpecs.tween(160, easing = FastOutSlowInEasing),
            label = "eq_mini_band_$index",
        )
    }
    val bandFractions = remember { eqBandFractions() }
    val accentColor = MaterialTheme.colorScheme.equalizerAdjustment
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(ElovaireRadii.module))
            .drawWithCache {
                val horizontalPadding = min(ElovaireSpacing.mediaRowInset.toPx(), size.width * 0.06f)
                val topPadding = size.height * 0.18f
                val bottomPadding = size.height * 0.2f
                val graphHeight = size.height - topPadding - bottomPadding
                val graphWidth = size.width - horizontalPadding * 2f
                val zeroDbFraction = ((0f - eqGraphConfig.minBandGainDb) / (eqGraphConfig.maxBandGainDb - eqGraphConfig.minBandGainDb))
                    .coerceIn(0f, 1f)
                val midY = topPadding + (graphHeight * (1f - zeroDbFraction))
                val pointX = FloatArray(graphPointCount) { horizontalPadding + graphWidth * bandFractions[it] }
                val pointY = FloatArray(graphPointCount)
                val strokePath = Path()
                val fillPath = Path()
                val lineStyle = Stroke(width = (if (size.width < 100.dp.toPx()) 1.6.dp else 2.dp).toPx(), cap = StrokeCap.Round)
                onDrawBehind {
                    repeat(graphPointCount) { index ->
                        val band = animatedBandValues[index].value.coerceIn(-1f, 1f)
                        pointY[index] = topPadding + (graphHeight * (1f - EqualizerDspModel.bandGraphFraction(band, eqGraphConfig)))
                    }
                    strokePath.rewind()
                    strokePath.moveTo(pointX[0], pointY[0])
                    for (index in 1 until graphPointCount) {
                        val previousX = pointX[index - 1]
                        val previousY = pointY[index - 1]
                        val currentX = pointX[index]
                        val currentY = pointY[index]
                        strokePath.quadraticTo(
                            previousX,
                            previousY,
                            (previousX + currentX) / 2f,
                            (previousY + currentY) / 2f,
                        )
                    }
                    strokePath.lineTo(pointX[graphPointCount - 1], pointY[graphPointCount - 1])
                    fillPath.rewind()
                    fillPath.addPath(strokePath)
                    fillPath.lineTo(pointX[graphPointCount - 1], midY)
                    fillPath.lineTo(pointX[0], midY)
                    fillPath.close()
                    drawPath(path = fillPath, color = accentColor.copy(alpha = 0.08f))
                    drawPath(
                        path = strokePath,
                        color = accentColor,
                        style = lineStyle,
                    )
                }
            }
    )
}

@Composable
private fun EqDbScale(
    modifier: Modifier = Modifier,
) {
    val eqGraphConfig = remember { EqualizerDspConfig() }
    val markerColor = readableSecondaryTextColor()
    val levels = remember { eqDbLevels() }
    BoxWithConstraints(modifier = modifier) {
        val topPadding = maxHeight * 0.08f
        val bottomPadding = maxHeight * 0.12f
        val graphHeight = maxHeight - topPadding - bottomPadding
        levels.forEach { levelDb ->
            val positionY = topPadding + (graphHeight * (1f - eqLevelFraction(levelDb, eqGraphConfig)))
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(y = positionY - 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatEqDbLabel(levelDb),
                    style = MaterialTheme.typography.labelSmall,
                    color = markerColor,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(3) { markerIndex ->
                        Box(
                            modifier = Modifier
                                .width((5 - markerIndex).dp)
                                .height(1.5.dp)
                                .clip(RoundedCornerShape(ElovaireRadii.pill))
                                .background(markerColor.copy(alpha = 0.65f - (markerIndex * 0.14f))),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EqBandFrequencyLabels(
    contentWidth: Dp,
    settings: EqSettings,
    onBandChanged: (Int, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = remember {
        EqualizerDspModel.BAND_CENTER_FREQUENCIES_HZ.map(::formatEqFrequencyLabel)
    }
    val bandFractions = remember { eqBandFractions() }
    BoxWithConstraints(
        modifier = modifier
            .width(contentWidth)
            .heightIn(min = 40.dp),
    ) {
        val labelWidth = (maxWidth - EQ_GRAPH_EDGE_PADDING * 2) / (labels.size - 1)
        val graphWidth = maxWidth - (EQ_GRAPH_EDGE_PADDING * 2)
        labels.forEachIndexed { index, label ->
            val fraction = bandFractions.getOrElse(index) { 0f }
            val gainDb = EqValuePolicy.normalizedToDb(settings.bands.getOrElse(index) { 0f })
            Column(
                modifier = Modifier
                    .width(labelWidth)
                    .align(Alignment.CenterStart)
                    .offset(x = EQ_GRAPH_EDGE_PADDING + graphWidth * fraction - (labelWidth / 2))
                    .eqAdjustmentKeys(true) { direction ->
                        val next = (gainDb + direction * 0.5f).coerceIn(-8f, 8f)
                        if (next != gainDb) onBandChanged(index, EqValuePolicy.dbToNormalized(next))
                        next != gainDb
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "$label Hz"
                        progressBarRangeInfo = ProgressBarRangeInfo(gainDb, -8f..8f, 31)
                        setProgress { requested ->
                            if (!requested.isFinite()) return@setProgress false
                            onBandChanged(index, EqValuePolicy.dbToNormalized(requested.coerceIn(-8f, 8f)))
                            true
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = readableSecondaryTextColor(),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
                Text(
                    text = formatEqDbLabel(gainDb),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = if (gainDb == 0f) FontWeight.Medium else FontWeight.SemiBold,
                    color = if (gainDb == 0f) readableSecondaryTextColor() else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun HorizontalContentScrollbar(
    scrollState: androidx.compose.foundation.gestures.ScrollableState,
    contentWidth: Dp,
    position: () -> Int,
    scrollTo: suspend (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val motionSpecs = rememberMotionSpecs()
    var isDragging by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(scrollState.isScrollInProgress, isDragging) {
        if (scrollState.isScrollInProgress || isDragging) {
            visible = true
        } else {
            delay(2000L)
            visible = false
        }
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .horizontalGestureSafe(),
    ) {
        val density = LocalDensity.current
        val viewportWidthPx = with(density) { maxWidth.toPx() }
        val contentWidthPx = with(density) { contentWidth.toPx() }.coerceAtLeast(viewportWidthPx)
        val maxScrollPx = contentWidthPx - viewportWidthPx
        val currentScrollTo by rememberUpdatedState(scrollTo)
        val viewportFraction = (viewportWidthPx / contentWidthPx).coerceIn(0.08f, 1f)
        val thumbWidthPx = (viewportWidthPx * viewportFraction).coerceAtLeast(with(density) { 46.dp.toPx() })
        val thumbTravelPx = (viewportWidthPx - thumbWidthPx).coerceAtLeast(0f)
        val lightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f
        val trackColor = if (lightBackground) InkText.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.14f)
        val thumbColor = if (lightBackground) InkText.copy(alpha = 0.58f) else Color.White.copy(alpha = 0.62f)
        val updateScrollFromX: (Float) -> Unit = { xPosition ->
            if (maxScrollPx > 0f && viewportWidthPx > 0f) {
                val fraction = ((xPosition - (thumbWidthPx / 2f)) / thumbTravelPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val targetScroll = (maxScrollPx * fraction).roundToInt()
                scrollJob?.cancel()
                scrollJob = scope.launch {
                    currentScrollTo(targetScroll)
                }
            }
        }

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = motionSpecs.tween(120)),
            exit = fadeOut(animationSpec = motionSpecs.tween(220)),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(viewportWidthPx, maxScrollPx) {
                        detectTapGestures { offset ->
                            isDragging = true
                            updateScrollFromX(offset.x)
                            isDragging = false
                        }
                    }
                    .pointerInput(viewportWidthPx, maxScrollPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                updateScrollFromX(offset.x)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                updateScrollFromX(change.position.x)
                            },
                            onDragEnd = { isDragging = false },
                            onDragCancel = { isDragging = false },
                        )
                    },
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(ElovaireRadii.pill))
                        .background(trackColor),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset {
                            val fraction = if (maxScrollPx > 0f) (position() / maxScrollPx).coerceIn(0f, 1f) else 0f
                            IntOffset(x = (thumbTravelPx * fraction).roundToInt(), y = 0)
                        }
                        .width(with(density) { thumbWidthPx.toDp() })
                        .height(4.dp)
                        .clip(RoundedCornerShape(ElovaireRadii.pill))
                        .background(thumbColor),
                )
            }
        }
    }
}

@Composable
internal fun ThinContinuousSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    centerValue: Float? = null,
    stepSize: Float? = null,
    visualStepSize: Float? = null,
    lineThickness: Dp = 2.dp,
    knobSize: Dp = 20.dp,
    enabled: Boolean = true,
    fullOpacityKnob: Boolean = false,
) {
    val motionSpecs = rememberMotionSpecs()
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val safeValue = value.takeIf(Float::isFinite)?.coerceIn(valueRange) ?: valueRange.start
    val step = stepSize?.takeIf { it.isFinite() && it > 0f }
    val stepCount = step?.let { ((valueRange.endInclusive - valueRange.start) / it).roundToInt() }
        ?.coerceIn(1, 100) ?: 0
    val visualStepCount = visualStepSize?.takeIf { it.isFinite() && it > 0f }
        ?.let { ((valueRange.endInclusive - valueRange.start) / it).roundToInt().coerceIn(1, 100) }
        ?: stepCount
    val range = valueRange.endInclusive - valueRange.start
    val knobColor = MaterialTheme.colorScheme.onSurface
    val centerFraction = centerValue?.let { ((it - valueRange.start) / range).coerceIn(0f, 1f) } ?: 0f
    var dragging by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val feedback = animateFloatAsState(
        if (dragging || focused) 1f else 0f,
        if (dragging) motionSpecs.pressDown() else motionSpecs.mediaRelease(), label = "slider_feedback",
    )
    val fraction by animateFloatAsState(
        targetValue = (safeValue - valueRange.start) / range,
        animationSpec = if (dragging) snap() else motionSpecs.tween(80),
        label = "eq_slider_position",
    )
    val track = remember { Path() }
    Canvas(
        modifier = modifier.fillMaxWidth().height(48.dp).horizontalGestureSafe()
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(safeValue, valueRange, (stepCount - 1).coerceAtLeast(0))
                if (enabled) {
                    setProgress { requested ->
                        if (!requested.isFinite()) {
                            false
                        } else {
                            val raw = requested.coerceIn(valueRange)
                            currentOnValueChange(sliderValueAtStep(raw, valueRange, step, centerValue))
                            true
                        }
                    }
                } else {
                    disabled()
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .eqAdjustmentKeys(enabled) { direction ->
                val next = sliderValueAtStep(
                    (safeValue + direction * (step ?: range / 100f)).coerceIn(valueRange), valueRange, step, centerValue,
                )
                if (next != safeValue) currentOnValueChange(next)
                next != safeValue
            }
            .pointerInput(valueRange, step, centerValue, knobSize, enabled) {
                if (!enabled) return@pointerInput
                val inset = knobSize.toPx() / 2f
                val width = (size.width - inset * 2f).coerceAtLeast(1f)
                fun update(x: Float) {
                    val raw = valueRange.start + ((x - inset) / width).coerceIn(0f, 1f) * range
                    // Centered controls apply their magnetic value policy in the callback.
                    currentOnValueChange(sliderValueAtStep(raw, valueRange, step, centerValue))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (drag != null) {
                        dragging = true
                        try {
                            update(drag.position.x)
                            val completed = horizontalDrag(drag.id) { change ->
                                change.consume()
                                update(change.position.x)
                            }
                            if (completed) {
                                currentEvent.changes.firstOrNull { it.changedToUpIgnoreConsumed() }
                                    ?.let { update(it.position.x) }
                            }
                        } finally {
                            dragging = false
                        }
                    } else {
                        val up = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (up != null && up.changedToUpIgnoreConsumed() && !up.isConsumed) {
                            up.consume()
                            update(up.position.x)
                        }
                    }
                }
            },
    ) {
        val inset = (knobSize.toPx() / 2f).coerceAtMost(size.width / 2f)
        val width = size.width - inset * 2f
        val y = size.height / 2f
        val x = inset + width * fraction.coerceIn(0f, 1f)
        val alpha = if (enabled) 1f else 0.38f
        val lineWidth = lineThickness.toPx()
        track.rewind()
        track.addRoundRect(androidx.compose.ui.geometry.RoundRect(
            0f, y - lineWidth / 2f, size.width,
            y + lineWidth / 2f, androidx.compose.ui.geometry.CornerRadius(lineWidth / 2f),
        ))
        if (visualStepCount > 0) repeat(visualStepCount + 1) { index ->
            val stepX = inset + width * index / visualStepCount
            if (abs(stepX - x) > inset) {
                val tickWidth = 2.dp.toPx()
                val tickHeight = 8.dp.toPx()
                track.addRoundRect(androidx.compose.ui.geometry.RoundRect(
                    stepX - tickWidth / 2f, y - tickHeight / 2f, stepX + tickWidth / 2f,
                    y + tickHeight / 2f, androidx.compose.ui.geometry.CornerRadius(tickWidth / 2f),
                ))
            }
        }
        drawPath(track, knobColor.copy(alpha = 0.2f * alpha))
        val origin = if (centerFraction == 0f) lineWidth / 2f else inset + width * centerFraction
        drawLine(knobColor.copy(alpha = alpha), Offset(origin, y), Offset(x, y),
            strokeWidth = lineWidth, cap = StrokeCap.Round)
        drawCircle(knobColor.copy(alpha = 0.12f * feedback.value.coerceIn(0f, 1f)), inset + 5.dp.toPx(), Offset(x, y))
        drawCircle(knobColor.copy(alpha = if (fullOpacityKnob) 1f else alpha), inset, Offset(x, y))
    }
}

private fun sliderValueAtStep(
    raw: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float?,
    centerValue: Float?,
): Float {
    val next = if (step != null && centerValue == null) {
        valueRange.start + ((raw - valueRange.start) / step).roundToInt() * step
    } else raw
    return next.coerceIn(valueRange)
}

private fun eqBandFractions(): List<Float> {
    val count = EqualizerDspModel.BAND_COUNT
    if (count <= 1) return emptyList()
    return List(count) { index -> index.toFloat() / (count - 1).toFloat() }
}

private fun eqDbLevels(): List<Float> = listOf(8f, 4f, 0f, -4f, -8f)

private fun eqLevelFraction(
    levelDb: Float,
    config: EqualizerDspConfig = EqualizerDspConfig(),
): Float {
    return ((levelDb - config.minBandGainDb) / (config.maxBandGainDb - config.minBandGainDb))
        .coerceIn(0f, 1f)
}

private fun formatEqDbLabel(levelDb: Float): String {
    return formatPreampDb(levelDb).removeSuffix(" dB")
}

private fun nearestEqBandIndex(
    fraction: Float,
    bandFractions: List<Float>,
): Int {
    return bandFractions
        .withIndex()
        .minByOrNull { (_, value) -> kotlin.math.abs(value - fraction) }
        ?.index
        ?: 0
}

private fun formatEqFrequencyLabel(frequencyHz: Float): String {
    return when {
        frequencyHz >= 1_000f -> {
            val kilo = frequencyHz / 1_000f
            formatEqKiloLabel(kilo)
        }
        frequencyHz % 1f == 0f -> frequencyHz.roundToInt().toString()
        else -> frequencyHz.toString()
    }
}

private fun formatEqKiloLabel(kiloValue: Float): String {
    val rawLabel = when {
        kiloValue >= 10f || kiloValue % 1f == 0f -> kiloValue.roundToInt().toString()
        (kiloValue * 10f) % 1f == 0f -> String.format(java.util.Locale.ROOT, "%.1f", kiloValue)
        else -> String.format(java.util.Locale.ROOT, "%.2f", kiloValue)
    }
    val formatted = if ('.' in rawLabel) rawLabel.trimEnd('0').trimEnd('.') else rawLabel
    return "${formatted}k"
}

private fun eqPreset(
    name: String,
    bass: Float,
    subBass: Float,
    lowBass: Float,
    lowMid: Float,
    presence: Float,
    upperMid: Float,
    brilliance: Float,
    air: Float,
): EqPresetDefinition {
    fun adjustedPresetBandValue(value: Float): Float {
        return if (value < 0f) {
            (value * 1.25f).coerceIn(-1f, 0f)
        } else {
            value
        }
    }
    val bandShape = List(EqualizerDspModel.BAND_COUNT) { index ->
        when (EqualizerDspModel.bandDefinition(index).frequencyHz) {
            in 0f..30f -> adjustedPresetBandValue(bass)
            in 30.0001f..60f -> adjustedPresetBandValue(subBass)
            in 60.0001f..350f -> adjustedPresetBandValue(lowBass)
            in 350.0001f..750f -> adjustedPresetBandValue(lowMid)
            in 750.0001f..1_500f -> adjustedPresetBandValue(presence)
            in 1_500.0001f..3_000f -> adjustedPresetBandValue(upperMid)
            in 3_000.0001f..8_000f -> adjustedPresetBandValue(brilliance)
            else -> adjustedPresetBandValue(air)
        }.coerceIn(-1f, 1f)
    }
    val settings = EqSettings(
        bands = bandShape,
        bass = 0f,
        treble = 0f,
        spaciousness = 0f,
        spaciousnessMode = SpaciousnessMode.Off,
    ).normalizedEqSettings()
    return EqPresetDefinition(name = name, settings = settings)
}

private fun EqSettings.normalizedBandValues(): List<Float> {
    return List(EqualizerDspModel.BAND_COUNT) { index ->
        bands.getOrElse(index) { 0f }.coerceIn(-1f, 1f)
    }
}

private fun EqSettings.normalizedEqSettings(): EqSettings {
    return copy(
        bands = normalizedBandValues(),
        bass = bass.coerceIn(-1f, 1f),
        treble = treble.coerceIn(-1f, 1f),
        spaciousness = spaciousness.coerceIn(0f, 1f),
    )
}
