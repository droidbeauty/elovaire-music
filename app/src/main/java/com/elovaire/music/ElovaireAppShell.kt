package elovaire.music.droidbeauty.app

import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.ReportDrawnWhen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import elovaire.music.droidbeauty.app.core.AppContainer
import elovaire.music.droidbeauty.app.core.hasAudioReadPermission
import elovaire.music.droidbeauty.app.ui.motion.MotionVisibilityHost
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.MotionRuntimeProvider
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionRuntime
import elovaire.music.droidbeauty.app.ui.screens.ElovaireRoot
import elovaire.music.droidbeauty.app.ui.screens.ElovaireWordmark
import elovaire.music.droidbeauty.app.ui.screens.shouldAnimateColdStartWordmarkUp
import elovaire.music.droidbeauty.app.ui.screens.statusBarInsetDp
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import elovaire.music.droidbeauty.app.ui.theme.themeBackgroundForMode
import kotlinx.coroutines.delay
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.ui.LocalBackendResourceTracker
import elovaire.music.droidbeauty.app.ui.performance.PerformanceState
import kotlin.math.roundToInt

private const val COLD_START_SPLASH_DURATION_MS = 1_250L
private const val COLD_START_SPLASH_EXIT_DURATION_MS = 320L
private const val COLD_START_SPLASH_CENTER_HOLD_MS = 100L

