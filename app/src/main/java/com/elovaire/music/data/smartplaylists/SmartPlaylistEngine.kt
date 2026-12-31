package elovaire.music.droidbeauty.app.data.smartplaylists

import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.PriorityQueue

internal data class SmartPlaylistResult(
    val playlist: SmartPlaylist,
    val songs: List<Song>,
    val totalMatchedBeforeLimit: Int,
)

internal object SmartPlaylistEngine {
    fun resolve(
        definition: SmartPlaylist,
        songs: List<Song>,
        favoriteSongIds: Set<Long>,
        playCounts: Map<Long, Int>,
        nowMs: Long = AndroidAppClock.wallTimeMs(),
    ): SmartPlaylistResult = resolveAll(listOf(definition), songs, favoriteSongIds, playCounts, nowMs).single()

    fun resolveAll(
        definitions: List<SmartPlaylist>,
        songs: List<Song>,
        favoriteSongIds: Set<Long>,
        playCounts: Map<Long, Int>,
        nowMs: Long = AndroidAppClock.wallTimeMs(),
    ): List<SmartPlaylistResult> = Projection(songs).evaluate(
        definitions, favoriteSongIds, playCounts, nowMs, countOnly = false,
    ).results

    class Batch(
        val results: List<SmartPlaylistResult>,
        val nextChangeMs: Long,
        val previewCount: Int? = null,
    )

    // One immutable song revision, shared by the routes in a navigation host.
    class Projection(val songs: List<Song>) {
        private val mutex = Mutex()
        private var normalized: List<NormalizedSong>? = null
        private var needs = NormalizationNeeds()
        private var previous = emptyMap<Long, Resolved>()
        private var previousContext: ResolutionContext? = null

        private class Resolved(
            val prepared: PreparedSmartPlaylist,
            val result: SmartPlaylistResult,
            val expires: Long,
        )

        suspend fun project(
            definitions: List<SmartPlaylist>,
            favorites: Set<Long>,
            counts: Map<Long, Int>,
            countOnly: Boolean,
            nowMs: Long = AndroidAppClock.wallTimeMs(),
        ): Batch = mutex.withLock {
            val context = currentCoroutineContext()
            evaluate(definitions, favorites, counts, nowMs, countOnly) { context.ensureActive() }
        }

        private fun Resolved.isCurrent(prior: ResolutionContext?, current: ResolutionContext, recent: Boolean): Boolean {
            if (prior == null) return false
            if (prepared.usesFavorites && prior.favoriteSongIds != current.favoriteSongIds) return false
            if (prepared.usesCounts && prior.playCounts != current.playCounts) return false
            return !recent || current.nowMs in prior.nowMs until expires
        }

        private fun countMatches(
            item: PreparedSmartPlaylist,
            rows: List<NormalizedSong>?,
            context: ResolutionContext,
            checkActive: () -> Unit,
        ): Batch {
            val limit = item.source.limit?.takeIf { it > 0 } ?: Int.MAX_VALUE
            var count = 0
            var next = Long.MAX_VALUE
            val recent = item.source.builtInType == BuiltInSmartPlaylistType.RecentlyAdded
            if (rows != null && item.rules.isEmpty() && !recent) {
                return Batch(emptyList(), next, minOf(rows.size, limit))
            }
            for (index in (rows ?: songs).indices) {
                if (index and 127 == 0) checkActive()
                val row = if (rows != null) rows[index] else {
                    val song = songs[index]
                    if (song.mediaKind != AudioMediaKind.Music) continue
                    NormalizedSong.create(song, item.normalizationNeeds)
                }
                if (recent) next = minOf(next, nextWindowChange(row.song.dateAddedSeconds, context.nowMs))
                if (row.matches(item, context) && ++count == limit && !recent) break
            }
            return Batch(emptyList(), next, minOf(count, limit))
        }

