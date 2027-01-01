package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import elovaire.music.droidbeauty.app.data.artist.AlbumTrack
import elovaire.music.droidbeauty.app.ui.i18n.albumCreditLabels
import elovaire.music.droidbeauty.app.ui.i18n.playbackNavigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.updateActionCopy
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
import kotlinx.coroutines.launch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.artist.AlbumDetails
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyAlbum
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyReader
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.rememberAlbumArtworkUri
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.appLocale
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.mediaTitle
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

internal data class ArtistRelease(val album: ArtistDiscographyAlbum, val local: Album?) {
    val key = album.releaseGroupId ?: "${album.title}:${album.firstReleaseDate}:${local?.id}"
}

internal fun artistReleases(
    artist: String,
    library: List<Album>,
    albums: List<ArtistDiscographyAlbum>,
): List<ArtistRelease> {
    val local = library.filter { it.artist.equals(artist, ignoreCase = true) }
    val byTitle = if (albums.isEmpty()) emptyMap() else local.groupBy { it.title.trim().lowercase() }
    val matched = mutableSetOf<Long>()
    return buildList {
        for (album in albums) {
            val candidates = byTitle[album.title.trim().lowercase()].orEmpty()
            val match = if (candidates.size <= 1) candidates.singleOrNull() else {
                val year = album.firstReleaseDate?.take(4)?.toIntOrNull()
                candidates.singleOrNull { it.songs.firstNotNullOfOrNull { song -> song.releaseYear } == year }
            }
            match?.let { matched.add(it.id) }
            add(ArtistRelease(album, match))
        }
        // Remote results already have their display order. Sort only the local additions.
        val additions = local.mapNotNull { if (it.id in matched) null else it to it.title.lowercase() }
        for ((album, _) in additions.sortedBy { it.second }) {
            val date = album.songs.firstNotNullOfOrNull { it.releaseYear }?.toString()
            add(ArtistRelease(ArtistDiscographyAlbum(album.title, date), album))
        }
    }
}

internal fun artistReleaseDate(date: String, language: AppLanguage): String = try {
    when (date.length) {
        10 -> LocalDate.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(language.appLocale()))
        7 -> YearMonth.parse(date).format(DateTimeFormatter.ofPattern("LLLL yyyy", language.appLocale()))
        else -> date
    }
} catch (_: DateTimeParseException) {
    date
}

@Composable
internal fun ArtistReleaseRow(
    release: ArtistRelease,
    reader: ArtistDiscographyReader,
    cache: MutableMap<String, AlbumDetails>,
    visible: Boolean,
) {
    val language = LocalAppLanguage.current
    val motion = rememberMotionSpecs()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val album = release.album
    val local = release.local
    val id = album.releaseGroupId
    var expanded by rememberSaveable(release.key) { mutableStateOf(false) }
    val angle = animateFloatAsState(if (expanded) 180f else 0f, motion.mediaRelease(), label = "album_details")
    val cover by produceState<android.net.Uri?>(null, id, visible, reader) {
        if (visible && id != null) {
            // Skip thumbnails that only enter composition during a fast fling.
            kotlinx.coroutines.delay(100)
            value = reader.albumArtwork(id)
        }
    }
    var attempt by remember(id) { mutableIntStateOf(0) }
    var loading by remember(id) { mutableStateOf(false) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(expanded, id, visible, reader, attempt) {
        if (!expanded || !visible || id == null || !cache[id]?.tracks.isNullOrEmpty()) return@LaunchedEffect
        loading = true
        failed = false
        try {
            val result = reader.albumDetails(id)
            if (result != null) cache[id] = result
            failed = result?.tracks.isNullOrEmpty()
        } finally {
            loading = false
        }
    }
    val details = id?.let(cache::get)
    val count = if (expanded) null else details?.songCount ?: local?.songCount?.takeIf { it > 0 }
    val metadata = remember(count, album.firstReleaseDate, language) {
        listOfNotNull(
            count?.let { localizedCountLabel(it, "track", language) },
            album.firstReleaseDate?.let { artistReleaseDate(it, language) },
        ).joinToString(" · ")
    }
    Column(Modifier.fillMaxWidth().animateContentSize(motion.mediaRelease())) {
        Row(
            Modifier.fillMaxWidth().semantics { selected = expanded }
                .elovaireClickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = ElovaireSpacing.mediaRowInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
        ) {
            ArtworkImage(
                uri = cover ?: local?.let { rememberAlbumArtworkUri(it) },
                title = album.title,
                requestedSizePx = 192,
                modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
                cornerRadius = ElovaireRadii.compactArtwork,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap)) {
                Text(album.title, style = type.mediaTitle.copy(fontWeight = FontWeight.SemiBold), color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (metadata.isNotBlank()) Text(metadata, style = type.bodySmall, color = readableSecondaryTextColor())
            }
            Icon(painterResource(R.drawable.ic_lucide_chevron_down), null,
                Modifier.size(18.dp).graphicsLayer { rotationZ = angle.value }, tint = readableSecondaryTextColor())
        }
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = readableSecondaryTextColor(), strokeWidth = 2.dp)
                }
                if (failed) {
                    SettingActionButton(updateActionCopy(language).retry, onAction = { attempt++ },
                        actionIconResId = R.drawable.ic_lucide_refresh_cw, filled = false)
                }
                AlbumInformation(details, local, language)
            }
        }
    }
}

private val ArtistBodyFamily = FontFamily(Font(R.font.eb_garamond))

