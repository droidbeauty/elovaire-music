package elovaire.music.droidbeauty.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoundedStateCacheTest {
    @Test
    fun cacheBoundsDynamicScreenKeysAndRetainsRecentlyReadValues() {
        val cache = BoundedStateCache<Int>(maxEntries = 2)
        cache["first"] = 1
        cache["second"] = 2
        assertEquals(1, cache["first"])

        cache["third"] = 3

        assertEquals(2, cache.size())
        assertNull(cache["second"])
        assertEquals(1, cache["first"])
        assertEquals(3, cache["third"])
    }

    @Test
    fun scrollKeysPreserveComponentBoundariesAndMissingValues() {
        assertNotEquals(scrollPositionKey("playlist_picker", "A|B", "C"), scrollPositionKey("playlist_picker", "A", "B|C"))
        assertNotEquals(scrollPositionKey("network_source_editor", null, true), scrollPositionKey("network_source_editor", "", true))
        assertEquals("home_screen", scrollPositionKey("home_screen"))
    }

    @Test
    fun tabResetIgnoresRouteNamesInsideUserContent() {
        val album = scrollPositionKey("album_collection_grid", "A|playlist_detail")
        val playlist = scrollPositionKey("playlist_detail", 42L)
        lazyGridPositionCache[album] = 3 to 7
        lazyListPositionCache[playlist] = 1 to 5
        try {
            clearTopLevelScrollPositionMemory(PLAYLISTS_ROUTE)
            assertNull(lazyListPositionCache[playlist])
            assertEquals(3 to 7, lazyGridPositionCache[album])
            clearTopLevelScrollPositionMemory(ALBUMS_ROUTE)
            assertNull(lazyGridPositionCache[album])
        } finally {
            lazyGridPositionCache.removeIf { it == album }
            lazyListPositionCache.removeIf { it == playlist }
        }
    }
}
