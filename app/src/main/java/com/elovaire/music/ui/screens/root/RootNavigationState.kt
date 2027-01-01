package elovaire.music.droidbeauty.app.ui.screens

import android.util.Log
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions

internal class RootNavigationState(
    val navController: NavHostController,
    browsingOriginRouteState: MutableState<String>,
    selectedBottomRouteState: MutableState<String>,
    lastHomeTabRouteState: MutableState<String>,
    lastLibraryTabRouteState: MutableState<String>,
    lastPlaylistsTabRouteState: MutableState<String>,
    lastSearchTabRouteState: MutableState<String>,
    pendingTopLevelRouteState: MutableState<String?>,
    homeScrollRequestVersionState: MutableLongState,
    libraryScrollRequestVersionState: MutableLongState,
    playlistsScrollRequestVersionState: MutableLongState,
    searchScrollRequestVersionState: MutableLongState,
) {
    var browsingOriginRoute by browsingOriginRouteState
    var selectedBottomRoute by selectedBottomRouteState
    var lastHomeTabRoute by lastHomeTabRouteState
    var lastLibraryTabRoute by lastLibraryTabRouteState
    var lastPlaylistsTabRoute by lastPlaylistsTabRouteState
    var lastSearchTabRoute by lastSearchTabRouteState
    var pendingTopLevelRoute by pendingTopLevelRouteState
    val routeOwnerOverrides = mutableStateMapOf<String, String>()
    var guardBackForNavigation: (() -> Unit)? = null
    var navigationEpoch by mutableIntStateOf(0)
        private set

    private fun beginNavigationGuard() {
        navigationEpoch += 1
        guardBackForNavigation?.invoke()
    }

    var homeScrollRequestVersion by homeScrollRequestVersionState
    var libraryScrollRequestVersion by libraryScrollRequestVersionState
    var playlistsScrollRequestVersion by playlistsScrollRequestVersionState
    var searchScrollRequestVersion by searchScrollRequestVersionState
    var focusSearchField by mutableStateOf(false)

    private fun policyState(): RootNavigationPolicyState {
        return RootNavigationPolicyState(
            browsingOriginRoute = browsingOriginRoute,
            selectedBottomRoute = selectedBottomRoute,
            pendingTopLevelRoute = pendingTopLevelRoute,
        )
    }

    private fun applyPolicyState(state: RootNavigationPolicyState) {
        browsingOriginRoute = state.browsingOriginRoute
        selectedBottomRoute = state.selectedBottomRoute
        pendingTopLevelRoute = state.pendingTopLevelRoute
    }

    private var lastLoggedRoute: String? = null

    fun logRouteTransition(currentRoute: String?) {
        if (!BuildConfig.DEBUG || lastLoggedRoute == currentRoute) return
        Log.d(
            "ElovaireMotion",
            "Route ${lastLoggedRoute.normalizedNavigationRoute().orEmpty()} -> ${currentRoute.normalizedNavigationRoute().orEmpty()}",
        )
        lastLoggedRoute = currentRoute
    }

    fun syncTopLevelSelection(currentRoute: String?) {
        applyPolicyState(
            RootNavigationReducer.reduce(
                state = policyState(),
                event = RootNavigationEvent.DestinationObserved(currentRoute),
            ),
        )
    }

    fun syncRouteOwnership(
        currentBackStackEntry: androidx.navigation.NavBackStackEntry?,
        currentRoute: String?,
    ) {
        val concreteRoute = currentBackStackEntry?.concreteNavigationRoute() ?: return
        val normalizedConcreteRoute = concreteRoute.normalizedNavigationRoute()
        val ownerRoute = when (normalizedConcreteRoute) {
            HOME_ROUTE -> HOME_ROUTE
            SEARCH_ROUTE -> SEARCH_ROUTE
            ALBUMS_ROUTE -> ALBUMS_ROUTE
            PLAYLISTS_ROUTE -> PLAYLISTS_ROUTE
            "$LIBRARY_COLLECTION_ROUTE/{kind}" -> ALBUMS_ROUTE
            "$GENRE_ROUTE/{genre}",
            "$ARTIST_ROUTE/{artistName}",
            -> detailOwnerRoute(concreteRoute)

            "$PLAYLIST_ROUTE/{playlistId}",
            "$SMART_PLAYLIST_ROUTE/{smartPlaylistId}",
            SMART_PLAYLIST_EDITOR_ROUTE,
            "$SMART_PLAYLIST_EDITOR_ROUTE/{smartPlaylistId}",
            "$ALBUM_ROUTE/{albumId}",
            "$ALBUM_TAG_EDITOR_ROUTE/{albumId}",
            "$AUDIOBOOK_TAG_EDITOR_ROUTE/{bookKey}",
            -> detailOwnerRoute(concreteRoute)

            else -> topLevelOwnerRoute(currentRoute, browsingOriginRoute) ?: selectedBottomRoute
        }
        if (ownerRoute in TopLevelRoutes &&
            (concreteRoute in TopLevelRoutes || concreteRoute.isOwnerTrackedRoute())
        ) {
            routeOwnerOverrides[concreteRoute] = ownerRoute
        }
        if (concreteRoute in setOf(PLAYER_ROUTE, SETTINGS_ROUTE, MANAGE_PLAYLISTS_ROUTE, EQUALIZER_ROUTE, CROSSFADE_ROUTE, UPSCALER_ROUTE, AUDIOBOOK_SETTINGS_ROUTE, SMART_PLAYLIST_SETTINGS_ROUTE, LIBRARY_FOLDERS_ROUTE, SERVER_SETTINGS_ROUTE, CHANGELOG_ROUTE, ABOUT_ROUTE, PRIVACY_POLICY_ROUTE, RECENTLY_ADDED_ROUTE)) {
            return
        }
        if (normalizedConcreteRoute == "$ALBUM_TAG_EDITOR_ROUTE/{albumId}" ||
            normalizedConcreteRoute == "$AUDIOBOOK_TAG_EDITOR_ROUTE/{bookKey}"
        ) {
            return
        }
        if (normalizedConcreteRoute == RootRouteRegistry.ALBUM || normalizedConcreteRoute == RootRouteRegistry.PLAYLIST) {
            return
        }
        when (ownerRoute) {
            HOME_ROUTE -> lastHomeTabRoute = concreteRoute
            ALBUMS_ROUTE -> lastLibraryTabRoute = concreteRoute
            PLAYLISTS_ROUTE -> lastPlaylistsTabRoute = concreteRoute
            SEARCH_ROUTE -> lastSearchTabRoute = concreteRoute
        }
    }

    fun activeBottomRoute(currentConcreteRoute: String?, currentRoute: String?): String {
        return resolveActiveBottomRoute(
            pendingTopLevelRoute = pendingTopLevelRoute,
            routeOwner = routeOwnerOverrides[currentConcreteRoute],
            currentRoute = currentRoute,
            browsingOriginRoute = browsingOriginRoute,
            selectedBottomRoute = selectedBottomRoute,
        )
    }

    fun resetTopLevelTabState(route: String) {
        clearTopLevelScrollPositionMemory(route)
        when (route) {
            HOME_ROUTE -> {
                lastHomeTabRoute = HOME_ROUTE
                homeScrollRequestVersion += 1L
            }
            ALBUMS_ROUTE -> {
                lastLibraryTabRoute = ALBUMS_ROUTE
                libraryScrollRequestVersion += 1L
            }
            PLAYLISTS_ROUTE -> {
                lastPlaylistsTabRoute = PLAYLISTS_ROUTE
                playlistsScrollRequestVersion += 1L
            }
            SEARCH_ROUTE -> {
                lastSearchTabRoute = SEARCH_ROUTE
                searchScrollRequestVersion += 1L
            }
        }
    }

    fun navigateBottomTab(
        route: String,
        activeBottomRoute: String,
        currentRoute: String?,
    ) {
        require(route in TopLevelRoutes) { "Unknown top-level route: $route" }
        if (route != activeBottomRoute || currentRoute != route) beginNavigationGuard()
        applyPolicyState(
            RootNavigationReducer.reduce(
                state = policyState(),
                event = RootNavigationEvent.TopLevelRequested(route),
            ),
        )
        routeOwnerOverrides[route] = route
        if (route == activeBottomRoute) {
            if (currentRoute != route) {
                val poppedToTabRoot = navController.popBackStack(route, inclusive = false)
                if (!poppedToTabRoot) {
                    navController.navigate(route) {
                        launchSingleTop = true
                        restoreState = true
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                    }
                }
                resetTopLevelTabState(route)
            } else {
                resetTopLevelTabState(route)
                RootInteractionState.finish()
            }
        } else {
            val poppedToHome = route == HOME_ROUTE && navController.popBackStack(HOME_ROUTE, inclusive = false)
            if (!poppedToHome) {
                navController.navigate(route) {
                    launchSingleTop = true
                    restoreState = true
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                }
            }
        }
        if (route != activeBottomRoute || currentRoute != route) {
            RootInteractionState.begin("bottom_nav")
        }
    }

    fun navigateTo(route: String) = navigateTo(route, replaceAbove = null)

    fun selectPlaylistInPane(route: String) {
        val current = navController.currentBackStackEntry ?: return
        if (navController.previousBackStackEntry?.destination?.route != PLAYLISTS_ROUTE ||
            current.destination.route !in setOf(RootRouteRegistry.PLAYLIST, RootRouteRegistry.SMART_PLAYLIST) ||
            current.concreteNavigationRoute() == route
        ) return
        navigateTo(route, replaceAbove = PLAYLISTS_ROUTE)
    }

    fun selectSettingInPane(route: String) {
        val current = navController.currentDestination?.route ?: return
        if (navController.previousBackStackEntry?.destination?.route != SETTINGS_ROUTE ||
            current !in PairedSettingsRoutes || route == current
        ) return
        if (route !in PairedSettingsRoutes && route != LIBRARY_FOLDERS_ROUTE && route != MANAGE_PLAYLISTS_ROUTE) return
        navigateTo(route, replaceAbove = SETTINGS_ROUTE)
    }

    fun selectSearchResultInPane(route: String) {
        val current = navController.currentBackStackEntry ?: return
        if (navController.previousBackStackEntry?.destination?.route != SEARCH_ROUTE ||
            current.destination.route !in SearchDetailRoutes ||
            route.normalizedNavigationRoute() !in SearchDetailRoutes ||
            current.concreteNavigationRoute() == route
        ) return
        navigateTo(route, replaceAbove = SEARCH_ROUTE)
    }

    private fun navigateTo(route: String, replaceAbove: String?, origin: ExpandOrigin? = null) {
        if (route in TopLevelRoutes) {
            navigateBottomTab(
                route = route,
                activeBottomRoute = activeBottomRoute(
                    currentConcreteRoute = navController.currentBackStackEntry?.concreteNavigationRoute(),
                    currentRoute = navController.currentBackStackEntry?.destination?.route,
                ),
                currentRoute = navController.currentBackStackEntry?.destination?.route,
            )
            return
        }
        if (route.isOwnerTrackedRoute()) {
            val currentConcreteRoute = navController.currentBackStackEntry?.concreteNavigationRoute()
            val currentRoute = navController.currentBackStackEntry?.destination?.route
            routeOwnerOverrides[route] = activeBottomRoute(currentConcreteRoute, currentRoute)
        }
        beginNavigationGuard()
        navController.navigate(route) {
            if (replaceAbove != null) popUpTo(replaceAbove) { inclusive = false }
            launchSingleTop = true
        }
        if (route.isExpandFromTileRoute()) {
            navController.currentBackStackEntry?.savedStateHandle?.apply {
                this[DETAIL_POSITION] = origin?.let { floatArrayOf(it.xFraction, it.yFraction) }
                this[DETAIL_ARTWORK] = origin?.artworkToken
            }
        }
        RootInteractionState.begin("navigation")
    }

    fun openTile(route: String, origin: ExpandOrigin) {
        navigateTo(route, replaceAbove = null, origin = origin)
    }

    fun navigateUp() {
        if (navController.previousBackStackEntry != null) beginNavigationGuard()
        pendingTopLevelRoute = null
        if (navController.navigateUp()) {
            RootInteractionState.begin("back")
        } else {
            RootInteractionState.finish()
        }
    }

    private fun detailOwnerRoute(concreteRoute: String): String {
        return routeOwnerOverrides[concreteRoute]
            ?: navController.previousBackStackEntry?.concreteNavigationRoute()?.let(routeOwnerOverrides::get)
            ?: topLevelOwnerRoute(
                navController.previousBackStackEntry?.destination?.route,
                browsingOriginRoute,
            )
            ?: browsingOriginRoute.takeIf { it in TopLevelRoutes }
            ?: selectedBottomRoute
    }

    fun openAlbum(album: Album, origin: ExpandOrigin, source: AlbumOpenSource) {
        if (BuildConfig.DEBUG) {
            Log.d("ElovaireMotion", "Album transition ${source.name} -> AlbumDetail")
        }
        openTile(Routes.album(album.id), origin)
    }
}

