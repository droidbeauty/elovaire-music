package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.getValue
import elovaire.music.droidbeauty.app.ui.motion.InlineActionMotionHost
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.nowPlayingStyleDescription
import elovaire.music.droidbeauty.app.ui.i18n.nowPlayingBarStyleCopy
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.InkText

@Composable
internal fun NowPlayingBarStyleScreen(
    selectedStyle: NowPlayingBarStyle,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onStyleSelected: (NowPlayingBarStyle) -> Unit,
) {
    val listState = rememberLazyListState()
    val copy = nowPlayingBarStyleCopy(LocalAppLanguage.current)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val topInset = backTopBarInset(maxWidth, copy.title)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .ensureSingleItemRubberBand(listState),
            contentPadding = PaddingValues(
                start = ElovaireSpacing.screenHorizontalPadding,
                top = topInset + ElovaireSpacing.detailListTopGap,
                end = ElovaireSpacing.screenHorizontalPadding,
                bottom = bottomPadding + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                StyleOptionCard(
                    title = copy.floating,
                    subtitle = nowPlayingStyleDescription(LocalAppLanguage.current, compact = false),
                    style = NowPlayingBarStyle.Floating,
                    selectedStyle = selectedStyle,
                    onClick = { onStyleSelected(NowPlayingBarStyle.Floating) },
                )
            }
            item {
                StyleOptionCard(
                    title = copy.compact,
                    subtitle = nowPlayingStyleDescription(LocalAppLanguage.current, compact = true),
                    style = NowPlayingBarStyle.Compact,
                    selectedStyle = selectedStyle,
                    onClick = { onStyleSelected(NowPlayingBarStyle.Compact) },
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
            topInset = topInset + 8.dp,
            bottomInset = bottomPadding + buttonNavigationScrollBoost(),
        )
    }
}

@Composable
private fun StyleOptionCard(
    title: String,
    subtitle: String,
    style: NowPlayingBarStyle,
    selectedStyle: NowPlayingBarStyle,
    onClick: () -> Unit,
) {
    val selected = style == selectedStyle
    val motionSpecs = rememberMotionSpecs()
    val shape = RoundedCornerShape(ElovaireRadii.module)
    val borderColor by animateColorAsState(targetValue = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    }, animationSpec = motionSpecs.tween(MotionDuration.Standard), label = "bar_style_border")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, borderColor, shape)
            .semantics { this.selected = selected }
            .elovaireClickable(role = Role.RadioButton, onClick = onClick)
            .padding(ElovaireSpacing.moduleInset),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .border(
                            width = 2.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    InlineActionMotionHost(visible = selected, surfaceId = "bar_style_selection") {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
            NowPlayingStylePreview(style = style)
        }
    }
}

@Composable
private fun NowPlayingStylePreview(style: NowPlayingBarStyle) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val previewBackground = MaterialTheme.colorScheme.background
    val previewSurface = MaterialTheme.colorScheme.surfaceVariant
    val previewText = if (darkTheme) Color.White else InkText
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(80.dp)
            .clip(RoundedCornerShape(ElovaireRadii.tile))
            .background(previewBackground),
    ) {
        if (style == NowPlayingBarStyle.Floating) {
            PreviewBar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(10.dp),
                surface = previewSurface,
                textColor = previewText,
                rounded = true,
            )
        } else {
            PreviewBar(
                modifier = Modifier
                    .align(Alignment.BottomCenter),
                surface = previewSurface,
                textColor = previewText,
                rounded = false,
            )
        }
    }
}

@Composable
private fun PreviewBar(
    modifier: Modifier,
    surface: Color,
    textColor: Color,
    rounded: Boolean,
) {
    val shape = if (rounded) RoundedCornerShape(ElovaireRadii.card) else RoundedCornerShape(0.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .background(surface),
    ) {
        if (!rounded) Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(MaterialTheme.colorScheme.primary),
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(if (rounded) ElovaireRadii.artworkSmall else ElovaireRadii.compactArtwork))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(textColor.copy(alpha = 0.78f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.4f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(textColor.copy(alpha = 0.38f)),
                )
            }
            val control = if (rounded) dockFallbackContentColor(surface) else textColor
            Box(
                Modifier.size(44.dp).then(if (rounded) Modifier.background(control.copy(alpha = 0.08f), CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (rounded) PlaybackProgressRing(control) { 0.35f }
                Icon(
                    painter = painterResource(id = R.drawable.ic_lucide_play),
                    contentDescription = null,
                    tint = control,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
