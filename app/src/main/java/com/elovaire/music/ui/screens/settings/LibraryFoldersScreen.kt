package elovaire.music.droidbeauty.app.ui.screens
import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.interaction.elovaireCombinedClickable
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.screens.common.EditorTextField

import androidx.activity.compose.BackHandler
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelectionResolver
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.data.library.network.NetworkProbeResult
import elovaire.music.droidbeauty.app.data.library.network.NetworkServiceDiscovery
import elovaire.music.droidbeauty.app.data.library.network.DiscoveredNetworkService
import elovaire.music.droidbeauty.app.data.library.network.NetworkLocalNetworkPermissionException
import elovaire.music.droidbeauty.app.data.library.network.JellyfinLibrary
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspection
import elovaire.music.droidbeauty.app.data.library.network.toProbeResult
import elovaire.music.droidbeauty.app.data.library.network.readSftpPrivateKey
import elovaire.music.droidbeauty.app.core.AndroidCapabilities
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.NetworkSourcesCopy
import elovaire.music.droidbeauty.app.ui.i18n.networkSourcesCopy
import elovaire.music.droidbeauty.app.ui.i18n.searchCopy
import elovaire.music.droidbeauty.app.ui.i18n.playbackNavigationAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.i18n.localizedAllSongsSource
import elovaire.music.droidbeauty.app.ui.i18n.openSubsonicApiKeyLabel
import elovaire.music.droidbeauty.app.ui.i18n.SftpCredentialCopy
import elovaire.music.droidbeauty.app.ui.i18n.sftpCredentialCopy
import elovaire.music.droidbeauty.app.ui.i18n.sftpTrustCopy
import elovaire.music.droidbeauty.app.ui.i18n.serverReadOnlyLabel
import elovaire.music.droidbeauty.app.ui.i18n.playlistManagementCopy
import elovaire.music.droidbeauty.app.ui.i18n.sleepTimerCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.InlineActionMotionHost
import elovaire.music.droidbeauty.app.ui.motion.ElovaireAnimatedContent
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.theme.DestructiveRed
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import elovaire.music.droidbeauty.app.ui.theme.elovaireScaledSp
import elovaire.music.droidbeauty.app.platform.takePersistableTreePermission
import elovaire.music.droidbeauty.app.platform.releasePersistableTreePermission
import java.util.UUID
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import androidx.compose.runtime.rememberCoroutineScope

@OptIn(ExperimentalHazeApi::class)
@Suppress("LongMethod")
@Composable
internal fun LibraryFoldersScreen(
    appLanguage: AppLanguage,
    folders: List<LibraryFolderSelection>,
    networkSources: List<NetworkLibrarySource>,
    networkProbeResults: Map<String, NetworkProbeResult>,
    songs: List<Song>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onAddFolder: (Uri) -> Unit,
    onAddNetworkSource: (NetworkLibrarySource, NetworkCredentials) -> Unit,
    onRemoveFolder: (LibraryFolderSelection) -> Unit,
    onRemoveNetworkSource: (NetworkLibrarySource) -> Unit,
    onRefresh: () -> Unit,
    onListJellyfinLibraries: (suspend (String, String, String, String) -> List<JellyfinLibrary>)? = null,
    onInspectSftpHost: (suspend (String, String) -> SftpHostInspection)? = null,
    onCheckOpenSubsonicApiKey: (suspend (String) -> Boolean)? = null,
    onResolveOpenSubsonicApiKey: (suspend (String, String, String, String) -> String)? = null,
) {
    val context = LocalContext.current
    val copy = remember(appLanguage) { libraryFoldersCopy(appLanguage) }
    val networkCopy = remember(appLanguage) { networkSourcesCopy(appLanguage) }
    val motionSpecs = rememberMotionSpecs()
    val listState = rememberLazyListState()
    val sourceChooserHazeState = rememberHazeState()
    val songsByFolder = remember(folders, songs) {
        folders.associateWith { folder -> songs.songsInFolder(folder) }
    }
    var editMode by rememberSaveable { mutableStateOf(false) }
    var showSourceChooser by rememberSaveable { mutableStateOf(false) }
    var showNetworkEditor by rememberSaveable { mutableStateOf(false) }
    var editingNetworkSourceId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingNetworkSource = networkSources.firstOrNull { it.id == editingNetworkSourceId }
    var pendingNetworkRemoval by remember { mutableStateOf<NetworkLibrarySource?>(null) }
    BackHandler(enabled = showSourceChooser) {
        showSourceChooser = false
    }
    BackHandler(enabled = editMode && !showSourceChooser && !showNetworkEditor) {
        editMode = false
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (takePersistableTreePermission(context, uri)) {
            onAddFolder(uri)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (!showNetworkEditor) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(sourceChooserHazeState, zIndex = -1f)
                    .background(MaterialTheme.colorScheme.background),
            ) {
            LazyColumn(
                state = listState,
                overscrollEffect = null,
                modifier = Modifier
                    .fillMaxSize()
                    .ensureSingleItemRubberBand(listState),
                contentPadding = PaddingValues(
                    start = ElovaireSpacing.screenHorizontalPadding,
                    top = topBarOccupiedHeight() + 60.dp,
                    end = ElovaireSpacing.screenHorizontalPadding,
                    bottom = bottomPadding + buttonNavigationScrollBoost() + 104.dp,
                ),
            ) {
            if (networkSources.isNotEmpty()) {
                item {
                    Text(
                        text = networkCopy.sectionTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                items(
                    items = networkSources,
                    key = NetworkLibrarySource::id,
                    contentType = { "network-library-source-row" },
                ) { source ->
                    val status = networkSourceStatus(networkProbeResults[source.id]?.availability, networkCopy, copy.unavailable)
                    LibraryFolderListRow(
                        title = source.name,
                        subtitle = "${source.protocol.displayName()} • ${source.server}/${source.shareOrPath}".trimEnd('/'),
                        songCountLabel = localizedCountLabel(
                            songs.count { song -> song.uri.host == source.id },
                            "song",
                            appLanguage,
                        ),
                        trailingLabel = status,
                        showRemove = editMode,
                        removeLabel = networkCopy.remove,
                        iconResId = R.drawable.ic_lucide_library,
                        onClick = {
                            editingNetworkSourceId = source.id
                            showNetworkEditor = true
                        },
                        onLongClick = { editMode = true },
                        onRemove = { pendingNetworkRemoval = source },
                    )
                }
            }
            if (folders.isEmpty() && networkSources.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 42.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = copy.noFoldersTitle,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = copy.noFoldersMessage,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                items(
                    items = folders,
                    key = { folder -> folder.uri?.toString() ?: folder.path },
                    contentType = { "library-folder-row" },
                ) { folder ->
                    val unavailable by produceState(false, folder, context) {
                        value = withContext(Dispatchers.IO) { !folder.isAvailable(context) }
                    }
                    val folderSongs = songsByFolder[folder].orEmpty()
                    val isAudiobookFolder = folder.displayName.contains("audiobook", ignoreCase = true) ||
                        folder.path.contains("audiobook", ignoreCase = true) ||
                        folderSongs.any { it.mediaKind == AudioMediaKind.Audiobook }
                    LibraryFolderListRow(
                        title = folder.displayName,
                        subtitle = if (unavailable) {
                            copy.unavailableSubtitle
                        } else {
                            folder.path.takeUnless(LibraryFolderSelectionResolver::isUriBackedPath) ?: folder.displayName
                        },
                        songCountLabel = localizedCountLabel(
                            folderSongs.size,
                            if (isAudiobookFolder) "audiobook" else "song",
                            appLanguage,
                        ),
                        trailingLabel = if (unavailable) copy.unavailable else null,
                        showRemove = editMode,
                        removeLabel = uiPhrase(appLanguage, UiPhrase.Delete),
                        iconResId = R.drawable.ic_lucide_library,
                        onClick = {},
                        onLongClick = { editMode = true },
                        onRemove = {
                            onRemoveFolder(folder)
                            if (LibraryFolderSelectionResolver.isLastUriSelection(folder, folders)) {
                                folder.uri?.let { uri -> releasePersistableTreePermission(context, uri) }
                            }
                        },
                    )
                }
            }
            }
            AnimatedVisibility(
                visible = !editMode && !showSourceChooser,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomPadding + navigationBarInsetDp() + 20.dp),
                enter = fadeIn(animationSpec = motionSpecs.fadeIn()),
                exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
            ) {
                SettingsActionPill(
                    text = networkCopy.addSource,
                    onClick = { showSourceChooser = true },
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(
                        start = ElovaireSpacing.screenHorizontalPadding,
                        top = topBarOccupiedHeight() + ElovaireSpacing.detailListTopGap,
                        end = ElovaireSpacing.screenHorizontalPadding,
                    )
                    .height(60.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    text = copy.removalSafety.trimEnd('.'),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PinnedBackTopBar(
                title = commonUiCopy(appLanguage).library,
                onBack = onBack,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { editMode = !editMode }) {
                    Text(if (editMode) copy.done else copy.edit)
                }
                HeaderIconButton(
                    iconResId = R.drawable.ic_lucide_refresh_ccw,
                    contentDescription = copy.refresh,
                    showBackground = false,
                    onClick = onRefresh,
                )
            }
            }
            LibrarySourceChooserSheet(
                visible = showSourceChooser,
                hazeState = sourceChooserHazeState,
                addFolderLabel = copy.addFolder,
                copy = networkCopy,
                onDismiss = { showSourceChooser = false },
                onAddFolder = {
                    showSourceChooser = false
                    folderPicker.launch(defaultLibraryPickerUri())
                },
                onAddNetwork = {
                    showSourceChooser = false
                    editingNetworkSourceId = null
                    showNetworkEditor = true
                },
            )
            NetworkSourceRemovalDialog(
                source = pendingNetworkRemoval,
                copy = networkCopy,
                cancelLabel = uiPhrase(appLanguage, UiPhrase.Cancel),
                offlineNotice = elovaire.music.droidbeauty.app.ui.i18n.offlineSourceRemovalNotice(appLanguage),
                onDismiss = { pendingNetworkRemoval = null },
                onConfirm = { source ->
                    pendingNetworkRemoval = null
                    onRemoveNetworkSource(source)
                },
            )
        } else if (editingNetworkSourceId != null && editingNetworkSource == null) {
            BackHandler {
                showNetworkEditor = false
                editingNetworkSourceId = null
            }
            PinnedBackTopBar(
                title = networkCopy.editorTitle,
                onBack = {
                    showNetworkEditor = false
                    editingNetworkSourceId = null
                },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        } else {
            NetworkSourceEditorScreen(
                appLanguage = appLanguage,
                source = editingNetworkSource,
                probeResults = networkProbeResults,
                bottomPadding = bottomPadding,
                copy = networkCopy,
                onDismiss = {
                    showNetworkEditor = false
                    editingNetworkSourceId = null
                },
                onSave = { source, credentials ->
                    onAddNetworkSource(source, credentials)
                },
                onListJellyfinLibraries = onListJellyfinLibraries,
                onInspectSftpHost = onInspectSftpHost,
                onCheckOpenSubsonicApiKey = onCheckOpenSubsonicApiKey,
                onResolveOpenSubsonicApiKey = onResolveOpenSubsonicApiKey,
            )
        }
    }
}

internal fun networkSourceStatus(
    availability: NetworkAvailability?,
    copy: NetworkSourcesCopy,
    unavailable: String,
): String? = when (availability) {
    NetworkAvailability.Available -> copy.available
    NetworkAvailability.Checking -> copy.checking
    NetworkAvailability.AuthenticationRequired -> copy.signIn
    NetworkAvailability.LocalNetworkPermissionRequired -> copy.allowLocalNetwork
    NetworkAvailability.Offline, NetworkAvailability.Misconfigured, NetworkAvailability.Unavailable -> unavailable
    null -> null
}

@Composable
internal fun SettingsActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes iconResId: Int = R.drawable.ic_lucide_plus,
    iconRotationDegrees: Float = 0f,
    enabled: Boolean = true,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(ElovaireRadii.pill))
            .background(
                if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            )
            .elovaireActionBump(
                interactionSource = interactionSource,
                label = "addFolderPillScale",
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(ElovaireSpacing.actionPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp).rotate(iconRotationDegrees),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
        )
    }

}

