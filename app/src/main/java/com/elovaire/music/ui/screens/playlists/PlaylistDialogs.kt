package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.ui.screens.common.InlineInputField
import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing
import android.util.Log
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.ui.interaction.elovaireClickable
import elovaire.music.droidbeauty.app.ui.screens.common.readableSecondaryTextColor
import elovaire.music.droidbeauty.app.ui.screens.common.secondaryBodyTextStyle

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.chrisbanes.haze.HazeState
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.components.ArtworkImage
import elovaire.music.droidbeauty.app.ui.components.rememberArtworkGradient
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.MiscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.miscPhrase
import elovaire.music.droidbeauty.app.ui.i18n.localizedPlaylistCreateError
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.formatCountLabel
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.interaction.consumePointersWithoutSemantics
import elovaire.music.droidbeauty.app.ui.interaction.elovaireActionBump
import elovaire.music.droidbeauty.app.ui.interaction.rememberElovaireInteractionSource
import elovaire.music.droidbeauty.app.ui.motion.MotionDuration
import elovaire.music.droidbeauty.app.ui.motion.MotionEasing
import elovaire.music.droidbeauty.app.ui.motion.PopupCardMotionHost
import elovaire.music.droidbeauty.app.ui.motion.MotionVisibilityHost
import elovaire.music.droidbeauty.app.ui.motion.elovaireListReveal
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionRevealRegistry
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionSpecs
import elovaire.music.droidbeauty.app.ui.motion.rememberMotionTransitions
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import androidx.compose.foundation.gestures.detectTapGestures
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistArtworkPreview(
    songs: List<Song>,
    title: String,
    modifier: Modifier = Modifier,
    placeholderIconSize: Dp = 20.dp,
    cornerRadius: Dp = ElovaireRadii.artworkSmall,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { rootUiCopy(language) }
    val collageSongs = remember(songs) { playlistCollageSongs(songs) }
    val usesCollage = collageSongs.size >= 4
    val coverSong = songs.firstOrNull()
    Box(modifier = modifier.aspectRatio(1f)) {
        if (songs.isNotEmpty()) {
            val gradient = rememberArtworkGradient(coverSong?.artUri)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, top = 18.dp, end = 12.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(cornerRadius))
                    .drawWithCache {
                        val colors = gradient.value
                        val brush = Brush.verticalGradient(
                            colors = listOf(
                                colors.first().copy(alpha = 0f),
                                colors.first().copy(alpha = 0.12f),
                                colors.last().copy(alpha = 0.2f),
                            ),
                        )
                        onDrawBehind { drawRect(brush) }
                    }
                    .blur(30.dp),
            )
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(cornerRadius),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            when {
                usesCollage -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        repeat(2) { rowIndex ->
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                repeat(2) { columnIndex ->
                                    val song = collageSongs.getOrNull((rowIndex * 2) + columnIndex)
                                    if (song != null) {
                                        ArtworkImage(
                                            uri = song.artUri,
                                            title = song.title,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxSize(),
                                            cornerRadius = 0.dp,
                                            requestedSizePx = 512,
                                        )
                                    } else {
                                        Spacer(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                songs.isNotEmpty() -> {
                    ArtworkImage(
                        uri = coverSong?.artUri,
                        title = coverSong?.title ?: title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = cornerRadius,
                        requestedSizePx = 512,
                        placeholderIconSize = placeholderIconSize,
                    )
                }

                else -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_list_music),
                            contentDescription = title.ifBlank { copy.playlistArtworkPlaceholder },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(placeholderIconSize),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaylistNameDialog(
    visible: Boolean,
    surfaceId: String,
    title: String = rootUiCopy(AppLanguage.English).newPlaylist,
    confirmLabel: String = uiPhrase(AppLanguage.English, UiPhrase.Create),
    initialName: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { rootUiCopy(language) }
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    val canConfirm = name.trim().isNotBlank()
    val displayTitle = if (title == rootUiCopy(AppLanguage.English).newPlaylist) uiPhrase(language, UiPhrase.NewPlaylist) else title
    val displayConfirmLabel = when (confirmLabel) {
        rootUiCopy(AppLanguage.English).save,
        copy.save,
        -> copy.save
        uiPhrase(AppLanguage.English, UiPhrase.Create),
        uiPhrase(language, UiPhrase.Create),
        -> uiPhrase(language, UiPhrase.Create)
        else -> confirmLabel
    }
    var mounted by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible) mounted = true
    }
    val hinges = LocalRootWindowHinges.current
    val useFoldPlacement = (hinges?.bookSeparating == true && hinges.book != null) || hinges?.tabletop != null
    if (mounted) Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = !useFoldPlacement,
            decorFitsSystemWindows = false,
        ),
    ) {
        val placement = rememberFoldSafePopupPlacement(maxWidth = 560.dp, centerVertically = true)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .then(if (useFoldPlacement) placement.containerModifier else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.matchParentSize().pointerInput(onDismiss) {
                detectTapGestures { onDismiss() }
            })
            PopupCardMotionHost(
                surfaceId = surfaceId,
                visible = visible && (!useFoldPlacement || placement.ready),
                onExitFinished = { mounted = false },
                modifier = (if (useFoldPlacement) placement.cardModifier else Modifier.fillMaxWidth())
                    .heightIn(max = (maxHeight - 40.dp).coerceAtLeast(0.dp))
                    .offset(y = if (useFoldPlacement || maxHeight < 360.dp) 0.dp else (-20).dp)
                    .padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
            ) {
                DynamicBackdropSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Keep taps on card whitespace off the scrim without consuming child gestures.
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                    shape = RoundedCornerShape(ElovaireRadii.card),
                    borderColor = blurSurfaceBorderColor(),
                ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.moduleInset),
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    PlaylistNameInputField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        requestFocusOnStart = true,
                        onImeDone = {
                            if (name.trim().isNotBlank()) {
                                onConfirm(name.trim())
                            }
                        },
                    )
                    PlaylistNameDialogActions(
                        canConfirm = canConfirm,
                        cancelLabel = uiPhrase(language, UiPhrase.Cancel),
                        confirmLabel = displayConfirmLabel,
                        onDismiss = onDismiss,
                        onConfirm = { onConfirm(name.trim()) },
                    )
                }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PlaylistNameDialogActions(
    canConfirm: Boolean,
    cancelLabel: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) {
            Text(
                text = cancelLabel,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        val confirmInteractionSource = rememberElovaireInteractionSource()
        Surface(
            modifier = Modifier.elovaireActionBump(
                enabled = canConfirm,
                interactionSource = confirmInteractionSource,
                label = "playlist_create_confirm_bump",
            ),
            onClick = onConfirm,
            enabled = canConfirm,
            interactionSource = confirmInteractionSource,
            shape = RoundedCornerShape(ElovaireRadii.pill),
            color = if (canConfirm) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            },
            contentColor = if (canConfirm) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
            },
        ) {
            Text(
                text = confirmLabel,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
internal fun PlaylistCreateFullScreenLayer(
    visible: Boolean,
    surfaceId: String,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    onCreatePlaylist: PlaylistCreateAction,
    onCreated: (Long?) -> Unit,
    onExitFinished: (() -> Unit)? = null,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { rootUiCopy(language) }
    val transitions = rememberMotionTransitions()
    val motionSpecs = rememberMotionSpecs()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(surfaceId) { mutableStateOf("") }
    val scrollState = rememberScrollState()
    var isCreating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var mounted by remember { mutableStateOf(visible) }
    val hasName = name.trim().isNotEmpty()
    val canCreate = hasName && !isCreating
    val backdropAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = motionSpecs.tween(
            durationMillis = if (visible) MotionDuration.FullScreenEnter else MotionDuration.FullScreenExit,
            easing = if (visible) MotionEasing.FadeIn else MotionEasing.FadeOut,
        ),
        label = "playlist_create_backdrop_alpha",
    )

    fun submitPlaylist() {
        if (!canCreate) return
        val playlistName = name.trim()
        isCreating = true
        errorMessage = null
        scope.launch {
            try {
                when (val result = onCreatePlaylist(playlistName).await()) {
                    is PlaylistMutationResult.Success -> onCreated(result.playlistId)
                    is PlaylistMutationResult.Failure -> errorMessage = result.reason
                    else -> Unit
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("PlaylistCreation", safePrivacyFailureMessage("Unable to create playlist", failure))
                errorMessage = "User-data operation failed."
            } finally {
                isCreating = false
            }
        }
    }

    LaunchedEffect(visible) {
        if (visible) mounted = true
    }
    BackHandler(enabled = visible) {
        if (!isCreating) onDismiss()
    }

    if (mounted) {
        val backdrop = MaterialTheme.colorScheme.background
        Box(
            modifier = modifier
                .zIndex(1f)
                .drawBehind { drawRect(backdrop.copy(alpha = backdropAlpha)) },
        ) {
            // Block taps on the screen behind the overlay without consuming the form's gestures.
            Box(Modifier.matchParentSize().consumePointersWithoutSemantics())
            MotionVisibilityHost(
                visible = visible,
                surfaceId = surfaceId,
                modifier = Modifier.fillMaxSize(),
                enter = transitions.fullScreenForwardEnter(),
            exit = transitions.fullScreenBackExit(),
                onExitFinished = {
                    mounted = false
                    name = ""
                    errorMessage = null
                    onExitFinished?.invoke()
                },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .ensureSingleItemRubberBand(scrollState)
                            .verticalScroll(scrollState, overscrollEffect = null)
                            .padding(horizontal = ElovaireSpacing.screenHorizontalPadding)
                            .padding(top = topBarOccupiedHeight() + 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        val previewName = name.trim().ifEmpty { copy.newPlaylist }
                        val previewShape = RoundedCornerShape(ElovaireRadii.module)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(previewShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = FrostOpacity))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                                    shape = previewShape,
                                )
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlaylistArtworkPreview(
                                songs = emptyList(),
                                title = previewName,
                                modifier = Modifier.size(88.dp),
                                placeholderIconSize = 24.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AnimatedContent(
                                    targetState = previewName,
                                    transitionSpec = { transitions.titleSwapTransform() },
                                    label = "playlist_create_name_preview",
                                ) { displayedName ->
                                    Text(
                                        text = displayedName,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = copy.noSongsInPlaylistYet,
                                    style = secondaryBodyTextStyle().copy(fontWeight = FontWeight.Medium),
                                    color = readableSecondaryTextColor(),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        PlaylistNameInputField(
                            value = name,
                            onValueChange = {
                                name = it
                                errorMessage = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            requestFocusOnStart = visible,
                            enabled = !isCreating,
                            onImeDone = ::submitPlaylist,
                        )
                        AnimatedVisibility(visible = errorMessage != null) {
                            val errorRequester = remember { BringIntoViewRequester() }
                            LaunchedEffect(errorMessage) {
                                if (errorMessage != null) {
                                    withFrameNanos { }
                                    errorRequester.bringIntoView()
                                }
                            }
                            Text(
                                text = localizedPlaylistCreateError(errorMessage.orEmpty(), language),
                                modifier = Modifier.bringIntoViewRequester(errorRequester),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    val createInteractionSource = rememberElovaireInteractionSource()
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ElovaireSpacing.screenHorizontalPadding)
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(bottom = 20.dp)
                            .height(48.dp)
                            .elovaireActionBump(
                                enabled = canCreate,
                                interactionSource = createInteractionSource,
                                label = "playlist_create_fullscreen_bump",
                            ),
                        onClick = ::submitPlaylist,
                        enabled = canCreate,
                        shape = RoundedCornerShape(ElovaireRadii.button),
                        color = if (hasName) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.94f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (hasName) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        interactionSource = createInteractionSource,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isCreating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_lucide_plus),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = copy.createPlaylistButton,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
                PinnedBackTopBar(
                    title = copy.newPlaylist,
                    onBack = { if (!isCreating) onDismiss() },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                    }
            }
        }
    }
}

@Composable
internal fun PlaylistNameInputField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = rootUiCopy(AppLanguage.English).playlistNamePlaceholder,
    requestFocusOnStart: Boolean = false,
    enabled: Boolean = true,
    onImeDone: (() -> Unit)? = null,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { rootUiCopy(language) }
    val localizedPlaceholder = if (placeholder == rootUiCopy(AppLanguage.English).playlistNamePlaceholder) copy.playlistNamePlaceholder else placeholder
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(requestFocusOnStart) {
        if (requestFocusOnStart) {
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    InlineInputField(
        value = value,
        onValueChange = onValueChange,
        placeholder = localizedPlaceholder,
        clearLabel = copy.clearPlaylistName,
        onClear = { onValueChange("") },
        modifier = modifier.focusRequester(focusRequester),
        enabled = enabled,
        icon = R.drawable.ic_lucide_pencil_line,
        imeAction = ImeAction.Done,
        keyboardActions = KeyboardActions(onDone = { onImeDone?.invoke() }),
    )
}

@Composable
internal fun PlaylistSelectionDialog(
    visible: Boolean,
    title: String,
    subtitle: String?,
    playlists: List<Playlist>,
    playlistSongsById: Map<Long, Song>,
    onDismiss: () -> Unit,
    onPlaylistSelected: suspend (Long) -> PlaylistMutationResult,
    onCreatePlaylist: PlaylistCreateAction?,
    hazeState: HazeState? = null,
) {
    val revealRegistry = rememberMotionRevealRegistry()
    val language = LocalAppLanguage.current
    val motionSpecs = rememberMotionSpecs()
    val listState = rememberElovaireLazyListState("playlist_picker", title, subtitle)
    val createPlaylist = onCreatePlaylist
    var showPlaylistCreator by rememberSaveable(title, subtitle) { mutableStateOf(false) }
    var playlistCreatorMounted by remember { mutableStateOf(false) }
    var selectedPlaylistId by rememberSaveable(title, subtitle) { mutableStateOf<Long?>(null) }
    var isAddingToPlaylist by rememberSaveable(title, subtitle) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val visibleRows = 4
    val rowHeight = 60.dp
    val rowSpacing = 4.dp
    val maxListHeight = (rowHeight * visibleRows) + (rowSpacing * (visibleRows - 1))
    val displayedRows = remember(playlists, playlistSongsById) {
        buildPlaylistPickerRowModels(playlists, playlistSongsById)
    }

    LaunchedEffect(playlists) {
        if (selectedPlaylistId != null && playlists.none { it.id == selectedPlaylistId }) {
            selectedPlaylistId = null
        }
    }
    var mounted by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible) mounted = true
    }
    if (mounted) FoldSafeDialog(onDismissRequest = onDismiss, platformWidth = false) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(onDismiss) {
                    detectTapGestures { onDismiss() }
                },
            contentAlignment = Alignment.Center,
        ) {
            PopupCardMotionHost(
                surfaceId = "playlists.add_songs",
                visible = visible,
                onExitFinished = { mounted = false },
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .padding(horizontal = ElovaireSpacing.screenHorizontalPadding),
            ) {
                DynamicBackdropSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .consumePointersWithoutSemantics(),
                    shape = RoundedCornerShape(ElovaireRadii.dialog),
                    borderColor = blurSurfaceBorderColor(),
                    hazeState = hazeState,
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                            .animateContentSize(animationSpec = motionSpecs.contentSize()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_lucide_list_plus),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = secondaryBodyTextStyle().copy(fontWeight = FontWeight.Medium),
                                color = readableSecondaryTextColor(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxListHeight),
                        ) {
                            if (displayedRows.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = miscPhrase(language, MiscPhrase.NothingInHere),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = readableSecondaryTextColor(),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            } else {
                                LazyColumn(
                                    state = listState,
                                    overscrollEffect = null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .ensureSingleItemRubberBand(listState),
                                    verticalArrangement = Arrangement.spacedBy(rowSpacing),
                                ) {
                                    items(
                                        items = displayedRows,
                                        key = { it.playlist.id },
                                        contentType = { "playlist_picker_row" },
                                    ) { row ->
                                        PlaylistPickerRow(
                                            playlist = row.playlist,
                                            previewSongs = row.previewSongs,
                                            durationMs = row.durationMs,
                                            selected = row.playlist.id == selectedPlaylistId,
                                            modifier = Modifier
                                                .elovaireListReveal(
                                                    itemKey = row.playlist.id,
                                                    index = row.index,
                                                    registry = revealRegistry,
                                                ),
                                            onClick = {
                                                selectedPlaylistId = if (selectedPlaylistId == row.playlist.id) null else row.playlist.id
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (createPlaylist != null) {
                            val newPlaylistInteractionSource = rememberElovaireInteractionSource()
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .align(Alignment.CenterHorizontally)
                                    .elovaireActionBump(
                                        interactionSource = newPlaylistInteractionSource,
                                        label = "playlist_new_playlist_bump",
                                    ),
                                onClick = {
                                    showPlaylistCreator = true
                                    playlistCreatorMounted = true
                                    selectedPlaylistId = null
                                },
                                shape = RoundedCornerShape(ElovaireRadii.pill),
                                color = if (displayedRows.isEmpty()) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                                contentColor = if (displayedRows.isEmpty()) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                interactionSource = newPlaylistInteractionSource,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_lucide_plus),
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = uiPhrase(language, UiPhrase.NewPlaylist),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = onDismiss) {
                                Text(
                                    text = uiPhrase(language, UiPhrase.Cancel),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                )
                            }
                            if (displayedRows.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(10.dp))
                                val addToPlaylistInteractionSource = rememberElovaireInteractionSource()
                                Surface(
                                    modifier = Modifier.elovaireActionBump(
                                        enabled = selectedPlaylistId != null && !isAddingToPlaylist,
                                        interactionSource = addToPlaylistInteractionSource,
                                        label = "playlist_add_to_playlist_bump",
                                    ),
                                    onClick = {
                                        val playlistId = selectedPlaylistId ?: return@Surface
                                        if (!isAddingToPlaylist) {
                                            isAddingToPlaylist = true
                                            scope.launch {
                                                when (onPlaylistSelected(playlistId)) {
                                                    is PlaylistMutationResult.Success -> onDismiss()
                                                    else -> Unit
                                                }
                                                isAddingToPlaylist = false
                                            }
                                        }
                                    },
                                    enabled = selectedPlaylistId != null && !isAddingToPlaylist,
                                    interactionSource = addToPlaylistInteractionSource,
                                    shape = RoundedCornerShape(ElovaireRadii.pill),
                                    color = if (selectedPlaylistId != null) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                    },
                                    contentColor = if (selectedPlaylistId != null) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
                                    },
                                ) {
                                    Text(
                                        text = uiPhrase(language, UiPhrase.AddToPlaylist),
                                        modifier = Modifier.padding(ElovaireSpacing.actionPadding),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (playlistCreatorMounted && createPlaylist != null) {
        FoldSafeDialog(
            onDismissRequest = { showPlaylistCreator = false },
            platformWidth = false,
        ) {
            PlaylistCreateFullScreenLayer(
                visible = showPlaylistCreator,
                surfaceId = "playlists.picker_create_screen",
                modifier = Modifier.fillMaxSize(),
                onDismiss = { showPlaylistCreator = false },
                onCreatePlaylist = createPlaylist,
                onCreated = { playlistId ->
                    playlistId?.let { selectedPlaylistId = it }
                    showPlaylistCreator = false
                },
                onExitFinished = { playlistCreatorMounted = false },
            )
        }
    }
}

@Composable
internal fun PlaylistPickerRow(
    playlist: Playlist,
    previewSongs: List<Song>,
    durationMs: Long,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val copy = remember(language) { rootUiCopy(language) }
    val motionSpecs = rememberMotionSpecs()
    val highlightColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
        animationSpec = motionSpecs.tween(
            durationMillis = MotionDuration.Fast,
            easing = MotionEasing.SoftOut,
        ),
        label = "playlist_picker_row_highlight",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ElovaireRadii.tile))
            .background(highlightColor)
            .semantics { this.selected = selected }
            .elovaireClickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlaylistArtworkPreview(
                songs = previewSongs,
                title = playlist.name,
                modifier = Modifier.size(48.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(ElovaireSpacing.mediaTextStackGap),
            ) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (playlist.songIds.isEmpty()) {
                    Text(
                        text = copy.noSongsInPlaylistYet,
                        style = MaterialTheme.typography.labelLarge,
                        color = readableSecondaryTextColor(),
                    )
                } else {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
                                append(formatCountLabel(playlist.songIds.size, "track", language))
                            }
                            append("  •  ")
                            withStyle(SpanStyle(color = readableSecondaryTextColor().copy(alpha = 0.82f))) {
                                append(formatPlaylistDuration(durationMs, language))
                            }
                        },
                        style = secondaryBodyTextStyle().copy(fontSize = MaterialTheme.typography.labelLarge.fontSize),
                    )
                }
            }
            SelectionIndicatorIcon(
                selected = selected,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
    }
}

@Composable
internal fun AddToPlaylistPickerDialog(
    visible: Boolean,
    playlists: List<Playlist>,
    playlistSongsById: Map<Long, Song>,
    onDismiss: () -> Unit,
    onPlaylistSelected: suspend (Long) -> PlaylistMutationResult,
    onCreatePlaylist: PlaylistCreateAction? = null,
    hazeState: HazeState? = null,
) {
    val language = LocalAppLanguage.current
    PlaylistSelectionDialog(
        visible = visible,
        title = uiPhrase(language, UiPhrase.AddToPlaylist),
        subtitle = null,
        playlists = playlists,
        playlistSongsById = playlistSongsById,
        onDismiss = onDismiss,
        onPlaylistSelected = onPlaylistSelected,
        onCreatePlaylist = onCreatePlaylist,
        hazeState = hazeState,
    )
}