@Composable
internal fun artistBodyStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = ArtistBodyFamily, fontSize = elovaireScaledSp(18f), lineHeight = elovaireScaledSp(23f),
)

private val genreWord = Regex("""[\p{L}\p{N}]+(?:&[\p{L}\p{N}]+)*""")

internal fun displayGenre(genre: String): String = genreWord.replace(genre.trim()) { match ->
    when (val word = match.value.lowercase()) {
        "r&b", "rnb" -> "R&B"
        "edm", "idm", "ebm", "uk", "us", "aor", "ost", "dnb", "d&b" -> word.uppercase()
        "jpop" -> "J-Pop"
        "hiphop" -> "Hip-Hop"
        "and", "of", "the" -> if (match.range.first > 0) word else word.replaceFirstChar { it.titlecase() }
        else -> word.replaceFirstChar { it.titlecase() }
    }
}

@Composable
private fun AlbumInformation(details: AlbumDetails?, local: Album?, language: AppLanguage) {
    val colors = MaterialTheme.colorScheme
    val labels = albumCreditLabels(language)
    val tracks = remember(details, local) {
        details?.tracks.orEmpty().ifEmpty {
            local?.songs.orEmpty().sortedWith(compareBy({ it.discNumber }, { it.trackNumber }))
                .map { AlbumTrack(it.title, it.durationMs.takeIf { ms -> ms > 0 }) }
        }
    }
    val summary = remember(details, local, tracks, language) {
        val genres = details?.genres.orEmpty().ifEmpty {
            local?.songs.orEmpty().map { it.genre }.filter { it.isNotBlank() && it != "Unknown Genre" }
        }.map(::displayGenre).distinct().take(4)
        val duration = if (tracks.isNotEmpty() && tracks.all { it.durationMs != null }) {
            tracks.sumOf { it.durationMs ?: 0L }
        } else if (details?.tracks.isNullOrEmpty()) local?.durationMs else null
        (genres + listOfNotNull(duration?.takeIf { it > 0 }?.let { formatPlaylistDuration(it, language) }))
            .joinToString(" · ")
    }
    if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.labelLarge, color = readableSecondaryTextColor())
    details?.description?.let { Text(it, style = artistBodyStyle(), color = colors.onSurface) }
    if (tracks.isNotEmpty()) AlbumTrackPages(tracks, language)
    if (details != null) {
        if (details.composers.isNotEmpty()) AlbumCredit(labels.composition, details.composers)
        if (details.producers.isNotEmpty()) AlbumCredit(labels.production, details.producers)
        val handler = LocalUriHandler.current
        if (details.sourceUrl != null || details.releaseId != null) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            details.sourceUrl?.let { url ->
                Text("Wikipedia", Modifier.elovaireClickable(role = Role.Button) { handler.openUri(url) }
                    .padding(vertical = 12.dp), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
            details.releaseId?.let { id ->
                Text("MusicBrainz", Modifier.elovaireClickable(role = Role.Button) {
                    handler.openUri("https://musicbrainz.org/release/$id")
                }.padding(vertical = 12.dp), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
        }
    }
}

@Composable
private fun AlbumCredit(label: String, names: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            color = readableSecondaryTextColor())
        Text(names.joinToString(", "), style = artistBodyStyle(), color = MaterialTheme.colorScheme.onSurface)
    }
}

private const val TracksPerPage = 5

@Composable
private fun AlbumTrackPages(tracks: List<AlbumTrack>, language: AppLanguage) {
    val pages = rememberPagerState { (tracks.size + TracksPerPage - 1) / TracksPerPage }
    val scope = rememberCoroutineScope()
    val nav = playbackNavigationAccessibilityCopy(language)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column {
        HorizontalDivider(color = colors.onSurface.copy(alpha = 0.1f))
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(localizedCountLabel(tracks.size, "track", language), Modifier.weight(1f),
                style = type.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            if (pages.pageCount > 1) {
                for (delta in listOf(-1, 1)) {
                    val previous = delta < 0
                    val enabled = if (previous) pages.canScrollBackward else pages.canScrollForward
                    Box(Modifier.size(48.dp).elovaireClickable(enabled = enabled, role = Role.Button) {
                        scope.launch { pages.animateScrollToPage((pages.currentPage + delta).coerceIn(0, pages.pageCount - 1)) }
                    }, contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_lucide_chevron_left),
                            if (previous) nav.previous else nav.next,
                            Modifier.size(17.dp).graphicsLayer { rotationZ = if (previous != rtl) 0f else 180f },
                            tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.25f))
                    }
                    if (previous) Text("${pages.currentPage + 1} / ${pages.pageCount}", style = type.labelLarge,
                        color = readableSecondaryTextColor())
                }
            }
        }
        HorizontalPager(state = pages, pageSpacing = 16.dp, verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().testTag("album_tracks")) { page ->
            Column(Modifier.fillMaxWidth()) {
                val start = page * TracksPerPage
                for (index in start until minOf(start + TracksPerPage, tracks.size)) {
                    val track = tracks[index]
                    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text((index + 1).toString(), Modifier.widthIn(min = 20.dp),
                            color = readableSecondaryTextColor(), style = type.labelMedium)
                        Text(track.title, Modifier.weight(1f), style = artistBodyStyle(), color = colors.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(track.durationMs?.let(::formatDuration) ?: "—", style = type.labelLarge,
                            color = readableSecondaryTextColor())
                    }
                }
            }
        }
    }
}
