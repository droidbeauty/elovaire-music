package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.sumDurationMs
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

internal object AudiobookCatalog {
    fun build(songs: List<Song>): List<Audiobook> {
        val groups = songs
            .asSequence()
            .filter { it.mediaKind == AudioMediaKind.Audiobook }
            .groupBy(::groupKey)
        if (groups.isEmpty()) return emptyList()
        val digest = MessageDigest.getInstance("SHA-256")
        return sortAudiobooks(groups.values.map { buildBook(it, digest) })
    }

    internal fun sortAudiobooks(books: List<Audiobook>): List<Audiobook> {
        if (books.size < 2) return books
        if (books.size < 16) return books.sortedWith(AUDIOBOOK_COMPARATOR)
        return books.map { book ->
            SortableBook(book, book.title.lowercase(Locale.ROOT), book.author.lowercase(Locale.ROOT))
        }.sortedWith(compareBy(SortableBook::title, SortableBook::author, { it.book.stableKey }))
            .map(SortableBook::book)
    }

    private data class SortableBook(val book: Audiobook, val title: String, val author: String)

    /** Resolves only the book that contains [song], without materializing the catalog. */
    fun findContaining(songs: List<Song>, song: Song): Audiobook? {
        val identity = MediaIdentityResolver.resolve(song)
        val songIdentity = MediaIdentityResolver.stableKey(song, identity)
        val mediaId = (identity as? MediaSourceIdentity.MediaStoreItem)?.mediaId
        val matchingKeys = hashSetOf<String>()
        var albumFilter = song.albumId
        for (part in songs) {
            if (part.mediaKind != AudioMediaKind.Audiobook) continue
            if (mediaId != null && part.uri.pathSegments.lastOrNull()?.toLongOrNull() != mediaId) continue
            if (MediaIdentityResolver.stableKey(part) != songIdentity) continue
            matchingKeys.add(groupKey(part))
            // A raw separator in the source makes the legacy grouping key ambiguous.
            if (part.albumId != albumFilter || '|' in part.uri.toString()) albumFilter = 0L
        }
        if (matchingKeys.isEmpty()) return null

        val matchingParts = linkedMapOf<String, MutableList<Song>>()
        songs.forEach { song ->
            if (song.mediaKind != AudioMediaKind.Audiobook) return@forEach
            if (albumFilter > 0L && song.albumId != albumFilter && '|' !in song.uri.toString()) return@forEach
            val stableKey = groupKey(song)
            if (stableKey in matchingKeys) {
                matchingParts.getOrPut(stableKey, ::mutableListOf).add(song)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        return matchingParts.values.asSequence()
            .map { buildBook(it, digest) }
            .minWithOrNull(AUDIOBOOK_COMPARATOR)
    }

    private fun groupKey(song: Song): String {
        val uri = song.uri.toString()
        val prefix = when {
            uri.startsWith("content://media/", ignoreCase = true) -> "content://media/"
            uri.startsWith("elovaire-network://", ignoreCase = true) -> "elovaire-network://"
            else -> "://"
        }
        val delimiter = uri.indexOf(prefix)
        val start = if (delimiter < 0) 0 else delimiter + prefix.length
        val end = uri.indexOf('/', start)
        val source = uri.substring(start, if (end < 0) uri.length else end).lowercase(Locale.ROOT)
        val author = (song.albumArtist ?: song.artist).trim().lowercase(Locale.ROOT)
        return if (song.albumId > 0L) {
            "$source|album:${song.albumId}|$author"
        } else {
            val title = bookTitle(song).lowercase(Locale.ROOT)
            val parent = song.libraryPath
                ?.replace('\\', '/')
                ?.substringBeforeLast('/', "")
                ?.lowercase(Locale.ROOT)
                .orEmpty()
            "$source|folder:$parent|$title|$author"
        }
    }

    fun legacyStableKey(book: Audiobook): String? = book.parts.firstOrNull()?.song?.let(::groupKey)

    private fun buildBook(parts: List<Song>, digest: MessageDigest): Audiobook {
        val sorted = parts.mapTo(ArrayList(parts.size), ::PartSortKey)
        sorted.sortWith(PART_COMPARATOR)
        val seen = HashSet<String>(parts.size)
        val ordered = ArrayList<Song>(parts.size)
        var anchor = sorted.first().stableKey
        for (part in sorted) {
            if (seen.add(part.stableKey)) ordered.add(part.song)
            if (part.stableKey < anchor) anchor = part.stableKey
        }
        val first = ordered.first()
        val stableKey = "book:" + digest.digest(anchor.toByteArray(StandardCharsets.UTF_8)).toHexString()
        val author = ordered
            .asSequence()
            .mapNotNull { it.albumArtist?.trim()?.takeIf(String::isNotBlank) ?: it.artist.trim().takeIf(String::isNotBlank) }
            .firstOrNull()
            ?: "Unknown Author"
        return Audiobook(
            stableKey = stableKey,
            title = bookTitle(first),
            author = author,
            artUri = ordered.firstNotNullOfOrNull(Song::artUri),
            durationMs = ordered.sumDurationMs(),
            parts = ordered.mapIndexed { index, song -> AudiobookPart(song, index + 1) },
            description = ordered.firstNotNullOfOrNull { it.description?.trim()?.takeIf(String::isNotBlank) },
        )
    }

    private fun bookTitle(song: Song): String {
        return song.album.trim()
            .takeUnless { it.isBlank() || it.equals("Unknown Album", ignoreCase = true) }
            ?: song.libraryPath
                ?.replace('\\', '/')
                ?.substringBeforeLast('/', "")
                ?.substringAfterLast('/')
                ?.trim()
                ?.takeUnless(String::isNullOrBlank)
            ?: song.title.trim().takeUnless(String::isNullOrBlank)
            ?: song.fileName.substringBeforeLast('.').ifBlank { "Audiobook" }
    }

    private class PartSortKey(val song: Song) {
        val stableKey = MediaIdentityResolver.stableKey(song)
        private var normalizedName: String? = null
        val fileName: String
            get() = normalizedName ?: song.fileName.lowercase(Locale.ROOT).also { normalizedName = it }
    }

    private val PART_COMPARATOR = compareBy<PartSortKey>(
        { it.song.discNumber.coerceAtLeast(1) },
        { it.song.trackNumber.coerceAtLeast(0) },
        { it.fileName },
        { it.song.id },
        { it.stableKey },
    )

    private val AUDIOBOOK_COMPARATOR = compareBy<Audiobook>(
        { it.title.lowercase(Locale.ROOT) },
        { it.author.lowercase(Locale.ROOT) },
        { it.stableKey },
    )
}
