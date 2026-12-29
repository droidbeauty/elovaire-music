package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import elovaire.music.droidbeauty.app.data.artist.ArtistDiscographyReader
import elovaire.music.droidbeauty.app.data.update.AppUpdateUiState
import elovaire.music.droidbeauty.app.data.update.UpdateController
import elovaire.music.droidbeauty.app.ui.screens.UpdateAvailableDialog
import elovaire.music.droidbeauty.app.ui.motion.MotionVisibilityHost
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs

@Composable
internal fun BoxScope.RootOverlayHost(
    showTopBarMenu: Boolean,
    onDismissTopBarMenu: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenChangelog: () -> Unit,
    onOpenAbout: () -> Unit,
    showChangelogSheet: Boolean,
    onDismissChangelogSheet: () -> Unit,
    showPlaylistCreateDialog: Boolean,
    onDismissPlaylistCreateDialog: () -> Unit,
    onCreatePlaylist: PlaylistCreateAction,
    updateController: UpdateController,
    updateState: AppUpdateUiState,
    artistInfoArtist: String?,
    artistInfoReader: ArtistDiscographyReader,
    libraryAlbums: List<elovaire.music.droidbeauty.app.domain.model.Album> = emptyList(),
    onDismissArtistInfo: () -> Unit,
) {
    val motion = rememberMotionSpecs()
    if (showTopBarMenu) LocalSheetBackdrop.current?.RegisterPopup()
    val menuDim = animateFloatAsState(
        targetValue = if (showTopBarMenu) 0.16f else 0f,
        animationSpec = if (showTopBarMenu) motion.fadeIn() else motion.fadeOut(),
        label = "top_menu_backdrop",
    )
    TopBarContextMenuOverlay(
        expanded = showTopBarMenu,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(RootLayerZ.TopBarMenu)
            .drawBehind {
                if (menuDim.value > 0f) drawRect(Color.Black, alpha = menuDim.value)
            },
        onDismiss = onDismissTopBarMenu,
        onOpenSettings = onOpenSettings,
        onOpenEqualizer = onOpenEqualizer,
        onOpenChangelog = onOpenChangelog,
        onOpenAbout = onOpenAbout,
    )
    ChangelogSheet(
        visible = showChangelogSheet,
        onDismiss = onDismissChangelogSheet,
        modifier = Modifier.zIndex(RootLayerZ.ChangelogSheet),
    )
    PlaylistCreateFullScreenLayer(
        visible = showPlaylistCreateDialog,
        surfaceId = "playlists.create_screen",
        modifier = Modifier
            .fillMaxSize()
            .zIndex(RootLayerZ.PlaylistCreate),
        onDismiss = onDismissPlaylistCreateDialog,
        onCreatePlaylist = onCreatePlaylist,
        onCreated = { onDismissPlaylistCreateDialog() },
    )
    if (updateController.isSupported) {
        SheetOverlayHost(
            visible = updateState.availableRelease != null,
            surfaceId = "root.update_dialog",
            modifier = Modifier.zIndex(RootLayerZ.UpdateDialog),
            onDismiss = updateController::dismissAvailableUpdate,
        ) {
            rememberSheetData(updateState.availableRelease)?.let { release ->
                UpdateAvailableDialog(
                    controller = updateController,
                    state = updateState,
                    release = release,
                    visible = updateState.availableRelease != null,
                )
            }
        }
    }
    ArtistDiscographyPopup(
        artistName = artistInfoArtist,
        reader = artistInfoReader,
        libraryAlbums = libraryAlbums,
        visible = artistInfoArtist != null,
        onDismiss = onDismissArtistInfo,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(RootLayerZ.ArtistInfo),
    )
}

@Composable
internal fun ChangelogSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SheetOverlayHost(visible, "ChangelogSheetOverlay", onDismiss, modifier) {
        ChangelogBottomSheetOverlay(rememberChangelogReleases(), visible, onDismiss)
    }
}

// Scoped to the animated content so a subsequent opening cannot inherit stale data.
@Composable
internal fun <T : Any> rememberSheetData(value: T?): T? {
    var lastValue by remember { mutableStateOf(value) }
    if (value != null) SideEffect { lastValue = value }
    return value ?: lastValue
}

@Composable
internal fun SheetOverlayHost(
    visible: Boolean,
    surfaceId: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    MotionVisibilityHost(
        visible = visible,
        surfaceId = surfaceId,
        modifier = modifier.fillMaxSize(),
        enter = EnterTransition.None,
        exit = ExitTransition.None,
    ) {
        if (visible) LocalSheetBackdrop.current?.RegisterPopup()
        BackHandler(enabled = visible, onBack = onDismiss)
        val transitions = rememberMotionTransitions()
        // The scrim drives the overlay lifetime without fading the card a second time.
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.matchParentSize()
                    .animateEnterExit(enter = transitions.scrimEnter(), exit = transitions.scrimExit())
                    .background(Color.Black.copy(alpha = 0.46f))
                    .clickable(
                        enabled = visible,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            content()
        }
    }
}
