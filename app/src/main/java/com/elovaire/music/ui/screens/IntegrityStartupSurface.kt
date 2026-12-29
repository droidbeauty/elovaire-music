package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import elovaire.music.droidbeauty.app.ui.i18n.integrityWarningCopy
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionRuntime

@Composable
internal fun IntegrityStartupSurface(
    decision: IntegrityDecision,
    language: AppLanguage,
    allowedContent: @Composable () -> Unit,
) {
    if (decision == IntegrityDecision.Allowed) {
        allowedContent()
        return
    }
    if (decision != IntegrityDecision.Checking) ReportDrawnWhen { true }
    val motion = rememberMotionRuntime()
    ElovaireTheme(ThemeMode.System) {
        Crossfade(targetState = decision, animationSpec = tween(motion.duration(320)), label = "integrity") { state ->
            when (state) {
                IntegrityDecision.Checking -> Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    ElovaireWordmark()
                }
                IntegrityDecision.Allowed -> Unit
                IntegrityDecision.UnauthorizedSignature,
                IntegrityDecision.DisallowedTool,
                IntegrityDecision.VerificationUnavailable -> {
                    val copy = integrityWarningCopy(language)
                    val message = when (state) {
                        IntegrityDecision.UnauthorizedSignature -> copy.unauthorizedSignature
                        IntegrityDecision.DisallowedTool -> copy.detectedTool
                        IntegrityDecision.VerificationUnavailable -> copy.verificationUnavailable
                    }
                    IntegrityWarningScreen(copy.title, message)
                }
            }
        }
    }
}