@Composable
private fun NetworkSourceRemovalDialog(
    source: NetworkLibrarySource?,
    copy: NetworkSourcesCopy,
    cancelLabel: String,
    offlineNotice: String,
    onDismiss: () -> Unit,
    onConfirm: (NetworkLibrarySource) -> Unit,
) {
    var mounted by remember { mutableStateOf(false) }
    var displayedSource by remember { mutableStateOf<NetworkLibrarySource?>(null) }
    LaunchedEffect(source) {
        if (source != null) {
            displayedSource = source
            mounted = true
        }
    }
    if (!mounted) return
    val actionColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
    val destructiveColor = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        lerp(DestructiveRed, MaterialTheme.colorScheme.onSurface, 0.3f)
    } else DestructiveRed
    FoldSafeDialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            PopupCardMotionHost(
                surfaceId = "folders.remove_confirmation",
                visible = source != null,
                onExitFinished = { if (source == null) mounted = false },
                modifier = Modifier.padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
            ) {
                DynamicBackdropSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(ElovaireRadii.card),
                    borderColor = blurSurfaceBorderColor(),
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = copy.removeTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = copy.removeMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = readableSecondaryTextColor(),
                        )
                        Text(
                            text = offlineNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = readableSecondaryTextColor(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = onDismiss, colors = actionColors) {
                                Text(cancelLabel)
                            }
                            TextButton(
                                onClick = { displayedSource?.let(onConfirm) },
                                colors = actionColors,
                            ) {
                                Text(copy.remove, color = destructiveColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("LongMethod")
private fun LibrarySourceChooserSheet(
    visible: Boolean,
    hazeState: HazeState,
    addFolderLabel: String,
    copy: NetworkSourcesCopy,
    onDismiss: () -> Unit,
    onAddFolder: () -> Unit,
    onAddNetwork: () -> Unit,
) {
    val motionSpecs = rememberMotionSpecs()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(10f),
    ) {
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.matchParentSize(),
            enter = fadeIn(animationSpec = motionSpecs.fadeIn()),
            exit = fadeOut(animationSpec = motionSpecs.fadeOut()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }
        PopupCardMotionHost(
            surfaceId = "folders.source_chooser",
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            FrostedSheet(
                onDismiss = onDismiss,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                hazeState = hazeState,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = ElovaireSpacing.screenHorizontalPadding, top = 18.dp, end = ElovaireSpacing.screenHorizontalPadding, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_library),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = copy.addSource,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                                .elovaireClickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_x),
                                contentDescription = copy.closeSourcePicker,
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    LibrarySourceChoice(
                        iconResId = R.drawable.ic_lucide_library,
                        title = addFolderLabel,
                        subtitle = copy.chooseFolderSubtitle,
                        onClick = onAddFolder,
                    )
                    LibrarySourceChoice(
                        iconResId = R.drawable.ic_about_globe,
                        title = copy.editorTitle,
                        subtitle = copy.nasSubtitle,
                        onClick = onAddNetwork,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun LibrarySourceChoice(
    @DrawableRes iconResId: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ElovaireRadii.tile))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .elovaireActionBump(
                interactionSource = interactionSource,
                label = "library_source_choice_bump",
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
            modifier = Modifier
                .size(18.dp)
                .rotate(180f),
        )
    }
}

@Composable
private fun ObserveNetworkSourceSave(
    saveRequested: Boolean,
    availability: NetworkAvailability?,
    observedChecking: Boolean,
    onChecking: () -> Unit,
    onSuccess: () -> Unit,
    onFailure: () -> Unit,
) {
    LaunchedEffect(saveRequested, availability) {
        if (!saveRequested) return@LaunchedEffect
        when (availability) {
            NetworkAvailability.Checking -> onChecking()
            NetworkAvailability.Available -> if (observedChecking) onSuccess()
            null -> Unit
            else -> if (observedChecking) onFailure()
        }
    }
}

@Composable
private fun NetworkSourceEditorScreen(
    appLanguage: AppLanguage,
    source: NetworkLibrarySource?,
    probeResults: Map<String, NetworkProbeResult>,
    bottomPadding: Dp,
    copy: NetworkSourcesCopy,
    onDismiss: () -> Unit,
    onSave: (NetworkLibrarySource, NetworkCredentials) -> Unit,
    onListJellyfinLibraries: (suspend (String, String, String, String) -> List<JellyfinLibrary>)?,
    onInspectSftpHost: (suspend (String, String) -> SftpHostInspection)?,
    onCheckOpenSubsonicApiKey: (suspend (String) -> Boolean)?,
    onResolveOpenSubsonicApiKey: (suspend (String, String, String, String) -> String)?,
) {
    val editorSourceId = source?.id
    var protocolName by rememberSaveable(editorSourceId) { mutableStateOf(source?.protocol?.name ?: NetworkLibraryProtocol.Smb.name) }
    var name by rememberSaveable(editorSourceId) { mutableStateOf(source?.name.orEmpty()) }
    var server by rememberSaveable(editorSourceId) { mutableStateOf(source?.server.orEmpty()) }
    var path by rememberSaveable(editorSourceId) { mutableStateOf(source?.shareOrPath.orEmpty()) }
    var username by rememberSaveable(editorSourceId) { mutableStateOf(source?.username.orEmpty()) }
    var domain by rememberSaveable(editorSourceId) { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiKeyMode by remember(editorSourceId) { mutableStateOf<Boolean?>(null) }
    var saveRequested by rememberSaveable(editorSourceId) { mutableStateOf(false) }
    var observedCheckingAfterSubmit by rememberSaveable(editorSourceId) { mutableStateOf(false) }
    var attemptedSave by rememberSaveable(editorSourceId) { mutableStateOf(false) }
    var passwordStep by rememberSaveable(editorSourceId) { mutableStateOf(false) }
    var showDiscovery by rememberSaveable(editorSourceId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val jellyfinSelection = remember(scope) { JellyfinLibrarySelectionState(scope) }
    val apiKeyResolution = remember(scope) { OpenSubsonicAccountResolutionState(scope) }
    val hostInspection = remember(scope) { SftpHostInspectionState(scope) }
    LaunchedEffect(source) {
        jellyfinSelection.cancel()
        apiKeyResolution.cancel()
        hostInspection.cancel()
    }
    val context = LocalContext.current
    val sftpKey = remember(scope, context) {
        SftpKeySelectionState(scope) { uri -> readSftpPrivateKey(context.contentResolver, uri) }
    }
    val sftpCopy = remember(appLanguage) { sftpCredentialCopy(appLanguage) }
    val sftpKeyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        sftpKey.loadIfPresent(uri) { password = "" }
    }
    val discoveryPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        showDiscovery = true
    }
    val focusManager = LocalFocusManager.current
    val sourceId = rememberSaveable(editorSourceId) { mutableStateOf(source?.id ?: UUID.randomUUID().toString()) }.value
    val credentialKey = source?.credentialKey ?: "network-credential-$sourceId"
    val protocol = NetworkLibraryProtocol.entries.first { it.name == protocolName }
    val apiKeyAvailable = rememberOpenSubsonicApiKeyAvailable(passwordStep, protocol, server, onCheckOpenSubsonicApiKey)
    val discoveryState = rememberNetworkDiscoveryState(showDiscovery, protocol, copy)
    val probeResult = probeResults[sourceId]
    val canContinue = canContinueNetworkSource(name, server, path, protocol)
    val isChecking = probeResult?.availability == NetworkAvailability.Checking
    val requesting = isEditorRequesting(jellyfinSelection, apiKeyResolution, hostInspection)
    val canConfirm = canConfirmNetworkSourceEditor(
        canContinue, password, protocol, apiKeyMode, sftpKey, source, server, username,
        isChecking, requesting, saveRequested,
    )
    val continueLabel = playbackNavigationAccessibilityCopy(appLanguage).next
    val confirmLabel = sleepTimerCopy(appLanguage).confirm
    val listState = rememberElovaireLazyListState("network_source_editor", sourceId, passwordStep)

    fun leaveCurrentStep() {
        if (saveRequested) return
        jellyfinSelection.cancel()
        apiKeyResolution.cancel()
        hostInspection.cancel()
        if (shouldClearSftpKey(protocol, sftpKey)) {
            sftpKey.clear()
            password = ""
        }
        if (shouldClearServerSecret(passwordStep, protocol)) {
            password = ""
            apiKeyMode = null
        }
        if (passwordStep) passwordStep = false else onDismiss()
    }

    BackHandler(onBack = ::leaveCurrentStep)

    ObserveNetworkSourceSave(
        saveRequested = saveRequested,
        availability = probeResult?.availability,
        observedChecking = observedCheckingAfterSubmit,
        onChecking = { observedCheckingAfterSubmit = true },
        onSuccess = onDismiss,
        onFailure = {
            saveRequested = false
            observedCheckingAfterSubmit = false
        },
    )

    fun saveSource(libraryId: String? = null, account: String = username.trim(), host: SftpHostInspection? = null) {
        if (canConfirm) {
            val selectedKey = sftpKey.key.takeIf { protocol == NetworkLibraryProtocol.Sftp }
            focusManager.clearFocus()
            attemptedSave = true
            observedCheckingAfterSubmit = false
            saveRequested = true
            onSave(
                networkSourceForEdit(
                    previous = source,
                    id = sourceId,
                    name = name.trim(),
                    protocol = protocol,
                    server = server.trim(),
                    shareOrPath = path.trim(),
                    username = account,
                    credentialKey = credentialKey,
                ).withSelectedServerLibrary(libraryId).withApprovedSftpHost(host),
                networkSourceEditorCredentials(selectedKey, account, password, domain,
                    protocol == NetworkLibraryProtocol.OpenSubsonic && apiKeyMode == true),
            )
        }
    }
    val submit = {
        submitNetworkSource(
            canConfirm = canConfirm, protocol = protocol, apiKeyMode = apiKeyMode,
            onStart = { focusManager.clearFocus() },
            onJellyfin = { jellyfinSelection.load(onListJellyfinLibraries, sourceId, server.trim(), username.trim(), password) },
            onSftp = { hostInspection.inspect(onInspectSftpHost, sourceId, server.trim(), source) { host -> saveSource(host = host) } },
            onApiKey = { apiKeyResolution.resolve(onResolveOpenSubsonicApiKey, sourceId, server.trim(), password, username.trim()) { account ->
                saveSource(account = account)
            } },
            onSave = { saveSource() },
        )
    }
    val advanceToPassword = {
        if (canContinue) {
            focusManager.clearFocus()
            passwordStep = true
        }
    }

    Box(modifier = Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                ElovaireAnimatedContent(
                    targetState = passwordStep,
                    modifier = Modifier.fillMaxSize(),
                    label = "network_source_editor_step",
                ) { isPasswordStep ->
                    val activeListState = if (isPasswordStep == passwordStep) {
                        listState
                    } else {
                        rememberElovaireLazyListState("network_source_editor", sourceId, isPasswordStep)
                    }
                    LazyColumn(
                        state = activeListState,
                        overscrollEffect = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("network_source_editor_list")
                            .ensureSingleItemRubberBand(activeListState),
                        contentPadding = PaddingValues(
                            start = ElovaireSpacing.screenHorizontalPadding,
                            top = topBarOccupiedHeight() + ElovaireSpacing.detailListTopGap,
                            end = ElovaireSpacing.screenHorizontalPadding,
                            bottom = ElovaireSpacing.detailListTopGap,
                        ),
                        verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.itemGap),
                    ) {
                        item(key = "step_title") {
                            Text(
                                text = if (isPasswordStep) copy.signIn else copy.nasSubtitle,
                                style = if (isPasswordStep) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
                                color = if (isPasswordStep) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        networkSourceEditorItems(
                            passwordStep = isPasswordStep,
                            protocol = protocol,
                            copy = copy,
                            readOnlyLabel = serverReadOnlyLabel(appLanguage),
                            previousLabel = playbackNavigationAccessibilityCopy(appLanguage).previous,
                            nextLabel = playbackNavigationAccessibilityCopy(appLanguage).next,
                            name = name,
                            onNameChange = {
                                name = it
                                attemptedSave = false
                            },
                            server = server,
                            onServerChange = {
                                server = it
                                attemptedSave = false
                            },
                            path = path,
                            onPathChange = {
                                path = it
                                attemptedSave = false
                            },
                            username = username,
                            onUsernameChange = {
                                username = it
                                attemptedSave = false
                            },
                            domain = domain,
                            onDomainChange = {
                                domain = it
                                attemptedSave = false
                            },
                            password = password,
                            onPasswordChange = {
                                password = it
                                attemptedSave = false
                                jellyfinSelection.failure = null
                                apiKeyResolution.failure = null
                                hostInspection.failure = null
                                sftpKey.clearFailure()
                            },
                            nameModifier = Modifier.testTag("network_source_name"),
                            serverModifier = Modifier.testTag("network_source_server"),
                            pathModifier = Modifier.testTag("network_source_path"),
                            passwordModifier = Modifier.testTag("network_source_password"),
                            passwordEnabled = canEditNetworkCredentials(
                                saveRequested, isChecking, requesting, sftpKey.loading,
                            ),
                            apiKeyEditor = apiKeyEditorFor(protocol, apiKeyAvailable, appLanguage, apiKeyMode) { selected ->
                                onValueChanged(apiKeyMode, selected) { apiKeyMode = selected; password = ""; attemptedSave = false }
                            },
                            sftpKeyEditor = sftpKeyEditorFor(protocol, sftpCopy, appLanguage, copy, sftpKey,
                                onChoose = { sftpKeyPicker.launch(arrayOf("*/*")) },
                                onRemove = { sftpKey.clear(); password = "" }),
                            probeResult = editorProbeResult(hostInspection, apiKeyResolution, jellyfinSelection,
                                probeResult, isPasswordStep, attemptedSave, observedCheckingAfterSubmit, saveRequested),
                            onProtocolSelected = {
                                onValueChanged(protocol, it) { password = ""; apiKeyMode = null; sftpKey.clear() }
                                protocolName = it.name
                                attemptedSave = false
                            },
                            discoveryLabel = commonUiCopy(appLanguage).search,
                            onDiscover = {
                                requestDiscovery(context, onAllowed = { showDiscovery = true },
                                    onRequest = { discoveryPermission.launch(AndroidCapabilities.LOCAL_NETWORK_PERMISSION) })
                            },
                        )
                    }
                }
                PinnedBackTopBar(
                    title = copy.editorTitle,
                    onBack = ::leaveCurrentStep,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                FastScrollbar(
                    state = listState,
                    topInset = topBarOccupiedHeight() + ElovaireSpacing.itemGap,
                    bottomInset = ElovaireSpacing.itemGap,
                )
            }
            NetworkEditorAction(
                saveRequested || requesting,
                passwordStep, copy.testingConnection, confirmLabel, continueLabel,
                canConfirm, canContinue, submit, advanceToPassword, bottomPadding,
            )
        }
        NetworkSourceEditorDialogs(
            appLanguage = appLanguage,
            protocol = protocol,
            showDiscovery = showDiscovery,
            discoveryState = discoveryState,
            jellyfinSelection = jellyfinSelection,
            hostInspection = hostInspection,
            server = server,
            onTrustSftpHost = { host -> saveSource(host = host) },
            onDismissDiscovery = { showDiscovery = false },
            onDiscoverySelected = { service ->
                name = name.ifBlank { service.name }
                server = service.server
                attemptedSave = false
                showDiscovery = false
            },
            onLibrarySelected = ::saveSource,
        )
    }
}

private fun isEditorRequesting(
    jellyfin: JellyfinLibrarySelectionState,
    apiKey: OpenSubsonicAccountResolutionState,
    host: SftpHostInspectionState,
): Boolean = jellyfin.requesting || apiKey.requesting || host.requesting

private fun shouldClearSftpKey(protocol: NetworkLibraryProtocol, key: SftpKeySelectionState): Boolean =
    protocol == NetworkLibraryProtocol.Sftp && (key.key != null || key.loading)

private fun shouldClearServerSecret(passwordStep: Boolean, protocol: NetworkLibraryProtocol): Boolean =
    passwordStep && protocol in setOf(NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin)

private inline fun <T> onValueChanged(previous: T, selected: T, onChange: () -> Unit) {
    if (previous != selected) onChange()
}

private inline fun requestDiscovery(context: android.content.Context, onAllowed: () -> Unit, onRequest: () -> Unit) {
    if (context.hasLocalNetworkPermission()) onAllowed() else onRequest()
}

private fun apiKeyEditorFor(
    protocol: NetworkLibraryProtocol,
    available: Boolean,
    language: AppLanguage,
    mode: Boolean?,
    onModeChange: (Boolean) -> Unit,
): ApiKeyEditorUi? = if (protocol == NetworkLibraryProtocol.OpenSubsonic && available) {
    ApiKeyEditorUi(openSubsonicApiKeyLabel(language), mode, onModeChange)
} else null

private fun sftpKeyEditorFor(
    protocol: NetworkLibraryProtocol,
    labels: SftpCredentialCopy,
    language: AppLanguage,
    copy: NetworkSourcesCopy,
    key: SftpKeySelectionState,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
): SftpKeyEditorUi? = if (protocol == NetworkLibraryProtocol.Sftp) {
    SftpKeyEditorUi(labels.privateKey, labels.passphrase, playlistManagementCopy(language).importAction,
        copy.remove, libraryFoldersCopy(language).unavailable, key.key != null, key.loading, key.failed, onChoose, onRemove)
} else null

private fun editorProbeResult(
    host: SftpHostInspectionState,
    apiKey: OpenSubsonicAccountResolutionState,
    jellyfin: JellyfinLibrarySelectionState,
    result: NetworkProbeResult?,
    passwordStep: Boolean,
    attempted: Boolean,
    observedChecking: Boolean,
    saveRequested: Boolean,
): NetworkProbeResult? = host.failure ?: apiKey.failure ?: jellyfin.failure ?:
    visibleNetworkProbeResult(result, passwordStep, attempted, observedChecking, saveRequested)

@Composable
private fun rememberOpenSubsonicApiKeyAvailable(
    passwordStep: Boolean,
    protocol: NetworkLibraryProtocol,
    server: String,
    check: (suspend (String) -> Boolean)?,
): Boolean {
    var available by remember(server, protocol, passwordStep) { mutableStateOf(false) }
    LaunchedEffect(passwordStep, protocol, server) {
        available = false
        if (passwordStep && protocol == NetworkLibraryProtocol.OpenSubsonic && check != null) {
            try {
                available = check(server.trim())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                available = false
            }
        }
    }
    return available
}

private fun NetworkLibrarySource.withApprovedSftpHost(host: SftpHostInspection?): NetworkLibrarySource =
    if (host == null) this else copy(sftpHostKeyFingerprint = host.fingerprint, sftpTrustEndpoint = host.endpoint)

private fun submitNetworkSource(
    canConfirm: Boolean,
    protocol: NetworkLibraryProtocol,
    apiKeyMode: Boolean?,
    onStart: () -> Unit,
    onJellyfin: () -> Unit,
    onSftp: () -> Unit,
    onApiKey: () -> Unit,
    onSave: () -> Unit,
) {
    if (!canConfirm) return
    onStart()
    when {
        protocol == NetworkLibraryProtocol.Jellyfin -> onJellyfin()
        protocol == NetworkLibraryProtocol.Sftp -> onSftp()
        protocol == NetworkLibraryProtocol.OpenSubsonic && apiKeyMode == true -> onApiKey()
        else -> onSave()
    }
}

private fun canConfirmNetworkSourceEditor(
    canContinue: Boolean,
    password: String,
    protocol: NetworkLibraryProtocol,
    apiKeyMode: Boolean?,
    sftpKey: SftpKeySelectionState,
    source: NetworkLibrarySource?,
    server: String,
    username: String,
    isChecking: Boolean,
    requesting: Boolean,
    saveRequested: Boolean,
): Boolean = canConfirmNetworkSource(
    canContinue,
    (when (protocol) {
        NetworkLibraryProtocol.OpenSubsonic -> password.isNotBlank() && (apiKeyMode == true || username.isNotBlank())
        NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.Jellyfin -> password.isNotEmpty() && username.isNotBlank()
        else -> password.isNotEmpty()
    }) ||
        (protocol == NetworkLibraryProtocol.Sftp && username.isNotBlank() && sftpKey.key != null) ||
        ((protocol != NetworkLibraryProtocol.OpenSubsonic || apiKeyMode == null) &&
            canReuseNetworkCredentials(source, protocol, server.trim(), username.trim())),
    isChecking || requesting || sftpKey.loading || sftpKey.failed,
    saveRequested,
)

private fun networkSourceEditorCredentials(
    selectedKey: String?,
    username: String,
    password: String,
    domain: String,
    apiKeySelected: Boolean,
): NetworkCredentials {
    return NetworkCredentials(
        username.trim(), if (selectedKey == null && !apiKeySelected) password else "", domain.trim().ifBlank { null },
        privateKey = selectedKey,
        privateKeyPassphrase = password.takeIf { selectedKey != null && it.isNotEmpty() },
        apiKey = password.takeIf { apiKeySelected },
    )
}

private fun canEditNetworkCredentials(
    saveRequested: Boolean,
    isChecking: Boolean,
    requesting: Boolean,
    keyLoading: Boolean,
): Boolean = !saveRequested && !isChecking && !requesting && !keyLoading

private fun NetworkLibrarySource.withSelectedServerLibrary(libraryId: String?): NetworkLibrarySource =
    if (protocol == NetworkLibraryProtocol.Jellyfin) copy(serverLibraryId = libraryId) else this

@Composable
private fun NetworkSourceEditorDialogs(
    appLanguage: AppLanguage,
    protocol: NetworkLibraryProtocol,
    showDiscovery: Boolean,
    discoveryState: NetworkDiscoveryUiState,
    jellyfinSelection: JellyfinLibrarySelectionState,
    hostInspection: SftpHostInspectionState,
    server: String,
    onTrustSftpHost: (SftpHostInspection) -> Unit,
    onDismissDiscovery: () -> Unit,
    onDiscoverySelected: (DiscoveredNetworkService) -> Unit,
    onLibrarySelected: (String?) -> Unit,
) {
    hostInspection.pending?.let { host ->
        val trustCopy = sftpTrustCopy(appLanguage)
        SftpHostTrustDialog(
            title = "SFTP · ${networkSourcesCopy(appLanguage).server}",
            message = if (hostInspection.changed) trustCopy.changed else trustCopy.unknown,
            server = server,
            fingerprint = host.fingerprint,
            cancel = uiPhrase(appLanguage, UiPhrase.Cancel),
            trust = trustCopy.trust,
            onDismiss = hostInspection::cancel,
            onTrust = { hostInspection.accept(onTrustSftpHost) },
        )
    }
    if (showDiscovery) {
        NetworkDiscoveryDialog(
            title = "${protocol.displayName()} · ${commonUiCopy(appLanguage).search}",
            cancel = uiPhrase(appLanguage, UiPhrase.Cancel),
            searchingLabel = "${commonUiCopy(appLanguage).search}…",
            emptyLabel = searchCopy(appLanguage).noResultsTitle,
            services = discoveryState.services,
            searching = discoveryState.searching,
            failure = discoveryState.failure,
            onDismiss = onDismissDiscovery,
            onSelect = onDiscoverySelected,
        )
    }
    if (jellyfinSelection.showLibraries) {
        JellyfinLibrarySelectionDialog(
            title = commonUiCopy(appLanguage).library,
            cancel = uiPhrase(appLanguage, UiPhrase.Cancel),
            emptyLabel = searchCopy(appLanguage).noResultsTitle,
            allSongsLabel = localizedAllSongsSource(appLanguage),
            libraries = jellyfinSelection.libraries,
            onDismiss = { jellyfinSelection.showLibraries = false },
            onSelect = { libraryId ->
                jellyfinSelection.showLibraries = false
                onLibrarySelected(libraryId)
            },
        )
    }
}

private class NetworkDiscoveryUiState {
    var services by mutableStateOf(emptyList<DiscoveredNetworkService>())
    var searching by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
}

@Composable
private fun rememberNetworkDiscoveryState(
    showDiscovery: Boolean,
    protocol: NetworkLibraryProtocol,
    copy: NetworkSourcesCopy,
): NetworkDiscoveryUiState {
    val state = remember { NetworkDiscoveryUiState() }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val discovery = remember(context) { NetworkServiceDiscovery(context) }
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) foreground = true
            if (event == Lifecycle.Event.ON_STOP) foreground = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(showDiscovery, protocol, foreground) {
        if (!showDiscovery || !foreground) return@LaunchedEffect
        state.services = emptyList()
        state.failure = null
        state.searching = true
        try {
            withTimeoutOrNull(10_000) {
                discovery.discover(protocol).collect { state.services = it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NetworkLocalNetworkPermissionException) {
            state.failure = copy.allowLocalNetworkSettings
        } catch (_: java.io.IOException) {
            state.failure = copy.sourceUnavailable
        } finally {
            state.searching = false
        }
    }
    return state
}

private class SftpKeySelectionState(
    private val scope: CoroutineScope,
    private val reader: suspend (Uri) -> String,
) {
    var key by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var request: Job? = null
    private var generation = 0L

    fun loadIfPresent(uri: Uri?, onLoad: () -> Unit) {
        if (uri == null) return
        onLoad()
        load(uri)
    }

    fun clearFailure() {
        if (failed) clear()
    }

    fun clear() {
        generation++
        request?.cancel()
        key = null
        loading = false
        failed = false
    }

    fun load(uri: Uri) {
        clear()
        loading = true
        val requestGeneration = generation
        request = scope.launch {
            try {
                val value = reader(uri)
                if (requestGeneration == generation) key = value
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                if (requestGeneration == generation) failed = true
            } finally {
                if (requestGeneration == generation) loading = false
            }
        }
    }
}

private class SftpHostInspectionState(private val scope: CoroutineScope) {
    var requesting by mutableStateOf(false)
        private set
    var pending by mutableStateOf<SftpHostInspection?>(null)
        private set
    var changed by mutableStateOf(false)
        private set
    var failure by mutableStateOf<NetworkProbeResult?>(null)
    private var request: Job? = null
    private var generation = 0L

    fun cancel() {
        generation++
        request?.cancel()
        requesting = false
        pending = null
        changed = false
        failure = null
    }

    fun accept(onAccepted: (SftpHostInspection) -> Unit) {
        val host = pending ?: return
        pending = null
        onAccepted(host)
    }

    fun inspect(
        loader: (suspend (String, String) -> SftpHostInspection)?,
        sourceId: String,
        server: String,
        previous: NetworkLibrarySource?,
        onTrusted: (SftpHostInspection) -> Unit,
    ) {
        if (requesting || pending != null) return
        if (loader == null) {
            failure = NetworkProbeResult(NetworkAvailability.Unavailable)
            return
        }
        failure = null
        requesting = true
        val requestGeneration = ++generation
        request = scope.launch {
            try {
                val host = loader(sourceId, server)
                if (requestGeneration == generation) {
                    requesting = false
                    val oldFingerprint = previous?.sftpHostKeyFingerprint.takeIf {
                        previous?.protocol == NetworkLibraryProtocol.Sftp && previous.sftpTrustEndpoint == host.endpoint
                    }
                    if (oldFingerprint == host.fingerprint) onTrusted(host)
                    else {
                        changed = oldFingerprint != null
                        pending = host
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: java.io.IOException) {
                if (requestGeneration == generation) failure = error.toProbeResult()
            } finally {
                if (requestGeneration == generation) requesting = false
            }
        }
    }
}

@Composable
private fun SftpHostTrustDialog(
    title: String,
    message: String,
    server: String,
    fingerprint: String,
    cancel: String,
    trust: String,
    onDismiss: () -> Unit,
    onTrust: () -> Unit,
) {
    FoldSafeDialog(onDismissRequest = onDismiss) {
        DynamicBackdropSurface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
            shape = RoundedCornerShape(ElovaireRadii.card),
            borderColor = blurSurfaceBorderColor(),
        ) {
            Column(modifier = Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(server, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
                        color = readableSecondaryTextColor())
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(fingerprint, modifier = Modifier.fillMaxWidth().testTag("sftp_host_fingerprint"),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(cancel) }
                    TextButton(onClick = onTrust, modifier = Modifier.testTag("sftp_trust_host")) { Text(trust) }
                }
            }
        }
    }
}

private class OpenSubsonicAccountResolutionState(private val scope: CoroutineScope) {
    var requesting by mutableStateOf(false)
        private set
    var failure by mutableStateOf<NetworkProbeResult?>(null)
    private var request: Job? = null
    private var generation = 0L

    fun cancel() {
        generation++
        request?.cancel()
        requesting = false
        failure = null
    }

    fun resolve(
        loader: (suspend (String, String, String, String) -> String)?,
        sourceId: String,
        server: String,
        key: String,
        username: String,
        onResolved: (String) -> Unit,
    ) {
        if (requesting) return
        if (loader == null) {
            failure = NetworkProbeResult(NetworkAvailability.Unavailable)
            return
        }
        failure = null
        requesting = true
        val requestGeneration = ++generation
        request = scope.launch {
            try {
                val account = loader(sourceId, server, key, username)
                if (requestGeneration == generation) {
                    requesting = false
                    onResolved(account)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: java.io.IOException) {
                if (requestGeneration == generation) failure = error.toProbeResult()
            } finally {
                if (requestGeneration == generation) requesting = false
            }
        }
    }
}

private class JellyfinLibrarySelectionState(private val scope: CoroutineScope) {
    var requesting by mutableStateOf(false)
        private set
    var showLibraries by mutableStateOf(false)
    var libraries by mutableStateOf(emptyList<JellyfinLibrary>())
        private set
    var failure by mutableStateOf<NetworkProbeResult?>(null)
    private var request: Job? = null
    private var generation = 0L

    fun cancel() {
        generation++
        request?.cancel()
        requesting = false
        showLibraries = false
        failure = null
    }

    fun load(
        loader: (suspend (String, String, String, String) -> List<JellyfinLibrary>)?,
        sourceId: String,
        server: String,
        username: String,
        password: String,
    ) {
        if (requesting) return
        if (loader == null) {
            failure = NetworkProbeResult(NetworkAvailability.Unavailable)
            return
        }
        failure = null
        requesting = true
        val requestGeneration = ++generation
        request = scope.launch {
            try {
                val result = loader(sourceId, server, username, password)
                if (requestGeneration == generation) {
                    libraries = result
                    showLibraries = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: java.io.IOException) {
                if (requestGeneration == generation) failure = error.toProbeResult()
            } finally {
                if (requestGeneration == generation) requesting = false
            }
        }
    }
}

@Composable
private fun JellyfinLibrarySelectionDialog(
    title: String,
    cancel: String,
    emptyLabel: String,
    allSongsLabel: String,
    libraries: List<JellyfinLibrary>,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    FoldSafeDialog(onDismissRequest = onDismiss) {
        DynamicBackdropSurface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
            shape = RoundedCornerShape(ElovaireRadii.card),
            borderColor = blurSurfaceBorderColor(),
        ) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                if (libraries.isEmpty()) Text(emptyLabel, color = readableSecondaryTextColor())
                else LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    item(key = "all-libraries") {
                        Text(allSongsLabel, modifier = Modifier.fillMaxWidth().clickable { onSelect(null) }
                            .defaultMinSize(minHeight = 48.dp).padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                    items(libraries, key = { "library:${it.id}" }) { library ->
                        Text(library.name.ifBlank { library.id }, modifier = Modifier.fillMaxWidth()
                            .clickable { onSelect(library.id) }.defaultMinSize(minHeight = 48.dp).padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface)) { Text(cancel) }
                }
            }
        }
    }
}

@Composable
private fun NetworkDiscoveryDialog(
    title: String,
    cancel: String,
    searchingLabel: String,
    emptyLabel: String,
    services: List<DiscoveredNetworkService>,
    searching: Boolean,
    failure: String?,
    onDismiss: () -> Unit,
    onSelect: (DiscoveredNetworkService) -> Unit,
) {
    FoldSafeDialog(onDismissRequest = onDismiss) {
        DynamicBackdropSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(ElovaireRadii.card),
            borderColor = blurSurfaceBorderColor(),
        ) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                if (searching) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(searchingLabel, color = readableSecondaryTextColor())
                    }
                }
                if (failure != null) Text(failure, color = MaterialTheme.colorScheme.error)
                else if (!searching && services.isEmpty()) Text(emptyLabel, color = readableSecondaryTextColor())
                if (services.isNotEmpty()) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(services, key = { it.server }) { service ->
                            Column(
                                modifier = Modifier.fillMaxWidth().clickable { onSelect(service) }
                                    .defaultMinSize(minHeight = 48.dp).padding(vertical = 8.dp),
                            ) {
                                Text(service.name, style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(service.server, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface)) { Text(cancel) }
                }
            }
        }
    }
}

