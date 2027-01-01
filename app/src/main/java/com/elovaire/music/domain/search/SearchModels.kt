package elovaire.music.droidbeauty.app.domain.search

import android.net.Uri
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Song
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.min

internal data class SearchableSong(
    val song: Song,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val normalizedAlbumArtist: String,
    val normalizedAlbum: String,
    val normalizedComposite: String,
)

internal data class SearchableAlbum(
    val album: Album,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val normalizedComposite: String,
)

internal data class SearchableAudiobook(
    val audiobook: Audiobook,
    val normalizedTitle: String,
    val normalizedAuthor: String,
    val normalizedComposite: String,
)

internal data class SearchableArtist(
    val displayName: String,
    val normalizedName: String,
    val songCount: Int,
    val artUri: Uri?,
)

internal data class SearchIndex(
    val revision: String = "",
    val songs: List<SearchableSong> = emptyList(),
    val albums: List<SearchableAlbum> = emptyList(),
    val audiobooks: List<SearchableAudiobook> = emptyList(),
    val artists: List<SearchableArtist> = emptyList(),
    val albumsById: Map<Long, Album> = emptyMap(),
    val artistsByNormalizedName: Map<String, SearchableArtist> = emptyMap(),
)

internal enum class SearchSortMode {
    Title,
    Artist,
}

internal data class RankedResult<T>(
    val value: T,
    val score: Int,
    val sourceIndex: Int = 0,
)

internal data class NormalizedSearchQuery(
    val value: String,
    val tokens: List<String>,
) {
    val isBlank = value.isBlank()
    val hasEmptyToken = tokens.any(String::isEmpty)
    val isSingleToken = tokens.size == 1 && tokens[0] == value

    companion object {
        fun from(rawQuery: String): NormalizedSearchQuery {
            val normalized = normalizeSearchQueryText(rawQuery)
            return NormalizedSearchQuery(
                value = normalized,
                tokens = when {
                    normalized.isEmpty() -> emptyList()
                    ' ' !in normalized -> listOf(normalized)
                    else -> normalized.split(' ')
                },
            )
        }
    }
}

internal data class SearchLibrarySnapshot(
    val songs: List<Song>,
    val albums: List<Album>,
    val audiobooks: List<Audiobook> = emptyList(),
    val revision: String = "",
) {
    fun signature(): String {
        if (revision.isNotBlank()) return revision
        val digest = SearchRevision()
        digest.appendSearchRevisionValue(songs.size)
        digest.appendSearchRevisionValue(albums.size)
        digest.appendSearchRevisionValue(audiobooks.size)
        songs.forEach { song ->
            digest.appendSearchSong(song)
        }
        audiobooks.forEach { audiobook ->
            digest.appendSearchRevisionValue(audiobook.stableKey)
            digest.appendSearchRevisionValue(audiobook.title)
            digest.appendSearchRevisionValue(audiobook.author)
            digest.appendSearchRevisionValue(audiobook.artUri)
            digest.appendSearchRevisionValue(audiobook.durationMs)
            digest.appendSearchRevisionValue(audiobook.description)
            digest.appendSearchRevisionValue(audiobook.parts.size)
            audiobook.parts.forEach { part ->
                digest.appendSearchSong(part.song)
                digest.appendSearchRevisionValue(part.number)
                digest.appendSearchRevisionValue(part.titleOverride)
                digest.appendSearchRevisionValue(part.startMs)
                digest.appendSearchRevisionValue(part.endMs)
            }
        }
        albums.forEach { album ->
            digest.appendSearchRevisionValue(album.id)
            digest.appendSearchRevisionValue(album.title)
            digest.appendSearchRevisionValue(album.artist)
            digest.appendSearchRevisionValue(album.artUri?.toString().orEmpty())
            digest.appendSearchRevisionValue(album.songCount)
            digest.appendSearchRevisionValue(album.durationMs)
            digest.appendSearchRevisionValue(album.songs.size)
            album.songs.forEach(digest::appendSearchSong)
        }
        return digest.digest().toSearchRevisionHex()
    }
}

