package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class NetworkCacheIntegrityInstrumentedTest {
    @Test
    fun unavailableDigestDirectoryLeavesSpanUnusable() {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "digest-failure-${UUID.randomUUID()}")
        assertTrue(root.mkdir())
        try {
            val span = File(root, "span.exo").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val unavailableDirectory = File(root, "digest-location").apply { writeBytes(byteArrayOf(0)) }
            val integrity = NetworkCacheIntegrity(root, unavailableDirectory)
            val expected = NetworkCacheIntegrity.PendingDigest("fixture", 0, 3, ByteArray(32))
            val cached = CacheSpan("fixture", 0, 3, 0, span)
            integrity.withPending(expected) {
                integrity.onSpanAdded(cached)
                integrity.onSpanAdded(cached)
            }
            assertThrows(Cache.CacheException::class.java) { integrity.readVerified(span) }
        } finally {
            assertTrue(root.deleteRecursively())
        }
    }
}
