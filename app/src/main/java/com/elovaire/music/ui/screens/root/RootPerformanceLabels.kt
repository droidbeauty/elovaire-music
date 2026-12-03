package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.ui.performance.PerformanceState

@Suppress("CyclomaticComplexMethod")
internal fun rootPerformanceRouteLabel(route: String?): String? {
    return when (route) {
        null -> null
        HOME_ROUTE -> "home"
        ALBUMS_ROUTE -> "library_hub"
        PLAYLISTS_ROUTE -> "playlists"
        SEARCH_ROUTE -> "search"
        SETTINGS_ROUTE -> "settings"
        MANAGE_PLAYLISTS_ROUTE -> "manage_playlists"
        LIBRARY_FOLDERS_ROUTE -> "library_folders"
        SERVER_SETTINGS_ROUTE -> "server_settings"
        CHANGELOG_ROUTE -> "changelog"
        ABOUT_ROUTE -> "about"
        PRIVACY_POLICY_ROUTE -> "privacy_policy"
        EQUALIZER_ROUTE -> "equalizer"
        CROSSFADE_ROUTE -> "crossfade"
        UPSCALER_ROUTE -> "upscaler"
        AUDIOBOOK_SETTINGS_ROUTE -> "audiobook_settings"
        SMART_PLAYLIST_SETTINGS_ROUTE -> "smart_playlist_settings"
        PLAYER_ROUTE -> "now_playing"
        AUDIOBOOKS_ROUTE -> "audiobooks"
        else -> when {
            route.startsWith("$ALBUM_ROUTE/") || route == "$ALBUM_ROUTE/{albumId}" -> "album_detail"
            route.startsWith("$PLAYLIST_ROUTE/") || route == "$PLAYLIST_ROUTE/{playlistId}" -> "playlist_detail"
            route.startsWith("$ARTIST_ROUTE/") || route == "$ARTIST_ROUTE/{artistName}" -> "artist_detail"
            route.startsWith("$GENRE_ROUTE/") || route == "$GENRE_ROUTE/{genre}" -> "genre_detail"
            route.startsWith("$LIBRARY_COLLECTION_ROUTE/") || route == "$LIBRARY_COLLECTION_ROUTE/{kind}" -> "library_collection"
            route.startsWith("$AUDIOBOOK_ROUTE/") || route == "$AUDIOBOOK_ROUTE/{bookKey}" -> "audiobook_detail"
            route.startsWith("$ALBUM_TAG_EDITOR_ROUTE/") || route == "$ALBUM_TAG_EDITOR_ROUTE/{albumId}" -> "tag_editor"
            route.startsWith("$AUDIOBOOK_TAG_EDITOR_ROUTE/") || route == "$AUDIOBOOK_TAG_EDITOR_ROUTE/{bookKey}" -> "audiobook_tag_editor"
            else -> "other"
        }
    }
}

internal fun rootPerformanceLibraryLabel(libraryState: LibraryUiState): String {
    return when {
        libraryState.isLoading -> "library_loading"
        libraryState.scanProgress in 0f..0.999f -> "scan_active"
        else -> "scan_idle"
    }
}

internal object RootInteractionState {
    private var currentKind by mutableStateOf<String?>(null)

    fun begin(kind: String) {
        currentKind = kind
    }

    fun finish() {
        currentKind = null
    }

    fun label(): String = currentKind ?: "idle"
}

internal fun rootPerformanceInteractionLabel(): String = RootInteractionState.label()

internal fun rootPerformancePlaybackLabel(isPlaybackActuallyPlaying: Boolean): String {
    return if (isPlaybackActuallyPlaying) "playing" else "idle"
}

internal fun rootPerformanceLibraryWorkLabel(libraryState: LibraryUiState): String {
    return when {
        libraryState.isLoading -> "scan"
        libraryState.scanProgress in 0f..0.999f -> "reconcile"
        else -> "idle"
    }
}

@Composable
internal fun RootPerformanceStates(
    route: String?,
    libraryState: LibraryUiState,
    isPlaybackActuallyPlaying: Boolean,
) {
    val routeLabel = rootPerformanceRouteLabel(route)
    PerformanceState("route", routeLabel)
    PerformanceState("screen", routeLabel)
    PerformanceState("library", rootPerformanceLibraryLabel(libraryState))
    PerformanceState("interaction", rootPerformanceInteractionLabel())
    PerformanceState("playback_state", rootPerformancePlaybackLabel(isPlaybackActuallyPlaying))
    PerformanceState("library_work", rootPerformanceLibraryWorkLabel(libraryState))
}
