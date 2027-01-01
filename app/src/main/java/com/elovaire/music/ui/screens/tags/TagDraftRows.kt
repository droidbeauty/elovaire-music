package elovaire.music.droidbeauty.app.ui.screens.tags

import androidx.collection.MutableLongIntMap
import androidx.lifecycle.SavedStateHandle

internal sealed interface TagDraftRow {
    val songId: Long
    val title: String
    val artist: String
    val trackNumber: String
    val discNumber: String
    val fileName: String
}

internal fun MutableList<TagValidationIssue>.validateRow(row: TagDraftRow) {
    val chapter = row is EditableAudiobookPartState
    if (row.trackNumber.toIntOrNull() !in 1..9999 || row.discNumber.toIntOrNull() !in 1..9999) {
        add(TagValidationIssue(TagValidationKind.TrackNumbers, row.fileName))
    }
    if (row.title.isBlank()) {
        add(TagValidationIssue(if (chapter) TagValidationKind.ChapterTitle else TagValidationKind.TrackTitle, row.fileName))
    }
    if (row.artist.isBlank()) {
        add(TagValidationIssue(if (chapter) TagValidationKind.ChapterAuthor else TagValidationKind.TrackArtist, row.fileName))
    }
}

internal class TagDraftRows<T : TagDraftRow>(
    private val originals: List<T>,
    val year: String,
    val genre: String,
) {
    private val firstPositions = MutableLongIntMap(originals.size)
    private val repeats = mutableMapOf<Long, MutableList<Int>>()
    private val occurrences: IntArray?

    init {
        var ordinals: IntArray? = null
        originals.forEachIndexed { index, row ->
            val first = firstPositions.getOrPut(row.songId) { index }
            if (first != index) {
                val indices = repeats.getOrPut(row.songId) { arrayListOf(first) }
                val suffixes = ordinals ?: IntArray(originals.size) { -1 }.also { ordinals = it }
                suffixes[first] = 0
                suffixes[index] = indices.size
                indices.add(index)
            }
        }
        occurrences = ordinals
    }

    private val edits = hashMapOf<String, ArrayList<String>>()
    private val dirty = mutableSetOf<Int>()
    private val invalid = sortedMapOf<Int, List<TagValidationIssue>>()
    val hasChanges: Boolean get() = dirty.isNotEmpty()
    val errors: Collection<List<TagValidationIssue>> get() = invalid.values

    fun initialize(rows: List<T>) {
        rows.forEachIndexed(::record)
    }

    private fun record(index: Int, row: T) {
        val original = originals[index]
        val issues = buildList { validateRow(row) }
        if (issues.isEmpty()) invalid.remove(index) else invalid[index] = issues
        if (row == original) {
            dirty.remove(index)
            if (edits.isNotEmpty()) edits.remove(key(index))
            return
        }
        edits[key(index)] = arrayListOf(row.title, row.artist, row.trackNumber, row.discNumber)
        val numbersChanged = if (row is EditableAudiobookPartState) {
            row.trackNumber.toIntOrNull()?.coerceAtLeast(1) != row.originalTrackNumber ||
                row.discNumber.toIntOrNull()?.coerceAtLeast(1) != row.originalDiscNumber
        } else {
            row.trackNumber.trim() != original.trackNumber || row.discNumber.trim() != original.discNumber
        }
        if (numbersChanged || row.title.trim() != original.title.trim() || row.artist.trim() != original.artist.trim()) {
            dirty.add(index)
        } else {
            dirty.remove(index)
        }
    }

    fun key(index: Int): String {
        val id = originals[index].songId
        val ordinal = occurrences?.get(index) ?: -1
        return if (ordinal < 0) id.toString() else "$id:$ordinal"
    }

    fun edit(rows: List<T>, id: Long, transform: (T) -> T): List<T> {
        val first = firstPositions.getOrDefault(id, -1)
        if (first < 0) return rows
        val next = rows.toMutableList()
        fun applyEdit(index: Int) {
            val row = transform(rows[index])
            next[index] = if (row == originals[index]) originals[index] else row
            record(index, row)
        }
        if (occurrences == null) applyEdit(first)
        else repeats[id]?.forEach(::applyEdit) ?: applyEdit(first)
        return next
    }

    fun save(handle: SavedStateHandle, key: String) {
        if (edits.isEmpty()) handle.remove<Any>(key) else handle[key] = HashMap(edits)
    }
}

internal fun <T> SavedStateHandle.saveEdit(key: String, value: T, original: T) {
    if (value == original) {
        if (contains(key)) remove<T>(key)
    } else if (get<T>(key) != value) {
        this[key] = value
    }
}
