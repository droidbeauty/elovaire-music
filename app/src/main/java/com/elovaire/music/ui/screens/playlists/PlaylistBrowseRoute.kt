package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.screens.common.SectionHeading
import elovaire.music.droidbeauty.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistResult
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.builtInSmartPlaylistTitle
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.playlistMainCopy
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing

@Composable
internal fun PlaylistBrowseRoute(
    entry: NavBackStackEntry,
    nav: RootNavigationState,
    state: RootRouteState,
    padding: RootRoutePadding,
    detail: @Composable (Boolean, (Boolean) -> Unit) -> Unit,
) {
    PlaylistPaneContent(entry, nav, browser = { editing ->
        val app = state.appState
        val smart = smartProjection(app.smartPlaylists, app.library.songs, app.favoriteSongIds, app.songPlayCounts)
        PlaylistBrowser(
            app.playlists, smart?.results.orEmpty(), state.libraryDerivedState.songsById,
            entry.concreteNavigationRoute(), editing, padding.detailBottom, nav::navigateUp, nav::selectPlaylistInPane,
        )
    }, detail = detail)
}

@Composable
internal fun PlaylistPaneContent(
    entry: NavBackStackEntry,
    nav: RootNavigationState,
    browser: @Composable (Boolean) -> Unit,
    detail: @Composable (Boolean, (Boolean) -> Unit) -> Unit,
) {
    val fromPlaylists = remember(entry) {
        nav.navController.previousBackStackEntry?.destination?.route == PLAYLISTS_ROUTE
    }
    if (!fromPlaylists) {
        detail(false) {}
        return
    }
    var editing by remember(entry) { mutableStateOf(false) }
    BrowseDetailRoute(browser = { browser(editing) }) { paired ->
        detail(paired) { editing = it }
    }
}

@Composable
internal fun PlaylistBrowser(
    playlists: List<Playlist>,
    mixes: List<SmartPlaylistResult>,
    songs: Map<Long, Song>,
    current: String?,
    editing: Boolean,
    bottom: Dp,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val list = rememberElovaireLazyListState("playlist_browser")
    val top = detailTopBarOccupiedHeight()
    LaunchedEffect(current, playlists, mixes) {
        val regular = playlists.indexOfFirst { Routes.playlist(it.id) == current }
        val mix = mixes.indexOfFirst { Routes.smartPlaylist(it.playlist.id) == current }
        val index = when {
            regular >= 0 -> regular
            mix >= 0 -> playlists.size + 1 + mix
            else -> return@LaunchedEffect
        }
        if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().alpha(if (editing) 0.5f else 1f),
            contentPadding = PaddingValues(12.dp, top + 8.dp, 12.dp, bottom + 12.dp),
        ) {
            items(playlists, key = { Routes.playlist(it.id) }, contentType = { "playlist" }) { playlist ->
                val route = Routes.playlist(playlist.id)
                val art = remember(playlist.songIds, songs) { playlistArtworkPreviewSongs(playlist.songIds, songs) }
                PlaylistBrowserRow(
                    playlist.name, playlist.songIds.size, art, current == route, !editing,
                ) { onSelect(route) }
            }
            if (mixes.isNotEmpty()) {
                item(key = "mixes") {
                    SectionHeading(
                        title = playlistMainCopy(language).smartMixes,
                        iconResId = R.drawable.ic_lucide_list_music,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                items(mixes, key = { Routes.smartPlaylist(it.playlist.id) }, contentType = { "mix" }) { mix ->
                    val route = Routes.smartPlaylist(mix.playlist.id)
                    val title = mix.playlist.builtInType?.let { builtInSmartPlaylistTitle(it, language) } ?: mix.playlist.name
                    PlaylistBrowserRow(title, mix.songs.size, mix.songs.take(4), current == route, !editing) { onSelect(route) }
                }
            }
        }
        FastScrollbar(state = list, topInset = top + 8.dp, bottomInset = bottom + 12.dp)
        DetailListTopBar(
            title = commonUiCopy(language).playlists, subtitle = null, onBack = onBack,
            showBack = !editing, modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun PlaylistBrowserRow(
    title: String, count: Int, songs: List<Song>, active: Boolean, enabled: Boolean, onClick: () -> Unit,
) {
    val highlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    Row(
        Modifier.fillMaxWidth()
            .then(if (active) Modifier.background(highlight, RoundedCornerShape(ElovaireRadii.card)) else Modifier)
            .semantics { selected = active }
            .elovaireClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistArtworkPreview(songs, title, Modifier.size(48.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(localizedCountLabel(count, "song", LocalAppLanguage.current), color = readableSecondaryTextColor(),
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        }
    }
}
