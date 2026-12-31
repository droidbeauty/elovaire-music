package elovaire.music.droidbeauty.app.data.lyrics

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsTimelineInstrumentedTest {
    private fun fixture(file: java.io.File) = Song(
        id = 1, title = "Timeline", isExplicit = false, artist = "Fixture", album = "Album",
        releaseYear = null, genre = "", audioFormat = file.extension.uppercase(), audioQuality = null, fileName = file.name,
        albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
        uri = Uri.fromFile(file), artUri = null,
    )

    @Test
    fun supplementaryTimestampDigitsUseDecimalPrecision() {
        val lines = requireNotNull(parseLrcOrPlain("[𝟙:0𝟚.𝟛]A\n[01:03.𝟜𝟝𝟞]B")).lines
        assertEquals(listOf(62_300L, 63_456L), lines.map { it.startTimeMs })
    }

    @Test
    fun embeddedLyricsSurviveExtendedHeadersStuffingAndEmptyComments() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = LocalLyricsResolver(context)
        suspend fun checkFile(extension: String, data: ByteArray, expected: String) {
            val file = java.io.File.createTempFile("metadata", extension, context.cacheDir)
            try {
                file.writeBytes(data)
                assertEquals(expected, resolver.resolve(fixture(file))?.payload?.lines?.singleOrNull()?.text)
            } finally {
                file.delete()
            }
        }

        // All sizes here fit in a single synchsafe byte.
        fun tag(version: Int, flags: Int, body: ByteArray) = "ID3".toByteArray() +
            byteArrayOf(version.toByte(), 0, flags.toByte(), 0, 0, 0, body.size.toByte()) + body
        fun frame(id: String, body: ByteArray, flags: Byte = 0) = id.toByteArray() +
            byteArrayOf(0, 0, 0, body.size.toByte(), 0, flags) + body
        val plain = frame("USLT", "\u0000eng\u0000Example".toByteArray())
        checkFile(".mp3", tag(3, 64, byteArrayOf(0, 0, 0, 6, 0, 0, 0, 0, 0, 0) + plain), "Example")
        checkFile(".mp3", tag(4, 64, byteArrayOf(0, 0, 0, 6, 1, 0) + plain), "Example")
        val image = frame("APIC", byteArrayOf(-1, 0, -32), 2)
        checkFile(".mp3", tag(4, 128, image + plain), "Example")
        val stuffed = frame("USLT", "\u0000eng\u0000".toByteArray() + byteArrayOf(-1, 0, -32), 2)
        checkFile(".mp3", tag(4, 0, stuffed), "ÿà")

        val comment = "LYRICS=Example".toByteArray()
        val block = java.nio.ByteBuffer.allocate(16 + comment.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(0).putInt(2).putInt(0).putInt(comment.size).put(comment).array()
        checkFile(".flac", "fLaC".toByteArray() + byteArrayOf(-124, 0, 0, block.size.toByte()) + block, "Example")
    }

    @Test
    fun oversizedEmbeddedTimelineFallsBackToPlainLyrics() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File.createTempFile("timeline", ".mp3", context.cacheDir)
        val track = fixture(file)
        fun frame(id: String, data: ByteArray) = id.toByteArray() +
            java.nio.ByteBuffer.allocate(6).putInt(data.size).array() + data
        val plain = frame("USLT", "\u0003eng\u0000Fallback".toByteArray())
        val synced = frame("SYLT", ("\u0003eng\u0002\u0001\u0000" +
            "x\u0000\u0000\u0000\u0000\u0001".repeat(MAX_LYRICS_LINES / 2 + 1)).toByteArray())
        try {
            val resolver = LocalLyricsResolver(context)
            for (count in 1..2) {
                val tag = if (count == 1) plain + synced else plain + synced + synced
                val size = ByteArray(4) { ((tag.size ushr (7 * (3 - it))) and 127).toByte() }
                file.writeBytes("ID3".toByteArray() + byteArrayOf(3, 0, 0) + size + tag)
                val result = requireNotNull(resolver.resolve(track)).payload
                if (count == 1) assertEquals(MAX_LYRICS_LINES / 2 + 1, result.lines.size)
                else assertEquals("Fallback", result.lines.single().text)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun repeatedTimestampsCannotExpandBeyondPlaybackOrCacheBounds() {
        val stamps = "[00:01]".repeat(64)
        assertNull(parseLrcOrPlain((stamps + "x\n").repeat(MAX_LYRICS_LINES / 64 + 1)))
        assertNull(parseLrcOrPlain(stamps + "x".repeat(MAX_LYRICS_CHARACTERS / 64 + 1)))
        assertEquals(64, parseLrcOrPlain(stamps + "Chorus")?.lines?.size)
    }

    @Test
    fun malformedSyncedResponseFallsBackToPlainWithoutCachingFalseMisses() {
        val client = LrclibClient()
        fun parse(json: String) = client.parse(json.toByteArray())
        val result = parse("""{"syncedLyrics":"[00:00]","plainLyrics":"Verse"}""")
        assertEquals("Verse", (result as LyricsResult.Found).payload.lines.single().text)
        assertEquals(LyricsResult.MalformedResponse, parse("""{"syncedLyrics":[]}"""))
        assertEquals(LyricsResult.NotFound, parse("""{"syncedLyrics":null,"plainLyrics":""}"""))
    }

    @Test
    fun missingLocalMediaDoesNotTerminateLyricsLoading() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = LocalLyricsResolver(context)
        for (uri in listOf(
            Uri.fromFile(context.cacheDir.resolve("missing-lyrics-${System.nanoTime()}.mp3")),
            Uri.parse("content://missing-lyrics-provider/song"),
        )) {
            val song = Song(
                id = 902L, title = "Unavailable local song", isExplicit = false, artist = "Artist", album = "Album",
                releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
                fileName = "missing.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
                discNumber = 1, dateAddedSeconds = 1L, uri = uri, artUri = null,
            )
            assertNull(resolver.resolve(song))
        }
    }

    @Test
    fun blankTimedCuesEndThePreviousLineDuringInstrumentalBreaks() {
        val payload = requireNotNull(parseLrcOrPlain("[00:01]First\n[00:02][Chorus]\n[00:05]\n[00:20]Next\n[00:25]"))
        assertEquals(listOf("First", "Next"), payload.lines.map(LyricsLine::text))
        assertEquals(listOf(4_999L, 24_999L), payload.lines.map(LyricsLine::endTimeMs))
        assertNull(payload.currentLineIndexAtFast(10_000L, switchGraceMs = 0L))
        assertNull(payload.currentLineIndexAtFast(30_000L, switchGraceMs = 0L))
        assertEquals(1, payload.currentLineIndexAtFast(21_000L, switchGraceMs = 0L))
        val plain = requireNotNull(parseLrcOrPlain("[00:01]\nPlain lyrics"))
        assertFalse(plain.isSynced)
        assertEquals(listOf("Plain lyrics"), plain.lines.map(LyricsLine::text))
    }

    @Test
    fun changedAlbumMetadataCannotReuseAnotherAlbumsLyricsCache() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val song = Song(
            id = 901L, title = "Shared title", isExplicit = false, artist = "Artist", album = "Studio",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "fixture.mp3", albumId = 1L, durationMs = 180_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1L,
            uri = Uri.parse("content://lyrics-fixture/${System.nanoTime()}"), artUri = null,
        )
        val original = song.toLyricsIdentity()
        val edited = song.copy(album = "Live").toLyricsIdentity()
        val cache = LyricsCache(context)
        try {
            cache.put(original, LyricsCacheEntry(
                LyricsResult.Found(requireNotNull(parseLrcOrPlain("Studio lyrics"))),
                System.currentTimeMillis() + 60_000L, online = true,
            ))
            assertNotEquals(original.cacheKeys, edited.cacheKeys)
            assertNull(cache.get(edited, includeNotFound = true))
        } finally {
            cache.remove(original)
            cache.remove(edited)
        }
    }
}
