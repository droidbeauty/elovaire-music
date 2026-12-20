package elovaire.music.droidbeauty.app.ui.screens

import kotlin.math.roundToInt

import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistSettingsPolicy
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.appLocale
import elovaire.music.droidbeauty.app.ui.i18n.audiobookSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookExtraCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookPlaybackCategory
import elovaire.music.droidbeauty.app.ui.i18n.builtInSmartPlaylistTitle
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistDescription
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistSettingsCopy
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing

internal fun formatAudiobookSpeed(value: Float, language: AppLanguage, showDecimalForWhole: Boolean = true): String =
    java.text.NumberFormat.getNumberInstance(language.appLocale()).apply {
        minimumFractionDigits = if (showDecimalForWhole) 1 else 0
        maximumFractionDigits = 2
        isGroupingUsed = false
    }.format(value)

@Composable
internal fun AudiobookSettingsScreen(
    settings: AudiobookSettings,
    playbackSpeed: Float,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRewindChanged: (Int) -> Unit,
    onForwardChanged: (Int) -> Unit,
    onResumePlaybackChanged: (Boolean) -> Unit,
    onPlaybackSpeedChanged: (Float) -> Unit,
    onRewindOnResumeChanged: (Boolean) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = audiobookSettingsCopy(language)
    val extraCopy = audiobookExtraCopy(language)
    val listState = rememberElovaireLazyListState("audiobook_settings")
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val topInset = backTopBarInset(maxWidth, copy.title)
        androidx.compose.foundation.lazy.LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = topInset + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + buttonNavigationScrollBoost() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset)) {
                    SettingsSectionHeader(first = true, title = audiobookPlaybackCategory(LocalAppLanguage.current), iconResId = R.drawable.ic_lucide_book_audio)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SettingLabels(extraCopy.speed, extraCopy.speedSubtitle, Modifier.weight(1f))
                            Text(formatAudiobookSpeed((playbackSpeed.coerceIn(0.5f, 2f) * 4).roundToInt() / 4f, language), style = MaterialTheme.typography.titleMedium)
                        }
                        SteppedSlider(
                            selectedIndex = ((playbackSpeed * 4).roundToInt() - 2).coerceIn(0, 6),
                            stepCount = 7,
                            onSelectedIndexChanged = { onPlaybackSpeedChanged((it + 2) / 4f) },
                            modifier = Modifier.testTag("audiobook_speed_slider").semantics {
                                contentDescription = extraCopy.speed
                                progressBarRangeInfo = ProgressBarRangeInfo(playbackSpeed.coerceIn(0.5f, 2f), 0.5f..2f, 5)
                                setProgress { value -> onPlaybackSpeedChanged((value.coerceIn(0.5f, 2f) * 4).roundToInt() / 4f); true }
                            },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${formatAudiobookSpeed(0.5f, language)}×", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${formatAudiobookSpeed(2f, language, showDecimalForWhole = false)}×", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    SettingsStepper(
                        title = copy.rewindAmount,
                        unit = copy.seconds,
                        range = 5..30 step 5,
                        value = settings.rewindSeconds,
                        onValueChanged = onRewindChanged,
                    )
                    SettingsStepper(
                        title = copy.forwardAmount,
                        unit = copy.seconds,
                        range = 5..30 step 5,
                        value = settings.forwardSeconds,
                        onValueChanged = onForwardChanged,
                    )
                }
            }
            item {
                SettingsGroup(rowGap = 0.dp) {
                    SettingToggleRow(
                        title = copy.resumePlayback,
                        subtitle = copy.resumePlaybackSubtitle,
                        enabled = settings.resumePlayback,
                        onEnabledChanged = onResumePlaybackChanged,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DividerLine()
                    SettingToggleRow(
                        title = extraCopy.rewind,
                        subtitle = extraCopy.rewindSubtitle,
                        enabled = settings.rewindOnResume,
                        onEnabledChanged = onRewindOnResumeChanged,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.title,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        FastScrollbar(
            state = listState,
            topInset = topInset + ElovaireSpacing.detailListTopGap,
            bottomInset = bottomPadding + buttonNavigationScrollBoost(),
        )
    }
}

@Composable
private fun SettingsStepper(
    title: String,
    value: Int,
    range: IntProgression,
    onValueChanged: (Int) -> Unit,
    subtitle: String = "",
    unit: String = "",
) {
    val labelSize = MaterialTheme.typography.bodyLarge.fontSize
    val minLabelWidth = with(LocalDensity.current) { labelSize.toDp() * 9 }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLabels(title, subtitle, Modifier.weight(1f).widthIn(min = minLabelWidth))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("−", title, value > range.first) {
                onValueChanged((value - range.step).coerceAtLeast(range.first))
            }
            Text(
                text = "$value$unit",
                modifier = Modifier.widthIn(min = 44.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
            )
            StepButton("+", title, value < range.last) {
                onValueChanged((value + range.step).coerceAtMost(range.last))
            }
        }
    }
}

@Composable
private fun StepButton(label: String, title: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .elovaireClickable(role = Role.Button, enabled = enabled, onClickLabel = "$title $label", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.9f else 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.35f),
            )
        }
    }
}

@Composable
internal fun SmartPlaylistSettingsScreen(
    enabledTypes: Set<BuiltInSmartPlaylistType>,
    maxSongs: Int,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onTypeEnabledChanged: (BuiltInSmartPlaylistType, Boolean) -> Unit,
    onMaxSongsChanged: (Int) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = smartPlaylistSettingsCopy(language)
    val listState = rememberElovaireLazyListState("smart_playlist_settings")
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val topInset = backTopBarInset(maxWidth, copy.title)
        androidx.compose.foundation.lazy.LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = topInset + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + buttonNavigationScrollBoost() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionVerticalGap),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset)) {
                    SettingsSectionHeader(first = true, title = copy.availableMixes, iconResId = R.drawable.ic_lucide_list_music)
                    SettingsGroup(rowGap = 0.dp) {
                        BuiltInSmartPlaylistType.entries.forEachIndexed { index, type ->
                            if (index > 0) DividerLine()
                            SettingToggleRow(
                                title = builtInSmartPlaylistTitle(type, language),
                                subtitle = smartPlaylistDescription(type, language),
                                enabled = type in enabledTypes,
                                onEnabledChanged = { enabled -> onTypeEnabledChanged(type, enabled) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            item {
                SettingsStepper(
                    title = copy.maximumSongs,
                    subtitle = copy.maximumSongsSubtitle,
                    value = maxSongs,
                    range = SmartPlaylistSettingsPolicy.MIN_SONG_LIMIT..SmartPlaylistSettingsPolicy.MAX_SONG_LIMIT step
                        SmartPlaylistSettingsPolicy.SONG_LIMIT_STEP,
                    onValueChanged = onMaxSongsChanged,
                )
            }
        }
        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.title,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        FastScrollbar(
            state = listState,
            topInset = topInset + ElovaireSpacing.detailListTopGap,
            bottomInset = bottomPadding + buttonNavigationScrollBoost(),
        )
    }
}
