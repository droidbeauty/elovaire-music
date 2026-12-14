package elovaire.music.droidbeauty.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootRouteArgumentsTest {
    @Test
    fun normalizationPreservesPatternsAndLegacyEditorIdentity() {
        RootRouteRegistry.registeredPatterns.forEach { pattern ->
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
