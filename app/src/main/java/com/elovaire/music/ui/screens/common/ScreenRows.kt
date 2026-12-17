package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.navigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing

// On a solid page a tinted fill matches a uniform blur without an extra GPU layer.
@Composable
internal fun Modifier.groupedSurface(): Modifier {
    val shape = RoundedCornerShape(ElovaireRadii.module)
    val colors = MaterialTheme.colorScheme
    return clip(shape)
        .background(colors.surfaceVariant.copy(alpha = FrostOpacity))
        .border(Dp.Hairline, colors.outlineVariant, shape)
}

@Composable
internal fun DividerLine(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(with(LocalDensity.current) { 1.toDp() })
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
internal fun DetailListTopBar(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    actions: List<TopBarActionSpec> = emptyList(),
    sharedTopBarPriority: Int = 0,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val useSharedBackdrop = LocalUseSharedTopBarBackdrop.current
    if (useSharedBackdrop && !LocalRenderSharedTopBarContent.current) {
        RegisterSharedTopBar(
            SharedTopBarSpec.Detail(
                title = title,
                subtitle = subtitle,
                onBack = onBack,
                actions = actions,
            ),
            priority = sharedTopBarPriority,
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (useSharedBackdrop) 8f else 0f)
            .background(Color.Transparent),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        )
        if (!useSharedBackdrop) {
            FrostedTopBarBackground(
                darkTheme = darkTheme,
                modifier = Modifier.matchParentSize(),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = ElovaireSpacing.detailTopBarContentHeight)
                .padding(
                    start = if (showBack) 8.dp else ElovaireSpacing.screenHorizontalPadding,
                    end = 12.dp, top = 4.dp, bottom = 4.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) HeaderIconButton(
                iconResId = R.drawable.ic_lucide_chevron_left,
                contentDescription = navigationAccessibilityCopy(LocalAppLanguage.current).back,
                showBackground = false,
                onClick = onBack,
                modifier = Modifier.zIndex(1f),
            )
            DetailListTopBarTitle(
                title = title,
                subtitle = subtitle,
                modifier = Modifier
                    .zIndex(1f)
                    .weight(1f),
            )
            if (actions.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { action ->
                        HeaderIconButton(
                            iconResId = action.iconResId,
                            contentDescription = action.contentDescription,
                            showBackground = false,
                            enabled = action.enabled,
                            onClick = action.onClick,
                            modifier = Modifier.zIndex(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailListTopBarTitle(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
) {
    if (subtitle.isNullOrBlank()) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.CenterStart,
        ) {
            DetailListTopBarAnimatedTitle(
                title = title,
                label = "detailTopBarTitleOnly",
            )
        }
    } else {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            DetailListTopBarAnimatedTitle(
                title = title,
                label = "detailTopBarTitleWithSubtitle",
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailListTopBarAnimatedTitle(
    title: String,
    label: String,
) {
    val motionTransitions = rememberMotionTransitions()
    AnimatedContent(
        targetState = title,
        transitionSpec = { motionTransitions.topBarTextForwardTransform() },
        label = label,
    ) { currentTitle ->
        Text(
            text = currentTitle,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
