package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.screens.common.SectionHeading
import elovaire.music.droidbeauty.app.ui.i18n.audiobookSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.nowPlayingBarStyleCopy
import elovaire.music.droidbeauty.app.ui.i18n.privacyPolicyCopy
import elovaire.music.droidbeauty.app.ui.i18n.serverSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.settingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistSettingsCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerCopy

// Do not offer replacement navigation inside a folder editor or a pending file operation.
internal val PairedSettingsRoutes = setOf(
    HOME_LAYOUT_ROUTE, NOW_PLAYING_BAR_STYLE_ROUTE, EQUALIZER_ROUTE, CROSSFADE_ROUTE,
    UPSCALER_ROUTE, AUDIOBOOK_SETTINGS_ROUTE, SERVER_SETTINGS_ROUTE,
    SMART_PLAYLIST_SETTINGS_ROUTE, PRIVACY_POLICY_ROUTE, CHANGELOG_ROUTE,
)

internal fun NavGraphBuilder.settingsPage(
    route: String,
    nav: RootNavigationState,
    bottomPadding: Dp,
    content: @Composable () -> Unit,
) {
    composable(route) { entry ->
        val fromSettings = remember(entry) {
            nav.navController.previousBackStackEntry?.destination?.route == SETTINGS_ROUTE
        }
        if (fromSettings) {
            BrowseDetailRoute(browser = {
                SettingsBrowser(route, bottomPadding, nav::selectSettingInPane)
            }) { content() }
        } else content()
    }
}

@Composable
private fun SettingsBrowser(selected: String, bottomPadding: Dp, onSelect: (String) -> Unit) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { settingsCopy(language) }
    val entries = remember(language) {
        listOf(
            HOME_LAYOUT_ROUTE to homeLayoutTitle(language),
            NOW_PLAYING_BAR_STYLE_ROUTE to nowPlayingBarStyleCopy(language).title,
            EQUALIZER_ROUTE to copy.equalizer,
            CROSSFADE_ROUTE to copy.crossfadeTitle,
            UPSCALER_ROUTE to upscalerCopy(language).title,
            AUDIOBOOK_SETTINGS_ROUTE to audiobookSettingsCopy(language).title,
            LIBRARY_FOLDERS_ROUTE to libraryFoldersCopy(language).title,
            SERVER_SETTINGS_ROUTE to serverSettingsCopy(language).title,
            MANAGE_PLAYLISTS_ROUTE to copy.managePlaylistsTitle,
            SMART_PLAYLIST_SETTINGS_ROUTE to smartPlaylistSettingsCopy(language).title,
            PRIVACY_POLICY_ROUTE to privacyPolicyCopy(language).title,
            CHANGELOG_ROUTE to copy.changelog,
        )
    }
    val state = rememberElovaireLazyListState("settings_browser")
    Column(Modifier.fillMaxSize()) {
        DetailListTopBar(copy.settings, subtitle = null, onBack = {}, showBack = false)
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = bottomPadding + 20.dp),
        ) {
            items(entries, key = { it.first }) { (route, title) ->
                // Keep each heading in its first item's slot so route indices still match the list.
                val heading = Modifier.padding(start = 10.dp, end = 10.dp, top = if (route == HOME_LAYOUT_ROUTE) 4.dp else 16.dp, bottom = 6.dp)
                when (route) {
                    HOME_LAYOUT_ROUTE -> SectionHeading(copy.appearance, R.drawable.ic_lucide_palette, heading)
                    EQUALIZER_ROUTE -> SectionHeading(copy.sound, R.drawable.ic_lucide_volume_2, heading)
                    LIBRARY_FOLDERS_ROUTE -> SectionHeading(commonUiCopy(language).library, R.drawable.ic_lucide_library, heading)
                    PRIVACY_POLICY_ROUTE -> SectionHeading(copy.otherSettings, R.drawable.ic_lucide_settings, heading)
                }
                SettingNavigationRow(
                    title = title, subtitle = "", onClick = { onSelect(route) },
                    modifier = Modifier.fillMaxWidth().openedCollectionRow(route == selected).padding(horizontal = 10.dp),
                )
            }
        }
    }
    LaunchedEffect(selected, state) {
        val index = entries.indexOfFirst { it.first == selected }
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
    }
}
