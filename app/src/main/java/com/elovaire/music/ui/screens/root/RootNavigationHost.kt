package elovaire.music.droidbeauty.app.ui.screens

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import elovaire.music.droidbeauty.app.ui.motion.MotionTransitions

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun RootNavigationHost(
    navState: RootNavigationState,
    motionTransitions: MotionTransitions,
    modifier: Modifier = Modifier,
    songs: List<elovaire.music.droidbeauty.app.domain.model.Song> = emptyList(),
    content: NavGraphBuilder.() -> Unit,
) {
    val navigationMotionResolver = remember { NavigationMotionResolver() }
    val sharedTransitionController = remember { AlbumSharedTransitionController() }
    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(
            LocalSmartProjection provides rememberSmartProjection(songs),
            LocalAlbumSharedTransitionScope provides this,
            LocalAlbumSharedTransitionController provides sharedTransitionController,
        ) {
            NavHost(
                navController = navState.navController,
                startDestination = HOME_ROUTE,
                modifier = Modifier,
                enterTransition = {
                    resolveForwardEnterTransition(
                        transition = navigationMotionResolver.resolve(
                            NavigationMotionKey(
                                initialRoute = initialState.destination.route,
                                targetRoute = targetState.destination.route,
                                initialFallbackTopLevelRoute = navState.browsingOriginRoute,
                                targetFallbackTopLevelRoute = navState.selectedBottomRoute,
                                detailMode = navState.detailRouteTransitionMode,
                            ),
                        ),
                        expandOrigin = navState.detailExpandOrigin,
                        motionTransitions = motionTransitions,
                    )
                },
                exitTransition = {
                    resolveForwardExitTransition(
                        transition = navigationMotionResolver.resolve(
                            NavigationMotionKey(
                                initialRoute = initialState.destination.route,
                                targetRoute = targetState.destination.route,
                                initialFallbackTopLevelRoute = navState.browsingOriginRoute,
                                targetFallbackTopLevelRoute = navState.selectedBottomRoute,
                                detailMode = navState.detailRouteTransitionMode,
                            ),
                        ),
                        motionTransitions = motionTransitions,
                    )
                },
                popEnterTransition = {
                    resolvePopEnterTransition(
                        transition = navigationMotionResolver.resolve(
                            NavigationMotionKey(
                                initialRoute = initialState.destination.route,
                                targetRoute = targetState.destination.route,
                                initialFallbackTopLevelRoute = navState.browsingOriginRoute,
                                targetFallbackTopLevelRoute = navState.selectedBottomRoute,
                                detailMode = navState.detailRouteTransitionMode,
                            ),
                        ),
                        motionTransitions = motionTransitions,
                    )
                },
                popExitTransition = {
                    resolvePopExitTransition(
                        transition = navigationMotionResolver.resolve(
                            NavigationMotionKey(
                                initialRoute = initialState.destination.route,
                                targetRoute = targetState.destination.route,
                                initialFallbackTopLevelRoute = navState.browsingOriginRoute,
                                targetFallbackTopLevelRoute = navState.selectedBottomRoute,
                                detailMode = navState.detailRouteTransitionMode,
                            ),
                        ),
                        expandOrigin = navState.detailExpandOrigin,
                        motionTransitions = motionTransitions,
                    )
                },
                builder = content,
            )
            DeferBackUntilNavigationSettles(navState)
        }
    }
}

@Composable
internal fun DeferBackUntilNavigationSettles(navState: RootNavigationState) {
    val dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
    val lifecycleOwner = LocalLifecycleOwner.current
    val visibleEntries by navState.navController.visibleEntries.collectAsState()
    val currentEntry by navState.navController.currentBackStackEntryAsState()
    val entryState = currentEntry?.lifecycle?.currentStateFlow?.collectAsState()?.value
    var backRequested by remember { mutableStateOf(false) }
    val callback = remember {
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                backRequested = true
            }
        }
    }

    DisposableEffect(dispatcher, lifecycleOwner, navState) {
        dispatcher.addCallback(lifecycleOwner, callback)
        // Only app-initiated navigation arms the guard. Predictive Back also makes two
        // entries visible; arming from that observation would steal its completion.
        // Enable synchronously before another Back event can arrive.
        navState.guardBackForNavigation = { callback.isEnabled = true }
        onDispose {
            navState.guardBackForNavigation = null
            callback.remove()
        }
    }

    LaunchedEffect(visibleEntries, currentEntry, entryState, navState.navigationEpoch, backRequested) {
        val settled = currentEntry === navState.navController.currentBackStackEntry &&
            entryState == Lifecycle.State.RESUMED && navState.navController.visibleEntries.value.size <= 1
        if (settled && backRequested) {
            backRequested = false
            callback.isEnabled = false
            navState.navigateUp()
        } else if (settled) {
            callback.isEnabled = false
        }
    }
}