        internal fun evaluate(
            definitions: List<SmartPlaylist>,
            favorites: Set<Long>,
            counts: Map<Long, Int>,
            nowMs: Long,
            countOnly: Boolean,
            checkActive: () -> Unit = {},
        ): Batch {
            if (definitions.isEmpty()) return Batch(emptyList(), Long.MAX_VALUE)
            val context = ResolutionContext(favorites, counts, nowMs)
            val prior = previousContext
            val prepared = definitions.map { definition ->
                previous[definition.id]?.prepared?.takeIf { !countOnly && it.source == definition }
                    ?: PreparedSmartPlaylist(definition, countOnly = countOnly)
            }
            val required = prepared.fold(needs) { acc, item -> acc + item.normalizationNeeds }
            // Full previews scan every row. Reuse this revision across successive keystrokes,
            // but preserve early termination for previews with a result limit.
            val needsRows = if (countOnly) definitions.single().limit == null else prepared.any { !it.shuffleAll }
            if (needsRows && (normalized == null || required != needs)) {
                normalized = buildList {
                    val metadata = HashMap<String, String>()
                    songs.forEachIndexed { index, song ->
                        if (index and 127 == 0) checkActive()
                        if (song.mediaKind != AudioMediaKind.Music) return@forEachIndexed
                        add(NormalizedSong.create(song, required) { value ->
                            metadata.getOrPut(value) { value.normalizeSmartText() }
                        })
                    }
                }
                needs = required
            }
            val rows = normalized.takeIf { needs == required }
            if (countOnly) return countMatches(prepared.single(), rows, context, checkActive)
            val resolved = prepared.map { item ->
                checkActive()
                val definition = item.source
                val old = previous[definition.id]
                val recent = definition.builtInType == BuiltInSmartPlaylistType.RecentlyAdded
                if (old != null && old.prepared === item && old.isCurrent(prior, context, recent)) return@map old
                if (item.shuffleAll) {
                    val keyed = ArrayList<RandomSong>(songs.size)
                    songs.forEachIndexed { index, song ->
                        if (index and 127 == 0) checkActive()
                        if (song.mediaKind == AudioMediaKind.Music) keyed.add(RandomSong(song, stableRandomKey(definition.id, song.id)))
                    }
                    val ordered = sortedMatches(keyed, definition.limit) { a, b -> a.key.compareTo(b.key) }.map(RandomSong::song)
                    return@map Resolved(item, SmartPlaylistResult(definition, ordered, keyed.size), Long.MAX_VALUE)
                }
                var next = Long.MAX_VALUE
                val matched = ArrayList<NormalizedSong>()
                checkNotNull(rows).forEachIndexed { index, row ->
                    if (index and 127 == 0) checkActive()
                    if (recent) next = minOf(next, nextWindowChange(row.song.dateAddedSeconds, nowMs))
                    if (row.matches(item, context)) matched.add(row)
                }
                checkActive()
                val ordered = sort(definition, matched, context)
                Resolved(item, SmartPlaylistResult(definition, ordered, matched.size), next)
            }
            checkActive()
            previous = resolved.associateBy { it.prepared.source.id }
            previousContext = context
            return Batch(resolved.map { it.result }, resolved.minOf { it.expires })
        }
    }

    private fun NormalizedSong.matches(
        definition: PreparedSmartPlaylist,
        context: ResolutionContext,
    ): Boolean {
        if (definition.source.builtInType == BuiltInSmartPlaylistType.RecentlyAdded) {
            if (!isWithinRecentlyAddedWindow(song.dateAddedSeconds, context.nowMs)) return false
        }
        if (definition.rules.isEmpty()) return true
        return when (definition.source.matchMode) {
            SmartPlaylistMatchMode.All -> definition.rules.all { rule -> matchesRule(rule, context) }
            SmartPlaylistMatchMode.Any -> definition.rules.any { rule -> matchesRule(rule, context) }
        }
    }

