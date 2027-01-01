package elovaire.music.droidbeauty.app.ui.screens.common

import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.R
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import elovaire.music.droidbeauty.app.ui.theme.primaryText
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii

private class ControlledInput(initial: String) {
    val state = TextFieldState(initial, TextRange.Zero)
    var ownerValue = initial
    var reported by mutableStateOf(initial)
    var pendingAction by mutableStateOf<(() -> Unit)?>(null)

    fun reportEdit(onEdit: (String) -> Unit) {
        val text = state.text.toString()
        if (text != reported) {
            reported = text
            onEdit(text)
        }
    }

    fun clear() {
        pendingAction = null
        reported = ""
        state.clearText()
    }

    fun replace(value: String) {
        reported = value
        if (!state.text.contentEquals(value)) {
            state.edit {
                val previous = selection
                replace(0, length, value)
                selection = TextRange(previous.start.coerceAtMost(length), previous.end.coerceAtMost(length))
            }
        }
    }
}

@Composable
private fun rememberControlledInput(
    value: String,
    onValueChange: (String) -> Unit,
    allowDelayedUpdates: Boolean = false,
): ControlledInput {
    val input = remember { ControlledInput(value) }
    val onEdit by rememberUpdatedState(onValueChange)
    LaunchedEffect(input) {
        snapshotFlow { input.state.text }.collect { input.reportEdit(onEdit) }
    }
    // Search results can lag behind typing. Only a new owner value can replace pending text.
    val previous = if (allowDelayedUpdates) input.ownerValue else input.reported
    if (value != previous) {
        SideEffect {
            input.ownerValue = value
            if (value != input.reported) input.replace(value)
        }
    }
    return input
}

@Composable
internal fun rememberControlledTextField(value: String, onValueChange: (String) -> Unit): TextFieldState =
    rememberControlledInput(value, onValueChange).state

@Composable
private fun ControlledInput.keyboardAction(
    value: String,
    onValueChange: (String) -> Unit,
    handler: KeyboardActionHandler?,
): KeyboardActionHandler? {
    // An IME can commit text and send Done before the owner has recomposed with the final edit.
    pendingAction?.let { action ->
        SideEffect {
            pendingAction = null
            handler?.onKeyboardAction(action)
        }
    }
    if (handler == null) return null
    return KeyboardActionHandler { defaultAction ->
        if (state.text.contentEquals(value) && pendingAction == null) {
            handler.onKeyboardAction(defaultAction)
        } else {
            reportEdit(onValueChange)
            pendingAction = defaultAction
        }
    }
}

@Composable
internal fun EditorTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    secure: Boolean = false,
    compact: Boolean = false,
    @DrawableRes leadingIconResId: Int? = null,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val accent by animateColorAsState(
        targetValue = when {
            isError -> colors.error
            focused -> colors.primaryText
            else -> colors.onSurfaceVariant
        },
        animationSpec = rememberMotionSpecs().tween(MotionDuration.Fast),
        label = "editor_label",
    )
    val shape = RoundedCornerShape(ElovaireRadii.input)
    val field = rememberControlledInput(value, onValueChange)
    val action = field.keyboardAction(value, onValueChange, onKeyboardAction)
    val fieldModifier = modifier
        .alpha(if (enabled) 1f else 0.55f)
        .clip(shape)
        .background(colors.surfaceVariant)
        .border(1.dp, accent.copy(alpha = if (focused || isError) 0.58f else 0.09f), shape)
        .semantics { if (isError) error(label) }
    val style = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, fontWeight = FontWeight.Medium)
    val cursor = SolidColor(colors.primary)
    val decorator = TextFieldDecorator { input ->
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth()
                    .background(if (compact) Color.Transparent else accent.copy(alpha = if (focused) 0.11f else 0.065f))
                    .padding(horizontal = 12.dp)
                    .padding(top = if (compact) 8.dp else 5.dp, bottom = if (compact) 2.dp else 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leadingIconResId != null) {
                    Icon(
                        painterResource(leadingIconResId),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.padding(end = 6.dp).size(14.dp),
                    )
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = accent)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                .padding(top = if (compact) 0.dp else 13.dp, bottom = if (compact) 9.dp else 13.dp)) {
                if (value.isEmpty() && !placeholder.isNullOrEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                input()
            }
        }
    }
    if (secure) {
        BasicSecureTextField(
            state = field.state,
            modifier = fieldModifier,
            interactionSource = interaction,
            enabled = enabled,
            textStyle = style,
            cursorBrush = cursor,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = action,
            textObfuscationMode = TextObfuscationMode.Hidden,
            decorator = decorator,
        )
    } else {
        BasicTextField(
            state = field.state,
            modifier = fieldModifier,
            interactionSource = interaction,
            enabled = enabled,
            textStyle = style,
            cursorBrush = cursor,
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minLines, maxLines),
            keyboardOptions = keyboardOptions,
            onKeyboardAction = action,
            decorator = decorator,
        )
    }
}

@Composable
internal fun InlineInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    clearLabel: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int = R.drawable.ic_lucide_search,
    imeAction: ImeAction = ImeAction.Search,
    inputTransformation: InputTransformation? = null,
    onKeyboardAction: KeyboardActionHandler? = null,
) {
    val colors = MaterialTheme.colorScheme
    val motion = rememberMotionSpecs()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(ElovaireRadii.input)
    val frame by animateColorAsState(
        targetValue = if (focused) colors.primaryText.copy(alpha = 0.62f) else colors.outlineVariant,
        animationSpec = motion.tween(MotionDuration.Fast),
        label = "inline_input_focus",
    )
    val field = rememberControlledInput(value, onValueChange, allowDelayedUpdates = true)
    BasicTextField(
        state = field.state,
        inputTransformation = inputTransformation,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceVariant)
            .border(1.dp, frame, shape),
        interactionSource = interaction,
        enabled = enabled,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        onKeyboardAction = field.keyboardAction(value, onValueChange, onKeyboardAction),
        textStyle = MaterialTheme.typography.titleSmall.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        decorator = { input ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                    .padding(start = 16.dp, end = if (field.state.text.isEmpty()) 16.dp else 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(icon), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (field.state.text.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    input()
                }
                AnimatedVisibility(
                    visible = field.state.text.isNotEmpty(),
                    enter = fadeIn(animationSpec = motion.fadeIn()),
                    exit = fadeOut(animationSpec = motion.fadeOut()),
                ) {
                    Box(
                        Modifier.size(48.dp).elovaireClickable(enabled = enabled, role = Role.Button) {
                            field.clear()
                            onClear()
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_lucide_x),
                            contentDescription = clearLabel,
                            modifier = Modifier.background(colors.onSurface.copy(alpha = 0.09f), CircleShape)
                                .padding(6.dp).size(14.dp),
                            tint = colors.onSurface,
                        )
                    }
                }
            }
        },
    )
}
