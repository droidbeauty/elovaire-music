package elovaire.music.droidbeauty.app.ui.screens.common

import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.ui.screens.DynamicBackdropSurface
import elovaire.music.droidbeauty.app.ui.screens.rememberAnchoredMenu
import elovaire.music.droidbeauty.app.ui.screens.blurSurfaceBorderColor
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.heading
import elovaire.music.droidbeauty.app.ui.theme.InkText
import kotlin.math.max
import kotlin.math.min



internal fun Set<Long>.toggleSelection(id: Long): Set<Long> {
    return if (id in this) this - id else this + id
}


@Composable
internal fun SortOptionsPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    var shouldRender by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) shouldRender = true
    }
    if (!shouldRender) return

    val positionProvider = rememberAnchoredMenu(sort = true)
    val density = LocalDensity.current
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        PopupCardMotionHost(
            surfaceId = "common.sort_options",
            visible = expanded,
            onExitFinished = { shouldRender = false },
        ) {
            DynamicBackdropSurface(
                modifier = with(density) {
                    Modifier.width(positionProvider.widthPx.toDp()).heightIn(max = positionProvider.heightPx.toDp())
                },
                shape = RoundedCornerShape(ElovaireRadii.card),
                borderColor = blurSurfaceBorderColor(),
            ) {
                Box(Modifier.verticalScroll(rememberScrollState())) { content() }
            }
        }
    }
}

@Composable
internal fun readableSecondaryTextColor(): Color {
    return MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun secondaryBodyTextStyle(): TextStyle = MaterialTheme.typography.bodyMedium

@Composable
internal fun readableMutedIconColor(): Color {
    return if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        InkText.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    }
}

@Composable
internal fun readableCardSurfaceColor(): Color {
    return MaterialTheme.colorScheme.surface.copy(alpha = FrostOpacity)
}

@Composable
internal fun SectionTitleRow(
    title: String,
    subtitle: String? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            style = if (compact) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.headlineMedium
            },
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = if (compact) {
                    MaterialTheme.typography.labelLarge
                } else {
                    secondaryBodyTextStyle()
                },
                color = readableSecondaryTextColor(),
            )
        }
    }
}

@Composable
internal fun homeModuleTitleStyle(): TextStyle = MaterialTheme.typography.titleMedium

@Composable
internal fun MutedSectionHeader(
    title: String,
    iconResId: Int,
    onClick: (() -> Unit)? = null,
    titleStyle: TextStyle? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
            .then(if (onClick != null) Modifier.elovaireClickable(onClick = onClick).heightIn(min = 40.dp) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = iconResId),
                contentDescription = null,
                tint = readableMutedIconColor(),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = title,
                style = titleStyle ?: homeModuleTitleStyle(),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (onClick != null) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.74f),
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
            )
        }
    }
}

@Composable
internal fun MediaEmptyState(
    icon: Int,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.widthIn(max = 320.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(52.dp).background(colors.surfaceContainer, RoundedCornerShape(ElovaireRadii.module)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() })
        Text(message, style = secondaryBodyTextStyle(), color = readableSecondaryTextColor(),
            textAlign = TextAlign.Center)
    }
}
