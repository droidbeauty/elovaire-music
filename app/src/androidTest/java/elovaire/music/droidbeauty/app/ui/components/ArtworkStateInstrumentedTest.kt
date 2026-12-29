package elovaire.music.droidbeauty.app.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import elovaire.music.droidbeauty.app.ui.screens.AudiobookCover
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import elovaire.music.droidbeauty.app.data.artwork.invalidateArtworkCaches
import elovaire.music.droidbeauty.app.data.audio.AudioTagIO
import elovaire.music.droidbeauty.app.data.library.buildAlbumsFromSongs
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.quality.captureParity
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.screens.ArtistEntry
import elovaire.music.droidbeauty.app.ui.screens.ArtistRow
import elovaire.music.droidbeauty.app.ui.screens.HomeRecentSongRow
import elovaire.music.droidbeauty.app.ui.screens.artistEntriesFor
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.io.File
import java.io.ByteArrayOutputStream
import org.jaudiotagger.tag.images.AndroidArtwork
import elovaire.music.droidbeauty.app.ui.screens.AlbumOfDayModule
import elovaire.music.droidbeauty.app.ui.screens.PlaylistArtworkPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtworkStateInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun previewRemainsVisibleUntilTheLargerCoverIsReady() {
        val uri = Uri.parse("content://test/cover-handoff")
        val preview = requireNotNull(artworkRequestKey(uri, 384, ArtworkPurpose.UiLarge))
        val full = requireNotNull(artworkRequestKey(uri, 512, ArtworkPurpose.UiLarge))
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        val displayed = AtomicReference<ImageBitmap?>()
        fun checkCover(name: String, expected: Color) {
            val pixels = composeRule.onNodeWithTag("handoff").captureToImage().toPixelMap()
            assertEquals(expected, pixels[pixels.width / 2, pixels.height / 2])
            captureParity(composeRule, name)
        }
        try {
            val small = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
            small.eraseColor(android.graphics.Color.RED)
            ArtworkBitmapCache.put(preview.cacheKey, small)
            val loading = worker.submit<Bitmap?> {
                ArtworkBitmapCache.getOrLoad(full.cacheKey) {
                    started.countDown()
                    check(release.await(15, TimeUnit.SECONDS))
                    Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply {
                        eraseColor(android.graphics.Color.BLUE)
                    }
                }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            composeRule.setContent {
                val cover = rememberArtworkBitmap(uri, 512).value
                SideEffect { displayed.set(cover) }
                if (cover != null) Image(cover, null, Modifier.size(96.dp).testTag("handoff"))
            }
            checkCover("art-preview", Color.Red)
            release.countDown()
            val loaded = requireNotNull(loading.get(5, TimeUnit.SECONDS))
            composeRule.waitUntil(5_000L) { displayed.get()?.width == 512 }
            ArtworkBitmapCache.removeAllMatchingUris(listOf(uri.toString()))
            ArtworkBitmapCache.put(full.cacheKey, loaded)
            assertNull(ArtworkBitmapCache[preview.cacheKey])
            checkCover("art-loaded", Color.Blue)
        } finally {
            release.countDown()
            worker.shutdownNow()
            invalidateArtworkCaches(listOf(uri))
        }
    }

    @Test
    fun dailyAlbumAndPlaylistUseThePaletteBitmapSizeForTheirCovers() {
        val file = File.createTempFile("shared-cover-", ".png", composeRule.activity.cacheDir)
        val uri = Uri.fromFile(file)
        val source = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(android.graphics.Color.BLUE)
            file.outputStream().use { check(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val song = Song(id = 1L, title = "Track", isExplicit = false, artist = "Singer", album = "Album",
                releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
                fileName = "track.mp3", albumId = 1L, durationMs = 1000, trackNumber = 1,
                discNumber = 1, dateAddedSeconds = 0, uri = Uri.EMPTY, artUri = uri)
            val songs = listOf(song)
            val album = buildAlbumsFromSongs(songs).single()
            composeRule.setContent {
                MaterialTheme {
                    Column {
                        AlbumOfDayModule(album, onOpen = {}, onPlay = {}, onShuffle = {})
                        PlaylistArtworkPreview(songs, "Preview", Modifier.size(80.dp))
                    }
                }
            }
            fun cached(size: Int) = ArtworkBitmapCache[requireNotNull(artworkRequestKey(uri, size, ArtworkPurpose.UiLarge)).cacheKey]
            composeRule.waitUntil(5000L) { cached(512) != null }
            for (label in listOf("Album", "Track")) {
                val image = composeRule.onNodeWithContentDescription(label, useUnmergedTree = true).captureToImage()
                val center = image.toPixelMap()[image.width / 2, image.height / 2]
                assertEquals(1f, center.blue, 0.02f)
                assertEquals(0f, center.red, 0.02f)
            }
            assertNull(cached(384))
        } finally {
            invalidateArtworkCaches(listOf(uri))
            file.delete()
            source.recycle()
        }
    }

    @Test
    fun smallSongAndArtistRowsUseMatchingPlaceholderSizes() {
        val song = Song(id = 1L, title = "Track", isExplicit = false, artist = "Singer", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "track.mp3", albumId = 1L, durationMs = 1000, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 0, uri = Uri.EMPTY, artUri = null)
        composeRule.setContent {
            MaterialTheme {
                Column {
                    HomeRecentSongRow(song, isFavorite = false, onClick = {}, onToggleFavorite = {}, showDivider = false)
                    ArtistRow(ArtistEntry("Singer", null, 1, 1), onClick = {})
                }
            }
        }
        composeRule.onNodeWithContentDescription("Track", useUnmergedTree = true).assertWidthIsEqualTo(20.dp).assertHeightIsEqualTo(20.dp)
        composeRule.onNodeWithContentDescription("Singer", useUnmergedTree = true).assertWidthIsEqualTo(20.dp).assertHeightIsEqualTo(20.dp)
    }

    @Test
    fun audiobookCoverUsesTheDisplayedImagesAspectRatioWhenSwitchingBooks() {
        val portrait = Uri.parse("content://test/portrait-cover")
        val landscape = Uri.parse("content://test/landscape-cover")
        val book = Audiobook("portrait", "Portrait", "Author", portrait, 1000, emptyList())
        val current = mutableStateOf(book)
        fun cache(uri: Uri, width: Int, height: Int, color: Int) {
            val key = requireNotNull(artworkRequestKey(uri, 384, ArtworkPurpose.UiLarge))
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            ArtworkBitmapCache.put(key.cacheKey, bitmap)
        }
        try {
            cache(portrait, 20, 30, android.graphics.Color.BLUE)
            cache(landscape, 30, 20, android.graphics.Color.RED)
            composeRule.setContent {
                AudiobookCover(current.value, Modifier.width(90.dp).testTag("cover"))
            }
            val cover = composeRule.onNodeWithTag("cover")
            fun checkCover(color: Color) {
                val pixels = cover.captureToImage().toPixelMap()
                assertEquals(color, pixels[pixels.width / 2, pixels.height / 2])
            }
            cover.assertHeightIsEqualTo(135.dp)
            checkCover(Color.Blue)
            composeRule.runOnIdle { current.value = book.copy(stableKey = "landscape", artUri = landscape) }
            cover.assertHeightIsEqualTo(60.dp)
            checkCover(Color.Red)
        } finally {
            invalidateArtworkCaches(listOf(portrait, landscape))
        }
    }

    @Test
    fun albumAndAudiobookUseEmbeddedArtworkFromLaterTrack() {
        val first = File.createTempFile("first-no-art-", ".mp3", composeRule.activity.cacheDir)
        val second = File.createTempFile("later-art-", ".mp3", composeRule.activity.cacheDir)
        val uris = listOf(Uri.fromFile(first), Uri.fromFile(second))
        val image = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val albumImage = AtomicReference<ImageBitmap?>()
        val bookImage = AtomicReference<ImageBitmap?>()
        val artistImage = AtomicReference<ImageBitmap?>()
        try {
            for (file in listOf(first, second)) {
                InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.mp3")
                    .use { input -> file.outputStream().use(input::copyTo) }
            }
            image.eraseColor(android.graphics.Color.BLUE)
            val encoded = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            AudioTagIO.edit(second) { tag ->
                tag.deleteArtworkField()
                tag.setField(AndroidArtwork().apply { binaryData = encoded; mimeType = "image/png"; pictureType = 3; width = 32; height = 32 })
            }
            val songs = uris.mapIndexed { index, uri ->
                Song(id = index + 1L, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
                    releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
                    fileName = "${index + 1}.mp3", albumId = 1L, durationMs = 1000, trackNumber = index + 1,
                    discNumber = 1, dateAddedSeconds = 0, uri = uri, artUri = uri)
            }
            val album = buildAlbumsFromSongs(songs).single()
            val artist = artistEntriesFor(songs).single()
            assertEquals(uris, artist.artworkCandidates)
            val book = Audiobook("test", "Book", "Author", uris.first(), 2000,
                songs.mapIndexed { index, song -> AudiobookPart(song, index + 1) })
            composeRule.setContent {
                val a = rememberArtworkBitmap(rememberAlbumArtworkUri(album), 96).value
                val b = rememberArtworkBitmap(rememberAudiobookArtworkUri(book), 96).value
                val c = rememberArtworkBitmap(rememberAvailableArtworkUri(artist.artworkCandidates), 96).value
                SideEffect { albumImage.set(a); bookImage.set(b); artistImage.set(c) }
            }
            composeRule.waitUntil(5_000L) { albumImage.get() != null && bookImage.get() != null && artistImage.get() != null }
            assertEquals(Color.Blue, albumImage.get()!!.toPixelMap()[0, 0])
            assertEquals(Color.Blue, bookImage.get()!!.toPixelMap()[0, 0])
            assertEquals(Color.Blue, artistImage.get()!!.toPixelMap()[0, 0])
            image.eraseColor(android.graphics.Color.RED)
            val replacement = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            AudioTagIO.edit(first) { tag ->
                tag.deleteArtworkField()
                tag.setField(AndroidArtwork().apply { binaryData = replacement; mimeType = "image/png"; pictureType = 3; width = 32; height = 32 })
            }
            invalidateArtworkCaches(uris)
            composeRule.waitUntil(5_000L) {
                albumImage.get()?.toPixelMap()?.get(0, 0) == Color.Red && bookImage.get()?.toPixelMap()?.get(0, 0) == Color.Red &&
                    artistImage.get()?.toPixelMap()?.get(0, 0) == Color.Red
            }
        } finally {
            invalidateArtworkCaches(uris)
            image.recycle()
            first.delete()
            second.delete()
        }
    }

    @Test
    fun embeddedSongArtworkAppearsInComposeState() {
        val file = File.createTempFile("embedded-art-state-", ".mp3", composeRule.activity.cacheDir)
        val uri = Uri.fromFile(file)
        val observed = AtomicReference<ImageBitmap?>()
        val source = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.mp3")
                .use { input -> file.outputStream().use(input::copyTo) }
            source.eraseColor(android.graphics.Color.BLUE)
            val encoded = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            AudioTagIO.edit(file) { tag ->
                tag.deleteArtworkField()
                tag.setField(AndroidArtwork().apply { binaryData = encoded; mimeType = "image/png"; pictureType = 3; width = 32; height = 32 })
            }
            composeRule.setContent {
                val image = rememberArtworkBitmap(uri, 96).value
                SideEffect { observed.set(image) }
            }
            composeRule.waitUntil(5_000L) { observed.get() != null }
            assertEquals(Color.Blue, observed.get()!!.toPixelMap()[0, 0])
        } finally {
            invalidateArtworkCaches(listOf(uri))
            source.recycle()
            file.delete()
        }
    }

    @Test
    fun invalidatingTheSameUriRefreshesVisibleArtworkAndColors() {
        val file = File.createTempFile("artwork-state-", ".png", composeRule.activity.cacheDir)
        val uri = Uri.fromFile(file)
        val image = AtomicReference<ImageBitmap?>()
        val gradient = AtomicReference<List<Color>>()
        val accent = AtomicReference<Color?>()
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        fun writeCover(color: Int) {
            source.eraseColor(color)
            file.outputStream().use { check(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        try {
            writeCover(android.graphics.Color.BLUE)
            composeRule.setContent {
                MaterialTheme {
                    val currentImage = rememberArtworkBitmap(uri, 512).value
                    val currentGradient = rememberArtworkGradient(uri).value
                    val currentAccent = rememberArtworkPaletteAccent(uri).value
                    SideEffect {
                        image.set(currentImage)
                        gradient.set(currentGradient)
                        accent.set(currentAccent)
                    }
                }
            }
            composeRule.waitUntil(5_000L) {
                val colors = gradient.get()
                image.get() != null && accent.get() != null && colors != null &&
                    colors.first().blue > colors.first().red
            }
            val originalImage = image.get()
            val originalGradient = gradient.get()
            val originalAccent = accent.get()

            writeCover(android.graphics.Color.RED)
            invalidateArtworkCaches(listOf(uri))

            composeRule.waitUntil(5_000L) {
                image.get() != null && image.get() !== originalImage &&
                    gradient.get() != originalGradient && accent.get() != originalAccent
            }
            assertEquals(Color.Red, image.get()!!.toPixelMap()[0, 0])
        } finally {
            invalidateArtworkCaches(listOf(uri))
            source.recycle()
            check(file.delete())
        }
    }

    @Test
    fun changingToASongWithoutArtworkClearsThePreviousCover() {
        val uri = Uri.parse("content://artwork/state-${System.nanoTime()}")
        val selectedUri = mutableStateOf<Uri?>(uri)
        val staleFrame = java.util.concurrent.atomic.AtomicBoolean()
        val observed = AtomicReference<ImageBitmap?>()
        val observedAccent = AtomicReference<Color?>()
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(android.graphics.Color.BLUE) }
        val key = requireNotNull(artworkRequestKey(uri, 96, ArtworkPurpose.UiGrid))
        try {
            ArtworkBitmapCache.put(key.cacheKey, bitmap)
            composeRule.setContent {
                val current = selectedUri.value
                val image = rememberArtworkBitmap(current, 96).value
                val accent = rememberArtworkPaletteAccent(current, 96).value
                SideEffect {
                    if (current == null && (image != null || accent != null)) staleFrame.set(true)
                    observed.set(image)
                    observedAccent.set(accent)
                }
            }
            composeRule.waitUntil(5_000L) { observed.get() != null && observedAccent.get() != null }

            composeRule.runOnIdle { selectedUri.value = null }
            composeRule.waitForIdle()

            org.junit.Assert.assertFalse("Stale artwork in first committed frame", staleFrame.get())
            assertNull("A song without artwork must not show the preceding song's cover", observed.get())
            assertNull("A song without artwork must not retain the preceding cover's accent", observedAccent.get())
        } finally {
            invalidateArtworkCaches(listOf(uri))
        }
    }

    @Test
    fun artworkGradientTracksThemeChangesForTheSameCover() {
        val uri = Uri.parse("content://artwork/theme-${System.nanoTime()}")
        val light = lightColorScheme()
        val dark = darkColorScheme()
        val scheme = mutableStateOf(dark)
        val observed = AtomicReference<List<Color>>()
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(android.graphics.Color.BLUE) }
        val key = requireNotNull(artworkRequestKey(uri, 512, ArtworkPurpose.UiLarge))
        try {
            ArtworkBitmapCache.put(key.cacheKey, bitmap)
            composeRule.setContent {
                MaterialTheme(colorScheme = scheme.value) {
                    val gradient = rememberArtworkGradient(uri).value
                    SideEffect { observed.set(gradient) }
                }
            }
            composeRule.waitUntil(5_000L) { observed.get()?.get(1) == dark.background }

            composeRule.runOnIdle { scheme.value = light }
            composeRule.waitUntil(5_000L) { observed.get()?.get(1) == light.background }

            // Returning to the previous theme must also reuse only its matching colors.
            composeRule.runOnIdle { scheme.value = dark }
            composeRule.waitUntil(5_000L) { observed.get()?.get(1) == dark.background }
        } finally {
            invalidateArtworkCaches(listOf(uri))
        }
    }
}