@Composable
internal fun rememberRootNavigationState(
    navController: NavHostController,
): RootNavigationState {
    val browsingOriginRoute = rememberSaveable { mutableStateOf(HOME_ROUTE) }
    val selectedBottomRoute = rememberSaveable { mutableStateOf(HOME_ROUTE) }
    val lastHomeTabRoute = rememberSaveable { mutableStateOf(HOME_ROUTE) }
    val lastLibraryTabRoute = rememberSaveable { mutableStateOf(ALBUMS_ROUTE) }
    val lastPlaylistsTabRoute = rememberSaveable { mutableStateOf(PLAYLISTS_ROUTE) }
    val lastSearchTabRoute = rememberSaveable { mutableStateOf(SEARCH_ROUTE) }
    val pendingTopLevelRoute = rememberSaveable { mutableStateOf<String?>(null) }
    val homeScrollRequestVersion = remember { mutableLongStateOf(0L) }
    val libraryScrollRequestVersion = remember { mutableLongStateOf(0L) }
    val playlistsScrollRequestVersion = remember { mutableLongStateOf(0L) }
    val searchScrollRequestVersion = remember { mutableLongStateOf(0L) }
    return remember(
        navController,
        browsingOriginRoute,
        selectedBottomRoute,
        lastHomeTabRoute,
        lastLibraryTabRoute,
        lastPlaylistsTabRoute,
        lastSearchTabRoute,
        pendingTopLevelRoute,
        homeScrollRequestVersion,
        libraryScrollRequestVersion,
        playlistsScrollRequestVersion,
        searchScrollRequestVersion,
    ) {
        RootNavigationState(
            navController = navController,
            browsingOriginRouteState = browsingOriginRoute,
            selectedBottomRouteState = selectedBottomRoute,
            lastHomeTabRouteState = lastHomeTabRoute,
            lastLibraryTabRouteState = lastLibraryTabRoute,
            lastPlaylistsTabRouteState = lastPlaylistsTabRoute,
            lastSearchTabRouteState = lastSearchTabRoute,
            pendingTopLevelRouteState = pendingTopLevelRoute,
            homeScrollRequestVersionState = homeScrollRequestVersion,
            libraryScrollRequestVersionState = libraryScrollRequestVersion,
            playlistsScrollRequestVersionState = playlistsScrollRequestVersion,
            searchScrollRequestVersionState = searchScrollRequestVersion,
        )
    }
}

