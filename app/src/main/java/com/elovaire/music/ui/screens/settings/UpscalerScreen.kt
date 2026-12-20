package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.upscalerCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerAppliedFactorCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerOutputErrorCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerSetToDefault
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import kotlin.math.roundToInt

@Composable
internal fun UpscalerScreen(
    settings: UpscalerSettings,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSettingsChanged: (UpscalerSettings) -> Unit,
    unavailableAfterSinkError: Boolean = false,
    appliedFactor: Int? = null,
) {
    val copy = upscalerCopy(LocalAppLanguage.current)
    val value = settings.sanitized()
    val defaults = UpscalerSettings().sanitized()
    val motionSpecs = rememberMotionSpecs()
    val factors = listOf(2, 4, 8)
    val listState = rememberElovaireLazyListState("upscaler_settings")
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val topInset = backTopBarInset(maxWidth, copy.title)
        Column(
            modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding + navigationBarInsetDp()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(listState),
                    contentPadding = PaddingValues(
                        start = ElovaireSpacing.screenHorizontalPadding,
                        end = ElovaireSpacing.screenHorizontalPadding,
                        top = topInset + ElovaireSpacing.detailListTopGap,
                        bottom = ElovaireSpacing.scrollTailPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                ) {
                    item(key = "upscaler", contentType = "settings") {
                        SettingsGroup {
                            UpscalerToggleRow(
                                title = copy.enabled,
                                subtitle = copy.subtitle,
                                checked = value.enabled,
                                onChanged = { onSettingsChanged(value.copy(enabled = it)) },
                            )
                            if (value.enabled && unavailableAfterSinkError) {
                                Text(
                                    text = upscalerOutputErrorCopy(LocalAppLanguage.current),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            } else if (value.enabled && appliedFactor != null) {
                                Text(
                                    text = "${upscalerAppliedFactorCopy(LocalAppLanguage.current)} · ${appliedFactor}×",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                            Column(modifier = Modifier.alpha(if (value.enabled) 1f else 0.58f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(copy.multiplier, style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface)
                                UpscalerSlider(
                                    selected = factors.indexOf(value.multiplier),
                                    stepCount = factors.size,
                                    title = copy.multiplier,
                                    stateLabel = "${value.multiplier}×",
                                    enabled = value.enabled,
                                    onChanged = { onSettingsChanged(value.copy(multiplier = factors[it])) },
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    factors.forEach { Text("${it}×", style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface) }
                                }
                            }
                        }
                    }
                    item(key = "precision", contentType = "settings") {
                        SettingsGroup(modifier = Modifier.alpha(if (value.enabled) 1f else 0.58f)) {
                            UpscalerToggleRow(
                                title = copy.precision,
                                subtitle = copy.precisionSubtitle,
                                checked = value.highPrecision,
                                enabled = value.enabled,
                                onChanged = { onSettingsChanged(value.copy(highPrecision = it)) },
                            )
                        }
                    }
                    item(key = "headroom", contentType = "settings") {
                        SettingsGroup(modifier = Modifier.alpha(if (value.enabled) 1f else 0.58f)) {
                            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("${copy.headroom} · ${value.headroomDb} dB", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(copy.headroomSubtitle, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                UpscalerSlider(
                                    selected = value.headroomDb,
                                    stepCount = 7,
                                    title = copy.headroom,
                                    stateLabel = "${value.headroomDb} dB",
                                    enabled = value.enabled,
                                    onChanged = { onSettingsChanged(value.copy(headroomDb = it)) },
                                )
                            }
                        }
                    }
                    item {
                        Text(copy.explanation, modifier = Modifier.alpha(if (value.enabled) 1f else 0.58f), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FastScrollbar(state = listState, topInset = topInset + 8.dp, bottomInset = 0.dp)
            }
            AnimatedVisibility(
                visible = value != defaults,
                enter = fadeIn(animationSpec = motionSpecs.fadeIn(MotionDuration.Fast)) +
                    slideInVertically(animationSpec = motionSpecs.tween(MotionDuration.Fast)) { it / 3 },
                exit = fadeOut(animationSpec = motionSpecs.fadeOut(MotionDuration.Quick)) +
                    slideOutVertically(animationSpec = motionSpecs.tween(MotionDuration.Quick)) { it / 3 },
            ) {
                SettingsActionPill(
                    text = upscalerSetToDefault(LocalAppLanguage.current),
                    iconResId = R.drawable.ic_lucide_rotate_ccw,
                    enabled = value.enabled,
                    onClick = { if (value != defaults) onSettingsChanged(defaults) },
                    modifier = Modifier.padding(horizontal = ElovaireSpacing.screenHorizontalPadding, vertical = 20.dp),
                )
            }
        }
        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.title,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun UpscalerToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChanged: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    SettingToggleRow(
        title, subtitle, checked, onChanged,
        Modifier.fillMaxWidth().elovaireClickable(enabled = enabled) { onChanged(!checked) }.clearAndSetSemantics {
            contentDescription = "$title. $subtitle"
            role = Role.Switch
            toggleableState = ToggleableState(checked)
            if (enabled) onClick { onChanged(!checked); true } else disabled()
        },
        interactionEnabled = enabled,
    )
}

@Composable
private fun UpscalerSlider(
    selected: Int,
    stepCount: Int,
    title: String,
    stateLabel: String,
    onChanged: (Int) -> Unit,
    enabled: Boolean,
) {
    SteppedSlider(
        selectedIndex = selected,
        stepCount = stepCount,
        onSelectedIndexChanged = onChanged,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = title
            stateDescription = stateLabel
            progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..(stepCount - 1).toFloat(), stepCount - 2)
            if (enabled) {
                setProgress { value ->
                    if (!value.isFinite()) return@setProgress false
                    onChanged(value.roundToInt().coerceIn(0, stepCount - 1))
                    true
                }
            } else disabled()
        },
    )
}
