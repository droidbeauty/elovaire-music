package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.BoxWithConstraints
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkPaletteAccent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import elovaire.music.droidbeauty.app.data.settings.albumOfDayId
import elovaire.music.droidbeauty.app.data.settings.elovaireSettingsDataStore
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.rememberAlbumArtworkUri
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.localizedArtistName
import elovaire.music.droidbeauty.app.ui.i18n.localizedAlbumTitle
import elovaire.music.droidbeauty.app.ui.i18n.albumOfDayTitle
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.motion.elovaireContentChangeMotion
import elovaire.music.droidbeauty.app.ui.screens.common.homeModuleTitleStyle
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import java.io.IOException
import java.time.LocalDate
import kotlin.random.Random

@Composable
internal fun rememberAlbumOfDay(albums: List<Album>, isLibraryAuthoritative: Boolean): Album? {
    val context = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    var date by remember { mutableStateOf(LocalDate.now()) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                date = LocalDate.now()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) date = LocalDate.now()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
    val albumIds = remember(albums) { albums.map(Album::id) }
    LaunchedEffect(albumIds, date, isLibraryAuthoritative) {
        // Don't replace the saved choice with an incomplete library during a scan.
        if (isLibraryAuthoritative) {
            selectedId = try {
                context.elovaireSettingsDataStore().albumOfDayId(albumIds, date)
            } catch (failure: IOException) {
                Log.w("AlbumOfDay", safePrivacyFailureMessage("Unable to persist the daily album", failure))
                albumIds.takeIf { it.isNotEmpty() }?.random(Random(date.toEpochDay()))
            }
        }
    }
    return remember(albums, selectedId) { albums.firstOrNull { it.id == selectedId } }
}

@Composable
internal fun AlbumOfDayModule(
    album: Album,
    onOpen: (ExpandOrigin) -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val screenSize = screenContainerSizePx()
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val open = { onOpen(bounds.toExpandOrigin(screenSize.width.toFloat(), screenSize.height.toFloat())) }
    val albumArtworkUri = rememberAlbumArtworkUri(album)
    val accent = rememberArtworkPaletteAccent(albumArtworkUri)
    val title = localizedAlbumTitle(album.title, language)
    val copy = remember(language) { rootUiCopy(language) }
    val metadata = remember(album.songs) {
        listOfNotNull(
            album.songs.firstNotNullOfOrNull { it.releaseYear }?.toString(),
            album.songs.firstOrNull { it.genre.isNotBlank() && it.genre != "Unknown Genre" }?.genre,
        ).joinToString("  •  ")
    }
    Column(
        modifier = modifier
            .elovaireContentChangeMotion(album.id)
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .elovaireClickable(onClick = open),
        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
    ) {
        Text(albumOfDayTitle(language), style = homeModuleTitleStyle())
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sleeve = (maxWidth * 0.255f).coerceAtMost(96.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.width(sleeve * 1.3f).height(sleeve),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // A static record sleeve, with no animation or second decode of the artwork.
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .size(sleeve * 0.96f)
                            .drawWithCache {
                                val graphite = Color(0xFF171719)
                                val reflection = Color(0xFF424245)
                                val vinyl = Brush.sweepGradient(
                                    listOf(graphite, reflection, graphite, graphite, reflection, graphite),
                                )
                                val groove = Stroke(width = 0.5.dp.toPx())
                                val radius = size.minDimension / 2f
                                onDrawBehind {
                                    drawCircle(vinyl)
                                    drawCircle(Color.White.copy(alpha = 0.22f), radius, style = groove)
                                    repeat(12) {
                                        drawCircle(Color.Black.copy(alpha = 0.38f), radius * (0.94f - it * 0.044f), style = groove)
                                    }
                                }
                            },
                    )
                    ArtworkImage(
                        uri = albumArtworkUri,
                        placeholderIconResId = R.drawable.ic_lucide_audio_waveform,
                        title = title,
                        requestedSizePx = 512,
                        modifier = Modifier.size(sleeve),
                        cornerRadius = ElovaireRadii.artworkSmall,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = localizedArtistName(album.artist, LocalAppLanguage.current),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (metadata.isNotEmpty()) Text(
                        text = metadata,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HomePlaybackActions(
                    accent = accent.value ?: MaterialTheme.colorScheme.primary,
                    playLabel = copy.playAlbum,
                    onPlay = onPlay,
                    shuffleLabel = copy.shuffleAlbum,
                    onShuffle = onShuffle,
                )
            }
        }
    }
}