private val SearchDetailRoutes = setOf(
    RootRouteRegistry.ALBUM, RootRouteRegistry.ARTIST, RootRouteRegistry.AUDIOBOOK, RootRouteRegistry.PLAYLIST,
)

private fun String.isOwnerTrackedRoute(): Boolean {
    if (startsWith("$AUDIOBOOK_ROUTE/")) return true
    return startsWith("$ALBUM_ROUTE/") ||
        startsWith("$PLAYLIST_ROUTE/") ||
        startsWith("$SMART_PLAYLIST_ROUTE/") ||
        startsWith("$ARTIST_ROUTE/") ||
        startsWith("$GENRE_ROUTE/") ||
        startsWith("$LIBRARY_COLLECTION_ROUTE/") ||
        startsWith("$ALBUM_TAG_EDITOR_ROUTE/") ||
        startsWith("$AUDIOBOOK_TAG_EDITOR_ROUTE/") ||
        this == SMART_PLAYLIST_EDITOR_ROUTE ||
        startsWith("$SMART_PLAYLIST_EDITOR_ROUTE/")
}

internal fun clearTopLevelScrollPositionMemory(route: String) {
    val screens = topLevelScrollScreens[route] ?: return
    fun belongsToTab(key: String) = key.substringBefore('|') in screens
    lazyListPositionCache.removeIf(::belongsToTab)
    lazyGridPositionCache.removeIf(::belongsToTab)
}