private fun SearchRevision.appendSearchSong(song: Song) {
    arrayOf(
        song.id, song.title, song.isExplicit, song.artist, song.album, song.releaseYear,
        song.genre, song.audioFormat, song.audioQuality, song.fileName, song.albumId,
        song.durationMs, song.trackNumber, song.discNumber, song.dateAddedSeconds,
        song.dateModifiedSeconds, song.libraryPath, song.uri, song.artUri, song.metadataResolved,
        song.albumArtist, song.mediaKind, song.bookmarkMs, song.description,
        song.volumeNormalization?.trackGainDb, song.volumeNormalization?.albumGainDb,
        song.volumeNormalization?.trackPeak, song.volumeNormalization?.albumPeak,
    ).forEach(::appendSearchRevisionValue)
}

// Batch the same length-prefixed UTF-8 bytes before crossing into the digest provider.
private class SearchRevision {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val bytes = java.nio.ByteBuffer.allocate(DEFAULT_BUFFER_SIZE)

    fun appendSearchRevisionValue(value: Any?) {
        if (bytes.remaining() < 5) flush()
        if (value == null) {
            bytes.put(0xFF.toByte())
            return
        }
        val raw = value.toString()
        if (raw.length <= bytes.remaining() - 5 && raw.all { it < '\u0080' }) {
            bytes.put(0).putInt(raw.length)
            val buffer = bytes.array()
            var offset = bytes.position()
            for (char in raw) buffer[offset++] = char.code.toByte()
            bytes.position(offset)
            return
        }
        val text = raw.toByteArray(StandardCharsets.UTF_8)
        bytes.put(0).putInt(text.size)
        if (text.size > bytes.remaining()) flush()
        if (text.size > bytes.capacity()) digest.update(text) else bytes.put(text)
    }

    private fun flush() {
        digest.update(bytes.array(), 0, bytes.position())
        bytes.clear()
    }

    fun digest(): ByteArray {
        flush()
        return digest.digest()
    }
}

private fun ByteArray.toSearchRevisionHex(): String {
    val digits = "0123456789abcdef"
    return buildString(size * 2) {
        this@toSearchRevisionHex.forEach { byte ->
            val value = byte.toInt() and 0xFF
            append(digits[value ushr 4])
            append(digits[value and 0x0F])
        }
    }
}

internal fun SearchLibrarySnapshot.toSearchIndex(
    revision: String = signature(),
    cancellationCheck: () -> Unit = {},
): SearchIndex {
    return buildSearchIndex(
        songs = songs,
        albums = albums,
        audiobooks = audiobooks,
        cancellationCheck = cancellationCheck,
        musicSongsOnly = true,
    ).copy(revision = revision)
}

internal fun buildSearchIndex(
    songs: List<Song>,
    albums: List<Album>,
    audiobooks: List<Audiobook> = emptyList(),
    cancellationCheck: () -> Unit = {},
    musicSongsOnly: Boolean = false,
): SearchIndex {
    val normalizedMetadata = HashMap<String, String>()
    fun normalizeMetadata(value: String): String =
        normalizedMetadata.getOrPut(value) { normalizeSearchName(value) }

    val searchableSongs = ArrayList<SearchableSong>(songs.size)
    val artistCounts = linkedMapOf<String, SearchableArtistCounts>()
    songs.forEachIndexed { index, song ->
        if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
        if (musicSongsOnly && song.mediaKind != AudioMediaKind.Music) return@forEachIndexed
        val searchableSong = song.toSearchableSong(::normalizeMetadata)
        searchableSongs += searchableSong
        addSearchableArtist(song, searchableSong, artistCounts)
    }
    cancellationCheck()
    val searchableAlbums = ArrayList<SearchableAlbum>(albums.size)
    albums.forEachIndexed { index, album ->
        if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
        searchableAlbums += album.toSearchableAlbum(::normalizeMetadata)
    }
    cancellationCheck()
    val searchableAudiobooks = ArrayList<SearchableAudiobook>(audiobooks.size)
    audiobooks.forEachIndexed { index, audiobook ->
        if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
        searchableAudiobooks += audiobook.toSearchableAudiobook()
    }
    cancellationCheck()
    val searchableArtists = buildSearchableArtists(artistCounts)

    return SearchIndex(
        songs = searchableSongs,
        albums = searchableAlbums,
        audiobooks = searchableAudiobooks,
        artists = searchableArtists,
        albumsById = albums.associateBy(Album::id),
        artistsByNormalizedName = searchableArtists.associateBy(SearchableArtist::normalizedName),
    )
}

