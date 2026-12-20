package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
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
    val navigationInset = navigationBarInsetDp()
    val language = LocalAppLanguage.current
    val copy = remember(language) { commonUiCopy(language) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(ElovaireSpacing.bottomNavigationBodyHeight + navigationInset),
    ) {
        val measurer = rememberTextMeasurer()
        val labelStyle = MaterialTheme.typography.labelMedium
        val available = with(LocalDensity.current) { (maxWidth - 16.dp).toPx() / destinations.size.coerceAtLeast(1) - 8.dp.toPx() }
        val labelsFit = LocalDensity.current.fontScale <= 1.25f && remember(measurer, labelStyle, copy, available) {
            listOf(copy.home, copy.library, copy.playlists, copy.search).all {
                measurer.measure(it, style = labelStyle, maxLines = 1).size.width <= available
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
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
                    .padding(horizontal = 8.dp)
                    .selectableGroup()
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { destination ->
                    BottomNavigationItemButton(
                        modifier = Modifier.weight(1f),
                        showLabel = labelsFit,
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
    showLabel: Boolean = false,
) {
    val motionSpecs = rememberMotionSpecs()
    val interactionSource = rememberElovaireInteractionSource()
    val selectionProgress = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (suppressEnterAnimation) {
            motionSpecs.tween(durationMillis = 0)
        } else {
            motionSpecs.refinedEnter(MotionDuration.Standard)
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
        Column(
            modifier = Modifier
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = 0.68f + 0.32f * selectionProgress.value
                }
                .clearAndSetSemantics {
                    this.contentDescription = contentDescription
                    this.testTag = testTag
                    testTagsAsResourceId = true
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painter = painterResource(id = iconResId),
                contentDescription = null,
                tint = baseTint,
                modifier = Modifier.size(22.dp).graphicsLayer {
                    val progress = selectionProgress.value
                    scaleX = 0.92f + 0.08f * progress
                    scaleY = scaleX
                    translationY = -progress * 1.5.dp.toPx()
                },
            )
            if (showLabel) {
                Text(
                    text = contentDescription,
                    style = MaterialTheme.typography.labelMedium,
                    color = baseTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
