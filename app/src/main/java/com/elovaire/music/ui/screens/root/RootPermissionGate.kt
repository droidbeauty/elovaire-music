package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedVisibility
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions
import elovaire.music.droidbeauty.app.ui.performance.PerformanceState

@Composable
internal fun RootPermissionGate(
    permissionState: RootPermissionState,
    onRequestAudioPermission: () -> Unit,
    onChooseOnlineServices: (Boolean) -> Unit,
    onEnjoySequenceComplete: () -> Unit,
    motionTransitions: MotionTransitions,
    content: @Composable () -> Unit,
) {
    if (permissionState.showFirstLaunchPermissionOverlay) {
        PerformanceState("screen", "permission")
    }
    Box(modifier = Modifier.fillMaxSize()) {
        if (permissionState.hasAudioPermission) content()
        ElovaireAnimatedVisibility(
            visible = permissionState.showFirstLaunchPermissionOverlay,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(RootLayerZ.PermissionOverlay),
            enter = motionTransitions.overlayFadeEnter(initialAlpha = 0.82f),
            exit = motionTransitions.overlayFadeExit(targetAlpha = 0.96f),
            label = "FirstLaunchPermissionOverlayVisibility",
        ) {
            FirstLaunchPermissionLoadingScreen(
                step = permissionState.configurationStep,
                onRequestPermission = onRequestAudioPermission,
                onChooseOnlineServices = onChooseOnlineServices,
                onEnjoySequenceComplete = onEnjoySequenceComplete,
            )
        }
    }
}