private const val DETAIL_POSITION = "detailPosition"
private const val DETAIL_ARTWORK = "detailArtwork"

// A nested detail must return to its own source even after another tile has opened.
internal fun NavBackStackEntry.detailOrigin(): ExpandOrigin {
    if (!destination.route.isExpandFromTileRoute()) return ExpandOrigin()
    val position = savedStateHandle.get<FloatArray>(DETAIL_POSITION) ?: return ExpandOrigin()
    return ExpandOrigin(position[0], position[1], savedStateHandle[DETAIL_ARTWORK])
}

internal fun String?.isAlbumDetailRoute(): Boolean = this == "$ALBUM_ROUTE/{albumId}"

internal fun resolveForwardEnterTransition(
    transition: NavHostTransitionResolution,
    expandOrigin: ExpandOrigin,
    motionTransitions: MotionTransitions,
): EnterTransition = when {
    transition.targetRoute == PLAYER_ROUTE -> EnterTransition.None
    transition.targetUsesTileExpand -> motionTransitions.albumDetailForwardEnter(expandOrigin.toTransformOrigin())
    transition.targetRoute.isAlbumDetailRoute() -> motionTransitions.albumDetailForwardEnter(expandOrigin.toTransformOrigin())
    transition.targetUsesDetailTransition -> motionTransitions.detailForwardEnter()
    transition.topLevelTransition.isTopLevelTransition -> motionTransitions.topLevelEnter(transition.topLevelTransition.isForward)
    else -> motionTransitions.fullScreenForwardEnter()
}