internal inline fun <T> Iterable<T>.rankMatching(
    query: NormalizedSearchQuery,
    crossinline normalizedTitle: (T) -> String,
    crossinline normalizedArtist: (T) -> String,
    crossinline normalizedAlbum: (T) -> String = { "" },
    crossinline normalizedComposite: (T) -> String,
    crossinline normalizedAlbumArtist: (T) -> String = { "" },
    crossinline cancellationCheck: () -> Unit = {},
): MutableList<RankedResult<T>> {
    val ranked = ArrayList<RankedResult<T>>()
    for ((index, item) in this.withIndex()) {
        if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
        scoreMatch(
            query = query,
            normalizedTitle = normalizedTitle(item),
            normalizedArtist = normalizedArtist(item),
            normalizedAlbum = normalizedAlbum(item),
            normalizedComposite = normalizedComposite(item),
            normalizedAlbumArtist = normalizedAlbumArtist(item),
        )?.let { score ->
            ranked += RankedResult(
                value = item,
                score = score,
                sourceIndex = index,
            )
        }
    }
    return ranked
}

internal fun normalizeSearchText(value: String): String {
    return normalizeSearchText(value, removeMetadataNoise = true)
}

// Names can legitimately contain words such as "Clean" or "Explicit".
internal fun normalizeSearchName(value: String): String =
    normalizeSearchText(value, removeMetadataNoise = false)

// Keep the full title searchable while retaining ranking without bracketed release tags.
private fun String.titleForRanking(literal: String): String =
    if (('(' in this || '[' in this) && literal.mayContainMetadataNoise()) {
        literal.replace(SEARCH_NOISE_REGEX, " ").collapseSearchSpaces().ifEmpty { literal }
    } else literal

internal fun normalizeSearchQueryText(value: String): String {
    val limited = limitSearchQueryInput(value)
    if (limited.all { it in 'a'..'z' || it in '0'..'9' }) return limited
    return normalizeSearchText(limited, removeMetadataNoise = false)
}

internal fun limitSearchQueryInput(value: String): String {
    if (value.length <= MAX_SEARCH_QUERY_CODE_POINTS ||
        (value.length < 2 * MAX_SEARCH_QUERY_CODE_POINTS &&
            value.codePointCount(0, value.length) <= MAX_SEARCH_QUERY_CODE_POINTS)
    ) return value
    return value.substring(0, value.offsetByCodePoints(0, MAX_SEARCH_QUERY_CODE_POINTS))
}

private fun normalizeSearchText(
    value: String,
    removeMetadataNoise: Boolean,
): String {
    if (value.isEmpty()) return ""
    if (!removeMetadataNoise && value.isSimpleSearchName()) return value.lowercase(Locale.ROOT)
    val printableAscii = value.all { it in ' '..'~' }
    val text = if (printableAscii) value else value.withoutSearchDiacritics()

    val lower = text.lowercase(Locale.ROOT)
    val simple = lower.all { it in 'a'..'z' || it in '0'..'9' || it == ' ' }
    val normalized = if (simple) {
        lower
    } else {
        lower.normalizeSearchPunctuation()
    }
    // Noise matching distinguishes "official audio" from "official  audio".
    val clean = if (removeMetadataNoise && (!simple || normalized.mayContainMetadataNoise())) {
        normalized.replace(SEARCH_NOISE_REGEX, " ")
    } else normalized
    if (!printableAscii && !simple && !clean.all { it in ' '..'~' }) {
        return clean.replace(SEARCH_WHITESPACE_REGEX, " ").trim()
    }
    return clean.collapseSearchSpaces()
}

