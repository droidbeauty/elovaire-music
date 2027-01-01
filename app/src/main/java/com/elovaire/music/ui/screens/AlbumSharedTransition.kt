package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import java.util.concurrent.atomic.AtomicLong

internal object AlbumSharedTransitionToken {
    private val next = AtomicLong(kotlin.random.Random.nextLong())

    fun next(): Long = next.incrementAndGet()
}

@Composable
internal fun rememberAlbumArtworkToken(albumId: Long): Long =
    rememberSaveable(albumId) { AlbumSharedTransitionToken.next() }

internal val LocalAlbumSharedTransitionScope =
    staticCompositionLocalOf<SharedTransitionScope?> { null }

private val LocalAlbumArtworkToken =
    staticCompositionLocalOf<Long?> { null }

internal val LocalAlbumAnimatedVisibilityScope =
    staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable
internal fun AlbumTransitionContent(
    animatedVisibilityScope: AnimatedVisibilityScope,
    artworkToken: Long? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalAlbumAnimatedVisibilityScope provides animatedVisibilityScope,
        LocalAlbumArtworkToken provides artworkToken,
        content = content,
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.albumSharedArtwork(
    albumId: Long,
    sourceToken: Long? = null,
    destination: Boolean = false,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) return this
    val scope = LocalAlbumSharedTransitionScope.current ?: return this
    val animatedVisibilityScope = LocalAlbumAnimatedVisibilityScope.current ?: return this
    val token = (if (destination) LocalAlbumArtworkToken.current else sourceToken) ?: return this
    val sharedContentState: SharedTransitionScope.SharedContentState = scope.rememberSharedContentState(
        key = AlbumSharedTransitionKey(albumId, token),
    )
    val specs = rememberMotionSpecs()
    val boundsTransform = remember(specs) {
        androidx.compose.animation.BoundsTransform { _, _ ->
            specs.tween(MotionDuration.AlbumDetail, easing = MotionEasing.RefinedDecelerate)
        }
    }
    return with(scope) {
        this@albumSharedArtwork.sharedElement(
            sharedContentState = sharedContentState,
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = boundsTransform,
            zIndexInOverlay = 1f,
        )
    }
}

@Immutable
private data class AlbumSharedTransitionKey(
    val albumId: Long,
    val sourceToken: Long,
)
