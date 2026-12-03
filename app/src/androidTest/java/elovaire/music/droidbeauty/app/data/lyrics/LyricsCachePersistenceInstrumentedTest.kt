package elovaire.music.droidbeauty.app.data.lyrics

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsCachePersistenceInstrumentedTest {
    private inline fun withCache(block: (android.content.Context, File) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "lyrics-compat-${UUID.randomUUID()}")
        check(dir.mkdirs())
        val context = object : ContextWrapper(target) { override fun getFilesDir(): File = dir }
        try { block(context, File(dir, "lyrics_cache_v6.json")) } finally { dir.deleteRecursively() }
    }

    private fun identity(key: String) = LyricsIdentity(key, "artist", "album", 180_000, null, null, key, "artist", "album", key, listOf(key))
    private fun entry(payload: LyricsPayload) = LyricsCacheEntry(LyricsResult.Found(payload), System.currentTimeMillis() + 60_000, online = true)

    @Test fun persistedEntriesReloadWithEscapingAndDistinctResults() = withCache { context, file ->
        val cache = LyricsCache(context)
        val payload = LyricsPayload(listOf(LyricsLine("line \"é 🎵\"\nsecond", 500, 999, 0)), true, sourceTextForEmbedding = "line \"é 🎵\"\nsecond")
        cache.put(identity("found"), entry(payload))
        cache.put(identity("missing"), LyricsCacheEntry(LyricsResult.NotFound, System.currentTimeMillis() + 60_000, online = true))
        cache.put(identity("timeout"), LyricsCacheEntry(LyricsResult.Timeout, System.currentTimeMillis() + 60_000))
        cache.put(identity("unavailable"), LyricsCacheEntry(LyricsResult.Unavailable, System.currentTimeMillis() + 60_000))
        val root = JSONObject(file.readText())
        assertEquals(3, root.getJSONArray("entries").length())
        val reopened = LyricsCache(context)
        runBlocking {
            assertEquals(LyricsResult.Found(payload), reopened.get(identity("found"), includeNotFound = true))
            assertEquals(LyricsResult.NotFound, reopened.get(identity("missing"), includeNotFound = true))
            assertNull(reopened.get(identity("missing"), includeNotFound = false))
            assertEquals(LyricsResult.Timeout, reopened.get(identity("timeout"), includeNotFound = true))
            assertNull(reopened.get(identity("unavailable"), includeNotFound = true))
            assertNull(reopened.get(identity("found"), includeNotFound = true, includeOnline = false))
        }
    }

    @Test fun sizeBudgetKeepsNewestEntriesInOriginalOrder() = withCache { context, file ->
        val cache = LyricsCache(context)
        val text = "x".repeat(10_000)
        val payload = LyricsPayload(List(80) { LyricsLine(text, it * 1000L, it * 1000L + 999, it) }, true)
        listOf("old", "middle", "new").forEach { cache.put(identity(it), entry(payload)) }
        val oversized = LyricsPayload(List(230) { LyricsLine(text, it * 1000L, it * 1000L + 999, it) }, true)
        cache.put(identity("oversized"), entry(oversized))
        assertTrue(file.length() in 1..(2L * 1024 * 1024))
        val rows = JSONObject(file.readText()).getJSONArray("entries")
        assertEquals(2, rows.length())
        assertEquals("middle", rows.getJSONObject(0).getString("key"))
        assertEquals("new", rows.getJSONObject(1).getString("key"))
        val reopened = LyricsCache(context)
        runBlocking {
            assertNull(reopened.get(identity("old"), includeNotFound = true))
            assertEquals(LyricsResult.Found(payload), reopened.get(identity("middle"), includeNotFound = true))
            assertEquals(LyricsResult.Found(payload), reopened.get(identity("new"), includeNotFound = true))
            assertNull(reopened.get(identity("oversized"), includeNotFound = true))
        }
    }

    @Test fun removingLastEntryPersistsAnEmptyCache() = withCache { context, file ->
        val cache = LyricsCache(context)
        cache.put(identity("last"), LyricsCacheEntry(LyricsResult.NotFound, System.currentTimeMillis() + 60_000))
        cache.remove(identity("last"))
        assertEquals(0, JSONObject(file.readText()).getJSONArray("entries").length())
        runBlocking { assertNull(LyricsCache(context).get(identity("last"), includeNotFound = true)) }
    }
}
