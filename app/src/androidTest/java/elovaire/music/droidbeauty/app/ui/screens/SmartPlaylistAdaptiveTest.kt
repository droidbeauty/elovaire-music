package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasText
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistResult
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.UiPhrase
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistActionCopy
import elovaire.music.droidbeauty.app.ui.i18n.smartPlaylistDeleteCopy
import elovaire.music.droidbeauty.app.ui.i18n.uiPhrase
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartPlaylistAdaptiveTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun smartAndRegularSelectionShareOneBackStepAndProtectEditingAcrossResize() {
        val density = rule.activity.adaptiveFixtureDensity()
        val hinge = with(density) { Rect(410.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
        val width = mutableStateOf(840.dp)
        val lists = listOf(Playlist(1, "One", listOf(1L)), Playlist(2, "Two", listOf(1L)))
        val mix = SmartPlaylist(id = 1, name = "Mix", createdAtMs = 0, updatedAtMs = 0)
        val track = Song(1L, "Track", false, "Artist", "Album", null, "", "FLAC", null,
            "track.flac", 1L, 1000L, 1, 1, 0L, uri = Uri.EMPTY, artUri = null)
        val songs = mapOf(1L to track)
        val mixes = listOf(SmartPlaylistResult(mix, listOf(track), 1))
        lateinit var navigation: RootNavigationState
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowHinges provides if (width.value == 840.dp)
                    RootWindowHinges(book = hinge, bookSeparating = true)
                    else RootWindowHinges(),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    val controller = rememberNavController()
                    val nav = rememberRootNavigationState(controller)
                    androidx.compose.runtime.SideEffect { navigation = nav }
                    NavHost(controller, PLAYLISTS_ROUTE, Modifier.width(width.value).height(800.dp)
                        .background(MaterialTheme.colorScheme.background)) {
                        composable(PLAYLISTS_ROUTE) { androidx.compose.material3.Text("All playlists") }
                        listOf(RootRouteRegistry.PLAYLIST, RootRouteRegistry.SMART_PLAYLIST).forEach { route ->
                            val smart = route == RootRouteRegistry.SMART_PLAYLIST
                            val argument = if (smart) "smartPlaylistId" else "playlistId"
                            composable(route, arguments = listOf(navArgument(argument) { type = NavType.LongType })) { entry ->
                                PlaylistPaneContent(entry, nav, browser = { editing ->
                                    PlaylistBrowser(lists, mixes, songs, entry.concreteNavigationRoute(), editing,
                                        0.dp, nav::navigateUp, nav::selectPlaylistInPane)
                                }) { paired, onEditing ->
                                    if (smart) {
                                        SmartPlaylistDetailScreen(
                                            playlist = mix, paired = paired, songs = listOf(track), favoriteSongIds = emptySet(),
                                            songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                                            bottomPadding = 0.dp, onBack = nav::navigateUp, onEdit = {}, onDelete = {},
                                            onPlay = { _, _, _ -> }, onSongSelected = { _, _, _ -> }, onToggleFavorite = {},
                                        )
                                    } else {
                                        PlaylistDetailScreen(
                                            playlist = lists.first { it.id == entry.playlistRouteId() }, paired = paired,
                                            onEditing = onEditing, librarySongs = listOf(track), songsById = songs,
                                            favoriteSongIds = emptySet(), currentSongId = null, isCurrentSongPlaying = false,
                                            bottomPadding = 0.dp, onBack = nav::navigateUp, onPlayPlaylist = { _, _ -> },
                                            onShufflePlaylist = { _, _ -> }, onSongSelected = { _, _, _ -> },
                                            onUpdateSongOrder = { CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                                            onRenamePlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.InvalidInput) },
                                            onToggleFavorite = {},
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        fun row(name: String) = rule.onNode(hasText(name) and hasAnyAncestor(hasTestTag("browse_pane")))
        rule.runOnIdle { navigation.navigateTo(Routes.playlist(1)) }
        row("One").assertIsSelected()
        row("Mix").performClick()
        row("Mix").assertIsSelected()
        row("Two").performClick()
        row("Two").assertIsSelected()
        rule.activity.cacheDir.resolve("playlist-browser.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.onNodeWithContentDescription("Edit playlist").performClick()
        row("Mix").assertIsNotEnabled()
        rule.runOnIdle { width.value = 390.dp }
        rule.onNodeWithTag("browse_pane").assertDoesNotExist()
        rule.onNodeWithContentDescription("Save playlist changes").assertIsDisplayed()
        rule.runOnIdle { width.value = 840.dp }
        row("One").assertIsNotEnabled()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        row("Two").assertIsEnabled().assertIsSelected()
        rule.runOnIdle { navigation.navigateUp() }
        rule.onNodeWithText("All playlists").assertExists()
    }

    @Test
    fun flatPlaylistDialogKeepsCreateReachableWhileEditing() {
        val saved = java.util.concurrent.CopyOnWriteArrayList<String>()
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    PlaylistNameDialog(
                        visible = true, surfaceId = "test.flat_name",
                        onDismiss = { error("Unexpected dismissal") }, onConfirm = { saved.add(it) },
                    )
                }
            }
        }
        val create = rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Create))
        create.assertIsNotEnabled()
        val field = rule.onNode(hasSetTextAction())
        field.performClick().performTextInput("Evening")
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.waitForIdle()
        rule.onNodeWithText("Evening").assertIsDisplayed()
        create.performScrollTo().assertIsDisplayed().assertIsEnabled()
        val button = create.fetchSemanticsNode()
        val center = button.layoutInfo.coordinates.localToScreen(
            Offset(button.size.width / 2f, button.size.height / 2f),
        )
        assertTrue(device.click(center.x.toInt(), center.y.toInt()))
        rule.waitUntil(5_000) { saved.isNotEmpty() }
        rule.runOnIdle { assertEquals(listOf("Evening"), saved) }
    }

    @Test
    fun playlistNameDialogKeepsEditingAndActionsOnOneSideOfBookHinge() {
        var savedName: String? = null
        rule.setContent {
            val density = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val hinge = with(density) { Rect((maxWidth / 2 - 5.dp).toPx(), 0f, (maxWidth / 2 + 5.dp).toPx(), maxHeight.toPx()) }
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.English,
                    LocalRootWindowHinges provides RootWindowHinges(book = hinge, bookSeparating = true),
                ) {
                    MaterialTheme {
                        PlaylistNameDialog(
                            visible = true, surfaceId = "test.playlist_name", onDismiss = {},
                            onConfirm = { savedName = it },
                        )
                    }
                }
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("My playlist")
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        // The system keyboard animates independently of the Compose test clock.
        device.waitForIdle()
        rule.onNodeWithText("My playlist").assertIsDisplayed()
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.NewPlaylist)).performScrollTo().assertIsDisplayed()
        val titleNode = rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.NewPlaylist)).fetchSemanticsNode()
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Create)).performScrollTo().assertIsDisplayed()
        val confirmNode = rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Create)).fetchSemanticsNode()
        val title = titleNode.layoutInfo.coordinates.localToScreen(Offset(titleNode.size.width.toFloat(), 0f)).x
        val confirm = confirmNode.layoutInfo.coordinates.localToScreen(Offset(confirmNode.size.width.toFloat(), 0f)).x
        val hingeX = device.displayWidth / 2
        assertTrue("Playlist name dialog crosses the fold: title=$title, confirm=$confirm", title < hingeX && confirm < hingeX)
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Create)).assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals("My playlist", savedName) }
    }

    @Test
    fun centeredDialogStaysInSafePaneAndDismissesOutside() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val x = device.displayWidth / 2f
        val y = device.displayHeight / 2f
        val folds = mutableStateOf(RootWindowHinges(
            book = Rect(x - 5, 0f, x + 5, y * 2), bookSeparating = true,
        ))
        var dismissals = 0
        rule.setContent {
            CompositionLocalProvider(LocalRootWindowHinges provides folds.value) {
                FoldSafeDialog(onDismissRequest = { dismissals++ }) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().testTag("dialog_pane"))
                }
            }
        }
        fun bounds(): Rect {
            device.waitForIdle()
            val node = rule.onNodeWithTag("dialog_pane").assertIsDisplayed().fetchSemanticsNode()
            val coords = node.layoutInfo.coordinates
            return Rect(
                coords.localToScreen(Offset.Zero),
                coords.localToScreen(Offset(node.size.width.toFloat(), node.size.height.toFloat())),
            )
        }
        assertTrue(bounds().right <= x - 5)
        rule.runOnIdle {
            folds.value = RootWindowHinges(tabletop = Rect(0f, y - 5, x * 2, y + 5))
        }
        assertTrue(bounds().top >= y + 5)
        device.click(x.toInt(), (y / 2).toInt())
        rule.waitUntil(5_000) { dismissals == 1 }
        rule.runOnIdle { assertTrue(dismissals == 1) }
    }

    @Test
    fun playlistDraftSurvivesRtlBookToTabletopAndFlatUntilCancelled() {
        val posture = mutableStateOf("book")
        val visible = mutableStateOf(true)
        var confirmations = 0
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val centerX = device.displayWidth / 2f
        val centerY = device.displayHeight / 2f
        rule.setContent {
            val hinges = when (posture.value) {
                "book" -> RootWindowHinges(
                    book = Rect(centerX - 5, 0f, centerX + 5, centerY * 2), bookSeparating = true,
                )
                "tabletop" -> RootWindowHinges(tabletop = Rect(0f, centerY - 5, centerX * 2, centerY + 5))
                else -> RootWindowHinges()
            }
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalAppLanguage provides AppLanguage.English,
                LocalRootWindowHinges provides hinges,
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    PlaylistNameDialog(
                        visible = visible.value, surfaceId = "test.playlist_name_rtl",
                        onDismiss = { visible.value = false }, onConfirm = { confirmations++ },
                    )
                }
            }
        }
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("Night")
        fun fieldBounds(): Rect {
            device.waitForIdle()
            val node = field.assertIsDisplayed().fetchSemanticsNode()
            val coordinates = node.layoutInfo.coordinates
            return Rect(
                coordinates.localToScreen(Offset.Zero),
                coordinates.localToScreen(Offset(node.size.width.toFloat(), node.size.height.toFloat())),
            )
        }
        assertTrue(fieldBounds().left >= centerX + 5)
        rule.runOnIdle { posture.value = "tabletop" }
        val bounds = fieldBounds()
        assertTrue("Editor crosses tabletop hinge: $bounds", bounds.bottom <= centerY - 5 || bounds.top >= centerY + 5)
        rule.runOnIdle { posture.value = "flat" }
        rule.onNodeWithText("Night").assertIsDisplayed()
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Cancel)).assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertTrue(!visible.value)
            assertEquals(0, confirmations)
        }
    }

    private fun openDeleteConfirmation() {
        val label = smartPlaylistActionCopy(AppLanguage.English).delete
        rule.waitUntil(5_000) {
            rule.onAllNodesWithContentDescription(label).fetchSemanticsNodes().size == 1
        }
        rule.onNodeWithContentDescription(label).assertIsDisplayed().assertIsEnabled().performClick()
    }

    @Test
    fun deleteConfirmationStaysOnOneSideOfBookHinge() {
        val playlist = SmartPlaylist(id = 1, name = "Smart mix", createdAtMs = 0, updatedAtMs = 0)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val tabletop = mutableStateOf(false)
        var deleteCount = 0
        rule.setContent {
            val density = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val hinge = with(density) { Rect((maxWidth / 2 - 5.dp).toPx(), 0f, (maxWidth / 2 + 5.dp).toPx(), maxHeight.toPx()) }
                val horizontalHinge = with(density) { Rect(0f, (maxHeight / 2 - 5.dp).toPx(), maxWidth.toPx(), (maxHeight / 2 + 5.dp).toPx()) }
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English,
                    LocalLayoutDirection provides direction.value,
                    LocalRootWindowHinges provides if (tabletop.value) RootWindowHinges(tabletop = horizontalHinge)
                        else RootWindowHinges(book = hinge, bookSeparating = true)) {
                    MaterialTheme {
                        SmartPlaylistDetailScreen(
                            playlist = playlist, songs = emptyList(), favoriteSongIds = emptySet(),
                            songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                            bottomPadding = 0.dp, onBack = {}, onEdit = {}, onDelete = { deleteCount++ },
                            onPlay = { _, _, _ -> }, onSongSelected = { _, _, _ -> }, onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        openDeleteConfirmation()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        // The dialog has its own window. Compare both nodes in display coordinates.
        fun visibleBounds(text: String): Rect {
            val node = rule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val coordinates = node.layoutInfo.coordinates
            return Rect(
                coordinates.localToScreen(Offset.Zero),
                coordinates.localToScreen(Offset(node.size.width.toFloat(), node.size.height.toFloat())),
            )
        }
        val titleText = smartPlaylistDeleteCopy(AppLanguage.English).title
        val confirmText = uiPhrase(AppLanguage.English, UiPhrase.Delete)
        val title = visibleBounds(titleText)
        val confirm = visibleBounds(confirmText)
        val hingeX = device.displayWidth / 2
        assertTrue("Confirmation crosses the fold: title=$title, confirm=$confirm", title.right < hingeX && confirm.right < hingeX)
        rule.runOnIdle { direction.value = LayoutDirection.Rtl }
        rule.waitForIdle()
        val rtlTitle = visibleBounds(titleText)
        val rtlConfirm = visibleBounds(confirmText)
        assertTrue("RTL confirmation crosses the fold: title=$rtlTitle, confirm=$rtlConfirm", rtlTitle.left > hingeX && rtlConfirm.left > hingeX)
        rule.runOnIdle { tabletop.value = true }
        rule.waitForIdle()
        val tabletopTitle = visibleBounds(titleText)
        val tabletopConfirm = visibleBounds(confirmText)
        val hingeY = device.displayHeight / 2
        assertTrue("Tabletop confirmation crosses the fold: title=$tabletopTitle, confirm=$tabletopConfirm", tabletopTitle.top > hingeY && tabletopConfirm.top > hingeY)
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Cancel)).performClick()
        rule.runOnIdle { assertEquals(0, deleteCount) }
        openDeleteConfirmation()
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Delete)).performClick()
        rule.runOnIdle { assertEquals(1, deleteCount) }
    }

    @Test
    fun confirmingDeleteDoesNotNavigateBeforeTheOwnerReportsSuccess() {
        val playlist = SmartPlaylist(id = 1, name = "Smart mix", createdAtMs = 0, updatedAtMs = 0)
        var deleted: Long? = null
        var backCount = 0
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                MaterialTheme {
                    SmartPlaylistDetailScreen(
                        playlist = playlist, songs = emptyList(), favoriteSongIds = emptySet(),
                        songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                        bottomPadding = 0.dp, onBack = { backCount++ }, onEdit = {}, onDelete = { deleted = it },
                        onPlay = { _, _, _ -> }, onSongSelected = { _, _, _ -> }, onToggleFavorite = {},
                    )
                }
            }
        }
        openDeleteConfirmation()
        rule.onNodeWithText(uiPhrase(AppLanguage.English, UiPhrase.Delete)).performClick()
        rule.runOnIdle {
            assertEquals(playlist.id, deleted)
            assertEquals(0, backCount)
        }
    }

    @Test
    fun smartPlaylistKeepsActionsAndSongsClearOfBookHinge() {
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        val rtl = mutableStateOf(false)
        val folded = mutableStateOf(false)
        val playlist = SmartPlaylist(id = 1, name = "Smart mix", createdAtMs = 0, updatedAtMs = 0)
        val song = Song(id = 2, title = "Example song", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = "song.mp3",
            albumId = 1, durationMs = 120_000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.EMPTY, artUri = null)
        var selected: Long? = null
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (folded.value) RootWindowHinges() else RootWindowHinges(book = hinge, bookSeparating = true),
            ) {
                MaterialTheme {
                    Box(Modifier.width(if (folded.value) 600.dp else 840.dp).height(800.dp)) {
                        SmartPlaylistDetailScreen(
                            playlist = playlist, songs = listOf(song), favoriteSongIds = emptySet(),
                            songPlayCounts = emptyMap(), currentSongId = null, isCurrentSongPlaying = false,
                            bottomPadding = 0.dp, onBack = {}, onEdit = {}, onDelete = {}, onPlay = { _, _, _ -> },
                            onSongSelected = { chosen, _, _ -> selected = chosen.id }, onToggleFavorite = {},
                        )
                    }
                }
            }
        }
        val summary = rule.onNodeWithTag("smart_playlist_summary").getUnclippedBoundsInRoot()
        val songs = rule.onNodeWithTag("smart_playlist_songs").getUnclippedBoundsInRoot()
        assertTrue("Summary overlaps hinge: $summary", summary.right.value <= 420f)
        assertTrue("Songs overlap hinge: $songs", songs.left.value >= 430f)
        rule.onNodeWithText("Example song").performClick()
        rule.runOnIdle { assertEquals(2L, selected) }
        rule.activity.cacheDir.resolve("smart-playlist-book-layout.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { folded.value = true }
        rule.onNodeWithText("Example song").assertIsDisplayed()
        rule.runOnIdle { folded.value = false; rtl.value = true }
        val rtlSummary = rule.onNodeWithTag("smart_playlist_summary").getUnclippedBoundsInRoot()
        val rtlSongs = rule.onNodeWithTag("smart_playlist_songs").getUnclippedBoundsInRoot()
        assertTrue("RTL summary overlaps hinge: $rtlSummary", rtlSummary.left.value >= 430f)
        assertTrue("RTL songs overlap hinge: $rtlSongs", rtlSongs.right.value <= 420f)
        rule.onNodeWithText("Example song").assertIsDisplayed()
    }
}