    private fun NormalizedSong.matchesRule(
        preparedRule: PreparedSmartPlaylistRule,
        context: ResolutionContext,
    ): Boolean {
        return when (val rule = preparedRule.source) {
            is SmartPlaylistRule.TitleContains -> normalizedTitle.containsNormalized(preparedRule.normalizedText, rule.negate)
            is SmartPlaylistRule.ArtistContains -> normalizedArtist.containsNormalized(preparedRule.normalizedText, rule.negate)
            is SmartPlaylistRule.AlbumContains -> normalizedAlbum.containsNormalized(preparedRule.normalizedText, rule.negate)
            is SmartPlaylistRule.GenreMatches -> normalizedGenre.matchesTextRule(preparedRule.normalizedText, rule.mode)
            is SmartPlaylistRule.FavoriteIs -> (song.id in context.favoriteSongIds) == rule.favorite
            is SmartPlaylistRule.DurationBetween -> {
                val min = rule.minMs
                val max = rule.maxMs
                (min == null || song.durationMs > min) && (max == null || song.durationMs < max)
            }
            is SmartPlaylistRule.PlayCount -> {
                val count = context.playCounts[song.id] ?: 0
                when (rule.operator) {
                    NumericOperator.GreaterThan -> count > rule.value
                    NumericOperator.EqualTo -> count == rule.value
                    NumericOperator.LessThan -> count < rule.value
                }
            }
            is SmartPlaylistRule.FileFormatIs -> {
                val expected = preparedRule.normalizedText
                expected.isNotBlank() && (
                    normalizedAudioFormat == expected || normalizedFileExtension == expected
                )
            }
            is SmartPlaylistRule.FolderContains -> normalizedLibraryPath
                .contains(preparedRule.normalizedText)
        }
    }

    private fun sort(
        definition: SmartPlaylist,
        songs: MutableList<NormalizedSong>,
        context: ResolutionContext,
    ): List<Song> {
        val descending = definition.sort.direction == SortDirection.Descending
        val comparator: Comparator<NormalizedSong> = when (definition.sort.field) {
            SmartPlaylistSortField.Title -> titleOrder
            SmartPlaylistSortField.Artist -> compareBy { it.normalizedArtist }
            SmartPlaylistSortField.Album -> compareBy { it.normalizedAlbum }
            SmartPlaylistSortField.Genre -> compareBy { it.normalizedGenre }
            SmartPlaylistSortField.Duration -> Comparator { a, b -> a.song.durationMs.compareTo(b.song.durationMs) }
            SmartPlaylistSortField.DateAdded -> Comparator { a, b -> a.song.dateAddedSeconds.compareTo(b.song.dateAddedSeconds) }
            SmartPlaylistSortField.PlayCount -> {
                val counted = songs.mapTo(ArrayList(songs.size)) { CountedSong(it, context.playCounts[it.song.id] ?: 0) }
                val order = Comparator<CountedSong> { a, b ->
                    val byCount = a.count.compareTo(b.count)
                    if (byCount != 0) byCount else titleOrder.compare(a.row, b.row)
                }
                return sortedMatches(counted, definition.limit, if (descending) order.reversed() else order)
                    .map { it.row.song }
            }
            SmartPlaylistSortField.Random -> return sortedMatches(songs, definition.limit) { a, b ->
                stableRandomKey(definition.id, a.song.id).compareTo(stableRandomKey(definition.id, b.song.id))
            }.map(NormalizedSong::song)
        }
        val ordered = if (definition.sort.field == SmartPlaylistSortField.Title) titleOrder else comparator.then(titleOrder)
        return sortedMatches(songs, definition.limit, if (descending) ordered.reversed() else ordered)
            .map(NormalizedSong::song)
    }

    private class RandomSong(val song: Song, val key: Long)

    private class CountedSong(val row: NormalizedSong, val count: Int)

    private val titleOrder = compareBy<NormalizedSong> { it.normalizedTitle }
        .thenComparator { a, b -> a.song.id.compareTo(b.song.id) }

    private fun <T> sortedMatches(songs: MutableList<T>, requested: Int?, ordered: Comparator<T>): List<T> {
        val limit = requested?.takeIf { it > 0 && it < songs.size }
            ?: return songs.apply { sortWith(ordered) }
        val stableOrder = Comparator<IndexedValue<T>> { left, right ->
            val order = ordered.compare(left.value, right.value)
            if (order != 0) order else left.index.compareTo(right.index)
        }
        val best = PriorityQueue(limit, stableOrder.reversed())
        songs.forEachIndexed { index, song ->
            if (best.size < limit) {
                best += IndexedValue(index, song)
            } else if (ordered.compare(song, requireNotNull(best.peek()).value) < 0) {
                best.poll()
                best += IndexedValue(index, song)
            }
        }
        return best.sortedWith(stableOrder).map { it.value }
    }
}