internal fun resolveForwardExitTransition(
    transition: NavHostTransitionResolution,
    motionTransitions: MotionTransitions,
): ExitTransition = when {
    transition.targetRoute == PLAYER_ROUTE -> ExitTransition.None
    transition.targetUsesTileExpand -> motionTransitions.albumDetailForwardExit()
    transition.targetRoute.isAlbumDetailRoute() -> motionTransitions.albumDetailForwardExit()
    transition.targetUsesDetailTransition -> motionTransitions.detailForwardExit()
    transition.topLevelTransition.isTopLevelTransition -> motionTransitions.topLevelExit()
    else -> motionTransitions.fullScreenForwardExit()
}

internal fun resolvePopEnterTransition(
    transition: NavHostTransitionResolution,
    motionTransitions: MotionTransitions,
): EnterTransition = when {
    transition.initialRoute == PLAYER_ROUTE -> EnterTransition.None
    transition.initialUsesTileExpand -> motionTransitions.albumDetailBackEnter()
    transition.initialRoute.isAlbumDetailRoute() -> motionTransitions.albumDetailBackEnter()
    transition.initialUsesDetailTransition -> motionTransitions.detailBackEnter()
    transition.topLevelTransition.isTopLevelTransition -> motionTransitions.topLevelEnter(transition.topLevelTransition.isForward)
    else -> motionTransitions.fullScreenBackEnter()
}

internal fun resolvePopExitTransition(
    transition: NavHostTransitionResolution,
    expandOrigin: ExpandOrigin,
    motionTransitions: MotionTransitions,
): ExitTransition = when {
    transition.initialRoute == PLAYER_ROUTE -> ExitTransition.None
    transition.initialUsesTileExpand -> motionTransitions.albumDetailBackExit(expandOrigin.toTransformOrigin())
    transition.initialRoute.isAlbumDetailRoute() -> motionTransitions.albumDetailBackExit(expandOrigin.toTransformOrigin())
    transition.initialUsesDetailTransition -> motionTransitions.detailBackExit()
    transition.topLevelTransition.isTopLevelTransition -> motionTransitions.topLevelExit()
    else -> motionTransitions.fullScreenBackExit()
}
