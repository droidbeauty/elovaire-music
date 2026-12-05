package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookDetailLayoutTest {
    private val density = Density(1f)
    private val bounds = Rect(0f, 0f, 1000f, 800f)

    @Test
    fun separatingFoldAssignsSummaryPaneInLayoutDirection() {
        val hinges = RootWindowHinges(book = Rect(400f, 0f, 420f, 800f), bookSeparating = true)
        val ltr = audiobookDetailLayout(bounds, hinges, false, density, 1000.dp, 800.dp)
        val rtl = audiobookDetailLayout(bounds, hinges, true, density, 1000.dp, 800.dp)
        assertTrue(ltr.wide)
        assertEquals(399.dp, ltr.summaryWidth)
        assertEquals(579.dp, rtl.summaryWidth)
        assertEquals(22.dp, ltr.paneGap)
    }

    @Test
    fun narrowFoldDoesNotUseTwoPanesEvenInAWideWindow() {
        val hinges = RootWindowHinges(book = Rect(200f, 0f, 220f, 800f), bookSeparating = true)
        assertFalse(audiobookDetailLayout(bounds, hinges, false, density, 1000.dp, 800.dp).wide)
    }

    @Test
    fun nonSeparatingOrAbsentFoldUsesWindowThresholds() {
        val nonSeparating = RootWindowHinges(book = Rect(400f, 0f, 420f, 800f), bookSeparating = false)
        assertFalse(audiobookDetailLayout(bounds, nonSeparating, false, density, 839.dp, 800.dp).wide)
        val wide = audiobookDetailLayout(bounds, null, false, density, 840.dp, 480.dp)
        assertTrue(wide.wide)
        assertEquals(352.8f, wide.summaryWidth.value, 0.001f)
        assertEquals(20.dp, wide.paneGap)
    }
}