@Composable
private fun NetworkEditorAction(
    saveRequested: Boolean,
    passwordStep: Boolean,
    testingLabel: String,
    confirmLabel: String,
    continueLabel: String,
    canConfirm: Boolean,
    canContinue: Boolean,
    onConfirm: () -> Unit,
    onContinue: () -> Unit,
    bottomPadding: Dp,
) {
    SettingsActionPill(
        text = if (saveRequested) testingLabel else if (passwordStep) confirmLabel else continueLabel,
        iconResId = if (passwordStep) R.drawable.ic_lucide_check else R.drawable.ic_lucide_chevron_left,
        iconRotationDegrees = if (passwordStep) 0f else 180f,
        enabled = if (passwordStep) canConfirm else canContinue,
        onClick = if (passwordStep) onConfirm else onContinue,
        modifier = Modifier
            .navigationBarsPadding()
            .padding(top = 8.dp, bottom = bottomPadding + 12.dp)
            .testTag(if (passwordStep) "network_source_confirm" else "network_source_continue"),
    )
}

internal fun canContinueNetworkSource(name: String, server: String, path: String, protocol: NetworkLibraryProtocol): Boolean =
    name.isNotBlank() && server.isNotBlank() && (protocol != NetworkLibraryProtocol.Smb || path.isNotBlank())

