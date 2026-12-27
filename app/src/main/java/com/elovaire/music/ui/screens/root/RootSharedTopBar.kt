package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.navigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.interaction.consumePointersWithoutSemantics
import elovaire.music.droidbeauty.app.ui.interaction.elovairePressScale
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedContent
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp

internal val LocalSharedTopBarController = compositionLocalOf<SharedTopBarController?> { null }
internal val LocalRenderSharedTopBarContent = compositionLocalOf { false }
internal val LocalSharedBackIconPainter = compositionLocalOf<Painter?> { null }
internal val LocalSharedTopMenuIconPainter = compositionLocalOf<Painter?> { null }

internal data class TopBarActionSpec(
    @DrawableRes val iconResId: Int,
    val contentDescription: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
)

private data class SharedTopBarActionVisual(
    val slot: Int,
    @DrawableRes val iconResId: Int,
    val contentDescription: String,
)

internal enum class TopBarMotionDirection {
    Forward,
    Back,
    Lateral,
}

internal sealed interface SharedTopBarSpec {
    data class Unified(
        val title: String,
        val showSettings: Boolean,
        @DrawableRes val supplementalActionIconResId: Int? = null,
        val supplementalActionContentDescription: String? = null,
        val onSupplementalAction: (() -> Unit)? = null,
        val onOpenMenu: () -> Unit,
    ) : SharedTopBarSpec

    data class Back(
        val title: String,
        val onBack: () -> Unit,
        val centeredTitle: Boolean = false,
        val actions: List<TopBarActionSpec> = emptyList(),
        val mirrorBackInRtl: Boolean = false,
        val compactTitleLineHeight: Boolean = false,
    ) : SharedTopBarSpec

    data class Detail(
        val title: String,
        val subtitle: String?,
        val onBack: () -> Unit,
        val actions: List<TopBarActionSpec> = emptyList(),
    ) : SharedTopBarSpec
}

internal fun SharedTopBarSpec.visualSignature(): String {
    return when (this) {
        is SharedTopBarSpec.Unified -> "unified"
        is SharedTopBarSpec.Back -> "back:$centeredTitle"
        is SharedTopBarSpec.Detail -> "detail"
    }
}

internal fun topBarMotionDirection(
    initial: SharedTopBarSpec,
    target: SharedTopBarSpec,
): TopBarMotionDirection {
    val initialDepth = initial.topBarDepth()
    val targetDepth = target.topBarDepth()
    return when {
        targetDepth > initialDepth -> TopBarMotionDirection.Forward
        targetDepth < initialDepth -> TopBarMotionDirection.Back
        else -> TopBarMotionDirection.Lateral
    }
}

private fun SharedTopBarSpec.topBarDepth(): Int = when (this) {
    is SharedTopBarSpec.Unified -> 0
    is SharedTopBarSpec.Back -> 1
    is SharedTopBarSpec.Detail -> 2
}

internal data class SharedTopBarRegistration(
    val id: Any,
    val spec: SharedTopBarSpec,
    val priority: Int,
)

internal class SharedTopBarController {
    var registration by mutableStateOf<SharedTopBarRegistration?>(null)

    fun register(registration: SharedTopBarRegistration) {
        val current = this.registration
        if (current == null || registration.priority >= current.priority) {
            this.registration = registration
        }
    }

    fun unregister(registrationId: Any) {
        if (registration?.id == registrationId) {
            registration = null
        }
    }
}

@Composable
internal fun RegisterSharedTopBar(
    spec: SharedTopBarSpec,
    priority: Int = 0,
) {
    val controller = LocalSharedTopBarController.current ?: return
    val registrationId = remember { Any() }
    SideEffect {
        controller.register(SharedTopBarRegistration(
            id = registrationId,
            spec = spec,
            priority = priority,
        ))
    }
    DisposableEffect(controller, registrationId) {
        onDispose {
            controller.unregister(registrationId)
        }
    }
}

// Use identical metrics for the reserved inset, local headers and shared chrome.
@Composable
private fun backTitleStyle(compact: Boolean) = if (compact) {
    MaterialTheme.typography.titleLarge.copy(lineHeight = elovaireScaledSp(25f), lineBreak = LineBreak.Simple)
} else {
    MaterialTheme.typography.headlineMedium
}