private fun String.isSimpleSearchName(): Boolean {
    for (index in indices) {
        when (this[index]) {
            in 'a'..'z', in 'A'..'Z', in '0'..'9' -> Unit
            ' ' -> if (index == 0 || index == lastIndex || this[index - 1] == ' ') return false
            else -> return false
        }
    }
    return true
}

private fun String.collapseSearchSpaces(): String {
    val clean = this
    if ("  " !in clean) return clean.trim()
    return buildString(clean.length) {
        for (character in clean) {
            if (character != ' ' || (isNotEmpty() && last() != ' ')) append(character)
        }
        if (lastOrNull() == ' ') setLength(length - 1)
    }
}

// Keep script-specific marks such as Devanagari vowel signs.
private val genericMarkScripts = setOf(Character.UnicodeScript.INHERITED, Character.UnicodeScript.COMMON)

private fun String.withoutSearchDiacritics(): String {
    val decomposed = Normalizer.normalize(this, Normalizer.Form.NFD)
    return buildString(decomposed.length) {
        var index = 0
        while (index < decomposed.length) {
            val point = decomposed.codePointAt(index)
            if (point < 128 || Character.getType(point) != Character.NON_SPACING_MARK.toInt() ||
                Character.UnicodeScript.of(point) !in genericMarkScripts
            ) {
                appendCodePoint(point)
            }
            index += Character.charCount(point)
        }
    }
}

private fun String.normalizeSearchPunctuation(): String = buildString(length) {
    var punctuation = false
    for (character in this@normalizeSearchPunctuation) {
        when (character) {
            '\'', '’', '‘', '`', '´' -> continue
            '[', ']', '{', '}', '(', ')', '_', ',', '.', ';', ':', '!', '?', '-', '‐', '‑', '‒', '–', '—', '―', '/', '\\', '|' -> {
                if (!punctuation) append(' ')
                punctuation = true
            }
            else -> {
                append(if (character == '&' || character > '~' && character.isWhitespace()) ' ' else character)
                punctuation = false
            }
        }
    }
}

// Printable ASCII has already been reduced to lowercase letters, digits and spaces.
// Avoid a regex matcher unless a word can start one of the noise phrases.
private fun String.mayContainMetadataNoise(): Boolean {
    var start = 0
    while (start < length) {
        when (this[start]) {
            'f' -> if (startsWith("feat", start) || startsWith("ft", start)) return true
            'p' -> if (startsWith("prod", start)) return true
            'r' -> if (startsWith("remaster", start)) return true
            'e' -> if (startsWith("explicit", start)) return true
            'c' -> if (startsWith("clean", start)) return true
            'o' -> if (startsWith("official ", start)) return true
        }
        val end = indexOf(' ', start)
        if (end < 0) return false
        start = end + 1
    }
    return false
}

