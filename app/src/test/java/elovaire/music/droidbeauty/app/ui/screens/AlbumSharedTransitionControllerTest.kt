package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlbumSharedTransitionControllerTest {
    @Test
    fun artworkIdentitySurvivesMissingOrClippedTileBounds() {
        assertEquals(ExpandOrigin(artworkToken = 7L), null.toExpandOrigin(0f, 0f, 7L))
        val bounds = Rect(-100f, 40f, 0f, 60f)
        assertEquals(ExpandOrigin(0.1f, 0.5f, 8L), bounds.toExpandOrigin(100f, 100f, 8L))
    }

    @Test
    fun sourceTokens_areUniqueAcrossVisibleRepresentations() {
        assertNotEquals(AlbumSharedTransitionToken.next(), AlbumSharedTransitionToken.next())
    }
}
