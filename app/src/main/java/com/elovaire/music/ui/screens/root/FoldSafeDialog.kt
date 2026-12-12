package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun FoldSafeDialog(
    onDismissRequest: () -> Unit,
    platformWidth: Boolean = true,
    content: @Composable () -> Unit,
) {
    val folds = LocalRootWindowHinges.current
    val partitioned = (folds?.bookSeparating == true && folds.book != null) || folds?.tabletop != null
    val dismiss by rememberUpdatedState(onDismissRequest)
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = platformWidth && !partitioned,
            decorFitsSystemWindows = !partitioned,
        ),
    ) {
        val placement = rememberFoldSafePopupPlacement(560.dp, centerVertically = true)
        val frame = if (partitioned) {
            Modifier.fillMaxSize().systemBarsPadding().imePadding().then(placement.containerModifier)
        } else Modifier
        Box(frame, contentAlignment = Alignment.Center) {
            if (partitioned || !platformWidth) {
                Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            }
            val pane = if (partitioned) placement.cardModifier else Modifier.widthIn(max = 560.dp)
            Box(
                modifier = pane.alpha(if (placement.ready) 1f else 0f),
                contentAlignment = Alignment.Center,
            ) { content() }
        }
    }
}
