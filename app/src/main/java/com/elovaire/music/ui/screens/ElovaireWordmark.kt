package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

@Composable
internal fun ElovaireWordmark(modifier: Modifier = Modifier) {
    Text(
        text = "ELOVAIRE",
        modifier = modifier,
        style = MaterialTheme.typography.titleLarge.copy(
            letterSpacing = 12.sp,
            lineHeight = 28.sp,
        ),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
    )
}
