package elovaire.music.droidbeauty.app.ui.screens.tags

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.LibraryScanState
import elovaire.music.droidbeauty.app.data.library.LibraryTagUpdateWriter
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditRequest
import elovaire.music.droidbeauty.app.data.tags.AlbumTagEditor
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditRequest
import elovaire.music.droidbeauty.app.data.tags.AudiobookTagEditor
import elovaire.music.droidbeauty.app.data.tags.TagEditApplyResult
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TagPermissionInstrumentedTest {
    @Test
    fun concurrentEditorsRejectOldGrantsAndPublishOnlyTheRetriedWrites() = runBlocking(Dispatchers.Main) {
        val track = Song(
            id = 1, title = "Song", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = "song.mp3",
            albumId = 1, durationMs = 180_000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.parse("content://media/external/audio/media/1"), artUri = null,
        )
        val part = track.copy(id = 2L, uri = Uri.parse("content://media/external/audio/media/2"))
        val album = Album(1L, "Album", "Artist", null, 1, track.durationMs, listOf(track))
        val book = Audiobook("book", "Book", "Author", null, part.durationMs, listOf(AudiobookPart(part, 1)))
        val library = object : LibraryReader {
            override val contentState = MutableStateFlow(
                LibraryContentState(songs = listOf(track, part), albums = listOf(album), audiobooks = listOf(book)),
            )
            override val scanState = MutableStateFlow(LibraryScanState(permissionGranted = true))
        }
        val published = mutableListOf<Long>()
        val updates = object : LibraryTagUpdateWriter {
            override suspend fun applyVerifiedTagEdits(editedSongs: List<Song>) {
                published += editedSongs.single().id
            }
        }
        val writes = mutableListOf<Long>()
        fun record(song: Song, consent: Boolean): TagEditApplyResult {
            check(consent)
            writes += song.id
            return TagEditApplyResult(listOf(song.id), listOf(song.uri), emptyList(), listOf(song), false)
        }
        val albums = AlbumTagEditorViewModel(library, updates, object : AlbumTagEditor {
            override suspend fun applyEdits(request: AlbumTagEditRequest, writeConsentGranted: Boolean) =
                record(request.songs.single(), writeConsentGranted)
        }, savedStateHandle = SavedStateHandle())
        val books = AudiobookTagEditorViewModel(library, updates, object : AudiobookTagEditor {
            override suspend fun applyEdits(request: AudiobookTagEditRequest, writeConsentGranted: Boolean) =
                record(request.songs.single(), writeConsentGranted)
        }, { _, _ -> }, savedStateHandle = SavedStateHandle())
        try {
            withTimeout(5_000) {
                albums.loadAlbum(album.id)
                books.loadBook(book.stableKey)
                albums.uiState.first { it.originalAlbum != null }
                books.uiState.first { it.originalBook != null }
                albums.onAlbumTitleChange("New album")
                books.onBookTitleChange("New book")
                fun requestBoth(): Pair<String, String> {
                    repeat(2) {
                        albums.requestSave()
                        books.requestSave()
                    }
                    val a = requireNotNull(albums.uiState.value.platformAction).operationId
                    val b = requireNotNull(books.uiState.value.platformAction).operationId
                    albums.consumePlatformAction(a)
                    books.consumePlatformAction(b)
                    return a to b
                }
                val (firstAlbum, firstBook) = requestBoth()
                albums.onWritePermissionResult(firstAlbum, false)
                books.onWritePreflightFailed(firstBook, "Unavailable")
                assertEquals("New album", albums.uiState.value.albumTitle)
                assertEquals("New book", books.uiState.value.bookTitle)
                val (nextAlbum, nextBook) = requestBoth()
                repeat(2) {
                    albums.onWritePermissionResult(firstAlbum, true)
                    books.onWritePermissionResult(firstBook, true)
                }
                albums.onWritePermissionResult(nextBook, true)
                books.onWritePermissionResult(nextAlbum, true)
                assertTrue(writes.isEmpty())
                books.onSafWritePermissionResult(nextBook, true, "")
                assertEquals(nextBook, books.uiState.value.platformAction?.operationId)
                books.consumePlatformAction(nextBook)
                repeat(2) {
                    books.onWritePermissionResult(nextBook, true)
                    albums.onWritePermissionResult(nextAlbum, true)
                }
                albums.uiState.first { !it.isSaving }
                books.uiState.first { !it.isSaving }
                assertEquals(listOf(1L, 2L), writes.sorted())
                assertEquals(writes.sorted(), published.sorted())
            }
        } finally {
            albums.viewModelScope.cancel()
            books.viewModelScope.cancel()
        }
    }
}
