package elovaire.music.droidbeauty.app.data.lyrics

import android.content.ContextWrapper
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import elovaire.music.droidbeauty.app.domain.model.Song

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsCachePersistenceInstrumentedTest {
    @Test
    fun corruptCacheEntriesCannotMasqueradeAsLocalOrPartialLyrics() = withCache { context, file ->
        val key = identity("track")
        val payload = LyricsPayload(listOf(LyricsLine("Text", 500L)), true)
        LyricsCache(context).put(key, entry(payload))
        val saved = file.readText()
        fun checkRejected(edit: (JSONObject) -> Unit) {
            val root = JSONObject(saved)
            edit(root.getJSONArray("entries").getJSONObject(0))
            file.writeText(root.toString())
            assertNull(runBlocking { LyricsCache(context).get(key, true) })
        }
        checkRejected { it.remove("online") }
        checkRejected { it.getJSONObject("payload").put("timingScale", -1) }
        checkRejected { it.getJSONObject("payload").getJSONArray("lines").put(42) }
        checkRejected { it.getJSONObject("payload").remove("lines") }
        checkRejected { it.getJSONObject("payload").getJSONArray("lines").getJSONObject(0).put("text", 42) }
    }

    @Test
    fun expiredRowsDoNotUseDurableCacheSpace() = withCache { context, file ->
        val cache = LyricsCache(context)
        cache.put(identity("old"), LyricsCacheEntry(LyricsResult.NotFound, 1L, online = true))
        cache.put(identity("fresh"), entry(LyricsPayload(listOf(LyricsLine("Verse", null)), false)))
        assertEquals(1, JSONObject(file.readText()).getJSONArray("entries").length())
    }

    @Test
    fun invalidResponsesCanBeRetriedAndPreferUsablePlainLyrics() {
        val client = LrclibClient()
        assertEquals(LyricsResult.MalformedResponse, client.parse("{}".toByteArray()))
        val corrupt = """{"plainLyrics":"x"}""".toByteArray()
        corrupt[corrupt.lastIndex - 2] = 0xff.toByte()
        assertEquals(LyricsResult.MalformedResponse, client.parse(corrupt))
        val raw = """{"syncedLyrics":"[00:99]broken","plainLyrics":"Plain"}"""
        val result = client.parse(raw.toByteArray()) as LyricsResult.Found
        assertEquals("Plain", result.payload.lines.single().text)
    }

    @Test
    fun repeatedPutRetriesAfterStorageRecovers() = withCache { context, file ->
        val cache = LyricsCache(context)
        val key = identity("retry")
        val value = LyricsCacheEntry(LyricsResult.NotFound, System.currentTimeMillis() + 60_000, online = true)
        assertNull(runBlocking { cache.get(key, includeNotFound = true) })
        val pending = File(file.path + ".new")
        check(pending.mkdir())
        cache.put(key, value)
        assertFalse(file.exists())
        if (pending.exists()) check(pending.delete())
        cache.put(key, value)
        assertEquals(LyricsResult.NotFound, runBlocking { LyricsCache(context).get(key, includeNotFound = true) })
    }

    @Test
    fun embeddedLyricsReadOnePipePerRevisionAtTheSameUri() = withCache { context, cacheFile ->
        var opens = 0
        var bytes = byteArrayOf()
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "audio/*"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?) = null
            override fun insert(uri: Uri, values: ContentValues?) = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                opens++
                val (read, write) = ParcelFileDescriptor.createPipe()
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) }
                return read
            }
        }
        val isolated = object : ContextWrapper(context) {
            private val resolver = ContentResolver.wrap(provider)
            override fun getApplicationContext() = this
            override fun getContentResolver() = resolver
            override fun getCacheDir() = filesDir
        }
        val track = Song(
            id = 1, title = "Pipe", isExplicit = false, artist = "Fixture", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = "pipe.mp3",
            albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.parse("content://fixture/pipe"), artUri = null,
        )
        val resolver = LocalLyricsResolver(isolated)
        val frame = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "First".toByteArray()
        val tag = "USLT".toByteArray() + byteArrayOf(0, 0, 0, frame.size.toByte(), 0, 0) + frame
        bytes = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, tag.size.toByte()) + tag
        fun lyrics() = runBlocking { resolver.resolve(track)?.payload?.lines?.single()?.text }
        assertEquals("First", lyrics())
        val comment = "LYRICS=Second".toByteArray()
        val block = byteArrayOf(0, 0, 0, 0, 1, 0, 0, 0, comment.size.toByte(), 0, 0, 0) + comment
        bytes = "fLaC".toByteArray() + byteArrayOf(0x84.toByte(), 0, 0, block.size.toByte()) + block
        assertEquals("Second", lyrics())
        assertTrue(cacheFile.parentFile!!.listFiles()!!.isEmpty())
        assertEquals(2, opens)

        val badFrame = "APIC".toByteArray() + byteArrayOf(127, -1, -1, -1, 0, 0)
        val damaged = tag + badFrame
        bytes = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, damaged.size.toByte()) + damaged
        assertEquals("First", lyrics())

        val title = "TITLE=[00:00]Not lyrics".toByteArray()
        val mixed = block.copyOf().apply { this[4] = 2 } + byteArrayOf(title.size.toByte(), 0, 0, 0) + title
        val padding = byteArrayOf(1, 0, 0, 2, 0, 0)
        bytes = "fLaC".toByteArray() + padding + byteArrayOf(0x84.toByte(), 0, 0, mixed.size.toByte()) + mixed
        assertEquals("Second", lyrics())
        assertEquals(4, opens)
    }

    private inline fun withCache(block: (android.content.Context, File) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "lyrics-compat-${UUID.randomUUID()}")
        check(dir.mkdirs())
        val context = object : ContextWrapper(target) { override fun getFilesDir(): File = dir }
        try { block(context, File(dir, "lyrics_cache_v6.json")) } finally { dir.deleteRecursively() }
    }

    private fun identity(key: String) = LyricsIdentity(key, "artist", "album", 180_000, null, null, key, "artist", "album", key, listOf(key))
    private fun entry(payload: LyricsPayload) = LyricsCacheEntry(LyricsResult.Found(payload), System.currentTimeMillis() + 60_000, online = true)

    @Test
    fun disabledOnlineMissReadsGenericLocalFile() = withCache { context, cacheFile ->
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext() = this
            override fun getCacheDir() = filesDir
        }
        val file = File(cacheFile.parentFile, "silent.wav")
        InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.wav").use {
            input -> file.outputStream().use(input::copyTo)
        }
        java.io.RandomAccessFile(file, "rw").use { it.setLength(10L * 1024 * 1024) }
        val song = elovaire.music.droidbeauty.app.domain.model.Song(
            id = 1, title = "Fixture", isExplicit = false, artist = "Fixture", album = "Album",
            releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null, fileName = file.name,
            albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = android.net.Uri.fromFile(file), artUri = null,
        )
        val service = LyricsService(isolated, onlineLyricsEnabled = { false })
        val debug = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        fun bytes() = if (!debug) 0L else File("/proc/self/io").readLines().first { it.startsWith("rchar:") }.substringAfter(": ").toLong()
        runBlocking {
            repeat(13) { sample ->
                val before = bytes()
                val start = System.nanoTime()
                val result = service.lyricsForSong(song)
                val elapsed = System.nanoTime() - start
                android.util.Log.i("LyricsProjection", "miss 10 $sample $elapsed ${if (debug) bytes() - before else -1}")
                if (debug) assertTrue(bytes() - before < 3 * file.length())
                assertEquals(LyricsResult.NotFound, result)
            }
        }
    }

    @Test
    fun localEditsAndOptOutOverrideAnOnlineResponse() = withCache { context, cacheFile ->
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext() = this
        }
        val file = File(cacheFile.parentFile, "local.wav")
        InstrumentationRegistry.getInstrumentation().context.assets.open("media-metadata/write-fixture.wav").use {
            input -> file.outputStream().use(input::copyTo)
        }
        val song = elovaire.music.droidbeauty.app.domain.model.Song(
            1, "Local", false, "Fixture", "Album", null, "", "WAV", null, file.name, 1, 1000, 1, 1, 1,
            uri = android.net.Uri.fromFile(file), artUri = null,
        )
        var enabled = false
        var calls = 0
        val transport = BoundedHttpTransport(openConnection = { url ->
            calls++
            object : java.net.HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = 200
                override fun getInputStream(): java.io.InputStream {
                    if (calls == 1) enabled = false
                    return """{"plainLyrics":"Online"}""".byteInputStream()
                }
                override fun getHeaderField(name: String?) = null
            }
        })
        val repository = LyricsRepository(isolated, lrclibClient = LrclibClient(transport = transport))
        runBlocking {
            suspend fun lookup() = repository.fetchLyrics(song, false) { enabled }
            assertEquals(LyricsResult.NotFound, lookup())
            assertEquals(0, calls)
            enabled = true
            assertEquals(LyricsResult.NotFound, lookup())
            enabled = true
            assertEquals("Online", (lookup() as LyricsResult.Found).payload.lines.first().text)
            assertEquals(2, calls)
            enabled = false
            assertEquals(LyricsResult.NotFound, lookup())
            val sidecar = File(file.parentFile, "local.lrc")
            for (text in listOf("First edit", "Second edit")) {
                sidecar.writeText("[00:00.01]$text")
                assertEquals(text, (lookup() as LyricsResult.Found).payload.lines.first().text)
            }
            assertEquals(2, calls)
        }
    }

    @Test
    fun equivalentUpdatesPreserveEntries() = withCache { context, file ->
        val cache = LyricsCache(context)
        val payload = LyricsPayload(listOf(LyricsLine("line", 500, 999, 0)), true, sourceTextForEmbedding = "line")
        val value = entry(payload)
        repeat(50) { cache.put(identity("entry-$it"), value) }
        repeat(13) { sample ->
            val start = System.nanoTime()
            cache.put(identity("entry-49"), value)
            android.util.Log.i("LyricsProjection", "repeat 50 $sample ${System.nanoTime() - start}")
        }
        assertTrue(file.exists())
        val lyrics = entry(payload.copy(lines = List(100) { LyricsLine("Line $it", it * 1000L, it * 1000L + 999, it) }))
        repeat(30) { cache.put(identity("long-$it"), lyrics) }
        repeat(13) { sample ->
            val start = System.nanoTime()
            val cpu = android.os.Debug.threadCpuTimeNanos()
            cache.put(identity("updated"), lyrics.copy(expiresAtMillis = lyrics.expiresAtMillis + sample))
            android.util.Log.i("LyricsProjection",
                "update 30 $sample ${System.nanoTime() - start} ${android.os.Debug.threadCpuTimeNanos() - cpu}")
        }
        runBlocking {
            val reloaded = LyricsCache(context)
            assertEquals(value.result, reloaded.get(identity("entry-49"), true))
            assertEquals(lyrics.result, reloaded.get(identity("updated"), true))
            cache.remove(identity("updated"))
            assertNull(LyricsCache(context).get(identity("updated"), true))
        }
    }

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
