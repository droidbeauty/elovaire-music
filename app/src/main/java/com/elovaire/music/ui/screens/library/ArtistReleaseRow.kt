package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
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
    artist: String,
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
    LaunchedEffect(expanded, id, visible, reader) {
        if (expanded && visible && id != null && id !in cache) {
            reader.albumDetails(id)?.let { cache[id] = it }
        }
    }
    val details = id?.let(cache::get)
    val count = details?.songCount ?: local?.songCount?.takeIf { it > 0 }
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
                uri = local?.let { rememberAlbumArtworkUri(it) },
                title = album.title,
                requestedSizePx = 192,
                modifier = Modifier.size(ElovaireSpacing.mediaRowArtwork),
                cornerRadius = ElovaireRadii.compactArtwork,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap)) {
                Text(album.title, style = type.mediaTitle, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (metadata.isNotBlank()) Text(metadata, style = type.bodySmall, color = readableSecondaryTextColor())
            }
            Icon(painterResource(R.drawable.ic_lucide_chevron_down), null,
                Modifier.size(18.dp).graphicsLayer { rotationZ = angle.value }, tint = readableSecondaryTextColor())
        }
        if (expanded) {
            val uriHandler = LocalUriHandler.current
            val summary = remember(local, details, artist, language) {
                val genres = details?.genres.orEmpty().ifEmpty {
                    local?.songs.orEmpty().map { it.genre }.filter { it.isNotBlank() && it != "Unknown Genre" }.distinct()
                }
                listOfNotNull(
                    artist,
                    genres.take(3).joinToString(" · ").ifEmpty { null },
                    local?.durationMs?.takeIf { it > 0 }?.let { formatPlaylistDuration(it, language) },
                ).joinToString(" · ")
            }
            Text(summary, Modifier.padding(bottom = 8.dp), style = type.labelLarge, color = colors.onSurface)
            details?.description?.let { text ->
                Text(text, style = type.bodyMedium, color = readableSecondaryTextColor())
            }
            details?.sourceUrl?.let { url ->
                Text("Wikipedia", Modifier.elovaireClickable(role = Role.Button) { uriHandler.openUri(url) }
                    .padding(vertical = 14.dp), style = type.labelLarge, color = colors.primary)
            }
        }
    }
}