private data class ResolutionContext(
    val favoriteSongIds: Set<Long>,
    val playCounts: Map<Long, Int>,
    val nowMs: Long,
)

private class NormalizedSong(
    val song: Song,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val normalizedAlbum: String,
    val normalizedGenre: String,
    val normalizedAudioFormat: String,
    val normalizedFileExtension: String,
    val normalizedLibraryPath: String,
) {
    companion object {
        inline fun create(
            song: Song,
            needs: NormalizationNeeds,
            normalizeMetadata: (String) -> String = String::normalizeSmartText,
        ): NormalizedSong {
            val hasFileFormat = needs.fileFormat
            return NormalizedSong(
                song = song,
                normalizedTitle = song.title.takeIf { needs.title }?.normalizeSmartText().orEmpty(),
                normalizedArtist = if (needs.artist) {
                    normalizeMetadata(song.albumArtist?.takeIf(String::isNotBlank) ?: song.artist)
                } else "",
                normalizedAlbum = if (needs.album) normalizeMetadata(song.album) else "",
                normalizedGenre = if (needs.genre) normalizeMetadata(song.genre) else "",
                normalizedAudioFormat = song.audioFormat.takeIf { hasFileFormat }?.lowercase(Locale.ROOT).orEmpty(),
                normalizedFileExtension = song.fileName
                    .takeIf { hasFileFormat }
                    ?.substringAfterLast('.', "")
                    ?.lowercase(Locale.ROOT)
                    .orEmpty(),
                normalizedLibraryPath = song.libraryPath
                    ?.takeIf { needs.folder }
                    ?.normalizeSmartText()
                    .orEmpty(),
            )
        }
    }
}

private data class PreparedSmartPlaylist(
    val source: SmartPlaylist,
    val countOnly: Boolean = false,
    val rules: List<PreparedSmartPlaylistRule> = source.rules.map(::PreparedSmartPlaylistRule),
) {
    val shuffleAll = source.sort.field == SmartPlaylistSortField.Random && rules.isEmpty() &&
        source.builtInType != BuiltInSmartPlaylistType.RecentlyAdded
    val usesFavorites = rules.any { it.source is SmartPlaylistRule.FavoriteIs }
    val usesCounts = !countOnly && source.sort.field == SmartPlaylistSortField.PlayCount || rules.any { it.source is SmartPlaylistRule.PlayCount }
    val hasFileFormatRule = rules.any { it.source is SmartPlaylistRule.FileFormatIs }
    val hasFolderRule = rules.any { it.source is SmartPlaylistRule.FolderContains }
    val needsNormalizedTitle = !countOnly && source.sort.field != SmartPlaylistSortField.Random ||
        rules.any { it.source is SmartPlaylistRule.TitleContains }
    val needsNormalizedArtist = !countOnly && source.sort.field == SmartPlaylistSortField.Artist ||
        rules.any { it.source is SmartPlaylistRule.ArtistContains }
    val needsNormalizedAlbum = !countOnly && source.sort.field == SmartPlaylistSortField.Album ||
        rules.any { it.source is SmartPlaylistRule.AlbumContains }
    val needsNormalizedGenre = !countOnly && source.sort.field == SmartPlaylistSortField.Genre ||
        rules.any { it.source is SmartPlaylistRule.GenreMatches }
    val normalizationNeeds = NormalizationNeeds(
        title = needsNormalizedTitle,
        artist = needsNormalizedArtist,
        album = needsNormalizedAlbum,
        genre = needsNormalizedGenre,
        fileFormat = hasFileFormatRule,
        folder = hasFolderRule,
    )
}

