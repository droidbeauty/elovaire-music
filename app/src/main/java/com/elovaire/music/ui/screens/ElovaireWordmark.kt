package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

@Composable
internal fun ElovaireWordmark(modifier: Modifier = Modifier, compact: Boolean = false) {
    Text(
        text = "ELOVAIRE",
        modifier = modifier,
        maxLines = 1,
        style = MaterialTheme.typography.titleLarge.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = if (compact) 3.2.sp else 6.sp,
            lineHeight = 28.sp,
        ),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = if (compact) TextAlign.Start else TextAlign.Center,
    )
}
