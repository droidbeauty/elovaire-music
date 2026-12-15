package elovaire.music.droidbeauty.app.data.artwork

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MissingArtworkCacheInstrumentedTest {
    @Test
    fun missingCoverIsInvalidatedEvenWhenAnOlderRequestFinishesLater() {
        val uri = "content://media/external/audio/media/${System.nanoTime()}"
        val key = "$uri|256|rgb565-stream"
        ArtworkBitmapCache.getOrLoad(key) {
            ArtworkBitmapCache.recordMissing(key)
            null
        }
        assertTrue(ArtworkBitmapCache.recentlyMissing(key))
        ArtworkBitmapCache.removeAllMatchingUris(listOf(uri))
        assertFalse(ArtworkBitmapCache.recentlyMissing(key))
        var first = true
        ArtworkBitmapCache.getOrLoad(key) {
            if (first) {
                first = false
                ArtworkBitmapCache.removeAllMatchingUris(listOf(uri))
                ArtworkBitmapCache.recordMissing(key)
            }
            null
        }
        assertFalse(ArtworkBitmapCache.recentlyMissing(key))
    }
}
