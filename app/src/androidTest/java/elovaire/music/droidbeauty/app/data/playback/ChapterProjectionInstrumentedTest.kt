package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.EOFException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class ChapterProjectionInstrumentedTest {
    private fun fixtureSong() = Song(
        id = 1, title = "Fixture", isExplicit = false, artist = "Author", album = "Book",
        releaseYear = null, genre = "", audioFormat = "M4A", audioQuality = null, fileName = "1.m4a",
        albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
        uri = Uri.parse("content://fixture/1"), artUri = null,
    )

    @Test
    fun deniedChapterAccessAvoidsOpeningMedia() = runBlocking {
        val opens = AtomicInteger()
        val reader = Media3AudiobookChapterReader(DataSource.Factory {
            opens.incrementAndGet()
            ByteArrayDataSource(byteArrayOf(1))
        }, access = { ChapterAccess(0, 0, 0, false) })
        assertEquals(emptyList<AudiobookChapter>(), reader.chapters(fixtureSong()))
        assertEquals(0, opens.get())
    }

    @Test
    fun repeatedTrackAnnouncementsReplaceTheFormat() {
        val output = ChapterExtractorOutput()
        val track = output.track(1, C.TRACK_TYPE_AUDIO)
        track.format(androidx.media3.common.Format.Builder().setSampleMimeType("audio/mp4").build())
        assertEquals(true, output.audioFormatCaptured)
        output.track(1, C.TRACK_TYPE_AUDIO).format(
            androidx.media3.common.Format.Builder().setSampleMimeType("video/mp4").build(),
        )
        assertEquals(false, output.audioFormatCaptured)
    }

    @Test
    fun chapterProbeDistinguishesPartialReadsFromEndOfInput() {
        val output = ChapterTrackOutput()
        var reads = 0
        val source = DataReader { _, _, _ -> if (reads++ == 0) 1 else C.RESULT_END_OF_INPUT }
        assertEquals(1, output.sampleData(source, 100, true))
        assertEquals(C.RESULT_END_OF_INPUT, output.sampleData(source, 100, true))
        assertThrows(EOFException::class.java) { output.sampleData(source, 100, false) }
    }

    @Test
    fun wholeFilesAfterExpandedChaptersHaveUniqueSequentialNumbers() = runBlocking {
        val first = AudiobookPart(fixtureSong(), 1)
        val second = AudiobookPart(fixtureSong().copy(id = 2L), 2, titleOverride = "Finale")
        val reader = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song) = if (song.id == 1L) listOf(
                AudiobookChapter("One", 0, 500), AudiobookChapter("Two", 500, 1000),
            ) else emptyList()
        }
        val rows = reader.expandedParts(listOf(first, second))
        assertEquals(listOf(1, 2, 3), rows.map { it.number })
        assertEquals(second.copy(number = 3), rows.last())
    }

    @Test
    fun concurrentLookupsReuseExtractor() = runBlocking {
        val audio = InstrumentationRegistry.getInstrumentation().context.assets
            .open("media-metadata/write-fixture.m4a").use { it.readBytes() }
        val opens = AtomicInteger()
        var credentials = 1L
        val reader = Media3AudiobookChapterReader(DataSource.Factory {
            opens.incrementAndGet()
            ByteArrayDataSource(audio)
        }, access = { ChapterAccess(0, credentials, 0, true) })
        val song = fixtureSong()
        repeat(2) { sample ->
            val part = song.copy(dateModifiedSeconds = sample.toLong())
            opens.set(0)
            val results = List(5) { async { reader.chapters(part) } }.awaitAll()
            val cold = opens.get()
            assertEquals(2, cold)
            assertEquals(1, results.distinct().size)
            assertEquals(results.first(), reader.chapters(part))
            assertEquals(cold, opens.get())
        }
        val last = song.copy(dateModifiedSeconds = 1L)
        credentials++
        reader.chapters(last)
        assertEquals(4, opens.get())
        reader.onMemoryPressure(elovaire.music.droidbeauty.app.core.MemoryPressure.Critical)
        reader.chapters(last)
        assertEquals(6, opens.get())
    }
}
