package elovaire.music.droidbeauty.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootRouteArgumentsTest {
    @Test
    fun normalizationPreservesPatternsAndLegacyEditorIdentity() {
        listOf(
            RootRouteRegistry.HOME,
            RootRouteRegistry.ALBUMS,
            RootRouteRegistry.RECENTLY_ADDED,
            RootRouteRegistry.AUDIOBOOKS,
            RootRouteRegistry.AUDIOBOOK,
            RootRouteRegistry.AUDIOBOOK_TAG_EDITOR,
            RootRouteRegistry.PLAYLISTS,
            RootRouteRegistry.SEARCH,
            RootRouteRegistry.PLAYLIST,
            RootRouteRegistry.SMART_PLAYLIST,
            RootRouteRegistry.SMART_PLAYLIST_EDITOR,
            RootRouteRegistry.SMART_PLAYLIST_EDITOR_EXISTING,
            RootRouteRegistry.ALBUM,
            RootRouteRegistry.ALBUM_TAG_EDITOR,
            RootRouteRegistry.LIBRARY_COLLECTION,
            RootRouteRegistry.GENRE,
            RootRouteRegistry.ARTIST,
            RootRouteRegistry.EQUALIZER,
            RootRouteRegistry.CROSSFADE,
            RootRouteRegistry.UPSCALER,
            RootRouteRegistry.AUDIOBOOK_SETTINGS,
            RootRouteRegistry.SETTINGS,
            RootRouteRegistry.MANAGE_PLAYLISTS,
            RootRouteRegistry.LIBRARY_FOLDERS,
            RootRouteRegistry.SERVER_SETTINGS,
            RootRouteRegistry.NOW_PLAYING_BAR_STYLE,
            RootRouteRegistry.HOME_LAYOUT,
            RootRouteRegistry.SMART_PLAYLIST_SETTINGS,
            RootRouteRegistry.CHANGELOG,
            RootRouteRegistry.ABOUT,
            RootRouteRegistry.PRIVACY_POLICY,
        ).forEach { pattern ->
            assertEquals(pattern, pattern.normalizedNavigationRoute())
            if ('{' in pattern) {
                for (value in listOf("-23", "0", "A%2FB", "", "invalid/value")) {
                    val concrete = pattern.substringBefore('{') + value
                    val expected = if (pattern == RootRouteRegistry.SMART_PLAYLIST_EDITOR_EXISTING) concrete else pattern
                    assertEquals(expected, concrete.normalizedNavigationRoute())
                }
            }
        }
        assertNull(null.normalizedNavigationRoute())
        assertEquals(ALBUMS_ROUTE, transitionTopLevelOwnerRoute("$ARTIST_ROUTE/A%2FB", SEARCH_ROUTE))
        assertEquals(SEARCH_ROUTE, topLevelOwnerRoute("$ARTIST_ROUTE/A%2FB", SEARCH_ROUTE))
    }


    @Test
    fun routeLongArg_returnsNullForMissingAndZeroArguments() {
        assertNull(normalizedRouteLongArg(containsArg = false, value = null))
        assertNull(normalizedRouteLongArg(containsArg = true, value = 0L))
    }

    @Test
    fun routeLongArg_preservesNegativeAndGeneratedIds() {
        assertEquals(-27L, normalizedRouteLongArg(containsArg = true, value = -27L))
        assertEquals(51L, normalizedRouteLongArg(containsArg = true, value = 51L))
    }
}
