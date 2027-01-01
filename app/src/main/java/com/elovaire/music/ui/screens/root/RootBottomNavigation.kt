package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.interaction.consumePointersWithoutSemantics
import elovaire.music.droidbeauty.app.ui.interaction.elovairePressScale
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.InkText

private val ActiveTabIconSize = 22.dp
private val InactiveTabIconSize = 20.dp

@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun BottomNavigationBar(
    currentRoute: String,
    suppressEnterAnimation: Boolean,
    destinations: List<TopLevelDestination>,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val iconColor = if (darkTheme) Color.White else InkText
    val language = LocalAppLanguage.current
    val copy = remember(language) { commonUiCopy(language) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bottomNavigationOccupiedHeight()),
    ) {
        BottomNavigationHazeBackground(
            darkTheme = darkTheme,
            modifier = Modifier
                .matchParentSize()
                .consumePointersWithoutSemantics(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ElovaireSpacing.bottomNavigationBodyHeight)
                // Each slot loses 2dp of icon width and 2dp of space between icons.
                .padding(horizontal = 16.dp + 2.dp * destinations.size)
                .selectableGroup()
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            destinations.forEach { destination ->
                BottomNavigationItemButton(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    inBottomBar = true,
                    iconResId = destination.iconResId,
                    contentDescription = when (destination.route) {
                        HOME_ROUTE -> copy.home
                        ALBUMS_ROUTE -> copy.library
                        PLAYLISTS_ROUTE -> copy.playlists
                        SEARCH_ROUTE -> copy.search
                        else -> destination.contentDescription
                    },
                    baseTint = iconColor,
                    suppressEnterAnimation = suppressEnterAnimation,
                    selected = currentRoute == destination.route,
                    testTag = "bottom_nav_${destination.route}",
                    onClickAction = { onNavigate(destination.route) },
                )
            }
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun BottomNavigationHazeBackground(
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    FrostedTopBarBackground(
        darkTheme = darkTheme,
        edge = ProgressiveChromeEdge.Bottom,
        flatOverlay = false,
        showEdgeLine = true,
        modifier = modifier,
    )
}

@Composable
internal fun BottomNavigationItemButton(
    iconResId: Int,
    contentDescription: String,
    baseTint: Color,
    suppressEnterAnimation: Boolean,
    selected: Boolean,
    testTag: String,
    onClickAction: () -> Unit,
    modifier: Modifier = Modifier,
    inBottomBar: Boolean = false,
) {
    val motionSpecs = rememberMotionSpecs()
    val interactionSource = rememberElovaireInteractionSource()
    val selectionProgress = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (suppressEnterAnimation) {
            motionSpecs.tween(durationMillis = 0)
        } else {
            motionSpecs.refinedEnter(MotionDuration.TabSelection)
        },
        label = "BottomNavItemSelectionProgress",
    )

    Box(
        modifier = modifier
            .size(56.dp)
            .elovairePressScale(
                animationSpec = motionSpecs.chromeRelease(),
                interactionSource = interactionSource,
                label = "${contentDescription}_bottom_nav_scale",
            )
            .clip(RoundedCornerShape(ElovaireRadii.tile))
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClickAction,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = null,
            tint = baseTint,
            modifier = Modifier
                .size(if (inBottomBar) ActiveTabIconSize else 22.dp)
                .graphicsLayer {
                    val progress = selectionProgress.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = 0.68f + 0.32f * progress
                    if (inBottomBar) {
                        val restingScale = InactiveTabIconSize / ActiveTabIconSize
                        scaleX = restingScale + (1f - restingScale) * progress
                        scaleY = scaleX
                    } else {
                        scaleX = 0.92f + 0.08f * progress
                        scaleY = scaleX
                        translationY = -progress * 1.5.dp.toPx()
                    }
                }
                .clearAndSetSemantics {
                    this.contentDescription = contentDescription
                    this.testTag = testTag
                    testTagsAsResourceId = true
                },
        )
    }
}
