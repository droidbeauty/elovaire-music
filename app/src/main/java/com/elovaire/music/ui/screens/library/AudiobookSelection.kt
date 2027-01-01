package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Song

internal fun toggleAudiobookSelection(
    selectedKeys: Set<String>,
    stableKey: String,
): Set<String> {
    return if (stableKey in selectedKeys) {
        selectedKeys - stableKey
    } else {
        selectedKeys + stableKey
    }
}

internal fun pruneAudiobookSelection(
    selectedKeys: Set<String>,
    books: List<Audiobook>,
): Set<String> {
    if (selectedKeys.isEmpty()) return emptySet()
    val found = HashSet<String>()
    for (book in books) {
        if (book.stableKey !in selectedKeys) continue
        found.add(book.stableKey)
        if (found.size == selectedKeys.size) return selectedKeys
    }
    return selectedKeys.filterTo(linkedSetOf()) { it in found }
}

internal fun selectedAudiobookSongs(
    books: List<Audiobook>,
    selectedKeys: Set<String>,
): List<Song> = summarizeAudiobookSelection(books, selectedKeys).songs

internal data class AudiobookSelectionSummary(val books: List<Audiobook>, val songs: List<Song>)

internal fun summarizeAudiobookSelection(
    books: List<Audiobook>,
    selectedKeys: Set<String>,
): AudiobookSelectionSummary {
    if (selectedKeys.isEmpty()) return AudiobookSelectionSummary(emptyList(), emptyList())
    val selected = ArrayList<Audiobook>()
    val songs = ArrayList<Song>()
    val seen = HashSet<Long>()
    for (book in books) {
        if (book.stableKey !in selectedKeys) continue
        selected.add(book)
        for (part in book.parts) {
            if (seen.add(part.song.id)) songs.add(part.song)
        }
    }
    return AudiobookSelectionSummary(selected, songs)
}
