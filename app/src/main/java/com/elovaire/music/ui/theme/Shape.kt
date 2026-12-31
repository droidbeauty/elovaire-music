package elovaire.music.droidbeauty.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
object ElovaireRadii {
    val dock: Dp = 16.dp
    val module: Dp = 16.dp
    val card: Dp = 12.dp
    val tile: Dp = 9.dp
    val button: Dp = 10.dp
    val artwork: Dp = 10.dp
    val gridArtwork: Dp = 6.dp
    val artworkSmall: Dp = 5.dp
    val compactArtwork = artworkSmall - 2.dp
    val albumPreview = artwork - 2.dp
    val input: Dp = 12.dp
    val dialog: Dp = 22.dp
    val pill: Dp = 999.dp
}

fun elovaireShapes(): Shapes {
    return Shapes(
        extraSmall = RoundedCornerShape(ElovaireRadii.tile),
        small = RoundedCornerShape(ElovaireRadii.tile),
        medium = RoundedCornerShape(ElovaireRadii.card),
        large = RoundedCornerShape(ElovaireRadii.module),
        extraLarge = RoundedCornerShape(ElovaireRadii.dock),
    )
}
