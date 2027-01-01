package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.metadata.Chapter
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.domain.model.AudiobookChapter
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.core.backend.BackendEvent
import elovaire.music.droidbeauty.app.core.backend.BackendEventSink
import elovaire.music.droidbeauty.app.core.backend.LogcatBackendEventSink
import elovaire.music.droidbeauty.app.core.backend.emitLazy
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import java.io.IOException
import java.util.LinkedHashMap
import kotlin.math.min

internal interface AudiobookChapterReader {
    suspend fun chapters(song: Song): List<AudiobookChapter>

    suspend fun expandedParts(parts: List<AudiobookPart>): List<AudiobookPart> = expandParts(parts)

    fun onMemoryPressure(pressure: MemoryPressure) = Unit
}

private suspend fun AudiobookChapterReader.expandParts(parts: List<AudiobookPart>): List<AudiobookPart> {
    return buildList {
        parts.forEach { part ->
            val chapters = chapters(part.song)
            if (chapters.isEmpty()) {
                add(if (part.number == size + 1) part else part.copy(number = size + 1))
            } else {
                chapters.forEach { chapter ->
                    add(
                        AudiobookPart(
                            song = part.song,
                            number = size + 1,
                            titleOverride = chapter.title,
                            startMs = chapter.startMs,
                            endMs = chapter.endMs,
                        ),
                    )
                }
            }
        }
    }
}

internal data class ChapterAccess(
    val source: Long,
    val credentials: Long,
    val network: Long,
    val permitted: Boolean,
)

