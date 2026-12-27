package elovaire.music.droidbeauty.app.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.MotionScale
import elovaire.music.droidbeauty.app.ui.motion.elovaireContentChangeMotion
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.theme.DestructiveRed
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii

@Composable
internal fun popupRemovalTint(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.surface.luminance() < 0.5f) lerp(DestructiveRed, colors.onSurface, 0.3f) else DestructiveRed
}

@Composable
internal fun PopupIconButton(
    @DrawableRes iconResId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    HeaderIconButton(
        iconResId = iconResId,
        contentDescription = contentDescription,
        modifier = modifier,
        compact = true,
        tint = if (destructive) popupRemovalTint() else MaterialTheme.colorScheme.onSurface,
        onClick = onClick,
    )
}

@Composable
internal fun PopupActions(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// Keep a single interactive page mounted, including during rapid reversals.
@Composable
internal fun Modifier.popupStepMotion(step: Any): Modifier =
    animateContentSize(rememberMotionSpecs().contentSize(), alignment = Alignment.BottomCenter)
        .elovaireContentChangeMotion(step)

@Composable
internal fun PopupConfirmButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val source = rememberElovaireInteractionSource()
    Button(
        onClick = onClick,
        interactionSource = source,
        modifier = modifier.elovaireActionBump(
            enabled = enabled,
            pressedScale = if (destructive) MotionScale.DestructivePressed else MotionScale.PrimaryPressed,
            interactionSource = source,
            label = "popup_confirm_press",
        ),
        enabled = enabled,
        shape = RoundedCornerShape(ElovaireRadii.pill),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (destructive) DestructiveRed else MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}
