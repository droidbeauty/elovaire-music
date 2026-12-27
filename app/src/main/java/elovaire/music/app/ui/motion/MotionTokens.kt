package elovaire.music.droidbeauty.app.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing

object MotionDuration {
    const val Micro = 80
    const val Quick = 90
    const val Fast = 120
    const val Standard = 200
    const val Medium = 240
    const val Spacious = 300
    const val Screen = 320
    const val ScreenFade = 200
    const val ScreenSlide = 320
    const val ScreenExpand = 360
    const val Player = 440
    const val PlayerFade = 220
    const val Component = 220
    const val ChromeResize = 220
    const val Emphasized = 360
    const val TopLevelExit = Micro
    const val TopLevelEnter = 210
    const val PopupEnter = 260
    const val PopupExit = 170
    const val TabSelection = 170
    const val DetailEnter = 340
    const val DetailExit = 260
    const val AlbumDetail = 420
    const val FullScreenEnter = 270
    const val FullScreenExit = 180
    const val ListReveal = 240
    const val ListPlacement = 260
}

object MotionEasing {
    val SoftOut = FastOutSlowInEasing
    val FadeIn = LinearOutSlowInEasing
    val FadeOut = FastOutLinearInEasing
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val RefinedDecelerate = CubicBezierEasing(0.2f, 0.78f, 0.24f, 1f)
    val RefinedAccelerate = CubicBezierEasing(0.36f, 0f, 0.6f, 1f)
}

object MotionScale {
    const val ChromePressed = 0.91f
    const val CompactPressed = 0.95f
    const val MediaPressed = 0.982f
    const val PrimaryPressed = 0.965f
    const val SelectionPressed = 0.985f
    const val TogglePressed = 0.965f
    const val DestructivePressed = 0.975f
    const val PlayerOverlayEnter = 0.995f
    const val PlayerOverlayExit = 0.992f
}