private data class NormalizationNeeds(
    val title: Boolean = false,
    val artist: Boolean = false,
    val album: Boolean = false,
    val genre: Boolean = false,
    val fileFormat: Boolean = false,
    val folder: Boolean = false,
) {
    operator fun plus(other: NormalizationNeeds): NormalizationNeeds = NormalizationNeeds(
        title = title || other.title,
        artist = artist || other.artist,
        album = album || other.album,
        genre = genre || other.genre,
        fileFormat = fileFormat || other.fileFormat,
        folder = folder || other.folder,
    )
}

private data class PreparedSmartPlaylistRule(
    val source: SmartPlaylistRule,
) {
    val normalizedText: String = when (val rule = source) {
        is SmartPlaylistRule.TitleContains -> rule.query.normalizeSmartText()
        is SmartPlaylistRule.ArtistContains -> rule.query.normalizeSmartText()
        is SmartPlaylistRule.AlbumContains -> rule.query.normalizeSmartText()
        is SmartPlaylistRule.GenreMatches -> rule.query.normalizeSmartText()
        is SmartPlaylistRule.FileFormatIs -> rule.extension.trim().trimStart('.').lowercase(Locale.ROOT)
        is SmartPlaylistRule.FolderContains -> rule.query.normalizeSmartText()
        is SmartPlaylistRule.FavoriteIs,
        is SmartPlaylistRule.DurationBetween,
        is SmartPlaylistRule.PlayCount,
        -> ""
    }
}

private fun String.containsNormalized(
    normalizedQuery: String,
    negate: Boolean,
): Boolean {
    val matched = normalizedQuery.isBlank() || contains(normalizedQuery)
    return if (negate) !matched else matched
}

private fun String.matchesTextRule(
    normalizedQuery: String,
    mode: TextRuleMode,
): Boolean {
    if (normalizedQuery.isBlank()) return true
    return when (mode) {
        TextRuleMode.Is -> this == normalizedQuery
        TextRuleMode.IsNot -> this != normalizedQuery
        TextRuleMode.Contains -> contains(normalizedQuery)
        TextRuleMode.DoesNotContain -> !contains(normalizedQuery)
    }
}

internal fun String.normalizeSmartText(): String {
    val text = trim().lowercase(Locale.ROOT)
    for (index in text.indices) {
        val char = text[index]
        val repeatedSpace = char == ' ' && index > 0 && text[index - 1] == ' '
        if (repeatedSpace || char != ' ' && (char.isWhitespace() || char == '\u0085')) {
            return text.replace(SmartWhitespaceRegex, " ")
        }
    }
    return text
}

private val SmartWhitespaceRegex = Regex("\\s+")

private fun stableRandomKey(
    playlistId: Long,
    songId: Long,
): Long {
    var value = playlistId xor (songId * -7046029254386353131L)
    value = value xor (value ushr 33)
    value *= -4417276706812531889L
    value = value xor (value ushr 29)
    return if (value == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(value)
}

private fun nextWindowChange(seconds: Long, now: Long): Long {
    if (seconds <= 0L) return Long.MAX_VALUE
    val added = if (seconds > Long.MAX_VALUE / 1000) Long.MAX_VALUE else seconds * 1000
    val enter = added - RecentlyAddedWindowMs
    if (now < enter) return enter
    if (added >= Long.MAX_VALUE - RecentlyAddedWindowMs) return Long.MAX_VALUE
    val leave = added + RecentlyAddedWindowMs + 1
    return if (now < leave) leave else Long.MAX_VALUE
}

private fun isWithinRecentlyAddedWindow(
    dateAddedSeconds: Long,
    nowMs: Long,
): Boolean {
    if (dateAddedSeconds <= 0L) return false
    val addedMs = if (dateAddedSeconds > Long.MAX_VALUE / 1_000L) {
        Long.MAX_VALUE
    } else {
        dateAddedSeconds * 1_000L
    }
    if (addedMs >= nowMs) {
        return boundedTimeDistance(addedMs, nowMs) <= RecentlyAddedWindowMs
    }
    return boundedTimeDistance(nowMs, addedMs) <= RecentlyAddedWindowMs
}

private fun boundedTimeDistance(later: Long, earlier: Long): Long {
    if (earlier < 0L && later > Long.MAX_VALUE + earlier) return Long.MAX_VALUE
    return later - earlier
}
