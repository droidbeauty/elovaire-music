package elovaire.music.droidbeauty.app.quality

import android.graphics.Rect as AndroidRect
import androidx.compose.ui.geometry.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import elovaire.music.droidbeauty.app.ui.screens.rootWindowHinges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RootWindowHingesInstrumentedTest {
    private data class Feature(
        override val bounds: AndroidRect,
        override val orientation: FoldingFeature.Orientation,
        override val state: FoldingFeature.State,
        override val isSeparating: Boolean,
        override val occlusionType: FoldingFeature.OcclusionType = FoldingFeature.OcclusionType.NONE,
    ) : FoldingFeature

    @Test
    fun flatSeparatingHorizontalHingeIsStillAvoided() {
        val hinge = Feature(AndroidRect(0, 500, 1000, 520), FoldingFeature.Orientation.HORIZONTAL,
            FoldingFeature.State.FLAT, true)
        assertEquals(Rect(0f, 500f, 1000f, 520f), rootWindowHinges(listOf(hinge)).tabletop)
    }

    @Test
    fun occludingFeatureTakesPriorityOverNonSeparatingFlatFold() {
        val flat = Feature(AndroidRect(300, 0, 300, 1000), FoldingFeature.Orientation.VERTICAL,
            FoldingFeature.State.FLAT, false)
        val occluding = Feature(AndroidRect(500, 0, 520, 1000), FoldingFeature.Orientation.VERTICAL,
            FoldingFeature.State.FLAT, false, FoldingFeature.OcclusionType.FULL)
        val hinges = rootWindowHinges(listOf(flat, occluding))
        assertEquals(Rect(500f, 0f, 520f, 1000f), hinges.book)
        assertTrue(hinges.bookSeparating)
    }

    @Test
    fun flatNonOccludingFeaturesDoNotClaimSeparatingSpace() {
        val horizontal = Feature(AndroidRect(0, 500, 1000, 500), FoldingFeature.Orientation.HORIZONTAL,
            FoldingFeature.State.FLAT, false)
        val vertical = Feature(AndroidRect(500, 0, 500, 1000), FoldingFeature.Orientation.VERTICAL,
            FoldingFeature.State.FLAT, false)
        val hinges = rootWindowHinges(listOf(horizontal, vertical))
        assertNull(hinges.tabletop)
        assertEquals(Rect(500f, 0f, 500f, 1000f), hinges.book)
        assertFalse(hinges.bookSeparating)
    }
}
