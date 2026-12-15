package elovaire.music.droidbeauty.app.ui.screens.tags

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TagDraftRowsInstrumentedTest {
    @Test
    fun repeatedAndUniqueRowsRetainTheirKeysAcrossEditAndRevert() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val ids = listOf(9L, 3L, 9L, 7L, 9L, 3L)
            val rows = ids.mapIndexed { i, id ->
                EditableTrackTagState(
                    id, Uri.parse("content://fixture/$id"), "Title $i", "Artist", "Album",
                    "Title $i", "Artist", "1", "1", 1_000L, "$i.mp3",
                )
            }
            val edits = TagDraftRows(rows, "", "")
            edits.initialize(rows)
            val handle = SavedStateHandle()
            val keys = listOf("9:0", "3:0", "9:1", "7", "9:2", "3:1")
            assertEquals(keys, rows.indices.map(edits::key))
            val updated = edits.edit(rows, 9L) { it.copy(artist = "New") }
            edits.save(handle, "draft")
            val saved = checkNotNull(handle.get<HashMap<String, ArrayList<String>>>("draft"))
            assertEquals(setOf("9:0", "9:1", "9:2"), saved.keys)
            assertEquals(listOf("Title 2", "New", "1", "1"), saved["9:1"])
            assertTrue(edits.hasChanges)
            val original = edits.edit(updated, 9L) { it.copy(artist = it.originalArtist) }
            edits.save(handle, "draft")
            assertFalse(handle.contains("draft"))
            assertFalse(edits.hasChanges)
            assertEquals(rows, original)
            assertEquals(3, saved.size)
        }
    }

    @Test
    fun restoredDuplicateChaptersKeepIndependentEditsAndIssueOrder() {
        val chapters = List(2048) { i ->
            EditableAudiobookPartState(
                41, Uri.EMPTY, "Chapter $i", "Reader", i + 1, 1, "Chapter $i",
                "Reader", (i + 1).toString(), "1", 1_000L, "$i.mp3",
            )
        }
        val restored = chapters.toMutableList()
        restored[13] = chapters[13].copy(title = "")
        restored[2047] = chapters.last().copy(artist = "")
        val edits = TagDraftRows(chapters, "", "")
        edits.initialize(restored)
        assertEquals("41:2047", edits.key(2047))
        assertEquals(2, edits.errors.size)
        assertEquals(TagValidationKind.ChapterTitle, edits.errors.first().single().kind)
        assertEquals(TagValidationKind.ChapterAuthor, edits.errors.last().single().kind)
        val reverted = edits.edit(restored, 41) { it.copy(title = it.originalTitle, artist = it.originalArtist) }
        assertEquals(chapters, reverted)
        assertFalse(edits.hasChanges)
        assertTrue(edits.errors.isEmpty())
    }
}