@UnstableApi
internal class Media3AudiobookChapterReader(
    private val dataSourceFactory: DataSource.Factory,
    private val extractorsFactory: ExtractorsFactory = DefaultExtractorsFactory(),
    private val backendEventSink: BackendEventSink = LogcatBackendEventSink,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO),
    private val access: (Song) -> ChapterAccess? = { null },
) : AudiobookChapterReader {
    private val cache = LinkedHashMap<ChapterCacheKey, List<AudiobookChapter>>(CACHE_SIZE, 0.75f, true)
    private var cachedRows = 0
    private class Pending(val task: Deferred<List<AudiobookChapter>>, var waiters: Int = 0)
    private val pending = mutableMapOf<ChapterCacheKey, Pending>()
    // Each probe can hold a provider stream, extractor buffers and a network connection.
    private val probeSlots = Semaphore(2)
    private var expansion: Expansion? = null
    private var generation = 0L

    private class Expansion(
        val parts: List<AudiobookPart>,
        val keys: List<ChapterCacheKey>,
        val rows: List<AudiobookPart>,
    )

    override fun onMemoryPressure(pressure: MemoryPressure) {
        if (pressure == MemoryPressure.Normal) return
        synchronized(cache) {
            generation++
            cache.clear()
            cachedRows = 0
            expansion = null
        }
    }

    private fun key(song: Song) = ChapterCacheKey(song.uri.toString(), song.durationMs, song.dateModifiedSeconds, access(song))

    override suspend fun expandedParts(parts: List<AudiobookPart>): List<AudiobookPart> = withContext(Dispatchers.IO) {
        val keys = parts.map { key(it.song) }
        val previous = synchronized(cache) { expansion }
        if (previous?.parts == parts && previous.keys == keys) return@withContext previous.rows
        val rows = expandParts(parts)
        coroutineContext.ensureActive()
        if (parts.indices.any { keys[it] != key(parts[it].song) }) return@withContext parts
        synchronized(cache) {
            if (keys.size <= CACHE_SIZE && rows.size <= MAX_CACHED_ROWS && keys.all(cache::containsKey)) {
                expansion = Expansion(parts.toList(), keys, rows)
            }
        }
        rows
    }

    override suspend fun chapters(song: Song): List<AudiobookChapter> = withContext(Dispatchers.IO) {
        val cacheKey = key(song)
        if (cacheKey.access?.permitted == false) return@withContext emptyList()
        val shared = synchronized(cache) {
            cache[cacheKey]?.let {
                recordDiagnostics(result = "cache_hit", chapterCount = it.size)
                return@withContext it
            }
            pending.getOrPut(cacheKey) {
                val revision = generation
                Pending(scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                    probeSlots.withPermit {
                        coroutineContext.ensureActive()
                        if (key(song) == cacheKey) readChapters(song, cacheKey, revision) else emptyList()
                    }
                })
            }.also { it.waiters++ }
        }
        try {
            val result = shared.task.await()
            if (key(song) == cacheKey) result else emptyList()
        } finally {
            val cancel = synchronized(cache) {
                shared.waiters--
                if (shared.waiters == 0 || shared.task.isCompleted) pending.remove(cacheKey, shared)
                shared.waiters == 0 && !shared.task.isCompleted
            }
            if (cancel) shared.task.cancel()
        }
    }

    private suspend fun cacheChapters(cacheKey: ChapterCacheKey, revision: Long, result: List<AudiobookChapter>) {
        val context = coroutineContext
        synchronized(cache) {
            context.ensureActive()
            if (revision == generation && pending[cacheKey]?.task === context[kotlinx.coroutines.Job]) {
                cachedRows -= cache.put(cacheKey, result)?.size ?: 0
                cachedRows += result.size
                while (cache.size > CACHE_SIZE || cachedRows > MAX_CACHED_ROWS) {
                    cachedRows -= cache.remove(cache.keys.first())!!.size
                }
            }
        }
    }

    private suspend fun readChapters(song: Song, cacheKey: ChapterCacheKey, revision: Long): List<AudiobookChapter> {
        var dataSource: DataSource? = null
        var extractors = emptyArray<Extractor>()
        var cacheResult = false
        var sniffFailed = false
        var result = emptyList<AudiobookChapter>()
        return try {
            dataSource = dataSourceFactory.createDataSource()
            val totalLength = dataSource.open(DataSpec(song.uri))
            var input = DefaultExtractorInput(dataSource, 0L, totalLength)
            extractors = extractorsFactory.createExtractors(song.uri, dataSource.responseHeaders)
            val selectedExtractor = extractors.firstOrNull { candidate ->
                coroutineContext.ensureActive()
                input.resetPeekPosition()
                try {
                    candidate.sniff(input)
                } catch (_: IOException) {
                    sniffFailed = true
                    false
                }
            }
            ?: run {
                cacheResult = !sniffFailed
                recordDiagnostics(result = "no_chapters", chapterCount = 0)
                return emptyList()
            }
            input.resetPeekPosition()
            val output = ChapterExtractorOutput()
            selectedExtractor.init(output)
            selectedExtractor.seek(0L, 0L)
            val positionHolder = PositionHolder()
            var probeIterations = 0
            var lastSeek = -1L
            while (!output.audioFormatCaptured && probeIterations++ < MAX_PROBE_ITERATIONS) {
                coroutineContext.ensureActive()
                when (selectedExtractor.read(input, positionHolder)) {
                    Extractor.RESULT_CONTINUE -> Unit
                    Extractor.RESULT_END_OF_INPUT -> break
                    Extractor.RESULT_SEEK -> {
                        val position = positionHolder.position
                        if (position < 0L || (position == lastSeek && input.position == position)) {
                            throw IOException("Invalid or stalled chapter seek")
                        }
                        if (key(song) != cacheKey) return emptyList()
                        lastSeek = position
                        closeDataSource(dataSource)
                        dataSource = null
                        dataSource = dataSourceFactory.createDataSource()
                        dataSource.open(DataSpec(song.uri, position, C.LENGTH_UNSET.toLong()))
                        input = DefaultExtractorInput(dataSource, position, totalLength)
                    }
                    else -> break
                }
            }
            if (!output.audioFormatCaptured && probeIterations >= MAX_PROBE_ITERATIONS) {
                recordDiagnostics(result = "budget_exhausted", chapterCount = 0, errorType = "ProbeBudget")
                return emptyList()
            }
            result = output.chapters(song.durationMs)
            cacheResult = true
            recordDiagnostics(result = if (result.isEmpty()) "no_chapters" else "chapters_found", chapterCount = result.size)
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            recordDiagnostics(result = "io_failure", chapterCount = 0, errorType = "IOException")
            emptyList()
        } catch (_: RuntimeException) {
            recordDiagnostics(result = "runtime_failure", chapterCount = 0, errorType = "RuntimeException")
            emptyList()
        } finally {
            extractors.forEach(::releaseExtractor)
            closeDataSource(dataSource)
            if (cacheResult && result.size <= MAX_CACHED_ROWS && key(song) == cacheKey) {
                cacheChapters(cacheKey, revision, result)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun releaseExtractor(extractor: Extractor?) {
        try {
            extractor?.release()
        } catch (failure: RuntimeException) {
            recordDiagnostics(result = "cleanup_failure", chapterCount = 0, errorType = failure::class.simpleName)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun closeDataSource(dataSource: DataSource?) {
        try {
            dataSource?.close()
        } catch (failure: IOException) {
            recordDiagnostics(result = "cleanup_failure", chapterCount = 0, errorType = failure::class.simpleName)
        } catch (failure: RuntimeException) {
            recordDiagnostics(result = "cleanup_failure", chapterCount = 0, errorType = failure::class.simpleName)
        }
    }

    private fun recordDiagnostics(result: String, chapterCount: Int, errorType: String? = null) {
        backendEventSink.emitLazy {
            BackendEvent.AudiobookChapterRead(
                fields = mapOf(
                    "result" to result,
                    "chapter_count" to chapterCount.toString(),
                    "duration_known" to "true",
                ) + errorType?.let { mapOf("error_type" to it) }.orEmpty(),
            )
        }
    }

    private companion object {
        data class ChapterCacheKey(
            val uri: String,
            val durationMs: Long,
            val dateModifiedSeconds: Long?,
            val access: ChapterAccess?,
        )

        const val MAX_CACHED_ROWS = 4096
        const val CACHE_SIZE = 64
        const val MAX_PROBE_ITERATIONS = 20_000
    }
}

@UnstableApi
internal class ChapterExtractorOutput : ExtractorOutput {
    private val trackOutputs = linkedMapOf<Int, ChapterTrackOutput>()
    private var audioTracks = 0

    val audioFormatCaptured: Boolean get() = audioTracks > 0

    override fun track(id: Int, type: Int): TrackOutput = trackOutputs.getOrPut(id) {
        ChapterTrackOutput { audio -> audioTracks += if (audio) 1 else -1 }
    }

    override fun endTracks() = Unit

    override fun seekMap(seekMap: SeekMap) = Unit

    fun chapters(durationMs: Long): List<AudiobookChapter> {
        val candidates = trackOutputs.values
            .asSequence()
            .filter { it.isAudio }
            .flatMap { it.format?.metadata?.getEntriesOfType(Chapter::class.java).orEmpty().asSequence() }
            .filterNot(Chapter::isHidden)
            .mapNotNull { chapter ->
                val startMs = chapter.startTimeMs.takeUnless { it == C.TIME_UNSET }?.coerceAtLeast(0L)
                    ?: return@mapNotNull null
                if (durationMs > 0L && startMs >= durationMs) return@mapNotNull null
                ChapterCandidate(
                    title = chapter.title?.value?.trim().orEmpty(),
                    startMs = startMs,
                    endMs = chapter.endTimeMs.takeUnless { it == C.TIME_UNSET }
                        ?.takeIf { it > startMs }
                )
            }
            .sortedBy(ChapterCandidate::startMs)
            .distinctBy(ChapterCandidate::startMs)
            .toList()
        return candidates.mapIndexedNotNull { index, chapter ->
            val nextStartMs = candidates.getOrNull(index + 1)?.startMs
            val durationEndMs = durationMs.takeIf { it > chapter.startMs }
            val knownEndMs = if (nextStartMs != null && durationEndMs != null) {
                min(nextStartMs, durationEndMs)
            } else {
                nextStartMs ?: durationEndMs
            }
            val endMs = chapter.endMs
                ?.let { declaredEndMs -> knownEndMs?.let { min(declaredEndMs, it) } ?: declaredEndMs }
                ?: knownEndMs
                ?: return@mapIndexedNotNull null
            if (endMs <= chapter.startMs) return@mapIndexedNotNull null
            AudiobookChapter(
                title = chapter.title.ifBlank { "Chapter ${index + 1}" },
                startMs = chapter.startMs,
                endMs = endMs,
            )
        }
    }

    private data class ChapterCandidate(
        val title: String,
        val startMs: Long,
        val endMs: Long?,
    )
}

@UnstableApi
internal class ChapterTrackOutput(private val audioChanged: (Boolean) -> Unit = {}) : TrackOutput by DiscardingTrackOutput() {
    var format: Format? = null
        private set

    val isAudio: Boolean
        get() = format?.sampleMimeType?.startsWith("audio/") == true

    override fun format(format: Format) {
        val wasAudio = isAudio
        this.format = format
        if (isAudio != wasAudio) audioChanged(isAudio)
    }
}
