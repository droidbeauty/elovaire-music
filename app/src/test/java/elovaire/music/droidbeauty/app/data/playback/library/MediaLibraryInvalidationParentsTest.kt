package elovaire.music.droidbeauty.app.data.playback.library

import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLibraryInvalidationParentsTest {
    @Test
    fun changedPlaylistsFollowPreviousOrderAndSkipAdditionsAndRemovals() {
        val previous = MediaLibraryCommittedState(
            "one", true, emptyList(), listOf(Playlist(3L, "A"), Playlist(2L, "B"), Playlist(1L, "C")),
        )
        val current = previous.copy(
            playlists = listOf(Playlist(1L, "C", listOf(1L)), Playlist(4L, "D"), Playlist(3L, "Renamed")),
        )
        assertEquals(
            listOf(ElovaireMediaId.Playlists.value, ElovaireMediaIds.playlist(3L), ElovaireMediaIds.playlist(1L)),
            MediaLibraryInvalidationParents.changedParents(previous, current),
        )
    }

    @Test
    fun languageChangeInvalidatesLocalizedBrowsableCategories() {
        val previous = MediaLibraryCommittedState("one", true, emptyList(), listOf(Playlist(7L, "Mix", listOf(1L))))
        val changed = MediaLibraryInvalidationParents.changedParents(previous, previous.copy(language = AppLanguage.Polish))
        assertEquals(
            setOf(
                ElovaireMediaId.Root.value, ElovaireMediaId.Songs.value, ElovaireMediaId.Albums.value,
                ElovaireMediaId.Artists.value, ElovaireMediaId.Genres.value, ElovaireMediaId.Playlists.value,
                ElovaireMediaId.Favorites.value, ElovaireMediaId.RecentlyAdded.value, ElovaireMediaId.Audiobooks.value,
                ElovaireMediaIds.playlist(7L),
            ),
            changed.toSet(),
        )
    }
    @Test
    fun oneCommittedUpdateCoalescesToAffectedParents() {
        val previous = MediaLibraryCommittedState(
            libraryRevision = "one",
            permissionGranted = true,
            favoriteSongIds = listOf(1L),
            playlists = listOf(Playlist(7L, "Mix", listOf(1L))),
        )
        val current = previous.copy(
            libraryRevision = "two",
            favoriteSongIds = listOf(1L, 2L),
            playlists = listOf(Playlist(7L, "Mix", listOf(1L, 2L))),
        )

        assertEquals(
            listOf(
                ElovaireMediaId.Root.value,
                ElovaireMediaId.Songs.value,
                ElovaireMediaId.Albums.value,
                ElovaireMediaId.Artists.value,
                ElovaireMediaId.Genres.value,
                ElovaireMediaId.RecentlyAdded.value,
                ElovaireMediaId.Audiobooks.value,
                ElovaireMediaId.Favorites.value,
                ElovaireMediaIds.playlist(7L),
                ElovaireMediaId.Playlists.value,
            ).sorted(),
            MediaLibraryInvalidationParents.changedParents(previous, current).sorted(),
        )
    }

    @Test
    fun permissionChangeOnlyInvalidatesRoot() {
        val previous = MediaLibraryCommittedState("one", true, emptyList(), emptyList())
        val current = previous.copy(permissionGranted = false)

        assertEquals(
            listOf(ElovaireMediaId.Root.value),
            MediaLibraryInvalidationParents.changedParents(previous, current),
        )
    }
}
