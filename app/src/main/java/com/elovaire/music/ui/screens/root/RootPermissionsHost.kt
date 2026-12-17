package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.initialConfigurationCopy
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedVisibility
import elovaire.music.droidbeauty.app.ui.motion.LocalMotionRuntime
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.InkText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun FirstLaunchPermissionLoadingScreen(
    step: InitialConfigurationStep,
    onRequestPermission: () -> Unit,
    onChooseOnlineServices: (Boolean) -> Unit,
    onEnjoySequenceComplete: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val permissionCopy = rootUiCopy(language)
    val configurationCopy = initialConfigurationCopy(language)
    val spinnerColor = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        InkText
    } else {
        Color.White
    }
    val motionRuntime = LocalMotionRuntime.current
    val motionSpecs = rememberMotionSpecs()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val currentOnEnjoySequenceComplete by rememberUpdatedState(onEnjoySequenceComplete)
    val firstVideoFrameRendered = remember { CompletableDeferred<Unit>() }
    RootSystemBarEffect(
        darkTheme = backgroundColor.luminance() < 0.5f,
        showPlayerOverlay = false,
        playerBackdropColor = backgroundColor,
    )
    var showVideoModule by remember { mutableStateOf(false) }
    var showConfigurationStack by remember { mutableStateOf(false) }
    val rotationDegrees = if (step == InitialConfigurationStep.EnjoyMusic && !motionRuntime.reduceMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "first_launch_configuration_spinner")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = motionSpecs.tween(
                    durationMillis = 1_500,
                    easing = androidx.compose.animation.core.LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "first_launch_configuration_spinner_rotation",
        )
    } else {
        null
    }
    LaunchedEffect(step) {
        if (step == InitialConfigurationStep.EnjoyMusic) {
            withContext(kotlinx.coroutines.Dispatchers.Default) { delay(2_500L) }
            currentOnEnjoySequenceComplete()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val statusBarInset = statusBarInsetDp()
        val centeredWordmarkOffset = with(density) {
            (maxHeight / 2f - statusBarInset - 40.dp - 14.sp.toDp())
                .coerceAtLeast(0.dp)
                .toPx()
        }
        val wordmarkOffset = remember(centeredWordmarkOffset) { Animatable(centeredWordmarkOffset) }
        LaunchedEffect(wordmarkOffset, motionRuntime.reduceMotion) {
            if (motionRuntime.reduceMotion) {
                wordmarkOffset.snapTo(0f)
            } else {
                delay(120L)
                wordmarkOffset.animateTo(
                    targetValue = 0f,
                    animationSpec = motionSpecs.tween(
                        durationMillis = 520,
                        easing = MotionEasing.RefinedDecelerate,
                    ),
                )
            }
            delay(if (motionRuntime.reduceMotion) 0L else 80L)
            showVideoModule = true
        }
        LaunchedEffect(showVideoModule, firstVideoFrameRendered) {
            if (showVideoModule) {
                withContext(Dispatchers.Default) {
                    withTimeoutOrNull(VIDEO_FIRST_FRAME_TIMEOUT_MS) {
                        firstVideoFrameRendered.await()
                    }
                    delay(CONFIGURATION_STACK_VIDEO_LEAD_MS)
                }
                showConfigurationStack = true
            }
        }
        ElovaireAnimatedVisibility(
            visible = showVideoModule,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(maxHeight * 0.5f + 90.dp),
            enter = fadeIn(
                animationSpec = motionSpecs.tween(
                    durationMillis = VIDEO_INTRO_DURATION_MS.toInt(),
                    easing = MotionEasing.FadeIn,
                ),
            ) + slideInVertically(
                animationSpec = motionSpecs.tween(
                    durationMillis = VIDEO_INTRO_DURATION_MS.toInt(),
                    easing = MotionEasing.RefinedDecelerate,
                ),
                initialOffsetY = { it / 28 },
            ),
            exit = fadeOut(
                animationSpec = motionSpecs.tween(
                    durationMillis = 180,
                    easing = MotionEasing.FadeIn,
                ),
            ),
            label = "FirstLaunchVideoVisibility",
        ) {
            FirstLaunchVideoBackdrop(
                backgroundColor = backgroundColor,
                onFirstFrameRendered = { firstVideoFrameRendered.complete(Unit) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        ElovaireWordmark(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 40.dp)
                .offset {
                    IntOffset(0, wordmarkOffset.value.roundToInt())
                },
        )
        ElovaireAnimatedVisibility(
            visible = showConfigurationStack,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .testTag("first_launch_configuration_stack"),
            enter = fadeIn(
                animationSpec = motionSpecs.tween(
                    durationMillis = 220,
                    easing = MotionEasing.FadeIn,
                ),
            ) + slideInVertically(
                animationSpec = motionSpecs.tween(
                    durationMillis = 260,
                    easing = MotionEasing.RefinedDecelerate,
                ),
                initialOffsetY = { it / 36 },
            ),
            exit = fadeOut(
                animationSpec = motionSpecs.tween(
                    durationMillis = 260,
                    easing = MotionEasing.FadeIn,
                ),
            ),
            label = "FirstLaunchConfigurationStackVisibility",
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = (maxHeight * 0.075f).coerceIn(24.dp, 72.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AnimatedContent(
                    targetState = step,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = {
                        (fadeIn(motionSpecs.tween(220, easing = MotionEasing.FadeIn)) +
                            slideInVertically(motionSpecs.tween(220, easing = MotionEasing.FadeIn)) { it / 16 })
                            .togetherWith(fadeOut(motionSpecs.tween(120, easing = MotionEasing.FadeIn)))
                    },
                    contentAlignment = Alignment.TopCenter,
                    label = "FirstLaunchConfigurationStepContent",
                ) { targetStep ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (targetStep == InitialConfigurationStep.EnjoyMusic) Alignment.CenterHorizontally else Alignment.Start,
                    ) {
                        val title = when (targetStep) {
                            InitialConfigurationStep.StorageAccess -> permissionCopy.firstLaunchPermissionTitle
                            InitialConfigurationStep.OnlineServices -> configurationCopy.onlineServicesTitle
                            InitialConfigurationStep.EnjoyMusic -> configurationCopy.enjoyMusicTitle
                        }
                        val message = when (targetStep) {
                            InitialConfigurationStep.StorageAccess -> permissionCopy.firstLaunchPermissionMessage
                            InitialConfigurationStep.OnlineServices -> configurationCopy.onlineServicesSummary
                            InitialConfigurationStep.EnjoyMusic -> null
                        }
                        ConfigurationEntry(entryDelayMillis = 0L) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = if (targetStep == InitialConfigurationStep.EnjoyMusic) TextAlign.Center else TextAlign.Start,
                            )
                        }
                        if (message != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            ConfigurationEntry(entryDelayMillis = CONFIGURATION_ENTRY_STAGGER_MS) {
                                Text(
                                    text = message,
                                    modifier = Modifier.widthIn(max = 360.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = readableSecondaryTextColor(),
                                    textAlign = TextAlign.Start,
                                )
                            }
                        }
                        Spacer(
                            modifier = Modifier.height(
                                if (targetStep == InitialConfigurationStep.EnjoyMusic) 20.dp else 24.dp,
                            ),
                        )
                        ConfigurationEntry(entryDelayMillis = CONFIGURATION_ENTRY_STAGGER_MS * 2) {
                            when (targetStep) {
                                InitialConfigurationStep.StorageAccess -> ConfigurationButton(
                                    label = permissionCopy.firstLaunchPermissionButton,
                                    onClick = onRequestPermission,
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalContentPadding = 14.dp,
                                )
                                InitialConfigurationStep.OnlineServices -> Row(
                                    modifier = Modifier
                                        .fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ConfigurationButton(
                                        label = configurationCopy.notNow,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onChooseOnlineServices(false) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    )
                                    ConfigurationButton(
                                        label = configurationCopy.allowAccess,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onChooseOnlineServices(true) },
                                    )
                                }
                                InitialConfigurationStep.EnjoyMusic -> Canvas(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .semantics {
                                            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                                        }
                                        .graphicsLayer { rotationZ = rotationDegrees?.value ?: 0f },
                                ) {
                                    val stroke = 1.7.dp.toPx()
                                    val inset = stroke / 2f
                                    val arcSize = size.minDimension - stroke
                                    drawArc(
                                        color = spinnerColor.copy(alpha = 0.3f),
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = Offset(inset, inset),
                                        size = Size(arcSize, arcSize),
                                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    )
                                    drawArc(
                                        color = spinnerColor,
                                        startAngle = -80f,
                                        sweepAngle = 92f,
                                        useCenter = false,
                                        topLeft = Offset(inset, inset),
                                        size = Size(arcSize, arcSize),
                                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val VIDEO_FIRST_FRAME_TIMEOUT_MS = 900L
private const val CONFIGURATION_STACK_VIDEO_LEAD_MS = 300L
private const val VIDEO_INTRO_DURATION_MS = 420L
private const val CONFIGURATION_ENTRY_STAGGER_MS = 55L

@Composable
private fun ConfigurationEntry(
    entryDelayMillis: Long,
    content: @Composable () -> Unit,
) {
    val motionRuntime = LocalMotionRuntime.current
    val motionSpecs = rememberMotionSpecs()
    val density = LocalDensity.current
    val alpha = remember { Animatable(0f) }
    val verticalOffset = remember(density) {
        Animatable(with(density) { (-8).dp.toPx() })
    }
    var animationFinished by remember { mutableStateOf(false) }

    LaunchedEffect(entryDelayMillis, motionRuntime.reduceMotion) {
        if (motionRuntime.reduceMotion) {
            alpha.snapTo(1f)
            verticalOffset.snapTo(0f)
        } else {
            delay(entryDelayMillis)
            kotlinx.coroutines.coroutineScope {
                launch {
                    alpha.animateTo(
                        targetValue = 1f,
                        animationSpec = motionSpecs.tween(
                            durationMillis = 240,
                            easing = MotionEasing.FadeIn,
                        ),
                    )
                }
                launch {
                    verticalOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = motionSpecs.tween(
                            durationMillis = 300,
                            easing = MotionEasing.RefinedDecelerate,
                        ),
                    )
                }
            }
        }
        animationFinished = true
    }

    Box(
        modifier = Modifier
            .graphicsLayer {
                this.alpha = alpha.value
                translationY = verticalOffset.value
            }
            .then(if (animationFinished) Modifier else Modifier.clearAndSetSemantics { }),
    ) {
        content()
    }
}

@Composable
private fun ConfigurationButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    colors: androidx.compose.material3.ButtonColors = ButtonDefaults.buttonColors(),
    horizontalContentPadding: androidx.compose.ui.unit.Dp = 10.dp,
) {
    Button(
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(ElovaireRadii.pill),
        onClick = onClick,
        colors = colors,
        contentPadding = PaddingValues(horizontal = horizontalContentPadding, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