internal fun scoreMatch(
    query: NormalizedSearchQuery,
    normalizedTitle: String,
    normalizedArtist: String,
    normalizedAlbum: String = "",
    normalizedComposite: String? = null,
    normalizedAlbumArtist: String = "",
): Int? {
    val normalizedQuery = query.value
    if (query.isBlank) return null

    val tokens = query.tokens
    if (tokens.isEmpty()) return null

    val composite = normalizedComposite ?: buildNormalizedComposite(
        normalizedTitle,
        normalizedArtist,
        normalizedAlbumArtist,
        normalizedAlbum,
    )
    if (normalizedTitle === composite && normalizedArtist.isEmpty() &&
        normalizedAlbumArtist.isEmpty() && normalizedAlbum.isEmpty() && !query.hasEmptyToken
    ) return scoreName(query, normalizedTitle)
    val singleToken = query.isSingleToken
    val sharedArtist = normalizedArtist === normalizedAlbumArtist
    val trackArtistWeights = if (sharedArtist) combinedArtistWeights else artistWeights
    var score = 0
    for (index in tokens.indices) {
        val token = tokens[index]
        val bonus = tokenBonus(token, composite, normalizedTitle, normalizedArtist, normalizedAlbumArtist, normalizedAlbum)
        if (bonus < 0) return null
        score += bonus
        score += titleWeights.tokenScore(normalizedTitle, token, singleToken)
        score += trackArtistWeights.tokenScore(normalizedArtist, token, singleToken)
        if (!sharedArtist) score += albumArtistWeights.tokenScore(normalizedAlbumArtist, token, singleToken)
        score += albumWeights.tokenScore(normalizedAlbum, token, singleToken)
    }

    if (!singleToken) {
        score += titleWeights.queryScore(normalizedTitle, normalizedQuery)
        score += trackArtistWeights.queryScore(normalizedArtist, normalizedQuery)
        if (!sharedArtist) score += albumArtistWeights.queryScore(normalizedAlbumArtist, normalizedQuery)
        score += albumWeights.queryScore(normalizedAlbum, normalizedQuery)
    }
    return score - min(composite.length / 80, 10)
}

// Artist and playlist names have no secondary fields. Match each token only once.
private fun scoreName(query: NormalizedSearchQuery, name: String): Int? {
    // Short single-token prefixes have neither a fuzzy bonus nor secondary fields.
    if (query.isSingleToken && query.value.length < 4 && name.startsWith(query.value)) {
        return titleWeights.tokenScore(name, query.value, singleToken = true, match = 0) - min(name.length / 80, 10)
    }
    var score = 0
    for (i in query.tokens.indices) {
        val token = query.tokens[i]
        val index = name.indexOf(token)
        val end = index + token.length
        val wholeWord = index >= 0 && (index == 0 || name[index - 1] == ' ') &&
            (end == name.length || name[end] == ' ')
        val fuzzy = token.length >= 4 && (wholeWord || fuzzyTokenMatches(name, token))
        if (index < 0 && !fuzzy && !acronymStartsWith(name, token)) return null
        if (fuzzy) score += 4
        if (index >= 0) score += titleWeights.tokenScore(name, token, query.isSingleToken, index)
    }
    if (!query.isSingleToken) score += titleWeights.queryScore(name, query.value)
    return score - min(name.length / 80, 10)
}

private val titleWeights = FieldWeights(12, 10, 120, 70, 35)
private val artistWeights = FieldWeights(8, 7, 90, 55, 25)
private val albumArtistWeights = FieldWeights(7, 6, 65, 40, 18)
private val combinedArtistWeights = artistWeights + albumArtistWeights
private val albumWeights = FieldWeights(6, 5, 75, 45, 20)

private class FieldWeights(
    val tokenPrefix: Int,
    val wordPrefix: Int,
    val exact: Int,
    val prefix: Int,
    val contains: Int,
) {
    operator fun plus(other: FieldWeights) = FieldWeights(
        tokenPrefix + other.tokenPrefix,
        wordPrefix + other.wordPrefix,
        exact + other.exact,
        prefix + other.prefix,
        contains + other.contains,
    )

    fun tokenScore(field: String, token: String, singleToken: Boolean, match: Int = -1): Int {
        if (field.length < token.length) return 0
        if (field == token) return tokenPrefix + wordPrefix + if (singleToken) exact + prefix + contains else 0
        var index = if (match >= 0) match else field.indexOf(token)
        if (index < 0) return 0
        // Reuse the token lookup when it also covers the entire query.
        val bonus = if (singleToken) queryScore(field, token, index) else 0
        if (index == 0) return bonus + tokenPrefix + wordPrefix
        while (index > 0) {
            if (field[index - 1] == ' ') return bonus + wordPrefix
            index = field.indexOf(token, startIndex = index + 1)
        }
        return bonus
    }

    fun queryScore(field: String, query: String, index: Int = field.indexOf(query)): Int =
        when (index) {
            -1 -> 0
            0 -> if (field.length == query.length) exact + prefix + contains else prefix + contains
            else -> contains
        }
}

