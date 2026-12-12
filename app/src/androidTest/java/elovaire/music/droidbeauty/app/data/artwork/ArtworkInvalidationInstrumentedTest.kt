package elovaire.music.droidbeauty.app.data.artwork

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtworkInvalidationInstrumentedTest {
    @Test
    fun artworkChangesReachOnlyMatchingSubscriptionsIncludingFallbacks() {
        val cover = Uri.parse("content://artwork/track")
        val fallback = Uri.parse("content://artwork/track-2")
        val unrelated = Uri.parse("content://artwork/track-20")
        val observer = ArtworkGradientCache.Observation(listOf(cover, fallback))
        observer.start()
        try {
            val original = observer.changes.value
            invalidateArtworkCaches(listOf(unrelated))
            assertEquals(original, observer.changes.value)
            invalidateArtworkCaches(listOf(fallback))
            val afterFallback = observer.changes.value
            assertTrue(afterFallback > original)
            invalidateArtworkCaches(listOf(cover))
            assertTrue(observer.changes.value > afterFallback)
        } finally {
            observer.stop()
        }
        val stopped = observer.changes.value
        invalidateArtworkCaches(listOf(cover))
        assertEquals(stopped, observer.changes.value)
    }
}
