package elovaire.music.droidbeauty.app.data.playback.library

import android.net.Uri
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaLibraryService.LibraryParams
import elovaire.music.droidbeauty.app.data.playback.PlaybackManager
import elovaire.music.droidbeauty.app.data.playback.toPlaybackMediaItem
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.LibraryScanState
import elovaire.music.droidbeauty.app.data.settings.MediaLibraryUserDataReader
import elovaire.music.droidbeauty.app.data.settings.RevisionedUserDataSnapshot
import elovaire.music.droidbeauty.app.data.settings.UserDataSnapshot
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Album
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ElovaireMediaTreeSearchInstrumentedTest {
    @Test
    fun malformedNamesAndStaleBrowserItemsAreRejected() {
        for (prefix in listOf("artist", "genre", "audiobook", "bucket:songs")) {
            for (suffix in listOf("%C3", "%xy", "%00", "A%0A")) {
                assertNull(ElovaireMediaIds.parse("elovaire:$prefix:$suffix"))
            }
        }
        val song = song(1, "Signal", "Artist").copy(genre = "Jazz")
        val tree = ElovaireMediaTree(FakeLibraryReader(listOf(song)), FakeUserDataReader(UserDataSnapshot()))
        assertNotNull(tree.item(ElovaireMediaIds.genre("Jazz")))
        assertNotNull(tree.item(ElovaireMediaIds.bucket("songs", "S")))
        assertNull(tree.item(ElovaireMediaIds.bucket("songs", "Z")))
        assertNull(tree.item(ElovaireMediaIds.artist("Gone")))
        assertNull(tree.item(ElovaireMediaIds.genre("Gone")))
    }

    @Test
    fun lastSearchPageIsClampedToTheAdvertisedCount() {
        val max = MediaLibraryRequestPolicy.MAX_SEARCH_RESULT_ITEMS
        val ranked = RankedSearch(List(max + 1) { "item" }, isCurrent = { true }) {
            androidx.media3.common.MediaItem.Builder().setMediaId(it).build()
        }
        assertEquals(max, ranked.count)
        assertEquals(2, ranked.page(max - 2, 300).size)
        assertTrue(ranked.page(max, 1).isEmpty())
    }

    @Test
    fun bookOnlyQueuesUseEachFileOnceAcrossChapterRows() {
        val track = song(3, "Part", "Author").copy(mediaKind = AudioMediaKind.Audiobook)
        val book = Audiobook("b", "Book", "Author", null, 1000, listOf(AudiobookPart(track, 1), AudiobookPart(track, 2)))
        val tree = ElovaireMediaTree(FakeLibraryReader(emptyList(), books = listOf(book)), FakeUserDataReader(UserDataSnapshot()))
        for (queue in listOf(tree.resolveSearchQueue(" "), tree.resolvePlayableQueue(ElovaireMediaIds.audiobook("b")),
            tree.resolvePlayableQueue(ElovaireMediaIds.song(3)))) {
            assertEquals(listOf(track), queue?.queue)
            assertEquals("b", queue?.audiobookContext?.bookKey)
        }
    }

    @Test
    fun staleAlbumMembershipCannotRedirectARequestedSong() {
        val track = song(1, "A", "Artist")
        val unrelated = song(2, "B", "Artist")
        val album = Album(1, "Album", "Artist", null, 1, 1000, listOf(unrelated))
        val tree = ElovaireMediaTree(FakeLibraryReader(listOf(track), albums = listOf(album)), FakeUserDataReader(UserDataSnapshot()))
        assertEquals(listOf(track), tree.resolvePlayableQueue(ElovaireMediaIds.song(1))?.queue)
    }

    @Test
    fun playbackDoesNotAdvertiseTheAudioStreamAsAnImage() {
        val audio = Uri.parse("content://media/external/audio/media/42")
        val cover = Uri.parse("content://media/external/audio/albumart/3")
        val track = song(42L, "Track", "Artist").copy(uri = audio, fileName = "track.flac", audioFormat = "FLAC")
        for (art in listOf(audio, cover, null)) {
            val source = track.copy(artUri = art)
            val local = source.toPlaybackMediaItem()
            val external = ElovaireMediaItems.playable(source)
            assertEquals(audio, local.localConfiguration?.uri)
            assertEquals(audio, external.localConfiguration?.uri)
            assertEquals(art?.takeUnless { it == audio }, local.mediaMetadata.artworkUri)
            if (art == audio) assertNull(external.mediaMetadata.artworkUri)
            else assertEquals(ElovaireMediaItems.song(source).mediaMetadata.artworkUri, external.mediaMetadata.artworkUri)
            assertEquals(art, source.artUri)
        }
    }

    @Test
    fun artistAndPlaylistSearchRetainsLiteralNamesAndLaterAlbums() {
        val songs = listOf(song(1, "First", "Clean Bandit"),
            song(2, "Second", "Clean Bandit").copy(album = "Symphony", albumId = 2))
        val playlist = Playlist(9L, "Explicit", listOf(1L))
        val tree = ElovaireMediaTree(FakeLibraryReader(songs), FakeUserDataReader(UserDataSnapshot(playlists = listOf(playlist))))
        assertTrue(tree.search("Clean Bandit Symphony").any { it.mediaId == ElovaireMediaIds.artist("Clean Bandit") })
        assertTrue(tree.search("Explicit").any { it.mediaId == ElovaireMediaIds.playlist(9L) })
    }

    @Test
    fun fullAndPagedChildrenUseOneSnapshotAndKeepBucketAndPlaylistOrder() {
        for (size in listOf(0, 99, 100, 101)) {
            val songs = (1L..size.toLong()).map { song(it, "Track ${it.toString().padStart(3, '0')}", "Artist") }
            val source = FakeLibraryReader(songs)
            var snapshots = 0
            val library = object : LibraryReader by source {
                override val contentState: StateFlow<LibraryContentState>
                    get() {
                        snapshots++
                        return source.contentState
                    }
            }
            val playlist = Playlist(9L, "Repeats", listOf(2L, 1L, 999L, 2L))
            val tree = ElovaireMediaTree(library, FakeUserDataReader(UserDataSnapshot(playlists = listOf(playlist))))
            val nodes = mutableListOf(ElovaireMediaId.Songs, ElovaireMediaId.Playlist(9L), ElovaireMediaId.Root)
            val rows = tree.childrenOf(ElovaireMediaId.Songs)
            if (size > 100) {
                val bucket = ElovaireMediaIds.parse(rows.single().mediaId) as ElovaireMediaId.Bucket
                assertEquals(size, tree.childrenOf(bucket).size)
                nodes.add(0, bucket)
            } else {
                assertEquals(size, rows.size)
            }
            for (id in nodes) {
                val full = tree.childrenOf(id)
                if (size > 0 && id is ElovaireMediaId.Playlist) {
                    assertEquals(listOf("Track 002", "Track 001", "Track 002"), full.map { it.mediaMetadata.title.toString() })
                }
                for (width in listOf(1, 17, 100)) {
                    val pages = (0..full.size / width).flatMap { tree.childrenOfPage(id, it, width) }
                    assertEquals(full.map { it.mediaId }, pages.map { it.mediaId })
                    assertEquals(full.map { it.mediaMetadata }, pages.map { it.mediaMetadata })
                }
                assertTrue(tree.childrenOfPage(id, Int.MAX_VALUE, Int.MAX_VALUE).isEmpty())
            }
            source.scanState.value = source.scanState.value.copy(permissionGranted = false)
            assertTrue(tree.childrenOfPage(ElovaireMediaId.Songs, 0, 1).isEmpty())
            assertEquals(tree.rootChildren().single().mediaId, tree.childrenOfPage(ElovaireMediaId.Root, 0, 1).single().mediaId)
            source.scanState.value = source.scanState.value.copy(permissionGranted = true)
            snapshots = 0
            tree.childrenOfPage(ElovaireMediaId.Root, 0, 1)
            assertEquals(1, snapshots)
        }
    }

    @Test
    fun playbackQueueLocalizesUnknownArtistAndGenreLabels() {
        val track = song(1L, "Track", "Unknown Artist").copy(genre = "Unknown Genre")
        val tree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(songs = listOf(track)),
            preferenceStore = FakeUserDataReader(UserDataSnapshot()),
            language = { AppLanguage.Polish },
        )
        val artistSource = tree.resolvePlayableQueue(ElovaireMediaIds.artist("Unknown Artist"))?.sourceLabel.orEmpty()
        val genreSource = tree.resolvePlayableQueue(ElovaireMediaIds.genre("Unknown Genre"))?.sourceLabel.orEmpty()
        assertEquals("Nieznany wykonawca", elovaire.music.droidbeauty.app.ui.i18n.localizedPlaybackSource(artistSource, track.album, null, AppLanguage.Polish))
        assertEquals("Nieznany gatunek", elovaire.music.droidbeauty.app.ui.i18n.localizedPlaybackSource(genreSource, track.album, null, AppLanguage.Polish))
        assertEquals("Unknown Artist", elovaire.music.droidbeauty.app.ui.i18n.localizedPlaybackSource(artistSource, track.album, null, AppLanguage.English))
    }

    @Test
    fun browserSongMetadataTracksLanguageAcrossBrowseAndSearch() {
        var language = AppLanguage.English
        val track = song(1L, "Track", "Unknown Artist").copy(album = "Unknown Album", genre = "Unknown Genre")
        val tree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(songs = listOf(track)),
            preferenceStore = FakeUserDataReader(UserDataSnapshot()),
            language = { language },
        )
        val english = tree.childrenOf(ElovaireMediaId.Songs).single()
        language = AppLanguage.Polish
        val polish = tree.childrenOf(ElovaireMediaId.Songs).single()
        assertEquals(english.mediaId, polish.mediaId)
        assertEquals("Nieznany wykonawca", polish.mediaMetadata.artist.toString())
        assertEquals("Nieznany wykonawca", tree.item(polish.mediaId)?.mediaMetadata?.artist.toString())
        val result = tree.search("Track", 10).first { it.mediaId == polish.mediaId }
        assertEquals("Nieznany wykonawca", result.mediaMetadata.artist.toString())
    }
    @Test
    fun songFallbackMetadataIsLocalizedWithoutChangingSourceOrMediaId() {
        val track = song(1L, "Track", "Unknown Artist").copy(album = "Unknown Album", genre = "Unknown Genre")
        val english = ElovaireMediaItems.song(track)
        val polish = ElovaireMediaItems.song(track, AppLanguage.Polish)
        assertEquals(english.mediaId, polish.mediaId)
        assertEquals(english.localConfiguration?.uri, polish.localConfiguration?.uri)
        assertEquals("Nieznany wykonawca", polish.mediaMetadata.artist.toString())
        assertEquals("Nieznany album", polish.mediaMetadata.albumTitle.toString())
        assertEquals("Nieznany gatunek", polish.mediaMetadata.genre.toString())
        assertEquals("Unknown Artist", track.artist)
        assertEquals(polish.mediaMetadata.artist, ElovaireMediaItems.playable(track, AppLanguage.Polish).mediaMetadata.artist)
    }
    @Test
    fun externalAudioFallbackIsLocalizedWithoutChangingLibraryTitles() {
        val external = song(-8_000_000_000_000L, "External audio", "Unknown Artist").copy(album = "External audio")
        val localized = ElovaireMediaItems.song(external, AppLanguage.Polish)
        assertEquals("Zewnętrzny plik audio", localized.mediaMetadata.title.toString())
        assertEquals("Zewnętrzny plik audio", localized.mediaMetadata.albumTitle.toString())
        AppLanguage.entries.forEach { language ->
            val item = ElovaireMediaItems.song(external, language)
            assertEquals(elovaire.music.droidbeauty.app.ui.i18n.externalAudioLabel(language), item.mediaMetadata.title.toString())
            assertEquals(item.mediaMetadata.title, item.mediaMetadata.albumTitle)
        }
        val librarySong = external.copy(id = 1L)
        assertEquals("External audio", ElovaireMediaItems.song(librarySong, AppLanguage.Polish).mediaMetadata.title.toString())
        assertEquals("External audio", external.title)
    }
    @Test
    fun albumFallbacksAreLocalizedWithoutChangingMediaIdentity() {
        val album = Album(7L, "Unknown Album", "Unknown Artist", null, 0, 0L, emptyList())
        val english = ElovaireMediaItems.album(album)
        val polish = ElovaireMediaItems.album(album, AppLanguage.Polish)
        assertEquals(english.mediaId, polish.mediaId)
        assertEquals("Nieznany album", polish.mediaMetadata.title.toString())
        assertEquals("Nieznany wykonawca", polish.mediaMetadata.subtitle.toString())
        assertEquals("Unknown Album", album.title)
    }
    @Test
    fun audiobookAuthorFallbackIsLocalizedWithoutChangingIdentity() {
        val book = Audiobook("book-key", "Book", "Unknown Author", null, 0L, emptyList())
        val english = ElovaireMediaItems.audiobook(book)
        val polish = ElovaireMediaItems.audiobook(book, AppLanguage.Polish)
        assertEquals(english.mediaId, polish.mediaId)
        assertEquals("Nieznany autor", polish.mediaMetadata.subtitle.toString())
        assertEquals("Unknown Author", book.author)
        val scannerFallback = book.copy(author = "Unknown Artist")
        assertEquals("Nieznany autor", ElovaireMediaItems.audiobook(scannerFallback, AppLanguage.Polish).mediaMetadata.subtitle.toString())
        assertEquals("Unknown Artist", scannerFallback.author)
    }
    @Test
    fun unknownArtistAndGenreLabelsAreLocalizedWithoutChangingMediaIds() {
        val englishArtist = ElovaireMediaItems.artist("Unknown Artist")
        val polishArtist = ElovaireMediaItems.artist("Unknown Artist", AppLanguage.Polish)
        assertEquals(englishArtist.mediaId, polishArtist.mediaId)
        assertEquals("Nieznany wykonawca", polishArtist.mediaMetadata.title.toString())
        val englishGenre = ElovaireMediaItems.genre("Unknown Genre")
        val polishGenre = ElovaireMediaItems.genre("Unknown Genre", AppLanguage.Polish)
        assertEquals(englishGenre.mediaId, polishGenre.mediaId)
        assertEquals("Nieznany gatunek", polishGenre.mediaMetadata.title.toString())
    }
    @Test
    fun androidAutoEmptyAndPermissionGuidanceFollowsSelectedLanguage() {
        val permissionTree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(songs = emptyList(), permissionGranted = false),
            preferenceStore = FakeUserDataReader(UserDataSnapshot()),
            language = { AppLanguage.Polish },
        )
        val permission = permissionTree.rootChildren().single()
        assertEquals("Otwórz Elovaire na telefonie", permission.mediaMetadata.title.toString())
        assertEquals("Zezwól na dostęp do muzyki, aby przeglądać ją w Android Auto", permission.mediaMetadata.subtitle.toString())
        assertEquals(permission.mediaMetadata.title, permissionTree.item(permission.mediaId)?.mediaMetadata?.title)

        val emptyTree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(songs = emptyList()),
            preferenceStore = FakeUserDataReader(UserDataSnapshot()),
            language = { AppLanguage.Polish },
        )
        val empty = emptyTree.rootChildren().single()
        assertEquals("Nie znaleziono muzyki", empty.mediaMetadata.title.toString())
        assertEquals("Dodaj muzykę na telefonie, aby przeglądać ją w Android Auto", empty.mediaMetadata.subtitle.toString())
        assertEquals(empty.mediaMetadata.title, emptyTree.item(empty.mediaId)?.mediaMetadata?.title)
    }
    @Test
    fun browsableCategoriesFollowTheSelectedLanguageWithoutChangingIds() {
        var language = AppLanguage.English
        val tree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(songs = listOf(song(1L, "Track", "Artist"))),
            preferenceStore = FakeUserDataReader(UserDataSnapshot()),
            language = { language },
        )
        val english = tree.rootChildren().associate { it.mediaId to it.mediaMetadata.title.toString() }
        val englishRanking = tree.rankedSearch("track")
        assertTrue(englishRanking.isCurrent())
        language = AppLanguage.Polish
        val polish = tree.rootChildren().associate { it.mediaId to it.mediaMetadata.title.toString() }
        assertTrue(!englishRanking.isCurrent())
        assertTrue(tree.rankedSearch("track") !== englishRanking)
        assertEquals(english.keys, polish.keys)
        assertEquals("Utwory", polish[ElovaireMediaId.Songs.value])
        assertEquals("Albumy", polish[ElovaireMediaId.Albums.value])
        assertEquals("Ulubione", polish[ElovaireMediaId.Favorites.value])
        assertEquals("Ostatnio dodane", polish[ElovaireMediaId.RecentlyAdded.value])
        assertEquals(polish[ElovaireMediaId.Songs.value], tree.item(ElovaireMediaId.Songs.value)?.mediaMetadata?.title.toString())
        fun sourceLabel(id: String, selectedLanguage: AppLanguage): String =
            elovaire.music.droidbeauty.app.ui.i18n.localizedPlaybackSource(tree.resolvePlayableQueue(id)?.sourceLabel.orEmpty(), "Album", null, selectedLanguage)
        assertEquals("wszystkich utworów", sourceLabel(ElovaireMediaId.Songs.value, AppLanguage.Polish))
        assertEquals("Ostatnio dodane", sourceLabel(ElovaireMediaId.RecentlyAdded.value, AppLanguage.Polish))
        assertEquals("Utwory T", sourceLabel(ElovaireMediaId.Bucket("songs", "T").value, AppLanguage.Polish))
        assertEquals("Songs T", sourceLabel(ElovaireMediaId.Bucket("songs", "T").value, AppLanguage.English))
    }
    @Test
    fun pagedSearchUsesTheSameOrderedProjectionAsLimitedSearch() {
        val tree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(
                songs = listOf(
                    song(1L, title = "Quiet Track", artist = "Northern Lights"),
                    song(2L, title = "Another Song", artist = "Northern Lights"),
                    song(3L, title = "Last Song", artist = "Southern Lights"),
                ),
            ),
            preferenceStore = FakeUserDataReader(
                UserDataSnapshot(playlists = listOf(Playlist(7L, "Light Mix", listOf(1L)))),
            ),
        )

        val expected = tree.search("lights", limit = MediaLibraryRequestPolicy.MAX_SEARCH_RESULT_ITEMS)
            .map { it.mediaId }

        val ranking = tree.rankedSearch("lights")
        assertEquals(
            expected.drop(1).take(3),
            ranking.page(offset = 1, limit = 3).map { it.mediaId },
        )
        assertEquals(expected.size, ranking.count)
    }

    @Test
    fun itemHidesCachedContentAfterPermissionRevocation() {
        val tree = ElovaireMediaTree(
            libraryRepository = FakeLibraryReader(
                songs = listOf(song(1L, title = "Private Track", artist = "Artist")),
                permissionGranted = false,
            ),
            preferenceStore = FakeUserDataReader(UserDataSnapshot()),
        )

        assertNull(tree.item(ElovaireMediaIds.song(1L)))
        assertNull(tree.item(ElovaireMediaId.Albums.value))
        assertNotNull(tree.item(ElovaireMediaId.Root.value))
        assertNotNull(tree.item(ElovaireMediaId.PermissionRequired.value))
    }

    @Test
    fun countAndPagesMatchSingleRanking() {
        for (size in listOf(10_000, 50_000)) {
            val tree = ElovaireMediaTree(
                libraryRepository = FakeLibraryReader(List(size) { i ->
                    song(i + 1L, "Track $i", "Artist ${i % 500}")
                }),
                preferenceStore = FakeUserDataReader(UserDataSnapshot()),
            )
            repeat(13) { sample ->
                val query = "Artist ${sample + 10}"
                val expected = tree.search(query, MediaLibraryRequestPolicy.MAX_SEARCH_RESULT_ITEMS).map { it.mediaId }
                val start = android.os.Debug.threadCpuTimeNanos()
                val ranked = tree.rankedSearch(query)
                val pages = List(4) { ranked.page(it * 20, 20) }
                val elapsed = android.os.Debug.threadCpuTimeNanos() - start
                android.util.Log.i("BrowserProjection", "$size $sample $elapsed")
                assertTrue(ranked === tree.rankedSearch("  ${query.uppercase(java.util.Locale.ROOT)}  "))
                assertEquals(expected.size, ranked.count)
                assertEquals(expected.take(80), pages.flatten().map { it.mediaId })
            }
        }
    }

    @Test
    fun realBrowserCountAndMixedPagesUseSameRanking() = kotlinx.coroutines.runBlocking {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val integrity = (context.applicationContext as ElovaireApp).integrityCoordinator
        assertEquals(IntegrityDecision.Allowed, integrity.ensureEvaluated())
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
        val library = FakeLibraryReader(List(10_000) { song(it + 1L, "Track $it", "Band") })
        val tree = ElovaireMediaTree(library, FakeUserDataReader(UserDataSnapshot()))
        val expected = tree.search("Track", 120).map { it.mediaId }
        val count = kotlinx.coroutines.CompletableDeferred<Int>()
        val manager = withContext(Dispatchers.Main) { PlaybackManager(context, scope) }
        val executor = MediaLibraryReadExecutor.bounded()
        var client: MediaBrowser? = null
        try {
            withContext(Dispatchers.Main) {
                manager.setMediaLibrarySessionCallback(ElovaireMediaLibrarySessionCallback(
                    catalog = tree,
                    playback = PlaybackManagerMediaPlaybackPort(manager),
                    readExecutor = executor,
                    accessGeneration = integrity::accessGeneration,
                ))
            }
            val browser = MediaBrowser.Builder(context, manager.mediaSessionToken)
                .setListener(object : MediaBrowser.Listener {
                    override fun onSearchResultChanged(
                        browser: MediaBrowser, query: String, itemCount: Int, params: LibraryParams?,
                    ) {
                        count.complete(itemCount)
                    }
                }).buildAsync().get(10, TimeUnit.SECONDS)
            client = browser
            val result = withContext(Dispatchers.Main) { browser.search("Track", null) }.get(10, TimeUnit.SECONDS)
            assertEquals(0, result.resultCode)
            assertEquals(10_000, kotlinx.coroutines.withTimeout(10_000) { count.await() })
            for ((page, size) in listOf(0 to 20, 2 to 40, 0 to 20)) {
                val response = withContext(Dispatchers.Main) {
                    browser.getSearchResult("Track", page, size, null)
                }.get(10, TimeUnit.SECONDS)
                assertEquals(expected.drop(page * size).take(size), response.value?.map { it.mediaId })
            }
            library.scanState.value = LibraryScanState(permissionGranted = false)
            val denied = withContext(Dispatchers.Main) {
                browser.getSearchResult("Track", 0, 20, null)
            }.get(10, TimeUnit.SECONDS)
            assertTrue(denied.value.isNullOrEmpty())
        } finally {
            withContext(Dispatchers.Main) {
                client?.release()
                manager.release()
            }
            executor.close()
            scope.cancel()
        }
    }

    private class FakeLibraryReader(
        songs: List<Song>,
        permissionGranted: Boolean = true,
        books: List<Audiobook> = emptyList(),
        albums: List<Album> = emptyList(),
    ) : LibraryReader {
        override val contentState: StateFlow<LibraryContentState> = MutableStateFlow(
            LibraryContentState(songs = songs, albums = albums, audiobooks = books, contentRevision = "search-test"),
        )
        override val scanState = MutableStateFlow(
            LibraryScanState(permissionGranted = permissionGranted, isAuthoritative = true),
        )
    }

    private class FakeUserDataReader(snapshot: UserDataSnapshot) : MediaLibraryUserDataReader {
        override val revisionedUserDataSnapshot: StateFlow<RevisionedUserDataSnapshot> =
            MutableStateFlow(RevisionedUserDataSnapshot(0L, snapshot))
        override val userDataSnapshot: StateFlow<UserDataSnapshot> = MutableStateFlow(snapshot)
        override val favoriteSongIds: StateFlow<List<Long>> = MutableStateFlow(snapshot.favoriteSongIds)
        override val playlists: StateFlow<List<Playlist>> = MutableStateFlow(snapshot.playlists)
    }
}

private fun song(id: Long, title: String, artist: String): Song = Song(
    id = id,
    title = title,
    isExplicit = false,
    artist = artist,
    album = "Album",
    releaseYear = null,
    genre = "Genre",
    audioFormat = "MP3",
    audioQuality = null,
    fileName = "$id.mp3",
    albumId = 1L,
    durationMs = 1_000L,
    trackNumber = id.toInt(),
    discNumber = 1,
    dateAddedSeconds = id,
    uri = Uri.parse("content://song/$id"),
    artUri = null,
)
