package elovaire.music.droidbeauty.app.ui.screens

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import elovaire.music.droidbeauty.app.R

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun FirstLaunchVideoBackdrop(
    backgroundColor: Color,
    onFirstFrameRendered: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val applicationContext = LocalContext.current.applicationContext
    val host = LocalView.current as? ViewGroup
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var retryWithSoftware by remember { mutableStateOf(false) }
    val exoPlayer = remember(applicationContext, retryWithSoftware) {
        val renderers = DefaultRenderersFactory(applicationContext).apply {
            if (retryWithSoftware) setMediaCodecSelector(MediaCodecSelector.PREFER_SOFTWARE)
        }
        ExoPlayer.Builder(applicationContext, renderers).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            setMediaItem(MediaItem.fromUri("asset:///first_launch_montage.mp4".toUri()))
            prepare()
        }
    }
    val currentOnFirstFrameRendered = rememberUpdatedState(onFirstFrameRendered)

    DisposableEffect(exoPlayer, lifecycle) {
        val playerListener = object : Player.Listener {
            // A codec can advertise support and still fail when decoding the first frame.
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                ) {
                    retryWithSoftware = true
                }
            }

            override fun onRenderedFirstFrame() {
                currentOnFirstFrameRendered.value()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> exoPlayer.play()
                Lifecycle.Event.ON_STOP -> exoPlayer.pause()
                else -> Unit
            }
        }
        exoPlayer.addListener(playerListener)
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            exoPlayer.play()
        }
        onDispose {
            exoPlayer.removeListener(playerListener)
            lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    Box(modifier = modifier.clipToBounds()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                (LayoutInflater.from(viewContext)
                    .inflate(R.layout.first_launch_video_player, host, false) as PlayerView).apply {
                    player = exoPlayer
                }
            },
            update = { it.player = exoPlayer },
            onRelease = { it.player = null },
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val themeFade = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to backgroundColor.copy(alpha = 0.3f),
                            1f to backgroundColor,
                        ),
                        startY = 0f,
                        endY = size.height * 0.85f,
                    )
                    val curvedSurfaceFade = Brush.radialGradient(
                        colors = listOf(
                            backgroundColor.copy(alpha = 0.1f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width / 2f, size.height * 0.66f),
                        radius = size.height * 0.55f,
                    )
                    onDrawBehind {
                        drawRect(themeFade)
                        drawRect(curvedSurfaceFade)
                    }
                },
        )
    }
}