internal fun canReuseNetworkCredentials(
    source: NetworkLibrarySource?, protocol: NetworkLibraryProtocol, server: String, username: String,
): Boolean = source != null && protocol in setOf(NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.OpenSubsonic,
    NetworkLibraryProtocol.Jellyfin) && source.protocol == protocol && source.server == server && source.username == username

internal fun networkSourceForEdit(
    previous: NetworkLibrarySource?,
    id: String,
    name: String,
    protocol: NetworkLibraryProtocol,
    server: String,
    shareOrPath: String,
    username: String,
    credentialKey: String,
): NetworkLibrarySource {
    val sameEndpoint = previous != null && previous.protocol == protocol && previous.server == server
    val sameAccount = sameEndpoint && previous.username == username
    return NetworkLibrarySource(
        id = id, name = name, protocol = protocol, server = server, shareOrPath = shareOrPath,
        username = username, credentialKey = credentialKey, enabled = previous?.enabled ?: true,
        sftpHostKeyFingerprint = previous?.sftpHostKeyFingerprint.takeIf { sameEndpoint && protocol == NetworkLibraryProtocol.Sftp },
        sftpTrustEndpoint = previous?.sftpTrustEndpoint.takeIf { sameEndpoint && protocol == NetworkLibraryProtocol.Sftp },
        serverLibraryId = previous?.serverLibraryId.takeIf { sameAccount && protocol == NetworkLibraryProtocol.Jellyfin },
    )
}

