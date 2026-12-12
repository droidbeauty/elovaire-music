package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class ChapterProjectionInstrumentedTest {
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
        val song = Song(
            id = 1, title = "Fixture", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = null, genre = "", audioFormat = "M4A", audioQuality = null, fileName = "1.m4a",
            albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.parse("content://fixture/1"), artUri = null,
        )
        repeat(13) { sample ->
            val part = song.copy(dateModifiedSeconds = sample.toLong())
            opens.set(0)
            val start = System.nanoTime()
            val results = List(5) { async { reader.chapters(part) } }.awaitAll()
            val elapsed = System.nanoTime() - start
            val cold = opens.get()
            android.util.Log.i("ChapterProjection", "chapter 5 $sample $elapsed $cold")
            assertEquals(2, cold)
            assertEquals(1, results.distinct().size)
            assertEquals(results.first(), reader.chapters(part))
            assertEquals(cold, opens.get())
        }
        val last = song.copy(dateModifiedSeconds = 12L)
        credentials++
        reader.chapters(last)
        assertEquals(4, opens.get())
        reader.onMemoryPressure(elovaire.music.droidbeauty.app.core.MemoryPressure.Critical)
        reader.chapters(last)
        assertEquals(6, opens.get())
    }
}