@Composable
internal fun ElovaireAppShell(
    container: AppContainer,
    shouldShowColdStartSplash: Boolean,
    resetHomeScrollOnColdStart: Boolean,
) {
    val motionRuntime = rememberMotionRuntime()
    MotionRuntimeProvider(runtime = motionRuntime) {
        val motionSpecs = rememberMotionSpecs()
        val rootSettings = container.rootSettingsReader
        val themeMode = rootSettings.themeMode.collectAsStateWithLifecycle()
        var showSplash by remember { mutableStateOf(shouldShowColdStartSplash) }
        val shouldAnimateSplashWordmarkUp = if (showSplash) {
            val initialConfigurationPending by container.settingsActionDependencies
                .initialConfigurationSettings
                .initialConfigurationPending
                .collectAsStateWithLifecycle()
            val context = LocalContext.current
            val hasAudioPermission = remember(context) { context.hasAudioReadPermission() }
            shouldAnimateColdStartWordmarkUp(
                initialConfigurationPending = initialConfigurationPending,
                hasAudioPermission = hasAudioPermission,
            )
        } else {
            false
        }
        val systemDark = isSystemInDarkTheme()
        var previousThemeMode by remember { mutableStateOf(themeMode.value) }
        var overlayColor by remember {
            mutableStateOf(themeBackgroundForMode(themeMode.value, systemDark))
        }
        val themeOverlayAlpha = remember { Animatable(0f) }
        var splashExitFinished by remember { mutableStateOf(!shouldShowColdStartSplash) }
        var moveSplashWordmarkUp by remember { mutableStateOf(false) }
        val libraryReader = container.rootLibraryReader
        val libraryContentState by libraryReader.contentState.collectAsStateWithLifecycle()
        val libraryScanState by libraryReader.scanState.collectAsStateWithLifecycle()
        ReportDrawnWhen {
            splashExitFinished && (
                !libraryScanState.permissionGranted ||
                    !libraryScanState.isLoading ||
                    libraryContentState.songs.isNotEmpty() ||
                    libraryContentState.albums.isNotEmpty() ||
                    libraryScanState.errorMessage != null
            )
        }
        LaunchedEffect(themeMode.value, systemDark) {
            if (previousThemeMode != themeMode.value) {
                overlayColor = themeBackgroundForMode(previousThemeMode, systemDark)
                previousThemeMode = themeMode.value
                themeOverlayAlpha.snapTo(1f)
                themeOverlayAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = motionSpecs.tween(
                        durationMillis = MotionDuration.ScreenExpand,
                        easing = MotionEasing.EmphasizedDecelerate,
                    ),
                )
            }
        }

        LaunchedEffect(showSplash) {
            if (showSplash) {
                delay(COLD_START_SPLASH_CENTER_HOLD_MS)
                if (shouldAnimateSplashWordmarkUp) {
                    moveSplashWordmarkUp = true
                }
                val exitDuration = if (motionRuntime.reduceMotion) {
                    0L
                } else {
                    (COLD_START_SPLASH_EXIT_DURATION_MS * motionRuntime.durationScale)
                        .roundToInt()
                        .toLong()
                }
                delay(
                    (
                        COLD_START_SPLASH_DURATION_MS -
                            COLD_START_SPLASH_CENTER_HOLD_MS -
                            exitDuration
                        ).coerceAtLeast(0L),
                )
                showSplash = false
            }
        }
        LaunchedEffect(container) {
            withFrameNanos { }
            ElovaireTrace.section("deferred_app_start") {
                container.start()
            }
            ElovaireTrace.section("deferred_startup") {
                container.scheduleDeferredStartupWork()
            }
        }

        ElovaireTheme(
            themeMode = themeMode.value,
        ) {
            PerformanceState("animation", if (showSplash) "cold_start_reveal" else null)
            Box(modifier = Modifier.fillMaxSize()) {
                AppRootSurface(container, resetHomeScrollOnColdStart)
                if (themeOverlayAlpha.value > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(overlayColor.copy(alpha = themeOverlayAlpha.value)),
                    )
                }
                if (!splashExitFinished) {
                    MotionVisibilityHost(
                        visible = showSplash,
                        surfaceId = "ColdStartSplashVisibility",
                        onExitFinished = { splashExitFinished = true },
                        initialVisible = shouldShowColdStartSplash,
                        enter = androidx.compose.animation.fadeIn(
                            animationSpec = motionSpecs.fadeIn(MotionDuration.ScreenFade),
                        ),
                        exit = fadeOut(
                            animationSpec = motionSpecs.tween(
                                durationMillis = COLD_START_SPLASH_EXIT_DURATION_MS.toInt(),
                                easing = MotionEasing.SoftOut,
                            ),
                        ),
                        label = "ColdStartSplashVisibility",
                    ) {
                        ColdStartWordmark(
                            moveToTop = moveSplashWordmarkUp,
                            reduceMotion = motionRuntime.reduceMotion,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColdStartWordmark(
    moveToTop: Boolean,
    reduceMotion: Boolean,
) {
    val density = LocalDensity.current
    val motionSpecs = rememberMotionSpecs()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val statusBarInset = statusBarInsetDp()
        val centeredOffset = with(density) {
            (maxHeight / 2f - statusBarInset - 40.dp - 14.sp.toDp())
                .coerceAtLeast(0.dp)
                .toPx()
        }
        val wordmarkOffset = remember(centeredOffset) { Animatable(centeredOffset) }
        LaunchedEffect(wordmarkOffset, moveToTop, reduceMotion) {
            if (moveToTop) {
                if (reduceMotion) {
                    wordmarkOffset.snapTo(0f)
                } else {
                    wordmarkOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = motionSpecs.tween(
                            durationMillis = 680,
                            easing = MotionEasing.RefinedDecelerate,
                        ),
                    )
                }
            } else {
                wordmarkOffset.snapTo(centeredOffset)
            }
        }
        ElovaireWordmark(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 40.dp)
                .offset { IntOffset(0, wordmarkOffset.value.roundToInt()) },
        )
    }
}

@Composable
private fun AppRootSurface(
    container: AppContainer,
    resetHomeScrollOnColdStart: Boolean,
) {
    CompositionLocalProvider(
        LocalBackendResourceTracker provides container.backendDiagnosticsRuntime.resources,
    ) {
        ElovaireRoot(
            container = container,
            resetHomeScrollOnColdStart = resetHomeScrollOnColdStart,
        )
    }
}