internal fun canConfirmNetworkSource(canContinue: Boolean, hasPassword: Boolean, isChecking: Boolean, saveRequested: Boolean): Boolean =
    canContinue && hasPassword && !isChecking && !saveRequested

internal fun visibleNetworkProbeResult(
    result: NetworkProbeResult?,
    isPasswordStep: Boolean,
    attemptedSave: Boolean,
    observedCheckingAfterSubmit: Boolean,
    saveRequested: Boolean,
): NetworkProbeResult? = result.takeIf {
    isPasswordStep && attemptedSave && (observedCheckingAfterSubmit || !saveRequested)
}

private data class ApiKeyEditorUi(
    val apiKeyLabel: String,
    val apiKeyMode: Boolean?,
    val onModeChange: (Boolean) -> Unit,
)

private data class SftpKeyEditorUi(
    val privateKeyLabel: String,
    val passphraseLabel: String,
    val importLabel: String,
    val removeLabel: String,
    val unavailableLabel: String,
    val selected: Boolean,
    val loading: Boolean,
    val failed: Boolean,
    val onChoose: () -> Unit,
    val onRemove: () -> Unit,
)

private fun androidx.compose.foundation.lazy.LazyListScope.networkSourceEditorItems(
    passwordStep: Boolean,
    protocol: NetworkLibraryProtocol,
    copy: NetworkSourcesCopy,
    readOnlyLabel: String,
    previousLabel: String,
    nextLabel: String,
    name: String,
    onNameChange: (String) -> Unit,
    server: String,
    onServerChange: (String) -> Unit,
    path: String,
    onPathChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    domain: String,
    onDomainChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    nameModifier: Modifier,
    serverModifier: Modifier,
    pathModifier: Modifier,
    passwordModifier: Modifier,
    passwordEnabled: Boolean,
    sftpKeyEditor: SftpKeyEditorUi?,
    apiKeyEditor: ApiKeyEditorUi?,
    probeResult: NetworkProbeResult?,
    onProtocolSelected: (NetworkLibraryProtocol) -> Unit,
    discoveryLabel: String,
    onDiscover: () -> Unit,
) {
    if (!passwordStep) {
        item(key = "protocol") {
            NetworkProtocolSelector(
                selected = protocol,
                previousLabel = previousLabel,
                nextLabel = nextLabel,
                onSelected = onProtocolSelected,
            )
        }
        if (protocol in setOf(NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin)) {
            item(key = "read_only") {
                Text(readOnlyLabel, modifier = Modifier.testTag("network_source_read_only"),
                    style = MaterialTheme.typography.bodyMedium, color = readableSecondaryTextColor())
            }
        }
        item {
            EditorTextField(
                value = name,
                onValueChange = onNameChange,
                label = copy.name,
                leadingIconResId = R.drawable.ic_lucide_server,
                modifier = nameModifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EditorTextField(
                    value = server,
                    onValueChange = onServerChange,
                    label = if (protocol == NetworkLibraryProtocol.Smb || protocol == NetworkLibraryProtocol.Sftp) copy.server else copy.httpsServer,
                    leadingIconResId = R.drawable.ic_about_globe,
                    placeholder = if (protocol == NetworkLibraryProtocol.Smb || protocol == NetworkLibraryProtocol.Sftp) "192.168.1.20" else "https://nas.example.com/music",
                    modifier = serverModifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("network_source_discover")
                        .clip(RoundedCornerShape(ElovaireRadii.input))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = FrostOpacity))
                        .elovaireClickable(role = Role.Button, onClick = onDiscover),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_search),
                        contentDescription = "${copy.server} · $discoveryLabel",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (protocol != NetworkLibraryProtocol.OpenSubsonic && protocol != NetworkLibraryProtocol.Jellyfin) {
            item {
                EditorTextField(
                    value = path,
                    onValueChange = onPathChange,
                    label = if (protocol == NetworkLibraryProtocol.Smb) copy.sharePath else copy.path,
                    leadingIconResId = R.drawable.ic_lucide_folder,
                    placeholder = if (protocol == NetworkLibraryProtocol.Smb) "Music" else null,
                    modifier = pathModifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
        }
        item(key = "sign_in") {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                Text(
                    text = copy.signIn,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        item {
            EditorTextField(
                value = username,
                onValueChange = onUsernameChange,
                label = copy.username,
                leadingIconResId = R.drawable.ic_lucide_user_round,
                modifier = Modifier.testTag("network_source_username").fillMaxWidth(),
                singleLine = true,
            )
        }
        if (protocol == NetworkLibraryProtocol.Smb) {
            item {
                EditorTextField(
                    value = domain,
                    onValueChange = onDomainChange,
                    label = copy.domainOptional,
                    leadingIconResId = R.drawable.ic_lucide_network,
                    modifier = Modifier.testTag("network_source_domain").fillMaxWidth(),
                    singleLine = true,
                )
            }
        }
    } else {
        if (apiKeyEditor != null) {
            item(key = "api_key_mode") { ApiKeyEditor(apiKeyEditor, copy.password, passwordEnabled) }
        }
        if (sftpKeyEditor != null) {
            item(key = "sftp_key") {
                SftpKeyEditor(sftpKeyEditor, enabled = passwordEnabled)
            }
        }
        item(key = "password") {
            EditorTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = when {
                    sftpKeyEditor?.selected == true -> sftpKeyEditor.passphraseLabel
                    apiKeyEditor?.apiKeyMode == true -> apiKeyEditor.apiKeyLabel
                    else -> copy.password
                },
                leadingIconResId = R.drawable.ic_lucide_key_round,
                modifier = passwordModifier.fillMaxWidth(),
                enabled = passwordEnabled,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            )
        }
    }
    probeResult?.let { result ->
        item {
            val statusColor = when (result.availability) {
                NetworkAvailability.Available -> MaterialTheme.colorScheme.primary
                NetworkAvailability.Checking -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.error
            }
            Text(
                text = networkProbeMessage(result.availability, copy),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ElovaireRadii.input))
                    .background(statusColor.copy(alpha = 0.1f))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                color = statusColor,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            )
        }
    }
}

@Composable
private fun ApiKeyEditor(editor: ApiKeyEditorUi, passwordLabel: String, enabled: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(ElovaireRadii.button))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .padding(4.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to passwordLabel, true to editor.apiKeyLabel).forEach { (apiKey, label) ->
            val selected = editor.apiKeyMode == apiKey
            Box(
                modifier = Modifier.weight(1f).testTag(if (apiKey) "opensubsonic_api_key" else "opensubsonic_password")
                    .selectable(selected = selected, enabled = enabled, role = Role.RadioButton,
                        onClick = { editor.onModeChange(apiKey) })
                    .defaultMinSize(minHeight = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.fillMaxWidth().height(40.dp)
                    .clip(RoundedCornerShape(ElovaireRadii.button))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
                    contentAlignment = Alignment.Center) {
                    Text(label, modifier = Modifier.padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun SftpKeyEditor(editor: SftpKeyEditorUi, enabled: Boolean) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (editor.selected) Text(editor.privateKeyLabel, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = editor.onChoose, enabled = enabled && !editor.loading,
            modifier = Modifier.testTag("sftp_choose_key")) {
            Text("${editor.importLabel} · ${editor.privateKeyLabel}")
        }
        if (editor.selected || editor.failed) TextButton(onClick = editor.onRemove, enabled = enabled,
            modifier = Modifier.testTag("sftp_remove_key")) { Text(editor.removeLabel) }
        if (editor.loading) CircularProgressIndicator(modifier = Modifier.size(20.dp)
            .semantics { contentDescription = editor.privateKeyLabel }, strokeWidth = 2.dp)
        if (editor.failed) Text("${editor.privateKeyLabel} · ${editor.unavailableLabel}",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun networkProbeMessage(
    availability: NetworkAvailability,
    copy: NetworkSourcesCopy,
): String = when (availability) {
    NetworkAvailability.Available -> copy.connectionAvailable
    NetworkAvailability.LocalNetworkPermissionRequired -> copy.allowLocalNetworkSettings
    NetworkAvailability.AuthenticationRequired -> copy.authenticationRequired
    NetworkAvailability.Offline -> copy.hostUnreachable
    NetworkAvailability.Misconfigured -> copy.checkServerPath
    NetworkAvailability.Unavailable -> copy.sourceUnavailable
    NetworkAvailability.Checking -> copy.testingConnection
}

@Composable
private fun NetworkProtocolSelector(
    selected: NetworkLibraryProtocol,
    previousLabel: String,
    nextLabel: String,
    onSelected: (NetworkLibraryProtocol) -> Unit,
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val choices = listOf(
        NetworkLibraryProtocol.Smb to "SMB2/3",
        NetworkLibraryProtocol.WebDav to "WebDAV HTTPS",
        NetworkLibraryProtocol.Sftp to "SFTP",
        NetworkLibraryProtocol.Jellyfin to "Jellyfin",
        NetworkLibraryProtocol.OpenSubsonic to "OpenSubsonic",
    )
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (scrollState.canScrollBackward) {
            NetworkProtocolScrollButton(previousLabel, pointsRight = rtl, tag = "network_protocol_previous") {
                scope.launch { scrollState.animateScrollBy(-scrollState.viewportSize * 0.75f) }
            }
        }
        Row(
            modifier = Modifier.weight(1f).selectableGroup().horizontalGestureSafe()
                .ensureHorizontalRubberBand(scrollState).horizontalScroll(scrollState, overscrollEffect = null)
                .testTag("network_protocol_selector"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            choices.forEach { (protocol, label) ->
                NetworkProtocolChoice(protocol, label, selected == protocol, onClick = { onSelected(protocol) })
            }
        }
        if (scrollState.canScrollForward) {
            NetworkProtocolScrollButton(nextLabel, pointsRight = !rtl, tag = "network_protocol_next") {
                scope.launch { scrollState.animateScrollBy(scrollState.viewportSize * 0.75f) }
            }
        }
    }
}

@Composable
private fun NetworkProtocolScrollButton(label: String, pointsRight: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(48.dp).testTag(tag).clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Icon(painter = painterResource(R.drawable.ic_lucide_chevron_left), contentDescription = null,
                modifier = Modifier.size(18.dp).rotate(if (pointsRight) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun NetworkProtocolChoice(
    protocol: NetworkLibraryProtocol,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = rememberElovaireInteractionSource()
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) {
        if (selected) bringIntoView.bringIntoView()
    }
    Box(
        modifier = Modifier.testTag("network_protocol_${protocol.name}")
            .bringIntoViewRequester(bringIntoView)
            .elovaireActionBump(interactionSource = interactionSource, label = "network_protocol_${protocol.name}_bump")
            .selectable(selected = selected, role = Role.RadioButton, interactionSource = interactionSource,
                indication = null, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, textAlign = TextAlign.Center,
            modifier = Modifier
                .background(
                    if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                    RoundedCornerShape(ElovaireRadii.button),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun NetworkLibraryProtocol.displayName(): String = when (this) {
    NetworkLibraryProtocol.Smb -> "SMB"
    NetworkLibraryProtocol.WebDav -> "WebDAV"
    NetworkLibraryProtocol.OpenSubsonic -> "OpenSubsonic"
    NetworkLibraryProtocol.Jellyfin -> "Jellyfin"
    NetworkLibraryProtocol.Sftp -> "SFTP"
}

@Composable
private fun LibraryFolderListRow(
    title: String,
    subtitle: String,
    songCountLabel: String?,
    @DrawableRes iconResId: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    trailingLabel: String? = null,
    showRemove: Boolean = false,
    removeLabel: String,
    onRemove: () -> Unit = {},
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ElovaireRadii.card))
            .elovaireCombinedClickable(
                interactionSource = interactionSource,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = elovaireScaledSp(16f),
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            songCountLabel?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        trailingLabel?.let { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.error,
            )
        }
        InlineActionMotionHost(
            visible = showRemove,
            surfaceId = "folders.remove_control",
        ) {
            HeaderIconButton(
                iconResId = R.drawable.ic_lucide_x,
                contentDescription = removeLabel,
                showBackground = true,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(DestructiveRed.copy(alpha = 0.5f)),
                onClick = onRemove,
            )
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
    )
}

internal fun List<Song>.songsInFolder(folder: LibraryFolderSelection): List<Song> {
    val folderPaths = buildSet<String> {
        folder.uri?.let { add(LibraryFolderSelectionResolver.safSyntheticRoot(it)) }
        folder.path
            .takeUnless(LibraryFolderSelectionResolver::isUriBackedPath)
            ?.takeIf(String::isNotBlank)
            ?.let { add(LibraryFolderSelectionResolver.normalizedPathKey(it)) }
    }
    if (folderPaths.isEmpty()) return emptyList()
    return filter { song ->
        val songPath = song.libraryPath?.let(LibraryFolderSelectionResolver::normalizedPathKey) ?: return@filter false
        folderPaths.any { folderPath ->
            songPath == folderPath || songPath.startsWith("$folderPath/")
        }
    }
}

@Composable
internal fun SettingNavigationRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .elovaireClickable(
                interactionSource = interactionSource,
                role = Role.Button,
                onClick = onClick,
            )
            .then(
                testTag?.let {
                    Modifier
                        .semantics { testTagsAsResourceId = true }
                        .testTag(it)
                } ?: Modifier,
            ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLabels(title, subtitle, Modifier.weight(1f).padding(vertical = 10.dp))
        Icon(
            painter = painterResource(id = R.drawable.ic_lucide_chevron_left),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.74f),
            modifier = Modifier
                .size(16.dp)
                .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 180f),
        )
    }
}