@Composable
internal fun backTopBarInset(width: Dp, title: String, actionCount: Int = 0): Dp {
    val baseTopInset = topBarOccupiedHeight()
    val titleStyle = backTitleStyle(compact = true)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Back button, horizontal padding, two row gaps and the trailing action slots.
    val chromeWidth = 88.dp + (56.dp * actionCount - 8.dp).coerceAtLeast(0.dp)
    val titleWidth = with(density) { (width - chromeWidth).coerceAtLeast(0.dp).roundToPx() }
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
internal fun PinnedBackTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    centeredTitle: Boolean = false,
    actions: List<TopBarActionSpec> = emptyList(),
    mirrorBackInRtl: Boolean = false,
    compactTitleLineHeight: Boolean = false,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val mirrorBack = mirrorBackInRtl && LocalLayoutDirection.current == LayoutDirection.Rtl
    val useSharedBackdrop = LocalUseSharedTopBarBackdrop.current
    if (useSharedBackdrop && !LocalRenderSharedTopBarContent.current) {
        RegisterSharedTopBar(
            SharedTopBarSpec.Back(
                title = title,
                onBack = onBack,
                centeredTitle = centeredTitle,
                actions = actions,
                mirrorBackInRtl = mirrorBackInRtl,
                compactTitleLineHeight = compactTitleLineHeight,
            ),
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
                .consumePointersWithoutSemantics(),
        )
        if (!useSharedBackdrop) {
            FrostedTopBarBackground(
                darkTheme = darkTheme,
                modifier = Modifier.matchParentSize(),
            )
        }
        if (centeredTitle) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
                    .then(if (compactTitleLineHeight) Modifier.heightIn(min = 40.dp) else Modifier.height(40.dp)),
            ) {
                HeaderIconButton(
                    iconResId = R.drawable.ic_lucide_chevron_left,
                    contentDescription = navigationAccessibilityCopy(LocalAppLanguage.current).back,
                    showBackground = false,
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .zIndex(1f)
                        .then(if (mirrorBack) Modifier.graphicsLayer { scaleX = -1f } else Modifier),
                )
                Text(
                    text = title,
                    style = backTitleStyle(compactTitleLineHeight),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = backTitleMaxLines(compactTitleLineHeight),
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .zIndex(1f)
                        .padding(horizontal = 64.dp),
                )
                TopBarActions(
                    actions = actions,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderIconButton(
                    iconResId = R.drawable.ic_lucide_chevron_left,
                    contentDescription = navigationAccessibilityCopy(LocalAppLanguage.current).back,
                    showBackground = false,
                    onClick = onBack,
                    modifier = Modifier.zIndex(1f)
                        .then(if (mirrorBack) Modifier.graphicsLayer { scaleX = -1f } else Modifier),
                )
                Box(
                    modifier = Modifier
                        .zIndex(1f)
                        .weight(1f)
                        .then(if (compactTitleLineHeight) Modifier.heightIn(min = 40.dp) else Modifier.height(40.dp)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = title,
                        style = backTitleStyle(compactTitleLineHeight),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = backTitleMaxLines(compactTitleLineHeight),
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TopBarActions(actions)
            }
        }
    }
}

private fun backTitleMaxLines(compactTitleLineHeight: Boolean): Int =
    if (compactTitleLineHeight) Int.MAX_VALUE else 1

@Composable
private fun TopBarActions(
    actions: List<TopBarActionSpec>,
    modifier: Modifier = Modifier,
) {
    AnimatedSharedTopBarActions(actions = actions, modifier = modifier)
}

@Composable
private fun AnimatedSharedTopBarActions(
    actions: List<TopBarActionSpec>,
    modifier: Modifier = Modifier,
) {
    val motionTransitions = rememberMotionTransitions()
    val latestActions by rememberUpdatedState(actions)
    val visualActions = remember(actions) {
        actions.mapIndexed { index, action ->
            SharedTopBarActionVisual(
                slot = index,
                iconResId = action.iconResId,
                contentDescription = action.contentDescription,
            )
        }
    }
    ElovaireAnimatedContent(
        targetState = visualActions,
        modifier = modifier,
        transitionSpec = { motionTransitions.topBarActionSwapTransform() },
        contentKey = { it },
        label = "SharedTopBarActionSwap",
    ) { currentVisualActions ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            currentVisualActions.forEach { visual ->
                val currentAction = latestActions.getOrNull(visual.slot)
                val isAuthoritative = currentAction?.let {
                    it.iconResId == visual.iconResId &&
                        it.contentDescription == visual.contentDescription
                } == true
                HeaderIconButton(
                    iconResId = visual.iconResId,
                    contentDescription = visual.contentDescription,
                    enabled = isAuthoritative && currentAction.enabled,
                    showBackground = false,
                    onClick = { if (isAuthoritative && currentAction.enabled) currentAction.onClick.invoke() },
                )
            }
        }
    }
}