private fun tokenBonus(
    token: String,
    normalizedComposite: String,
    normalizedTitle: String,
    normalizedArtist: String,
    normalizedAlbumArtist: String,
    normalizedAlbum: String,
): Int {
    val exactTitle = normalizedTitle == token
    val compositeContains = exactTitle || normalizedComposite.contains(token)
    val titleAcronymStartsWith = !compositeContains && acronymStartsWith(normalizedTitle, token)
    val artistAcronymStartsWith = acronymStartsWith(normalizedArtist, token)
    val albumArtistAcronymStartsWith = if (normalizedArtist === normalizedAlbumArtist) {
        artistAcronymStartsWith
    } else {
        acronymStartsWith(normalizedAlbumArtist, token)
    }
    val albumAcronymStartsWith = acronymStartsWith(normalizedAlbum, token)
    val hasAcronymMatch = titleAcronymStartsWith ||
        artistAcronymStartsWith ||
        albumArtistAcronymStartsWith ||
        albumAcronymStartsWith
    if (!compositeContains && !hasAcronymMatch &&
        !(token.length >= 4 && fuzzyTokenMatches(normalizedComposite, token))
    ) return -1

    var bonus = 0
    if (artistAcronymStartsWith) bonus += 12
    if (albumArtistAcronymStartsWith) bonus += 6
    if (albumAcronymStartsWith) bonus += 10
    if (token.length >= 4 && (exactTitle || fuzzyTokenMatches(normalizedTitle, token))) bonus += 4
    return bonus
}

internal fun sortRankedSongs(
    ranked: MutableList<RankedResult<SearchableSong>>,
    sortMode: SearchSortMode,
): List<Song> {
    ranked.sortWith(rankedSongComparator(sortMode))
    return ranked.map { it.value.song }
}

internal fun rankedSongComparator(
    sortMode: SearchSortMode,
): Comparator<RankedResult<SearchableSong>> = rankedSongComparators[sortMode.ordinal]

private val rankedSongComparators = SearchSortMode.entries.map { sortMode ->
    val songComparator = searchableSongComparator(sortMode)
    Comparator<RankedResult<SearchableSong>> { left, right ->
        val byScore = right.score.compareTo(left.score)
        if (byScore != 0) byScore else songComparator.compare(left.value, right.value)
    }
}

internal fun searchableSongComparator(sortMode: SearchSortMode): Comparator<SearchableSong> {
    fun SearchableSong.libraryArtistKey(): String = normalizedAlbumArtist.ifBlank { normalizedArtist }
    return Comparator { a, b ->
        var order = if (sortMode == SearchSortMode.Title) {
            a.normalizedTitle.compareTo(b.normalizedTitle)
        } else {
            a.libraryArtistKey().compareTo(b.libraryArtistKey())
        }
        if (order == 0) {
            order = if (sortMode == SearchSortMode.Title) {
                a.libraryArtistKey().compareTo(b.libraryArtistKey())
            } else {
                a.normalizedTitle.compareTo(b.normalizedTitle)
            }
        }
        if (order == 0) order = a.normalizedAlbum.compareTo(b.normalizedAlbum)
        if (order == 0) order = a.song.id.compareTo(b.song.id)
        order
    }
}

internal val rankedAlbumComparator = Comparator<RankedResult<SearchableAlbum>> { a, b ->
    var order = b.score.compareTo(a.score)
    if (order == 0) order = a.value.normalizedArtist.compareTo(b.value.normalizedArtist)
    if (order == 0) order = a.value.normalizedTitle.compareTo(b.value.normalizedTitle)
    if (order == 0) order = a.value.album.id.compareTo(b.value.album.id)
    order
}

