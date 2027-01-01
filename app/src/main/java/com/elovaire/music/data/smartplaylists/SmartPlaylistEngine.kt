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
            if (item.rules.isEmpty() && !recent) {
                if (rows != null) return Batch(emptyList(), next, minOf(rows.size, limit))
                for (index in songs.indices) {
                    if (index and 127 == 0) checkActive()
                    if (songs[index].mediaKind == AudioMediaKind.Music && ++count == limit) break
                }
                return Batch(emptyList(), next, count)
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

        private fun normalizedRows(
            prepared: List<PreparedSmartPlaylist>,
            countOnly: Boolean,
            checkActive: () -> Unit,
        ): List<NormalizedSong>? {
            val required = prepared.fold(needs) { acc, item -> acc + item.normalizationNeeds }
            // Full previews scan every row. Reuse this revision across successive keystrokes,
            // but preserve early termination for previews with a result limit.
            val needsRows = if (countOnly) {
                prepared.single().source.limit == null && prepared.single().rules.isNotEmpty()
            } else prepared.any { !it.shuffleAll }
            if (needsRows && (normalized == null || required != needs)) {
                val existing = normalized
                val missing = required - needs
                val metadata = HashMap<String, String>()
                fun row(song: Song, previous: NormalizedSong? = null) =
                    NormalizedSong.create(song, missing, previous) { value ->
                        metadata.getOrPut(value) { value.normalizeSmartText() }
                    }
                normalized = if (existing == null) {
                    buildList {
                        songs.forEachIndexed { index, song ->
                            if (index and 127 == 0) checkActive()
                            if (song.mediaKind == AudioMediaKind.Music) add(row(song))
                        }
                    }
                } else {
                    existing.mapIndexed { index, old ->
                        if (index and 127 == 0) checkActive()
                        row(old.song, old)
                    }
                }
                needs = required
            }
            return normalized.takeIf { needs == required }
        }

        private fun cachedPreview(
            definition: SmartPlaylist,
            context: ResolutionContext,
            checkActive: () -> Unit,
        ): Batch? {
            val cached = previous[definition.id] ?: return null
            val recent = definition.builtInType == BuiltInSmartPlaylistType.RecentlyAdded
            if (cached.prepared.source.copy(limit = definition.limit) != definition ||
                !cached.isCurrent(previousContext, context, recent)
            ) return null
            checkActive()
            val limit = definition.limit?.takeIf { it > 0 } ?: Int.MAX_VALUE
            return Batch(emptyList(), cached.expires, minOf(limit, cached.result.totalMatchedBeforeLimit))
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
            if (countOnly) {
                cachedPreview(definitions.single(), context, checkActive)?.let { return it }
            }
            val prepared = definitions.map { definition ->
                previous[definition.id]?.prepared?.takeIf { !countOnly && it.source == definition }
                    ?: PreparedSmartPlaylist(definition, countOnly = countOnly)
            }
            val rows = normalizedRows(prepared, countOnly, checkActive)
            if (countOnly) return countMatches(prepared.single(), rows, context, checkActive)
            val resolved = prepared.map { item ->
                checkActive()
                val definition = item.source
                val old = previous[definition.id]
                val recent = definition.builtInType == BuiltInSmartPlaylistType.RecentlyAdded
                if (old != null && old.isCurrent(prior, context, recent)) {
                    if (old.prepared === item) return@map old
                    // A shorter limit only needs a prefix of the same stable ordering.
                    val limit = definition.limit
                    if (limit != null && limit in 1..old.result.songs.size &&
                        old.prepared.source.copy(limit = limit) == definition
                    ) {
                        val result = old.result.copy(playlist = definition, songs = old.result.songs.take(limit))
                        return@map Resolved(item, result, old.expires)
                    }
                }
                var next = Long.MAX_VALUE
                val keyed = if (definition.sort.field == SmartPlaylistSortField.Random) {
                    ArrayList<RandomSong>(if (item.shuffleAll) songs.size else 0)
                } else null
                val matched = ArrayList<NormalizedSong>()
                if (item.shuffleAll) {
                    checkNotNull(keyed)
                    songs.forEachIndexed { index, song ->
                        if (index and 127 == 0) checkActive()
                        if (song.mediaKind == AudioMediaKind.Music) keyed.add(RandomSong(song, definition.id))
                    }
                } else {
                    checkNotNull(rows).forEachIndexed { index, row ->
                        if (index and 127 == 0) checkActive()
                        if (recent) next = minOf(next, nextWindowChange(row.song.dateAddedSeconds, nowMs))
                        if (row.matches(item, context)) {
                            if (keyed == null) matched.add(row) else keyed.add(RandomSong(row.song, definition.id))
                        }
                    }
                }
                if (keyed != null) {
                    checkActive()
                    val ordered = shuffled(definition, keyed)
                    return@map Resolved(item, SmartPlaylistResult(definition, ordered, keyed.size), next)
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
            SmartPlaylistSortField.Random -> error("Random playlists are keyed during matching")
        }
        val ordered = if (definition.sort.field == SmartPlaylistSortField.Title) titleOrder else comparator.then(titleOrder)
        return sortedMatches(songs, definition.limit, if (descending) ordered.reversed() else ordered)
            .map(NormalizedSong::song)
    }

    private fun shuffled(definition: SmartPlaylist, keyed: MutableList<RandomSong>): List<Song> {
        val descending = definition.sort.direction == SortDirection.Descending
        return sortedMatches(keyed, definition.limit) { a, b ->
            if (descending) b.key.compareTo(a.key) else a.key.compareTo(b.key)
        }.map(RandomSong::song)
    }

    private class RandomSong(val song: Song, playlistId: Long) {
        val key = stableRandomKey(playlistId, song.id)
    }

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
            previous: NormalizedSong? = null,
            normalizeMetadata: (String) -> String = String::normalizeSmartText,
        ): NormalizedSong {
            val hasFileFormat = needs.fileFormat
            return NormalizedSong(
                song = song,
                normalizedTitle = if (needs.title) song.title.normalizeSmartText() else previous?.normalizedTitle.orEmpty(),
                normalizedArtist = if (needs.artist) {
                    normalizeMetadata(song.albumArtist?.takeIf(String::isNotBlank) ?: song.artist)
                } else previous?.normalizedArtist.orEmpty(),
                normalizedAlbum = if (needs.album) normalizeMetadata(song.album) else previous?.normalizedAlbum.orEmpty(),
                normalizedGenre = if (needs.genre) normalizeMetadata(song.genre) else previous?.normalizedGenre.orEmpty(),
                normalizedAudioFormat = if (hasFileFormat) {
                    song.audioFormat.trim().trimStart('.').lowercase(Locale.ROOT)
                } else previous?.normalizedAudioFormat.orEmpty(),
                normalizedFileExtension = if (hasFileFormat) {
                    song.fileName.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
                } else previous?.normalizedFileExtension.orEmpty(),
                normalizedLibraryPath = if (!needs.folder) previous?.normalizedLibraryPath.orEmpty() else song.libraryPath
                    ?.replace('\\', '/')
                    ?.let { path ->
                        val separator = path.lastIndexOf('/')
                        if (path.length - separator - 1 == song.fileName.length && path.endsWith(song.fileName)) {
                            path.take(separator.coerceAtLeast(0))
                        } else path
                    }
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
    operator fun minus(other: NormalizationNeeds) = NormalizationNeeds(
        title = title && !other.title,
        artist = artist && !other.artist,
        album = album && !other.album,
        genre = genre && !other.genre,
        fileFormat = fileFormat && !other.fileFormat,
        folder = folder && !other.folder,
    )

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
        is SmartPlaylistRule.FolderContains -> rule.query.replace('\\', '/').normalizeSmartText()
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
    val text = trim { it.isWhitespace() || it == '\u0085' }.lowercase(Locale.ROOT)
    for (index in text.indices) {
        val char = text[index]
        if (char in '!'..'~') continue
        if (char == ' ') {
            if (index == 0 || text[index - 1] != ' ') continue
        } else if (!char.isWhitespace() && char != '\u0085') continue
        return buildString(text.length) {
            append(text, 0, index)
            for (position in index until text.length) {
                val next = text[position]
                if (next !in '!'..'~' && (next.isWhitespace() || next == '\u0085')) {
                    if (lastOrNull() != ' ') append(' ')
                } else {
                    append(next)
                }
            }
        }
    }
    return text
}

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
