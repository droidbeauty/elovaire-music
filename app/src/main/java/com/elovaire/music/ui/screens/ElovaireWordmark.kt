package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em

@Composable
internal fun ElovaireWordmark(modifier: Modifier = Modifier, compact: Boolean = false) {
    Text(
        text = "ELOVAIRE",
        modifier = modifier,
        maxLines = 1,
        style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge).copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = if (compact) 0.21.em else 0.30.em,
        ),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = if (compact) TextAlign.Start else TextAlign.Center,
    )
}
