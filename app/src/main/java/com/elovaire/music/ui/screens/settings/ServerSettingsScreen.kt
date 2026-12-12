package elovaire.music.droidbeauty.app.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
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
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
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
internal fun ServerSettingsScreen(actions: ServerSettingsActions, bottomPadding: Dp, onBack: () -> Unit) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { serverSettingsCopy(language) }
    val folders = remember(language) { libraryFoldersCopy(language) }
    val enabled by actions.cacheEnabled.collectAsStateWithLifecycle()
    val sizeMiB by actions.cacheSizeMiB.collectAsStateWithLifecycle()
    val sizes = NetworkPlaybackCacheSizePolicy.sliderValues
    val selectedSizeIndex = remember(sizeMiB) { NetworkPlaybackCacheSizePolicy.sliderIndex(sizeMiB) }
    val listState = rememberElovaireLazyListState("server_settings")
    val context = LocalContext.current
    val navigationInset = navigationBarInsetDp()
    val model: ServerSettingsViewModel = viewModel(factory = remember(actions) { ServerSettingsViewModel.factory(actions) })
    val cacheState by model.cacheState.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val topInset = serverSettingsTopInset(maxWidth, copy.title)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(top = topInset, bottom = navigationInset)
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(start = ElovaireSpacing.screenHorizontalPadding,
                top = ElovaireSpacing.sectionVerticalGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + buttonNavigationScrollBoost() + ElovaireSpacing.scrollTailPadding),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.sectionVerticalGap),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    SettingToggleRow(copy.cache, copy.cacheDescription, enabled, actions::setCacheEnabled,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val formattedSize = remember(sizeMiB, language) { formatNetworkPlaybackCacheSize(sizeMiB, language) }
                        Text(copy.size, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(formattedSize, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                        SteppedSlider(selectedIndex = selectedSizeIndex, stepCount = sizes.size,
                            onSelectedIndexChanged = { actions.setCacheSizeMiB(sizes[it]) },
                            mirrorTouchInRtl = true,
                            modifier = Modifier.semantics {
                                contentDescription = copy.size
                                stateDescription = formattedSize
                                progressBarRangeInfo = ProgressBarRangeInfo(sizes[selectedSizeIndex].toFloat(),
                                    sizes.first().toFloat()..sizes.last().toFloat(), sizes.size - 2)
                                setProgress { value ->
                                    if (!value.isFinite()) false else {
                                        actions.setCacheSizeMiB(NetworkPlaybackCacheSizePolicy.normalize(value.roundToInt()))
                                        true
                                    }
                                }
                            })
                    }
                    ServerCacheActionRow(title = copy.used,
                        subtitle = when {
                            cacheState.failed -> copy.unavailable
                            cacheState.usageBytes != null -> Formatter.formatShortFileSize(context, cacheState.usageBytes ?: 0L)
                            else -> updateActionCopy(language).checking
                        }, actionLabel = folders.refresh, onAction = model::refresh,
                        enabled = !cacheState.clearing && !cacheState.measuring,
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
                    ServerCacheActionRow(title = copy.clear, subtitle = if (cacheState.clearing) copy.clearing else copy.clearDescription,
                        actionLabel = copy.clear, onAction = { confirmClear = true },
                        enabled = !cacheState.clearing && !cacheState.measuring,
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
        PinnedBackTopBar(title = copy.title, onBack = onBack, modifier = Modifier.align(Alignment.TopCenter),
            mirrorBackInRtl = true, compactTitleLineHeight = true)
        FastScrollbar(state = listState, topInset = topInset + ElovaireSpacing.sectionVerticalGap,
            bottomInset = bottomPadding + buttonNavigationScrollBoost() + navigationInset)
    }

    if (confirmClear) Dialog(onDismissRequest = { confirmClear = false }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DynamicBackdropSurface(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                shape = RoundedCornerShape(ElovaireRadii.card), overlayAlpha = 0.95f,
                borderColor = blurSurfaceBorderColor()) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(copy.clear, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(copy.clearDescription, modifier = Modifier.testTag("clear_server_cache_explanation"),
                        style = MaterialTheme.typography.bodyMedium, color = readableSecondaryTextColor())
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        val colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                        TextButton(onClick = { confirmClear = false }, colors = colors) { Text(uiPhrase(language, UiPhrase.Cancel)) }
                        TextButton(onClick = {
                            confirmClear = false
                            model.clear()
                        }, modifier = Modifier.testTag("confirm_clear_server_cache"), colors = colors) { Text(copy.clear) }
                    }
                }
            }
        }
    }
}

@Composable
private fun serverSettingsTopInset(width: Dp, title: String): Dp {
    val baseTopInset = topBarOccupiedHeight()
    val titleFontSize = elovaireScaledSp(25f)
    val titleStyle = MaterialTheme.typography.displayLarge.copy(fontSize = titleFontSize, lineHeight = titleFontSize)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // The back button, row gaps, and horizontal padding occupy 92 dp.
    val titleWidth = with(density) { (width - 92.dp).coerceAtLeast(0.dp).roundToPx() }
    val titleLayout = textMeasurer.measure(
        text = title,
        style = titleStyle,
        maxLines = Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        constraints = Constraints(maxWidth = titleWidth),
    )
    return baseTopInset + with(density) { (titleLayout.size.height.toDp() - 40.dp).coerceAtLeast(0.dp) }
}

@Composable
private fun ServerCacheActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val effectiveTextSize = MaterialTheme.typography.bodyLarge.fontSize.value * LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        if (maxWidth < 360.dp || effectiveTextSize > 22f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                SettingActionButton(actionLabel, onAction, enabled, modifier = Modifier.align(Alignment.End))
            }
        } else {
            SettingActionRow(title, subtitle, actionLabel, onAction = onAction,
                modifier = Modifier.fillMaxWidth(), enabled = enabled)
        }
    }
}
