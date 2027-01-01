package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.screens.common.readableCardSurfaceColor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val tickDirections = Array(31) { index ->
    val angle = Math.toRadians((135f + 9f * index).toDouble())
    Offset(cos(angle).toFloat(), sin(angle).toFloat())
}

private fun DrawScope.drawMacroKnobTicks(radius: Float, ink: Color) {
    tickDirections.forEachIndexed { index, direction ->
        val major = index % 5 == 0
        drawLine(
            ink.copy(alpha = if (major) 0.55f else 0.23f),
            center + direction * (radius + 4.dp.toPx()),
            center + direction * (radius + (if (major) 8.dp else 6.dp).toPx()),
            1.dp.toPx(),
        )
    }
}

@Composable
internal fun MacroKnobFace(
    ink: Color,
    accent: Color,
    zero: Float,
    displayed: State<Float>,
    emphasis: State<Float>,
) {
    val face = readableCardSurfaceColor()
    Canvas(Modifier.fillMaxSize()) {
        drawMacroKnob(face, ink, accent, zero, displayed.value.coerceIn(0f, 1f), emphasis.value.coerceIn(0f, 1f))
    }
}

private fun DrawScope.drawMacroKnob(
    face: Color,
    ink: Color,
    accent: Color,
    zero: Float,
    position: Float,
    intensity: Float,
) {
    val radius = size.minDimension / 2f - 9.dp.toPx()
    drawCircle(face, radius, center)
    drawCircle(ink.copy(alpha = 0.12f), radius, style = Stroke(1.dp.toPx()))
    drawMacroKnobTicks(radius, ink)
    drawArc(
        accent, 135f + zero * 270f, (position - zero) * 270f, false,
        topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2),
        style = Stroke(2.dp.toPx(), cap = StrokeCap.Round),
    )
    val angle = Math.toRadians((135f + 270f * position).toDouble())
    val marker = center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
    drawCircle(accent.copy(alpha = 0.18f * intensity), 8.dp.toPx(), marker)
    drawCircle(accent, (3f + intensity).dp.toPx(), marker)
}

internal fun DrawScope.drawSliderTrack(
    track: Path,
    lineWidth: Float,
    inset: Float,
    x: Float,
    visualStepCount: Int,
    color: Color,
) {
    val width = size.width - inset * 2f
    val y = size.height / 2f
    track.rewind()
    track.addRoundRect(androidx.compose.ui.geometry.RoundRect(
        0f, y - lineWidth / 2f, size.width,
        y + lineWidth / 2f, androidx.compose.ui.geometry.CornerRadius(lineWidth / 2f),
    ))
    if (visualStepCount > 0) repeat(visualStepCount + 1) { index ->
        val stepX = inset + width * index / visualStepCount
        if (abs(stepX - x) > inset) {
            val tickWidth = 2.dp.toPx()
            val tickHeight = 8.dp.toPx()
            track.addRoundRect(androidx.compose.ui.geometry.RoundRect(
                stepX - tickWidth / 2f, y - tickHeight / 2f, stepX + tickWidth / 2f,
                y + tickHeight / 2f, androidx.compose.ui.geometry.CornerRadius(tickWidth / 2f),
            ))
        }
    }
    drawPath(track, color)
}