internal fun sortRankedAlbums(ranked: MutableList<RankedResult<SearchableAlbum>>): List<Album> {
    ranked.sortWith(rankedAlbumComparator)
    return ranked.map { it.value.album }
}

internal fun buildNormalizedComposite(vararg parts: String): String {
    return buildString(parts.sumOf { it.length } + parts.size) {
        parts.forEach { part ->
            if (part.isBlank()) return@forEach
            if (isNotEmpty()) append(' ')
            append(part)
        }
    }
}

internal fun Song.toSearchableSong(): SearchableSong = toSearchableSong(::normalizeSearchName)

internal fun buildPickerSongSearchIndex(songs: List<Song>): MutableList<SearchableSong> {
    val normalizedMetadata = HashMap<String, String>()
    return songs.mapTo(ArrayList(songs.size)) { song ->
        song.toSearchableSong { value ->
            normalizedMetadata[value] ?: normalizeSearchName(value).also { normalized ->
                if (normalizedMetadata.size < PICKER_METADATA_CACHE_LIMIT) normalizedMetadata[value] = normalized
            }
        }
    }
}

private const val PICKER_METADATA_CACHE_LIMIT = 4_096

private inline fun Song.toSearchableSong(normalizeMetadata: (String) -> String): SearchableSong {
    val literalTitle = normalizeSearchName(title)
    val normalizedTitle = title.titleForRanking(literalTitle)
    val normalizedArtist = normalizeMetadata(artist)
    val normalizedAlbumArtist = when (albumArtist) {
        null, "" -> ""
        artist -> normalizedArtist
        else -> normalizeMetadata(albumArtist)
    }
    val normalizedAlbum = normalizeMetadata(album)
    return SearchableSong(
        song = this,
        normalizedTitle = normalizedTitle,
        normalizedArtist = normalizedArtist,
        normalizedAlbumArtist = normalizedAlbumArtist,
        normalizedAlbum = normalizedAlbum,
        normalizedComposite = if (literalTitle.isNotEmpty() && normalizedArtist.isNotEmpty() &&
            normalizedAlbumArtist.isEmpty() && normalizedAlbum.isNotEmpty()
        ) {
            "$literalTitle $normalizedArtist $normalizedAlbum"
        } else {
            buildNormalizedComposite(literalTitle, normalizedArtist, normalizedAlbumArtist, normalizedAlbum)
        },
    )
}

internal fun Album.toSearchableAlbum(): SearchableAlbum = toSearchableAlbum(::normalizeSearchName)

private inline fun Album.toSearchableAlbum(normalizeMetadata: (String) -> String): SearchableAlbum {
    val normalizedTitle = normalizeMetadata(title)
    val normalizedArtist = normalizeMetadata(artist)
    return SearchableAlbum(
        album = this,
        normalizedTitle = normalizedTitle,
        normalizedArtist = normalizedArtist,
        normalizedComposite = when {
            normalizedTitle.isEmpty() -> normalizedArtist
            normalizedArtist.isEmpty() -> normalizedTitle
            else -> "$normalizedTitle $normalizedArtist"
        },
    )
}

internal fun Audiobook.toSearchableAudiobook(): SearchableAudiobook {
    val literalTitle = normalizeSearchName(title)
    val normalizedTitle = title.titleForRanking(literalTitle)
    val normalizedAuthor = normalizeSearchName(author)
    return SearchableAudiobook(
        audiobook = this,
        normalizedTitle = normalizedTitle,
        normalizedAuthor = normalizedAuthor,
        normalizedComposite = buildNormalizedComposite(literalTitle, normalizedAuthor),
    )
}

private class SearchableArtistCounts(val firstName: String) {
    var spellings: MutableMap<String, Int>? = null
    var artUri: Uri? = null
    var songCount = 0

