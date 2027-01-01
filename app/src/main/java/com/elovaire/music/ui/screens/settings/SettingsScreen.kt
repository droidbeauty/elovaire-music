package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.screens.common.SectionHeading
import elovaire.music.droidbeauty.app.ui.screens.common.readableCardSurfaceColor
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ColumnScope
import elovaire.music.droidbeauty.app.BuildConfig
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.rememberTextMeasurer
import elovaire.music.droidbeauty.app.ui.i18n.*
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.data.update.AppUpdateUiState
import elovaire.music.droidbeauty.app.data.update.UpdateController
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.SettingsLanguageCopy
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.equalizerStatusLabel
import elovaire.music.droidbeauty.app.ui.i18n.equalizerCustomLabel
import elovaire.music.droidbeauty.app.ui.i18n.localizedEqualizerPreset
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.libraryScanStatusCopy
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.privacyPolicyCopy
import elovaire.music.droidbeauty.app.ui.i18n.privacyPolicySettingsSubtitle
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.nowPlayingBarStyleCopy
import elovaire.music.droidbeauty.app.ui.i18n.audiobookSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.updateActionCopy
import elovaire.music.droidbeauty.app.ui.i18n.settingsAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.elovairePillActionMotion
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.primaryText
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal fun SettingsScreen(
    themeMode: ThemeMode,
    appLanguage: AppLanguage,
    eqSettings: EqSettings,
    libraryScanIsLoading: Boolean,
    libraryScanProgress: Float,
    libraryScanError: String?,
    libraryScanPermissionGranted: Boolean,
    libraryContentRevision: String,
    keepScreenAwake: Boolean,
    volumeNormalizationEnabled: Boolean,
    onlineLyricsEnabled: Boolean,
    crossfadeDurationMs: Long,
    crossfadeSilenceThresholdDb: Float,
    upscalerSettings: UpscalerSettings,
    upscalerUnavailableAfterSinkError: Boolean = false,
    effectiveUpscalerFactor: Int? = null,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onAppLanguageSelected: (AppLanguage) -> Unit,
    onKeepScreenAwakeChanged: (Boolean) -> Unit,
    onVolumeNormalizationChanged: (Boolean) -> Unit,
    onOnlineLyricsChanged: (Boolean) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenCrossfade: () -> Unit,
    onOpenUpscaler: () -> Unit,
    onOpenAudiobookSettings: () -> Unit,
    onOpenLibraryFolders: () -> Unit,
    onOpenServerSettings: () -> Unit,
    onOpenManagePlaylists: () -> Unit,
    onOpenSmartPlaylistSettings: () -> Unit,
    onOpenNowPlayingBarStyle: () -> Unit,
    onOpenHomeLayout: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenChangelog: () -> Unit,
    onScanLibrary: () -> Unit,
    updateController: UpdateController,
) {
    val listState = rememberElovaireLazyListState("settings_screen")
    val copy = remember(appLanguage) { settingsCopy(appLanguage) }
    val styleCopy = remember(appLanguage) { nowPlayingBarStyleCopy(appLanguage) }
    val upscalerCopy = elovaire.music.droidbeauty.app.ui.i18n.upscalerCopy(appLanguage)
    val upscalerStatusCopy = remember(appLanguage) { upscalerStateCopy(appLanguage) }
    val audiobookCopy = remember(appLanguage) { audiobookSettingsCopy(appLanguage) }
    val smartPlaylistCopy = remember(appLanguage) { smartPlaylistSettingsCopy(appLanguage) }
    val foldersCopy = remember(appLanguage) { libraryFoldersCopy(appLanguage) }
    val serverCopy = remember(appLanguage) { elovaire.music.droidbeauty.app.ui.i18n.serverSettingsCopy(appLanguage) }
    val scanStatusCopy = remember(appLanguage) { libraryScanStatusCopy(appLanguage) }
    val motionTransitions = rememberMotionTransitions()
    val updateState by updateController.uiState.collectAsStateWithLifecycle()
    var scanPopupVisible by remember { mutableStateOf(false) }
    var scanPopupDone by remember { mutableStateOf(false) }
    var scanRequestId by remember { mutableIntStateOf(0) }
    var scanStartedAtMillis by remember { mutableLongStateOf(0L) }
    var scanStartingContentRevision by remember { mutableStateOf("") }
    var scanObservedLoading by remember { mutableStateOf(false) }

    val scanReachedEnd = libraryScanProgress >= 1f
    LaunchedEffect(
        scanRequestId,
        scanPopupVisible,
        libraryScanIsLoading,
        scanReachedEnd,
        libraryScanError,
        libraryScanPermissionGranted,
        libraryContentRevision,
    ) {
        if (scanRequestId == 0 || !scanPopupVisible) return@LaunchedEffect
        val activeRequestId = scanRequestId
        if (libraryScanIsLoading) {
            scanObservedLoading = true
            scanPopupDone = false
            return@LaunchedEffect
        }
        val scanFinished = scanObservedLoading ||
            scanReachedEnd ||
            libraryScanError != null ||
            !libraryScanPermissionGranted
        if (!scanFinished) return@LaunchedEffect

        delay(80L)
        if (!scanPopupVisible) return@LaunchedEffect
        val foundNewMedia = libraryScanError == null &&
            libraryContentRevision != scanStartingContentRevision
        if (foundNewMedia) {
            scanPopupDone = true
            delay(1_500L)
        } else {
            val visibleForMs = SystemClock.elapsedRealtime() - scanStartedAtMillis
            delay((1_500L - visibleForMs).coerceAtLeast(0L))
        }
        if (scanRequestId == activeRequestId) scanPopupVisible = false
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val topInset = backTopBarInset(maxWidth, copy.settings)
        LazyColumn(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = topInset + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + buttonNavigationScrollBoost() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap),
        ) {
            item {
                SettingsSectionHeader(
                    title = copy.appearance,
                    first = true,
                    iconResId = R.drawable.ic_lucide_palette,
                )
            }

            item {
                ThemeModeSegmentedPicker(
                    selectedMode = themeMode,
                    onModeSelected = onThemeModeSelected,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = copy.theme },
                )
            }
            item {
                SettingsGroup(rowGap = 0.dp) {
                    LanguagePickerRow(
                        selectedLanguage = appLanguage,
                        copy = copy,
                        onLanguageSelected = onAppLanguageSelected,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = homeLayoutTitle(appLanguage),
                        subtitle = "",
                        onClick = onOpenHomeLayout,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = styleCopy.title,
                        subtitle = "",
                        onClick = onOpenNowPlayingBarStyle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                SettingsSectionHeader(
                    title = copy.sound,
                    iconResId = R.drawable.ic_lucide_volume_2,
                )
            }

            item {
                SettingsGroup(rowGap = 0.dp) {
                    SettingNavigationRow(
                        title = copy.equalizer,
                        subtitle = equalizerStatusLabel(
                            language = appLanguage,
                            presetName = eqSettings.matchingEqPresetName()?.let { localizedEqualizerPreset(it, appLanguage) }
                                ?: equalizerCustomLabel(appLanguage).takeIf { EqValuePolicy.hasSignalAlteringEffects(eqSettings) },
                        ),
                        onClick = onOpenEqualizer,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingToggleRow(
                        title = copy.volumeNormalization,
                        subtitle = copy.volumeNormalizationSubtitle,
                        enabled = volumeNormalizationEnabled,
                        onEnabledChanged = onVolumeNormalizationChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.CenterHorizontally),
                    )
                    SettingNavigationRow(
                        title = copy.crossfadeTitle,
                        subtitle = crossfadeSummary(
                            durationMs = crossfadeDurationMs,
                            silenceThresholdDb = crossfadeSilenceThresholdDb,
                            language = appLanguage,
                        ),
                        onClick = onOpenCrossfade,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = upscalerCopy.title,
                        subtitle = if (upscalerSettings.enabled && upscalerUnavailableAfterSinkError) {
                            elovaire.music.droidbeauty.app.ui.i18n.upscalerOutputErrorCopy(appLanguage)
                        } else if (upscalerSettings.enabled) {
                            effectiveUpscalerFactor?.let {
                                "${elovaire.music.droidbeauty.app.ui.i18n.upscalerAppliedFactorCopy(appLanguage)} · ${it}×"
                            } ?: upscalerStatusCopy.enabled
                        } else {
                            upscalerStatusCopy.disabled
                        },
                        onClick = onOpenUpscaler,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = audiobookCopy.title,
                        subtitle = "",
                        onClick = onOpenAudiobookSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                SettingsSectionHeader(title = commonUiCopy(appLanguage).library, iconResId = R.drawable.ic_lucide_library)
            }

            item {
                SettingsGroup(rowGap = 0.dp) {
                    SettingNavigationRow(
                        title = foldersCopy.title,
                        subtitle = foldersCopy.subtitle,
                        onClick = onOpenLibraryFolders,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = serverCopy.title,
                        subtitle = serverCopy.cache,
                        onClick = onOpenServerSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = copy.managePlaylistsTitle,
                        subtitle = copy.managePlaylistsSubtitle,
                        onClick = onOpenManagePlaylists,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(
                        title = smartPlaylistCopy.title,
                        subtitle = smartPlaylistCopy.subtitle,
                        onClick = onOpenSmartPlaylistSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingActionRow(
                        title = copy.scanLibrary,
                        subtitle = copy.scanLibrarySubtitle,
                        actionLabel = copy.scan,
                        actionIconResId = R.drawable.ic_lucide_folder_search,
                        filled = true,
                        onAction = {
                            scanStartingContentRevision = libraryContentRevision
                            scanStartedAtMillis = SystemClock.elapsedRealtime()
                            scanObservedLoading = libraryScanIsLoading
                            scanPopupDone = false
                            scanPopupVisible = true
                            scanRequestId += 1
                            onScanLibrary()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                SettingsSectionHeader(title = copy.otherSettings, iconResId = R.drawable.ic_lucide_settings)
            }
            item {
                SettingsGroup(rowGap = 0.dp) {
                    SettingToggleRow(title = copy.onlineLyricsTitle, subtitle = copy.onlineLyricsSubtitle, enabled = onlineLyricsEnabled, onEnabledChanged = onOnlineLyricsChanged, modifier = Modifier.fillMaxWidth())
                    SettingToggleRow(
                        title = keepScreenAwakeCopy(appLanguage).first,
                        subtitle = keepScreenAwakeCopy(appLanguage).second,
                        enabled = keepScreenAwake,
                        onEnabledChanged = onKeepScreenAwakeChanged,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingActionRow(
                        title = copy.checkForUpdatesTitle,
                        subtitle = copy.checkForUpdatesSubtitle,
                        actionLabel = updateActionLabel(updateState, appLanguage),
                        actionIconResId = R.drawable.ic_lucide_refresh_cw,
                        filled = true,
                        enabled = !updateState.isChecking && !updateState.isDownloading && !updateState.isInstalling,
                        onAction = {
                            if (updateState.availableRelease == null) {
                                updateController.checkForUpdates(force = true)
                            } else {
                                updateController.startUpdate()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingNavigationRow(title = privacyPolicyCopy(appLanguage).title, subtitle = privacyPolicySettingsSubtitle(appLanguage), onClick = onOpenPrivacyPolicy, modifier = Modifier.fillMaxWidth(), testTag = "settings_privacy_policy")
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = ElovaireSpacing.sectionHeaderGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DividerLine()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Elovaire ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = copy.changelog,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .elovaireClickable(role = Role.Button, onClick = onOpenChangelog)
                                .padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }
        LibraryScanProgressPopup(
            visible = scanPopupVisible,
            done = scanPopupDone,
            progress = if (scanObservedLoading || libraryScanIsLoading) {
                libraryScanProgress.coerceIn(0f, 1f)
            } else {
                0f
            },
            motionTransitions = motionTransitions,
            scanningLabel = scanStatusCopy.scanning,
            doneLabel = scanStatusCopy.done,
        )
        PinnedBackTopBar(
            compactTitleLineHeight = true,
            title = copy.settings,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        FastScrollbar(
            state = listState,
            topInset = topInset + 8.dp,
            bottomInset = bottomPadding + buttonNavigationScrollBoost(),
        )
    }
}

@Composable
private fun LanguagePickerRow(
    selectedLanguage: AppLanguage,
    copy: SettingsLanguageCopy,
    modifier: Modifier = Modifier,
    onLanguageSelected: (AppLanguage) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    FlowRow(
        modifier = modifier
            .heightIn(min = 52.dp)
            .elovaireClickable(role = Role.Button, onClick = { expanded = true })
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLabels(copy.language, subtitle = "", modifier = Modifier.weight(1f).widthIn(min = 96.dp))
        Row(
            modifier = Modifier
                .background(readableCardSurfaceColor(), RoundedCornerShape(ElovaireRadii.pill))
                .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionHeaderGap),
        ) {
            Text(
                text = selectedLanguage.nativeName,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp).rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
            )
        }
    }
    LanguageSelectionDialog(
        selectedLanguage = selectedLanguage,
        title = copy.language,
        visible = expanded,
        onDismiss = { expanded = false },
        onConfirm = { language ->
            expanded = false
            onLanguageSelected(language)
        },
    )
}

@Composable
private fun LanguageSelectionDialog(
    selectedLanguage: AppLanguage,
    title: String,
    visible: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (AppLanguage) -> Unit,
) {
    val listState = remember { androidx.compose.foundation.lazy.LazyListState() }
    val confirm = remember(selectedLanguage) { sleepTimerCopy(selectedLanguage).confirm }
    val languages = remember {
        AppLanguage.entries.sortedWith(compareBy({ it != AppLanguage.English }, { it.englishName }))
    }
    val rowSpacing = 2.dp
    var mounted by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) mounted = true
    }

    if (!visible && !mounted) return

    // Keep the draft through the exit, then reopen with the committed language.
    var pendingLanguage by rememberSaveable(selectedLanguage) { mutableStateOf(selectedLanguage) }

    FoldSafeDialog(
        onDismissRequest = onDismiss,
        visible = visible,
        surfaceId = "settings.language",
        onExitFinished = { if (!visible) mounted = false },
    ) {
        val compact = LocalRootWindowHinges.current?.tabletop != null ||
            LocalRootWindowSizeClass.current.height == RootWindowHeightClass.Compact
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(if (compact) 1f else 0.5f)
                .padding(horizontal = ElovaireSpacing.screenHorizontalPadding, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_languages),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                PopupIconButton(
                    iconResId = R.drawable.ic_lucide_x,
                    contentDescription = settingsAccessibilityCopy(LocalAppLanguage.current).closeLanguage,
                    onClick = onDismiss,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(
                    state = listState,
                    overscrollEffect = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .ensureSingleItemRubberBand(listState),
                    verticalArrangement = Arrangement.spacedBy(rowSpacing),
                ) {
                    items(languages, key = { it.name }) { language ->
                        LanguagePickerOptionRow(
                            language = language,
                            selected = language == pendingLanguage,
                            onClick = { pendingLanguage = language },
                        )
                    }
                }
                FastScrollbar(
                    state = listState,
                    topInset = 0.dp,
                    bottomInset = 0.dp,
                    modifier = Modifier.padding(end = 2.dp),
                )
            }
            val confirmInteractionSource = rememberElovaireInteractionSource()
            Surface(
                modifier = Modifier.fillMaxWidth().elovaireActionBump(
                    interactionSource = confirmInteractionSource,
                    label = "language_confirm_bump",
                ),
                onClick = { onConfirm(pendingLanguage) },
                interactionSource = confirmInteractionSource,
                shape = RoundedCornerShape(ElovaireRadii.module),
                color = MaterialTheme.colorScheme.onSurface,
                contentColor = MaterialTheme.colorScheme.background,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_lucide_check), null, Modifier.size(18.dp))
                    Text(confirm, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun LanguagePickerOptionRow(
    language: AppLanguage,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    val highlightColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            Color.Transparent
        },
        animationSpec = motionSpecs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.SoftOut,
        ),
        label = "language_picker_row_highlight",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(ElovaireRadii.tile))
            .drawBehind { drawRect(highlightColor) }
            .semantics { this.selected = selected }
            .elovaireClickable(
                role = Role.RadioButton,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(language.flagResource),
                contentDescription = null,
                modifier = Modifier.size(20.dp).clip(CircleShape)
                    .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f), CircleShape),
            )
            Text(
                text = language.nativeName,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            SelectionIndicatorIcon(selected = selected)
        }

    }
}

@Composable
private fun BoxScope.LibraryScanProgressPopup(
    visible: Boolean,
    done: Boolean,
    progress: Float,
    motionTransitions: elovaire.music.droidbeauty.app.ui.motion.MotionTransitions,
    scanningLabel: String,
    doneLabel: String,
) {
    val motionSpecs = rememberMotionSpecs()
    val animatedProgress = animateFloatAsState(
        targetValue = progress,
        animationSpec = motionSpecs.tween(MotionDuration.Quick, easing = MotionEasing.RefinedDecelerate),
        label = "settings_library_scan_progress",
    )
    val percent by remember(animatedProgress) {
        derivedStateOf { (animatedProgress.value * 100f).roundToInt() }
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.TopCenter)
            .offset(y = topBarOccupiedHeight())
            .zIndex(3f),
        enter = motionTransitions.verticalRevealEnter(),
        exit = motionTransitions.verticalRevealExit(),
        label = "settings_library_scan_popup",
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            FrostedTopBarBackground(
                darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f,
                modifier = Modifier.matchParentSize(),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = scanningLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (done) doneLabel else "$percent%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.width(12.dp))
                if (done) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_check),
                            contentDescription = doneLabel,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                } else {
                    CircularProgressIndicator(
                        progress = { animatedProgress.value },
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsGroup(
    modifier: Modifier = Modifier,
    rowGap: Dp = ElovaireSpacing.sectionHeaderGap,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(rowGap),
        content = content,
    )
}

@Composable
internal fun SettingsSectionHeader(
    title: String,
    @DrawableRes iconResId: Int,
    first: Boolean = false,
) {
    Column(Modifier.fillMaxWidth()) {
        if (!first) DividerLine(Modifier.padding(top = ElovaireSpacing.sectionHeaderGap))
        SectionHeading(
            title = title,
            iconResId = iconResId,
            modifier = Modifier.fillMaxWidth().padding(top = if (first) 4.dp else ElovaireSpacing.moduleInset),
        )
    }
}

@Composable
internal fun SettingLabels(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (subtitle.isNotBlank()) Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SettingToggleRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onEnabledChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    interactionEnabled: Boolean = true,
) {
    Row(
        modifier = modifier.heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLabels(title, subtitle, Modifier.weight(1f).padding(vertical = 10.dp))
        Spacer(modifier = Modifier.width(ElovaireSpacing.itemGap))
        SettingsToggle(
            checked = enabled,
            onCheckedChange = onEnabledChanged,
            label = title,
            enabled = interactionEnabled,
        )
    }
}

@Composable
internal fun SettingActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    modifier: Modifier = Modifier,
    @DrawableRes actionIconResId: Int? = null,
    onAction: () -> Unit,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    // Keep a readable label column. A long action wraps as a unit at the logical end.
    val labelSize = MaterialTheme.typography.bodyLarge.fontSize
    val minLabelWidth = with(LocalDensity.current) { labelSize.toDp() * 10 }
    FlowRow(
        modifier = modifier.heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLabels(title, subtitle, Modifier.weight(1f).widthIn(min = minLabelWidth).padding(vertical = 10.dp))
        SettingActionButton(
            actionLabel = actionLabel,
            onAction = onAction,
            enabled = enabled,
            actionIconResId = actionIconResId,
            filled = filled,
        )
    }
}

@Composable
internal fun SettingActionButton(
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes actionIconResId: Int? = null,
    filled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val foreground = if (filled) colors.onPrimary else colors.primaryText
    val shape = if (filled) RoundedCornerShape(ElovaireRadii.pill) else androidx.compose.ui.graphics.RectangleShape
    Surface(
        modifier = modifier.elovairePillActionMotion(
            interactionSource = interactionSource,
            label = "${actionLabel}_setting_action_scale",
        ),
        shape = shape,
        color = if (filled) colors.primary.copy(alpha = if (enabled) 1f else 0.45f) else Color.Transparent,
        contentColor = foreground.copy(alpha = if (enabled) 1f else 0.65f),
    ) {
        Row(
            modifier = Modifier
                .clip(shape)
                .clickable(
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onAction,
                )
                .then(if (filled) Modifier else Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp))
                .padding(if (filled) ElovaireSpacing.actionPadding else PaddingValues(vertical = 10.dp)),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actionIconResId?.let { iconResId ->
                Icon(
                    painter = painterResource(id = iconResId),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

private fun crossfadeSummary(
    durationMs: Long,
    silenceThresholdDb: Float,
    language: AppLanguage,
): String {
    val durationSeconds = durationMs.coerceIn(2_000L, 5_000L) / 1_000f
    val formattedDuration = formatCrossfadeSeconds(durationSeconds, language)
    val silence = silenceThresholdDb.toInt()
    return when (language) {
        AppLanguage.Albanian -> AlbanianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Bosnian -> BosnianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Bulgarian -> BulgarianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Catalan -> CatalanTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Finnish -> FinnishTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Romanian -> RomanianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Slovenian -> SlovenianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Indonesian -> IndonesianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Punjabi -> PunjabiTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Bengali -> BengaliTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.ChineseSimplified -> ChineseSimplifiedTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Croatian -> CroatianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Czech -> CzechTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Danish -> DanishTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Dutch -> DutchTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Estonian -> EstonianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.French -> FrenchTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.German -> GermanTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Greek -> GreekTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Hindi -> HindiTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Hungarian -> HungarianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Italian -> ItalianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Japanese -> JapaneseTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Korean -> KoreanTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Latvian -> LatvianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Lithuanian -> LithuanianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Macedonian -> MacedonianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Malay -> MalayTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Norwegian -> NorwegianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Polish -> PolishTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Portuguese -> PortugueseTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Russian -> RussianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Serbian -> SerbianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Slovak -> SlovakTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Spanish -> SpanishTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Swedish -> SwedishTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Thai -> ThaiTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Ukrainian -> UkrainianTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.Urdu -> UrduTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
        AppLanguage.English -> EnglishTranslations.settingsScreen_crossfadeSummary_dynamic_1(formattedDuration, silence)
    }.replace("$formattedDuration s", "${formattedDuration}s")
}

@Suppress("CyclomaticComplexMethod")
private fun updateActionLabel(state: AppUpdateUiState, language: AppLanguage): String = when {
    state.isChecking -> updateActionCopy(language).checking
    state.isDownloading -> updateActionCopy(language).downloading
    state.isInstalling -> updateActionCopy(language).installing
    state.installPermissionRequired -> updateActionCopy(language).allowInstall
    state.availableRelease != null -> updateActionCopy(language).update
    state.errorMessage != null -> updateActionCopy(language).retry
    else -> when (language) {
        AppLanguage.Albanian -> AlbanianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Bosnian -> BosnianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Bulgarian -> BulgarianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Catalan -> CatalanTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Finnish -> FinnishTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Romanian -> RomanianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Slovenian -> SlovenianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Indonesian -> IndonesianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Punjabi -> PunjabiTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Bengali -> BengaliTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.ChineseSimplified -> ChineseSimplifiedTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Croatian -> CroatianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Czech -> CzechTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Danish -> DanishTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Dutch -> DutchTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Estonian -> EstonianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.French -> FrenchTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.German -> GermanTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Greek -> GreekTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Hindi -> HindiTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Hungarian -> HungarianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Italian -> ItalianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Japanese -> JapaneseTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Korean -> KoreanTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Latvian -> LatvianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Lithuanian -> LithuanianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Macedonian -> MacedonianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Malay -> MalayTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Norwegian -> NorwegianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Polish -> PolishTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Portuguese -> PortugueseTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Russian -> RussianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Serbian -> SerbianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Slovak -> SlovakTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Spanish -> SpanishTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Swedish -> SwedishTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Thai -> ThaiTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Ukrainian -> UkrainianTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.Urdu -> UrduTranslations.settingsScreen_updateActionLabel_1
        AppLanguage.English -> EnglishTranslations.settingsScreen_updateActionLabel_1
    }
}

@Composable
private fun SettingsToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    enabled: Boolean = true,
) {
    val motionSpecs = rememberMotionSpecs()
    val idleColor = MaterialTheme.colorScheme.onSurfaceVariant
    val activeColor = MaterialTheme.colorScheme.onSurface
    val activeThumb = MaterialTheme.colorScheme.surface
    val progress = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = motionSpecs.refinedEnter(MotionDuration.Standard),
        label = "settings_toggle",
    )
    Box(
        modifier = Modifier
            .size(48.dp)
            .elovaireClickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .semantics {
                toggleableState = androidx.compose.ui.state.ToggleableState(checked)
                contentDescription = label
            },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier.size(40.dp, 24.dp).drawBehind {
                val fraction = progress.value
                val radius = size.height / 2f
                val stroke = 1.5.dp.toPx()
                val start = Offset(radius, radius)
                val end = Offset(size.width - radius, radius)
                val track = activeColor.copy(alpha = fraction)
                drawLine(track, start, end, size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                drawRoundRect(
                    color = lerp(idleColor, activeColor, fraction),
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius - stroke / 2f),
                    style = Stroke(stroke),
                )
                val position = if (layoutDirection == LayoutDirection.Rtl) 1f - fraction else fraction
                drawCircle(lerp(idleColor, activeThumb, fraction), 9.dp.toPx(), start + (end - start) * position)
            },
        )
    }
}

@Composable
private fun StackedThemePicker(
    options: List<ThemeMode>,
    labels: List<String>,
    selectedMode: ThemeMode,
    onModeSelected: (ThemeMode) -> Unit,
) {
    val labelStyle = MaterialTheme.typography.labelLarge
    Column {
        options.forEachIndexed { index, option ->
            val selected = selectedMode == option
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(ElovaireRadii.tile))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (selected) 0.11f else 0f))
                    .semantics { this.selected = selected }
                    .elovaireClickable(role = Role.RadioButton) { onModeSelected(option) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(labels[index], Modifier.weight(1f), style = labelStyle)
                if (selected) Icon(painterResource(R.drawable.ic_lucide_check), null, Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun ThemeModeSegmentedPicker(
    selectedMode: ThemeMode,
    onModeSelected: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionSpecs = rememberMotionSpecs()
    val language = LocalAppLanguage.current
    val common = remember(language) { commonUiCopy(language) }
    val options = ThemeMode.entries
    val labels = listOf(common.system, common.light, common.dark)
    val labelStyle = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val longest = remember(measurer, labels, labelStyle) {
        val selectedStyle = labelStyle.copy(fontWeight = FontWeight.SemiBold)
        labels.maxOf { measurer.measure(it, style = selectedStyle, maxLines = 1).size.width }
    }
    BoxWithConstraints(
        modifier = modifier
            .horizontalGestureSafe()
            .padding(vertical = 4.dp),
    ) {
        val selectedIndex = options.indexOf(selectedMode).coerceAtLeast(0)
        val segmentWidth = maxWidth / options.size
        val density = LocalDensity.current
        val labelWidth = with(density) { longest.toDp() }
        val showIcons = segmentWidth >= labelWidth + 32.dp
        if (segmentWidth < labelWidth + 8.dp) {
            StackedThemePicker(options, labels, selectedMode, onModeSelected)
            return@BoxWithConstraints
        }
        val segmentHeight = maxOf(40.dp, with(density) { labelStyle.lineHeight.toDp() } + 12.dp)
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = motionSpecs.mediaRelease(),
            label = "theme_picker_offset",
        )
        val indicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)

        Box(
            modifier = Modifier
                .offset { IntOffset(x = indicatorOffset.roundToPx(), y = 0) }
                .width(segmentWidth)
                .height(segmentHeight)
                .clip(RoundedCornerShape(ElovaireRadii.tile))
                .background(indicatorColor),
        )

        Row(
            modifier = Modifier.fillMaxWidth().height(segmentHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, option ->
                val selected = option == selectedMode
                val contentTint by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = motionSpecs.tween(MotionDuration.Standard),
                    label = "theme_picker_content_tint",
                )
                val iconResId = when (option) {
                    ThemeMode.Light -> R.drawable.ic_lucide_sun
                    ThemeMode.Dark -> R.drawable.ic_lucide_moon
                    ThemeMode.System -> R.drawable.ic_lucide_smartphone
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(ElovaireRadii.tile))
                        .semantics { this.selected = selected }
                        .elovaireClickable(
                            role = Role.RadioButton,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = { onModeSelected(option) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showIcons) Icon(
                            painter = painterResource(id = iconResId),
                            contentDescription = null,
                            tint = { contentTint },
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = labels[index],
                            style = labelStyle.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = contentTint,
                        )
                    }
                }
            }
        }
    }
}
