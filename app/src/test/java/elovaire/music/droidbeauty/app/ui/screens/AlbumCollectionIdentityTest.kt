package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.domain.model.Album
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlbumCollectionIdentityTest {
    @Test
    fun albumAndMonthKeysStayDistinctAndStableAcrossMetadataChanges() {
        val album = Album(7L, "First title", "Artist", null, 0, 0L, emptyList())
        val first = AlbumCollectionDisplayItem.AlbumItem(album, 0)
        val updated = AlbumCollectionDisplayItem.AlbumItem(album.copy(title = "New title"), 4)
        val month = AlbumCollectionDisplayItem.MonthHeader(YearMonth.of(2026, 12))
        assertEquals(first.collectionKey(), updated.collectionKey())
        assertNotEquals(first.collectionKey(), month.collectionKey())
        assertEquals("album_grid_card", first.collectionContentType("album_grid_card"))
        assertEquals("album_compact_row", first.collectionContentType("album_compact_row"))
        assertEquals("album_month_header", month.collectionContentType("album_grid_card"))
        assertEquals("album_month_header", month.collectionContentType("album_compact_row"))
    }
}
