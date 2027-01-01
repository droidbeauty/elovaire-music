package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.addDurationMs
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

internal object AudiobookCatalog {
    fun build(songs: List<Song>): List<Audiobook> {
        val groups = linkedMapOf<BookGroup, MutableList<Song>>()
        var previous: Song? = null
        var mediaPrefix: String? = null
        var parts: MutableList<Song>? = null
        for (song in songs) {
            if (song.mediaKind != AudioMediaKind.Audiobook) continue
            if (parts == null || mediaPrefix == null || previous == null ||
                !song.sameMediaBook(previous, mediaPrefix)
            ) {
                val key = groupKey(song)
                parts = groups.getOrPut(key, ::mutableListOf)
                previous = song
                mediaPrefix = if (key.albumId != null) "content://media/${key.source}/" else null
            }
            parts.add(song)
        }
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
        val matchingKeys = hashSetOf<BookGroup>()
        var albumFilter = song.albumId
        for (part in songs) {
            if (part.mediaKind != AudioMediaKind.Audiobook) continue
            if (mediaId != null && part.uri.pathSegments.lastOrNull()?.toLongOrNull() != mediaId) continue
            if (MediaIdentityResolver.stableKey(part) != songIdentity) continue
            matchingKeys.add(groupKey(part))
            if (part.albumId != albumFilter) albumFilter = 0L
        }
        if (matchingKeys.isEmpty()) return null

        val matchingParts = linkedMapOf<BookGroup, MutableList<Song>>()
        songs.forEach { song ->
            if (song.mediaKind != AudioMediaKind.Audiobook) return@forEach
            if (albumFilter > 0L && song.albumId != albumFilter) return@forEach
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

    private data class BookGroup(
        val source: String,
        val author: String,
        val albumId: Long? = null,
        val folder: String? = null,
        val title: String? = null,
    )

    private fun Song.sameMediaBook(previous: Song, prefix: String): Boolean =
        albumId == previous.albumId && albumArtist == previous.albumArtist &&
            artist == previous.artist && uri.toString().startsWith(prefix)

    private fun groupKey(song: Song): BookGroup {
        val uri = song.uri.toString()
        val prefix = when {
            uri.startsWith("content://media/", ignoreCase = true) -> "content://media/"
            uri.startsWith("elovaire-network://", ignoreCase = true) -> "elovaire-network://"
            else -> "://"
        }
        val delimiter = if (prefix == "://") uri.indexOf(prefix) else 0
        val start = if (delimiter < 0) 0 else delimiter + prefix.length
        val end = uri.indexOf('/', start)
        val source = uri.substring(start, if (end < 0) uri.length else end).lowercase(Locale.ROOT)
        val author = (song.albumArtist?.takeIf(String::isNotBlank) ?: song.artist).trim().lowercase(Locale.ROOT)
        return if (song.albumId > 0L) {
            BookGroup(source, author, albumId = song.albumId)
        } else {
            val title = bookTitle(song).lowercase(Locale.ROOT)
            val parent = song.libraryPath
                ?.replace('\\', '/')
                ?.substringBeforeLast('/', "")
                ?.lowercase(Locale.ROOT)
                .orEmpty()
            BookGroup(source, author, folder = parent, title = title)
        }
    }

    fun legacyStableKey(book: Audiobook): String? {
        val song = book.parts.firstOrNull()?.song ?: return null
        val group = groupKey(song)
        val author = (song.albumArtist ?: song.artist).trim().lowercase(Locale.ROOT)
        return if (group.albumId != null) {
            "${group.source}|album:${group.albumId}|$author"
        } else {
            "${group.source}|folder:${group.folder}|${group.title}|$author"
        }
    }

    private fun buildBook(parts: List<Song>, digest: MessageDigest): Audiobook {
        if (parts.size == 1) {
            val song = parts.first()
            return Audiobook(
                stableKey = bookKey(MediaIdentityResolver.stableKey(song), digest),
                title = bookTitle(song),
                author = song.bookAuthor() ?: "Unknown Author",
                artUri = song.artUri,
                durationMs = song.durationMs.coerceAtLeast(0L),
                parts = listOf(AudiobookPart(song, 1)),
                description = song.bookDescription(),
            )
        }
        // Strict disc/track order needs neither file-name keys nor a sorted copy.
        val sorted = if ((1 until parts.size).any { comparePosition(parts[it - 1], parts[it]) >= 0 }) {
            parts.mapTo(ArrayList(parts.size), ::PartSortKey).apply { sortWith(PART_COMPARATOR) }
        } else null
        val seen = HashSet<String>(parts.size)
        val ordered = ArrayList<AudiobookPart>(parts.size)
        var anchor: String? = null
        var author: String? = null
        var description: String? = null
        var artwork: android.net.Uri? = null
        var duration = 0L
        for (index in parts.indices) {
            val part = sorted?.get(index)
            val song = part?.song ?: parts[index]
            val key = part?.stableKey ?: MediaIdentityResolver.stableKey(song)
            if (!seen.add(key)) continue
            if (anchor == null || key < anchor) anchor = key
            if (author == null) author = song.bookAuthor()
            if (description == null) description = song.bookDescription()
            if (artwork == null) artwork = song.artUri
            duration = duration.addDurationMs(song.durationMs)
            ordered.add(AudiobookPart(song, ordered.size + 1))
        }
        return Audiobook(
            stableKey = bookKey(checkNotNull(anchor), digest),
            title = bookTitle(ordered.first().song),
            author = author ?: "Unknown Author",
            artUri = artwork,
            durationMs = duration,
            parts = ordered,
            description = description,
        )
    }

    private fun bookKey(anchor: String, digest: MessageDigest) =
        "book:" + digest.digest(anchor.toByteArray(StandardCharsets.UTF_8)).toHexString()

    private fun Song.bookAuthor() = albumArtist?.trim()?.takeIf(String::isNotBlank) ?: artist.trim().takeIf(String::isNotBlank)

    private fun Song.bookDescription() = description?.trim()?.takeIf(String::isNotBlank)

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

    private fun comparePosition(a: Song, b: Song): Int {
        val disc = a.discNumber.coerceAtLeast(1).compareTo(b.discNumber.coerceAtLeast(1))
        return if (disc != 0) disc else a.trackNumber.coerceAtLeast(0).compareTo(b.trackNumber.coerceAtLeast(0))
    }

    private val PART_COMPARATOR = Comparator<PartSortKey> { a, b ->
        var order = comparePosition(a.song, b.song)
        if (order == 0) order = a.fileName.compareTo(b.fileName)
        if (order == 0) order = a.song.id.compareTo(b.song.id)
        if (order == 0) order = a.stableKey.compareTo(b.stableKey)
        order
    }

    private val AUDIOBOOK_COMPARATOR = compareBy<Audiobook>(
        { it.title.lowercase(Locale.ROOT) },
        { it.author.lowercase(Locale.ROOT) },
        { it.stableKey },
    )
}
