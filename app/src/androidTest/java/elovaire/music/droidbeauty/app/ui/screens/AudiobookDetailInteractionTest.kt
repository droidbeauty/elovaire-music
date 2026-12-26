package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgress
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.viewModeAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.screens.tags.AudiobookTagEditorScreen
import elovaire.music.droidbeauty.app.ui.screens.tags.AudiobookTagEditorUiState
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudiobookDetailInteractionTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun openDescriptionSurvivesRecreationButNotBookChange() {
        val song = Song(id = 1L, title = "Chapter", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
            fileName = "book.m4b", albumId = 1L, durationMs = 100_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("content://book-test/1"),
            artUri = null, mediaKind = AudioMediaKind.Audiobook)
        val initialBook = Audiobook("first-book", "Book", "Author", null, 100_000L, listOf(AudiobookPart(song, 1)))
        val book = mutableStateOf(initialBook)
        val descriptionState = mutableStateOf<AudiobookDescriptionLoadState>(AudiobookDescriptionLoadState.Loaded("Restorable description"))
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobookDetailScreen(
                            book = book.value, currentSongId = null, isPlaying = false, progressMs = 0L,
                            savedProgress = null, descriptionState = descriptionState.value,
                            bottomPadding = 0.dp, onBack = {}, onOpenTagEditor = {}, onPlay = { _, _ -> }, onStartOver = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Restorable description").performClick()
        rule.onNodeWithContentDescription("Close description").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithContentDescription("Close description").assertIsDisplayed()
        rule.runOnIdle { descriptionState.value = AudiobookDescriptionLoadState.Loading }
        rule.onNodeWithContentDescription("Close description").assertDoesNotExist()
        rule.runOnIdle { descriptionState.value = AudiobookDescriptionLoadState.Loaded("Restorable description") }
        rule.onNodeWithContentDescription("Close description").assertIsDisplayed()
        rule.runOnIdle { book.value = initialBook.copy(stableKey = "second-book") }
        rule.onNodeWithContentDescription("Close description").assertDoesNotExist()
    }

    @Test
    fun browsingBooksReplacesDetailAndKeepsOneBackStepAcrossResize() {
        val width = mutableStateOf(840.dp)
        val rtl = mutableStateOf(false)
        val books = (1..12).map { id ->
            val song = Song(id = id.toLong(), title = "Chapter $id", isExplicit = false,
                artist = "Author", album = "Book $id", releaseYear = null, genre = "",
                audioFormat = "M4B", audioQuality = null, fileName = "$id.m4b", albumId = id.toLong(),
                durationMs = 100_000L, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1L,
                uri = Uri.EMPTY, artUri = null, mediaKind = AudioMediaKind.Audiobook)
            Audiobook("b$id", song.album, song.artist, null, song.durationMs, listOf(AudiobookPart(song, 1)))
        }
        lateinit var navigation: RootNavigationState
        val density = rule.activity.adaptiveFixtureDensity()
        val hinge = with(density) { Rect(410.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (width.value == 840.dp)
                    RootWindowHinges(book = hinge, bookSeparating = true)
                    else RootWindowHinges(),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    val controller = rememberNavController()
                    val state = rememberRootNavigationState(controller)
                    SideEffect { navigation = state }
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        @androidx.compose.runtime.Composable
                        fun collection(selected: String?, handle: androidx.lifecycle.SavedStateHandle) {
                            AudiobooksScreen(
                                books, { null }, 0.dp, state::navigateUp,
                                { state.navigateTo(Routes.audiobook(it.stableKey)) },
                                emptyList(), emptyMap(),
                                { _, _ -> CompletableDeferred(PlaylistMutationResult.NotAllowed) },
                                { CompletableDeferred(PlaylistMutationResult.NotAllowed) }, {}, selected, handle,
                            )
                        }
                        NavHost(controller, AUDIOBOOKS_ROUTE, Modifier.width(width.value).height(800.dp)) {
                            composable(AUDIOBOOKS_ROUTE) { collection(null, it.savedStateHandle) }
                            composable(RootRouteRegistry.AUDIOBOOK) { entry ->
                                val book = books.first { it.stableKey == entry.audiobookRouteKey() }
                                val owner = androidx.compose.runtime.remember(entry) {
                                    controller.getBackStackEntry(AUDIOBOOKS_ROUTE).savedStateHandle
                                }
                                BrowseDetailRoute(browser = { collection(book.stableKey, owner) }) { paired ->
                                    AudiobookDetailScreen(
                                        book, null, false, 0L, null, AudiobookDescriptionLoadState.Loaded("About ${book.title}"),
                                        0.dp, state::navigateUp, {}, { _, _ -> }, {}, paired,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Book 1").performClick()
        assertTrue(rule.onNodeWithTag("browse_pane").getUnclippedBoundsInRoot().right <= 410.dp)
        assertTrue(rule.onNodeWithTag("detail_pane").getUnclippedBoundsInRoot().left >= 430.dp)
        rule.onNodeWithText("Book 10").performClick()
        rule.onNodeWithText("About Book 10").assertIsDisplayed()
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)
            and androidx.compose.ui.test.hasText("Book 10")).assertIsSelected()
        rule.activity.cacheDir.resolve("book-browser.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.onNodeWithContentDescription(viewModeAccessibilityCopy(AppLanguage.English).grid).performClick()
        rule.runOnIdle { width.value = 390.dp }
        rule.onNodeWithTag("browse_pane").assertDoesNotExist()
        rule.onNodeWithText("About Book 10").assertIsDisplayed()
        rule.runOnIdle { rtl.value = true; width.value = 840.dp }
        assertTrue(rule.onNodeWithTag("browse_pane").getUnclippedBoundsInRoot().left >= 430.dp)
        rule.onNodeWithText("About Book 10").assertIsDisplayed()
        rule.runOnIdle { navigation.navigateUp() }
        rule.onNodeWithTag("detail_pane").assertDoesNotExist()
        assertEquals(rule.onNodeWithText("Book 1").getUnclippedBoundsInRoot().top,
            rule.onNodeWithText("Book 10").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun detailReflowsAroundHingeAndPreservesChapterActionsAndScroll() {
        val width = mutableStateOf(840.dp)
        val bookMode = mutableStateOf(false)
        val rtl = mutableStateOf(false)
        var playedPart = 0
        val parts = (1..20).map { number ->
            val song = Song(id = number.toLong(), title = "Part $number", isExplicit = false,
                artist = "Book Author", album = "Book Title", releaseYear = null, genre = "",
                audioFormat = "M4B", audioQuality = null, fileName = "$number.m4b", albumId = 1L,
                durationMs = 100_000L, trackNumber = number, discNumber = 1, dateAddedSeconds = 1L,
                uri = Uri.parse("content://book-test/$number"), artUri = null, mediaKind = AudioMediaKind.Audiobook)
            AudiobookPart(song, number)
        }
        val book = Audiobook("book", "Book Title", "Book Author", null, 2_000_000L, parts)
        val fixtureDensity = rule.activity.adaptiveFixtureDensity()
        rule.setContent {
            val density = fixtureDensity
            val hinge = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 1000.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides if (bookMode.value) RootWindowHinges(book = hinge, bookSeparating = true) else RootWindowHinges(),
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                    Box(Modifier.width(width.value).height(800.dp)) {
                        AudiobookDetailScreen(
                            book = book, currentSongId = null, isPlaying = false, progressMs = 0L,
                            savedProgress = null, descriptionState = AudiobookDescriptionLoadState.Loaded("A short description"),
                            bottomPadding = 0.dp, onBack = {}, onOpenTagEditor = {},
                            onPlay = { part, _ -> playedPart = part.number }, onStartOver = {},
                        )
                    }
                    }
                }
            }
        }
        val summary = rule.onNodeWithText("A short description").getUnclippedBoundsInRoot()
        val chapter = rule.onNodeWithText("Part 1").getUnclippedBoundsInRoot()
        assertTrue("Chapters should appear beside the book description", chapter.left > summary.right)
        rule.onNodeWithText("Part 1").performClick()
        rule.runOnIdle { assertEquals(1, playedPart); bookMode.value = true }
        assertTrue(rule.onNodeWithText("A short description").getUnclippedBoundsInRoot().right.value <= 420f)
        assertTrue(rule.onNodeWithText("Part 1").getUnclippedBoundsInRoot().left.value >= 430f)
        rule.onNodeWithText("A short description").performClick()
        assertTrue("Description card must stay left of the hinge", rule.onNodeWithTag("audiobook_description_card").getUnclippedBoundsInRoot().right.value <= 420f)
        rule.mainClock.advanceTimeBy(500)
        rule.activity.cacheDir.resolve("adaptive-audiobook-description.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.onNodeWithContentDescription("Close description").performClick()
        rule.mainClock.advanceTimeBy(500)
        val playPixels = rule.onNodeWithText("Play").captureToImage().toPixelMap()
        assertTrue("Play label must remain visible after reflow", (0 until playPixels.height).any { y ->
            (0 until playPixels.width).any { x -> playPixels[x, y].luminance() > 0.7f }
        })
        rule.activity.cacheDir.resolve("adaptive-audiobook-panes.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        rule.runOnIdle { rtl.value = true }
        assertTrue(rule.onNodeWithText("A short description").getUnclippedBoundsInRoot().left.value >= 430f)
        assertTrue(rule.onNodeWithText("Part 1").getUnclippedBoundsInRoot().right.value <= 420f)
        rule.onNodeWithText("A short description").performClick()
        assertTrue("RTL description card must stay right of the hinge", rule.onNodeWithTag("audiobook_description_card").getUnclippedBoundsInRoot().left.value >= 430f)
        rule.onNodeWithContentDescription("Close description").performClick()
        rule.runOnIdle { bookMode.value = false; rtl.value = false }
        rule.onNodeWithText("A short description").performClick()
        rule.runOnIdle { bookMode.value = true }
        assertTrue("Open description must move clear of the hinge", rule.onNodeWithTag("audiobook_description_card").getUnclippedBoundsInRoot().right.value <= 420f)
        rule.runOnIdle { rtl.value = true }
        assertTrue("Open description must follow reading direction", rule.onNodeWithTag("audiobook_description_card").getUnclippedBoundsInRoot().left.value >= 430f)
        rule.onNodeWithContentDescription("Close description").performClick()
        rule.runOnIdle { bookMode.value = false; rtl.value = false }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(13)
        rule.onNodeWithText("Part 13").assertIsDisplayed()
        rule.runOnIdle { width.value = 400.dp }
        rule.onNodeWithText("Part 13").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(13, playedPart) }
    }

    @Test
    fun listeningSortReadsEachBooksProgressOnce() {
        val books = listOf(
            Audiobook("first", "Alpha", "Author", null, 100L, emptyList()),
            Audiobook("second", "Beta", "Author", null, 100L, emptyList()),
        )
        val reads = mutableListOf<String>()
        rule.setContent {
            rememberSortedAudiobooksForDisplay(books, { key ->
                reads.add(key)
                null
            }, AudiobookSortMode.NeverListened)
        }
        rule.runOnIdle { assertEquals(listOf("first", "second"), reads) }
    }

    @Test
    fun alphabeticalSortIgnoresProgressUpdatesWhileListeningSortTracksThem() {
        val first = Audiobook("first", "Alpha", "Author", null, 100L, emptyList())
        val second = Audiobook("second", "Beta", "Author", null, 100L, emptyList())
        val books = listOf(second, first)
        var progress by mutableStateOf(emptyMap<String, AudiobookProgress>())
        var mode by mutableStateOf(AudiobookSortMode.Title)
        var displayed = emptyList<Audiobook>()
        rule.setContent {
            val sorted = rememberSortedAudiobooksForDisplay(books, progress::get, mode)
            SideEffect { displayed = sorted }
        }
        lateinit var initial: List<Audiobook>
        rule.runOnIdle {
            assertEquals(listOf(first, second), displayed)
            initial = displayed
            progress = mapOf("second" to AudiobookProgress(1L, 10L, true, 1L))
        }
        rule.runOnIdle {
            assertSame(initial, displayed)
            mode = AudiobookSortMode.AlreadyListened
        }
        rule.runOnIdle {
            assertEquals(listOf(second, first), displayed)
            initial = displayed
            progress = mapOf("second" to AudiobookProgress(1L, 25L, true, 2L))
        }
        rule.runOnIdle {
            assertSame(initial, displayed)
            progress = mapOf("first" to AudiobookProgress(2L, 10L, true, 2L))
        }
        rule.runOnIdle {
            assertEquals(listOf(first, second), displayed)
            mode = AudiobookSortMode.NeverListened
        }
        rule.runOnIdle {
            assertEquals(listOf(second, first), displayed)
            initial = displayed
            progress = mapOf("first" to AudiobookProgress(2L, 50L, false, 3L))
        }
        rule.runOnIdle {
            assertSame(initial, displayed)
            progress = mapOf("second" to AudiobookProgress(1L, 10L, false, 4L))
        }
        rule.runOnIdle { assertEquals(listOf(first, second), displayed) }
    }

    @Test
    fun detailActionsRemainUsableWithLargeTextInLightTheme() {
        val song = Song(
            id = 1L, title = "A particularly long chapter title", isExplicit = false,
            artist = "An author with a long name", album = "A long audiobook title",
            releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
            fileName = "book.m4b", albumId = 1L, durationMs = 100_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("file:///book.m4b"),
            artUri = null, mediaKind = AudioMediaKind.Audiobook,
        )
        val part = AudiobookPart(song, 1)
        val book = Audiobook("book", song.album, song.artist, null, song.durationMs, listOf(part))
        var restarted = false
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.English,
                LocalDensity provides Density(density.density, 1.5f),
            ) {
                ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobookDetailScreen(
                            book = book, currentSongId = null, isPlaying = false, progressMs = 0L,
                            savedProgress = null, descriptionState = AudiobookDescriptionLoadState.Unavailable,
                            bottomPadding = 0.dp, onBack = {}, onOpenTagEditor = {},
                            onPlay = { _, _ -> }, onStartOver = { restarted = true },
                        )
                    }
                }
            }
        }
        val playBounds = rule.onNodeWithText("Play").assertIsDisplayed().getUnclippedBoundsInRoot()
        val restartBounds = rule.onNodeWithText("Start over").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(playBounds.right <= restartBounds.left)
        rule.onNodeWithText("Start over").performClick()
        rule.runOnIdle { assertTrue(restarted) }
    }

    @Test
    fun audiobookSearchResultOpensTheSelectedBook() {
        val book = Audiobook("search-book", "Search Book", "Search Author", null, 100_000L, emptyList())
        var opened: Audiobook? = null
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        SearchAudiobooksResults(books = listOf(book), onBookSelected = { opened = it })
                    }
                }
            }
        }
        rule.onNodeWithText("Audiobooks").assertIsDisplayed()
        rule.onNodeWithText("Search Author").assertIsDisplayed()
        rule.onNodeWithText("Search Book").performClick()
        rule.runOnIdle { assertEquals(book, opened) }
    }

    @Test
    fun galleryDoesNotMarkBookFinishedWhenOnlyAnEarlierPartFinished() {
        val song = Song(
            id = 1L, title = "Part One", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
            fileName = "one.m4b", albumId = 1L, durationMs = 100_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("file:///one.m4b"),
            artUri = null, mediaKind = AudioMediaKind.Audiobook,
        )
        val second = song.copy(id = 2L, title = "Part Two", uri = Uri.parse("file:///two.m4b"))
        val book = Audiobook("book", "Book", "Author", null, 200_000L, listOf(AudiobookPart(song, 1), AudiobookPart(second, 2)))
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobookMiniGallery(
                            books = listOf(book),
                            progressForBook = mapOf("book" to AudiobookProgress(1L, 100_000L, true, 1L))::get,
                            onOpenCollection = {}, onBookSelected = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Continue listening").assertIsDisplayed()
        rule.onNodeWithText("Completed").assertDoesNotExist()
    }

    @Test
    fun galleryShowsListeningOnlyWhileTheBookIsActivelyPlaying() {
        val song = Song(
            id = 1L, title = "Book", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
            fileName = "book.m4b", albumId = 1L, durationMs = 100_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("file:///book.m4b"),
            artUri = null, mediaKind = AudioMediaKind.Audiobook,
        )
        val book = Audiobook("book", "Book", "Author", null, 100_000L, listOf(AudiobookPart(song, 1)))
        var activeSongId by mutableStateOf<Long?>(song.id)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobookMiniGallery(
                            books = listOf(book),
                            progressForBook = mapOf("book" to AudiobookProgress(1L, 100_000L, true, 1L))::get,
                            currentSongId = activeSongId,
                            onOpenCollection = {}, onBookSelected = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Listening").assertIsDisplayed()
        rule.runOnIdle { activeSongId = null }
        rule.onNodeWithText("Completed").assertIsDisplayed()
    }

    @Test
    fun tagEditorDisablesFieldsDuringSaveAndRestoresEditingAfterward() {
        val book = Audiobook("book", "Book", "Author", null, 120_000L, emptyList())
        var state by mutableStateOf(
            AudiobookTagEditorUiState(originalBook = book, bookTitle = "Book", author = "Author", isLoading = false),
        )
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobookTagEditorScreen(
                            state = state, appLanguage = AppLanguage.English,
                            onBack = {}, onSave = {}, onPickCoverArt = {},
                            onBookTitleChange = { state = state.copy(bookTitle = it) },
                            onAuthorChange = {}, onDescriptionChange = {}, onReleaseYearChange = {}, onGenreChange = {},
                            onPartTitleChange = { _, _ -> }, onPartArtistChange = { _, _ -> },
                            onPartTrackNumberChange = { _, _ -> }, onPartDiscNumberChange = { _, _ -> },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Book title").assertIsEnabled().performTextReplacement("Revised")
        rule.runOnIdle { assertEquals("Revised", state.bookTitle); state = state.copy(isSaving = true) }
        rule.onNodeWithText("Book title").assertIsNotEnabled()
        rule.runOnIdle { state = state.copy(isSaving = false) }
        rule.onNodeWithText("Book title").assertIsEnabled()
    }

    @Test
    fun tagEditorKeepsBackAvailableWhenLoadingOrBookIsMissing() {
        var state by mutableStateOf(AudiobookTagEditorUiState())
        var backCount = 0
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    AudiobookTagEditorScreen(
                        state = state, appLanguage = AppLanguage.English,
                        onBack = { backCount++ }, onSave = {}, onPickCoverArt = {},
                        onBookTitleChange = {}, onAuthorChange = {}, onDescriptionChange = {},
                        onReleaseYearChange = {}, onGenreChange = {}, onPartTitleChange = { _, _ -> },
                        onPartArtistChange = { _, _ -> }, onPartTrackNumberChange = { _, _ -> },
                        onPartDiscNumberChange = { _, _ -> },
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, backCount); state = state.copy(isLoading = false) }
        rule.onNodeWithText("Audiobook not found").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(2, backCount) }
    }

    @Test
    fun collectionDisplaysProgressAndKeepsSelectionSeparateFromOpening() {
        fun book(id: Long, title: String): Audiobook {
            val song = Song(
                id = id, title = title, isExplicit = false, artist = "Author", album = title,
                releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
                fileName = "$id.m4b", albumId = id, durationMs = 120_000L, trackNumber = 1,
                discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("file:///$id.m4b"),
                artUri = null, mediaKind = AudioMediaKind.Audiobook,
            )
            return Audiobook("book-$id", title, "Author", null, 120_000L, listOf(AudiobookPart(song, 1)))
        }
        val first = book(1L, "Book A")
        val second = book(2L, "Book B")
        val browserState = androidx.lifecycle.SavedStateHandle()
        var opened: Audiobook? = null
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobooksScreen(
                            books = listOf(first, second),
                            browserState = browserState,
                            progressForBook = mapOf(
                                first.stableKey to AudiobookProgress(1L, 60_000L, false, 1L),
                                second.stableKey to AudiobookProgress(2L, 120_000L, true, 1L),
                            )::get,
                            bottomPadding = 0.dp, onBack = {}, onBookSelected = { opened = it },
                            playlists = emptyList(), playlistSongsById = emptyMap(),
                            onAddSongsToPlaylist = { _, _ -> CompletableDeferred(PlaylistMutationResult.NotAllowed) },
                            onCreatePlaylist = { CompletableDeferred(PlaylistMutationResult.NotAllowed) },
                            onDeleteSongsFromDevice = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("Finished").assertIsDisplayed()
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(1)
        rule.onNodeWithText("Book A").performTouchInput { longClick() }
        rule.onNodeWithText("Add to playlist").assertIsDisplayed()
        rule.onNodeWithText("Book B").performClick()
        rule.runOnIdle { assertEquals(null, opened) }
        rule.onNodeWithText("Book A").performClick()
        rule.onNodeWithText("Book B").performClick()
        rule.onNodeWithContentDescription("Grid").performClick()
        rule.onNodeWithText("Book A").performClick()
        rule.runOnIdle { assertEquals(first, opened) }
    }

    @Test
    fun shortDescriptionAndChaptersRemainInteractiveWhileAnotherSongPlays() {
        val song = Song(
            id = 1L, title = "Book file", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = null, genre = "", audioFormat = "M4B", audioQuality = null,
            fileName = "book.m4b", albumId = 1L, durationMs = 120_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L, uri = Uri.parse("file:///book.m4b"),
            artUri = null, mediaKind = AudioMediaKind.Audiobook,
        )
        val chapters = listOf(
            AudiobookPart(song, 1, "Chapter One", 0L, 60_000L),
            AudiobookPart(song, 2, "Chapter Two", 60_000L, 120_000L),
        )
        val book = Audiobook("book", "Book", "Author", null, 120_000L, chapters)
        var playedPart: AudiobookPart? = null
        var resume = false
        var restarted = false
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        AudiobookDetailScreen(
                            book = book, currentSongId = 99L, isPlaying = true, progressMs = 10_000L,
                            savedProgress = AudiobookProgress(1L, 30_000L, false, 1L),
                            descriptionState = AudiobookDescriptionLoadState.Loaded("A short description"),
                            bottomPadding = 0.dp, onBack = {}, onOpenTagEditor = {},
                            onPlay = { part, shouldResume -> playedPart = part; resume = shouldResume },
                            onStartOver = { restarted = true },
                        )
                    }
                }
            }
        }
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(2)
        rule.onNodeWithText("A short description").performClick()
        rule.onNodeWithContentDescription("Close description").assertIsDisplayed().performClick()
        rule.onNodeWithText("Chapter Two").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(chapters[1], playedPart); assertFalse(resume) }
        rule.onNodeWithText("Resume").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(chapters[0], playedPart); assertTrue(resume) }
        rule.onNodeWithText("Start over").performClick()
        rule.runOnIdle { assertTrue(restarted) }
    }
}