@Composable
internal fun SharedTopBarOverlay(
    spec: SharedTopBarSpec,
    modifier: Modifier = Modifier,
) {
    val motionTransitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val language = LocalAppLanguage.current
    val mirrorSharedBack = (spec as? SharedTopBarSpec.Back)?.mirrorBackInRtl == true &&
        LocalLayoutDirection.current == LayoutDirection.Rtl
    val copy = remember(language) { rootUiCopy(language) }
    val currentSpec by rememberUpdatedState(spec)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Transparent),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .consumePointersWithoutSemantics(),
        )
        ElovaireAnimatedContent(
            targetState = spec,
            transitionSpec = {
                when (topBarMotionDirection(initialState, targetState)) {
                    TopBarMotionDirection.Forward -> motionTransitions.sharedTopBarForwardTransform()
                    TopBarMotionDirection.Back -> motionTransitions.sharedTopBarBackTransform()
                    TopBarMotionDirection.Lateral -> motionTransitions.sharedTopBarForwardTransform()
                }
            },
            contentKey = { it.visualSignature() },
            label = "SharedTopBarOverlayContent",
        ) { currentSpec ->
            when (currentSpec) {
                is SharedTopBarSpec.Unified -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = ElovaireSpacing.screenHorizontalPadding, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            ElovaireAnimatedContent(
                                targetState = currentSpec.title,
                                modifier = Modifier.fillMaxWidth(),
                                transitionSpec = {
                                    motionTransitions.topBarTextForwardTransform()
                                },
                                label = "SharedTopBarUnifiedTitle",
                            ) { currentTitle ->
                                if (currentTitle == copy.appName) {
                                    ElovaireWordmark(compact = true)
                                } else {
                                    Text(
                                        text = currentTitle,
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (currentSpec.showSettings) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AnimatedSharedTopBarActions(
                                    actions = if (currentSpec.supplementalActionIconResId != null && currentSpec.onSupplementalAction != null) {
                                        listOf(
                                            TopBarActionSpec(
                                                iconResId = currentSpec.supplementalActionIconResId,
                                                contentDescription = currentSpec.supplementalActionContentDescription ?: "Action",
                                                onClick = currentSpec.onSupplementalAction,
                                            ),
                                        )
                                    } else {
                                        emptyList()
                                    },
                                )
                                HeaderIconButton(
                                    iconResId = R.drawable.ic_lucide_menu,
                                    contentDescription = navigationAccessibilityCopy(language).menu,
                                    showBackground = false,
                                    onClick = currentSpec.onOpenMenu,
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.size(48.dp))
                        }
                    }
                }

                is SharedTopBarSpec.Back -> {
                    val compact = currentSpec.compactTitleLineHeight
                    val titleHeight = if (compact) Modifier.heightIn(min = 40.dp) else Modifier.height(40.dp)
                    val titleStyle = backTitleStyle(compact)
                    if (currentSpec.centeredTitle) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
                                .then(titleHeight),
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 64.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                ElovaireAnimatedContent(
                                    targetState = currentSpec.title,
                                    transitionSpec = {
                                        motionTransitions.topBarTextForwardTransform()
                                    },
                                    label = "SharedTopBarBackCenteredTitle",
                                ) { currentTitle ->
                                    Text(
                                        text = currentTitle,
                                        style = titleStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = backTitleMaxLines(compact),
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            AnimatedSharedTopBarActions(
                                actions = currentSpec.actions,
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Spacer(modifier = Modifier.size(48.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(titleHeight),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                ElovaireAnimatedContent(
                                    targetState = currentSpec.title,
                                    transitionSpec = {
                                        motionTransitions.topBarTextForwardTransform()
                                    },
                                    label = "SharedTopBarBackTitle",
                                ) { currentTitle ->
                                    Text(
                                        text = currentTitle,
                                        style = titleStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = backTitleMaxLines(compact),
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            AnimatedSharedTopBarActions(currentSpec.actions)
                        }
                    }
                }

                is SharedTopBarSpec.Detail -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(modifier = Modifier.size(48.dp))
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            ElovaireAnimatedContent(
                                targetState = currentSpec.title,
                                transitionSpec = { motionTransitions.topBarTextForwardTransform() },
                                label = "SharedTopBarDetailTitle",
                            ) { currentTitle ->
                                Text(
                                    text = currentTitle,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = elovaireScaledSp(19f),
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!currentSpec.subtitle.isNullOrBlank()) {
                                Text(
                                    text = currentSpec.subtitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (currentSpec.actions.isNotEmpty()) {
                            AnimatedSharedTopBarActions(currentSpec.actions)
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = spec !is SharedTopBarSpec.Unified,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 8.dp, top = 6.dp)
                .offset(y = if (spec is SharedTopBarSpec.Back && spec.centeredTitle) (-4).dp else 0.dp),
            enter = fadeIn(animationSpec = motionSpecs.fadeIn()),
            exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
            label = "SharedTopBarBackButton",
        ) {
            HeaderIconButton(
                iconResId = R.drawable.ic_lucide_chevron_left,
                contentDescription = navigationAccessibilityCopy(language).back,
                enabled = spec !is SharedTopBarSpec.Unified,
                showBackground = false,
                modifier = if (mirrorSharedBack) Modifier.graphicsLayer { scaleX = -1f } else Modifier,
                onClick = {
                    when (val latest = currentSpec) {
                        is SharedTopBarSpec.Back -> latest.onBack()
                        is SharedTopBarSpec.Detail -> latest.onBack()
                        is SharedTopBarSpec.Unified -> Unit
                    }
                },
            )
        }
    }
}

@Composable
internal fun HeaderIconButton(
    iconResId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showBackground: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val diameter = if (compact) 32.dp else 40.dp
    val colors = MaterialTheme.colorScheme
    val fill = when {
        !showBackground -> Color.Transparent
        !enabled -> colors.surfaceVariant.copy(alpha = 0.32f)
        !compact -> colors.surfaceVariant.copy(alpha = 0.58f)
        else -> colors.surfaceVariant
    }
    val motionSpecs = rememberMotionSpecs()
    val interactionSource = rememberElovaireInteractionSource()
    val sharedBackPainter = LocalSharedBackIconPainter.current
    val sharedTopMenuPainter = LocalSharedTopMenuIconPainter.current
    val iconPainter = when {
        iconResId == R.drawable.ic_lucide_chevron_left && sharedBackPainter != null -> sharedBackPainter
        iconResId == R.drawable.ic_lucide_menu && sharedTopMenuPainter != null -> sharedTopMenuPainter
        else -> painterResource(id = iconResId)
    }
    Box(
        modifier = modifier
            .size(48.dp)
            .elovairePressScale(
                enabled = enabled,
                animationSpec = motionSpecs.chromeRelease(),
                interactionSource = interactionSource,
                label = "${contentDescription}_header_scale",
            )
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(diameter)
                .clip(CircleShape)
                .background(fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = iconPainter,
                contentDescription = contentDescription,
                tint = tint.copy(alpha = if (enabled) 1f else 0.35f),
                modifier = Modifier.size(diameter / 2),
            )
        }
    }
}
