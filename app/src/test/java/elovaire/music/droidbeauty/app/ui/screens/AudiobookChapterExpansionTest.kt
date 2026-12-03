package elovaire.music.droidbeauty.app.ui.screens

import android.net.TestUri
import elovaire.music.droidbeauty.app.data.playback.AudiobookChapterReader
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class AudiobookChapterExpansionTest {
    private fun song(id: Long) = Song(
        id, "Part $id", false, "Author", "Book", null, "", "M4B", null,
        "part$id.m4b", 1, 2000, id.toInt(), 1, 0, uri = TestUri("content://book/$id"), artUri = null,
    )

    @Test
    fun keepsUnchapteredPartsAndExpandsChaptersInOrder() = runBlocking {
        val first = AudiobookPart(song(1), 1)
        val second = AudiobookPart(song(2), 2)
        val reader = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song) = if (song.id == 1L) emptyList() else listOf(
                AudiobookChapter("One", 0, 1000), AudiobookChapter("Two", 1000, 2000),
            )
        }
        val result = expandAudiobookParts(listOf(first, second), reader)
        assertSame(first, result[0])
        assertEquals(listOf(1, 2, 3), result.map { it.number })
        assertEquals(listOf("Part 1", "One", "Two"), result.map { it.title })
        assertEquals(listOf(null, 0L, 1000L), result.map { it.startMs })
        assertEquals(listOf(null, 1000L, 2000L), result.map { it.endMs })
    }

    @Test
    fun cancellationPropagates() {
        val reader = object : AudiobookChapterReader {
            override suspend fun chapters(song: Song): List<AudiobookChapter> = throw CancellationException()
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { expandAudiobookParts(listOf(AudiobookPart(song(1), 1)), reader) }
        }
    }
}