    fun add(name: String, artwork: Uri?) {
        // Most artists use one spelling. Only allocate a histogram for actual variants.
        if (name != firstName || spellings != null) {
            val counts = spellings ?: linkedMapOf(firstName to songCount).also { spellings = it }
            counts[name] = (counts[name] ?: 0) + 1
        }
        songCount++
        if (artUri == null) artUri = artwork
    }

    fun displayName(): String = spellings?.entries
        ?.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length })
        ?.key ?: firstName
}

private fun addSearchableArtist(
    song: Song,
    searchableSong: SearchableSong,
    groups: MutableMap<String, SearchableArtistCounts>,
) {
    val albumArtist = song.albumArtist?.takeIf { searchableSong.normalizedAlbumArtist.isNotBlank() }
    val normalizedName = if (albumArtist != null) searchableSong.normalizedAlbumArtist else searchableSong.normalizedArtist
    if (normalizedName.isBlank()) return
    val displayName = (albumArtist ?: song.artist).trim()
    if (displayName.isEmpty()) return
    groups.getOrPut(normalizedName) { SearchableArtistCounts(displayName) }.add(displayName, song.artUri)
}

private fun buildSearchableArtists(
    groups: Map<String, SearchableArtistCounts>,
): List<SearchableArtist> {
    val artists = ArrayList<SearchableArtist>(groups.size)
    groups.forEach { (normalizedName, counts) ->
        artists.add(SearchableArtist(counts.displayName(), normalizedName, counts.songCount, counts.artUri))
    }
    // The grouping key is unique, so there are no secondary ties to resolve.
    artists.sortBy(SearchableArtist::normalizedName)
    return artists
}

private fun acronymStartsWith(value: String, token: String): Boolean {
    if (token.isEmpty()) return true
    if (token.length > value.length) return false
    var tokenIndex = 0
    var word = 0
    while (word < value.length) {
        if (value[word] == ' ') {
            word++
            continue
        }
        if (value[word] != token[tokenIndex]) return false
        val initial = value.codePointAt(word)
        if (initial != token.codePointAt(tokenIndex)) return false
        tokenIndex += Character.charCount(initial)
        if (tokenIndex == token.length) return true
        val space = value.indexOf(' ', word)
        if (space < 0) return false
        word = space + 1
    }
    return false
}

private fun fuzzyTokenMatches(value: String, token: String): Boolean {
    // With at most one edit, at least one of the first two characters must survive.
    if (token[0] !in value && token[1] !in value) return false
    var wordStart = 0
    while (wordStart < value.length) {
        val wordEnd = value.indexOf(' ', wordStart).let { separator ->
            if (separator < 0) value.length else separator
        }
        if (wordEnd - wordStart >= 4 && editDistanceAtMostOne(value, wordStart, wordEnd, token)) {
            return true
        }
        if (wordEnd == value.length) break
        wordStart = wordEnd + 1
    }
    return false
}

private fun editDistanceAtMostOne(value: String, start: Int, end: Int, right: String): Boolean {
    val leftLength = end - start
    if (kotlin.math.abs(leftLength - right.length) > 1) return false
    val shorter = min(leftLength, right.length)
    var common = 0
    while (common < shorter && value[start + common] == right[common]) common++
    if (common == shorter) return true
    // Spend the one permitted insertion, deletion or substitution at the first mismatch.
    val remaining = shorter - common - if (leftLength == right.length) 1 else 0
    return value.regionMatches(end - remaining, right, right.length - remaining, remaining)
}

private val SEARCH_NOISE_REGEX = Regex(
    "\\b(feat|ft|featuring|prod|remaster|remastered|explicit|clean|official audio|official video)\\b",
)
private val SEARCH_WHITESPACE_REGEX = Regex("\\s+")

internal const val MAX_SEARCH_QUERY_CODE_POINTS = 256
internal const val SEARCH_CANCELLATION_CHECK_MASK = 255
