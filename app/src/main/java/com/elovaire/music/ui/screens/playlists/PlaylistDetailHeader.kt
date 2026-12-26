package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkBitmap
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private fun playlistCoverSize(width: Dp) = (width * 0.38f - 10.dp).coerceIn(0.dp, 160.dp)

@Composable
internal fun playlistTitleCollapsed(
    list: LazyListState,
    summary: ScrollState,
    width: Dp,
    split: Boolean,
): Boolean {
    val threshold = with(LocalDensity.current) {
        val cover = playlistCoverSize(width - ElovaireSpacing.screenHorizontalPadding * 2)
        (ElovaireSpacing.detailListTopGap + cover / 2).roundToPx()
    }
    return remember(list, summary, split, threshold) {
        derivedStateOf {
            if (split) summary.value > threshold
            else list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > threshold
        }
    }.value
}

@Composable
internal fun PlaylistDetailHeader(
    title: String,
    metadata: String,
    songs: List<Song>,
    shuffleLabel: String,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    offlineControl: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val requests = rememberPlaylistCoverRequests(songs)
    val backdrop by key(requests) {
        produceState<ImageBitmap?>(null) {
            if (requests.isEmpty()) return@produceState
            snapshotFlow { requests.map { it.value } }.collectLatest { covers ->
                value = if (covers.any { it != null }) {
                    withContext(Dispatchers.Default) { blurredPlaylistCover(covers) }
                } else null
            }
        }
    }
    val top = detailTopBarOccupiedHeight() + ElovaireSpacing.detailListTopGap
    Column(
        modifier = modifier.fillMaxWidth().drawWithCache {
            val inset = ElovaireSpacing.screenHorizontalPadding.roundToPx()
            val origin = IntOffset(-inset, -top.roundToPx())
            val extent = IntSize(size.width.toInt() + 2 * inset, size.height.toInt() - origin.y)
            val fade = Brush.verticalGradient(
                0f to colors.background.copy(alpha = 0.50f),
                0.72f to colors.background.copy(alpha = 0.80f),
                1f to colors.background,
                startY = origin.y.toFloat(),
                endY = size.height,
            )
            onDrawBehind {
                backdrop?.let { image ->
                    drawImage(image, dstOffset = origin, dstSize = extent, filterQuality = FilterQuality.High)
                    drawRect(fade, Offset(origin.x.toFloat(), origin.y.toFloat()), Size(extent.width.toFloat(), extent.height.toFloat()))
                }
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.detailListTopGap),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val coverSize = playlistCoverSize(maxWidth)
            Row(
                horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistCover(requests, Modifier.size(coverSize))
                Column(
                    modifier = Modifier.weight(1f).padding(end = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodyLarge,
                        color = readableSecondaryTextColor(),
                    )
                }
            }
        }
        if (songs.isNotEmpty()) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumHeaderPlayButton(tint = colors.onPrimary, backgroundColor = colors.primary, onClick = onPlay)
            AlbumHeaderActionButton(
                iconResId = R.drawable.ic_lucide_shuffle,
                contentDescription = shuffleLabel,
                tint = colors.onSurface,
                backgroundColor = colors.surfaceVariant,
                onClick = onShuffle,
            )
            offlineControl()
        }
    }
}

@Composable
internal fun rememberPlaylistCoverRequests(songs: List<Song>): List<State<ImageBitmap?>> {
    val uris = remember(songs) {
        val artwork = playlistCollageSongs(songs).mapNotNull { it.artUri }.distinct()
        if (artwork.size == 4) artwork else artwork.take(1)
    }
    return uris.map { uri -> key(uri) { rememberArtworkBitmap(uri, size = 512) } }
}

@Composable
private fun PlaylistCover(requests: List<State<ImageBitmap?>>, modifier: Modifier) {
    val covers = requests.map { it.value }
    Box(
        modifier.clip(RoundedCornerShape(ElovaireRadii.artwork)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (covers.isEmpty() || covers.all { it == null }) {
            Icon(
                painterResource(R.drawable.ic_lucide_list_music),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (covers.size == 1) {
            Image(requireNotNull(covers.first()), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(2) { row ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        repeat(2) { column ->
                            Box(Modifier.weight(1f).fillMaxSize()) {
                                covers[row * 2 + column]?.let {
                                    Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Filter down in stages so the backdrop is soft even on Android 10–11, without a full-screen blur layer.
private fun blurredPlaylistCover(covers: List<ImageBitmap?>): ImageBitmap {
    val preview = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(preview)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val side = if (covers.size == 1) 128 else 64
    covers.forEachIndexed { index, image ->
        val bitmap = image?.asAndroidBitmap() ?: return@forEachIndexed
        val source = if (bitmap.config == Bitmap.Config.HARDWARE) requireNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) else bitmap
        val x = index % 2 * side
        val y = index / 2 * side
        canvas.drawBitmap(source, null, Rect(x, y, x + side, y + side), paint)
    }
    var sample = preview
    while (sample.width > 4) {
        sample = Bitmap.createScaledBitmap(sample, sample.width / 2, sample.height / 2, true)
    }
    return sample.asImageBitmap()
}
