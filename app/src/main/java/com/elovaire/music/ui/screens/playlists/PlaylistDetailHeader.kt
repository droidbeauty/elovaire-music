package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkBitmap
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.artworkSurface
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing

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
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.detailListTopGap),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val coverSize = playlistCoverSize(maxWidth)
            Row(
                horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistCoverPreview(title, requests, Modifier.size(coverSize))
                Column(
                    modifier = Modifier.weight(1f).padding(end = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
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
private fun PlaylistCoverPreview(title: String, requests: List<State<ImageBitmap?>>, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }
    val clickable = if (requests.any { it.value != null }) {
        Modifier.testTag("playlist_cover").semantics { contentDescription = title }
            .clip(RoundedCornerShape(ElovaireRadii.gridArtwork))
            .elovaireClickable(role = Role.Button) { open = true }
    } else Modifier
    PlaylistCover(requests, modifier.then(clickable))
    if (!open && !exiting) return

    val dismiss = {
        exiting = true
        open = false
    }
    FoldSafeDialog(onDismissRequest = dismiss, fullScreen = true, maxWidth = Dp.Infinity, visible = open) {
        PopupCardMotionHost(
            visible = open,
            surfaceId = "playlist.cover",
            onExitFinished = { exiting = false },
        ) {
            BoxWithConstraints(
                Modifier.fillMaxSize().testTag("playlist_cover_viewer")
                    .pointerInput(Unit) { detectTapGestures { dismiss() } },
                contentAlignment = Alignment.Center,
            ) {
                // Leave 30 dp to the visible 40 dp circle inside its 48 dp touch target.
                val gap = 26.dp.coerceAtMost(maxHeight * 0.1f)
                val footer = gap + 48.dp
                val side = minOf(maxWidth - 40.dp, maxHeight - footer).coerceAtLeast(0.dp)
                val balance = (maxHeight - side - footer).coerceIn(0.dp, footer)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(balance))
                    PlaylistCover(
                        requests,
                        Modifier.size(side).testTag("playlist_cover_expanded").semantics { contentDescription = title },
                    )
                    Spacer(Modifier.height(gap))
                    HeaderIconButton(
                        iconResId = R.drawable.ic_lucide_x,
                        contentDescription = uiPhrase(LocalAppLanguage.current, UiPhrase.Cancel),
                        modifier = Modifier.testTag("playlist_cover_close"),
                        onClick = dismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistCover(requests: List<State<ImageBitmap?>>, modifier: Modifier) {
    val covers = requests.map { it.value }
    Box(
        modifier.clip(RoundedCornerShape(ElovaireRadii.gridArtwork)).background(MaterialTheme.colorScheme.artworkSurface),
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
