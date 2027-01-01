package elovaire.music.droidbeauty.app.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.ui.i18n.networkSourcesCopy
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import elovaire.music.droidbeauty.app.core.ServerSettingsActions
import elovaire.music.droidbeauty.app.data.settings.NetworkPlaybackCacheSizePolicy
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.appLocale
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.serverSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.updateActionCopy
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import kotlin.math.roundToInt

internal fun formatNetworkPlaybackCacheSize(sizeMiB: Int, language: AppLanguage): String {
    val number = java.text.NumberFormat.getNumberInstance(language.appLocale()).apply {
        maximumFractionDigits = 3
        isGroupingUsed = false
    }
    return if (sizeMiB >= 1_024) "${number.format(sizeMiB / 1_024.0)} GiB"
    else "${number.format(sizeMiB)} MiB"
}

@Composable
internal fun ServerSettingsScreen(
    actions: ServerSettingsActions,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { serverSettingsCopy(language) }
    val sources = remember(language) { networkSourcesCopy(language) }
    val folders = remember(language) { libraryFoldersCopy(language) }
    val enabled by actions.cacheEnabled.collectAsStateWithLifecycle()
    val sizeMiB by actions.cacheSizeMiB.collectAsStateWithLifecycle()
    val listState = rememberElovaireLazyListState("server_settings")
    val context = LocalContext.current
    val navigationInset = navigationBarInsetDp()
    val model: ServerSettingsViewModel = viewModel(factory = remember(actions) { ServerSettingsViewModel.factory(actions) })
    val cacheState by model.cacheState.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val topInset = backTopBarInset(maxWidth, copy.title)
        LazyColumn(
            state = listState,
            modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 600.dp).fillMaxSize().padding(top = topInset, bottom = navigationInset)
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(start = ElovaireSpacing.screenHorizontalPadding,
                top = ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + buttonNavigationScrollBoost() + ElovaireSpacing.scrollTailPadding),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.detailListTopGap),
        ) {
            item(key = "network_sources") {
                SettingNavigationRow(sources.sectionTitle, sources.nasSubtitle, onOpenSources, Modifier.fillMaxWidth())
                DividerLine()
            }
            item(key = "playback_cache") {
                SettingsGroup(rowGap = 0.dp) {
                    SettingToggleRow(copy.cache, copy.cacheDescription, enabled, actions::setCacheEnabled,
                        modifier = Modifier.fillMaxWidth())
                    CacheSizeSlider(copy.size, sizeMiB, actions::setCacheSizeMiB)
                }
            }
            item(key = "cache_storage") {
                SettingsGroup(rowGap = 0.dp) {
                    DividerLine()
                    SettingActionRow(title = copy.used,
                        subtitle = when {
                            cacheState.failed -> copy.unavailable
                            cacheState.measuring -> updateActionCopy(language).checking
                            cacheState.usageBytes != null -> Formatter.formatShortFileSize(context, cacheState.usageBytes ?: 0L)
                            else -> updateActionCopy(language).checking
                        }, actionLabel = folders.refresh, onAction = model::refresh,
                        actionIconResId = R.drawable.ic_lucide_refresh_cw,
                        enabled = !cacheState.clearing && !cacheState.measuring,
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
                    cacheState.usageBytes?.let { bytes ->
                        CacheUsageBar(bytes, sizeMiB)
                    }
                    Text(if (cacheState.clearing) copy.clearing else copy.clearDescription,
                        modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = readableSecondaryTextColor())
                    SettingActionButton(copy.clear, onAction = { confirmClear = true },
                        modifier = Modifier.align(Alignment.End),
                        actionIconResId = R.drawable.ic_lucide_trash_2, filled = false,
                        enabled = !cacheState.clearing && !cacheState.measuring)
                }
            }
        }
        PinnedBackTopBar(title = copy.title, onBack = onBack, modifier = Modifier.align(Alignment.TopCenter),
            mirrorBackInRtl = true, compactTitleLineHeight = true)
        FastScrollbar(state = listState, topInset = topInset + ElovaireSpacing.detailListTopGap,
            bottomInset = bottomPadding + buttonNavigationScrollBoost() + navigationInset)
    }

    if (confirmClear) FoldSafeDialog(onDismissRequest = { confirmClear = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(copy.clear, style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface)
            Text(copy.clearDescription, modifier = Modifier.testTag("clear_server_cache_explanation"),
                style = MaterialTheme.typography.bodyMedium, color = readableSecondaryTextColor())
            PopupActions {
                val colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = { confirmClear = false }, colors = colors) { Text(uiPhrase(language, UiPhrase.Cancel)) }
                PopupConfirmButton(
                    label = copy.clear,
                    onClick = {
                        confirmClear = false
                        model.clear()
                    },
                    modifier = Modifier.testTag("confirm_clear_server_cache"),
                    destructive = true,
                )
            }
        }
    }
}

@Composable
private fun CacheUsageBar(bytes: Long, limitMiB: Int) {
    val fraction = (bytes / (limitMiB.coerceAtLeast(1) * 1_048_576f)).coerceIn(0f, 1f)
    val progress by animateFloatAsState(fraction, rememberMotionSpecs().tween(MotionDuration.Fast), label = "cache_usage")
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(4.dp).background(colors.onSurface.copy(alpha = 0.1f))
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }
        .drawBehind {
            val width = size.width * progress
            val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
            drawRect(colors.primary, Offset(start, 0f), Size(width, size.height))
        })
}

@Composable
private fun CacheSizeSlider(label: String, sizeMiB: Int, onSizeChanged: (Int) -> Unit) {
    val language = LocalAppLanguage.current
    val sizes = NetworkPlaybackCacheSizePolicy.sliderValues
    val selectedSizeIndex = remember(sizeMiB) { NetworkPlaybackCacheSizePolicy.sliderIndex(sizeMiB) }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val formattedSize = remember(sizeMiB, language) { formatNetworkPlaybackCacheSize(sizeMiB, language) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface)
            Text(formattedSize, style = MaterialTheme.typography.labelLarge, color = readableSecondaryTextColor())
        }
        SteppedSlider(selectedIndex = selectedSizeIndex, stepCount = sizes.size,
            onSelectedIndexChanged = { onSizeChanged(sizes[it]) },
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = formattedSize
                progressBarRangeInfo = ProgressBarRangeInfo(sizes[selectedSizeIndex].toFloat(),
                    sizes.first().toFloat()..sizes.last().toFloat(), sizes.size - 2)
                setProgress { value ->
                    if (!value.isFinite()) false else {
                        onSizeChanged(NetworkPlaybackCacheSizePolicy.normalize(value.roundToInt()))
                        true
                    }
                }
            })
    }
}
