package elovaire.music.droidbeauty.app.data.library

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDeletionMarkersTest {
    @Test
    fun clearingPendingBatchesPreservesUnrelatedAndConfirmedIds() {
        val markers = LibraryDeletionMarkers()
        markers.markSongs(listOf(-2L, 3L, 4L))
        markers.markAlbums(listOf(8L, 9L))
        markers.confirmDeletedSongs(listOf(3L))
        markers.clearSongs(setOf(-2L, 3L, 5L))
        markers.clearAlbums(listOf(8L, 8L))
        assertEquals(setOf(4L), markers.pendingSongIds.value)
        assertEquals(setOf(9L), markers.pendingAlbumIds.value)
        markers.clearSongs(setOf(4L))
        markers.clearAlbums(setOf(9L, 10L))
        assertEquals(setOf(3L), markers.suppressingSongIds())
        assertEquals(emptySet<Long>(), markers.pendingAlbumIds.value)
    }

    @Test
    fun reconciliationKeepsConfirmationsAddedAfterTheScanStarted() {
        val markers = LibraryDeletionMarkers()
        markers.confirmDeletedSongs(listOf(1L, 2L))
        val observed = markers.confirmedSongIds.value
        markers.confirmDeletedSongs(listOf(3L))

        markers.clearConfirmedSongs(observed, observed - setOf(2L))

        assertEquals(setOf(1L, 2L, 3L), markers.confirmedSongIds.value)
        val current = markers.confirmedSongIds.value
        markers.clearConfirmedSongs(current, current - setOf(2L, 3L))
        assertEquals(setOf(2L, 3L), markers.confirmedSongIds.value)
    }
}
