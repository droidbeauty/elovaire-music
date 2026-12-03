package elovaire.music.droidbeauty.app.data.library

import android.net.Uri
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.audio.DetectedAudioFormat
import kotlin.system.measureNanoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaStoreScanPerformanceInstrumentedTest {
    @Test
    fun preflightReducesAllocationWithoutChangingFilterResults() {
        val filter = LibraryAudioFileFilter(selectedRelativeRoots = setOf("Music"), libraryRootPaths = emptySet())
        val candidates = List(2_000) { index ->
            AudioScanCandidate(
                id = index + 1L,
                uri = Uri.parse("content://media/external/audio/media/${index + 1}"),
                displayName = "track$index.mp3",
                title = "Track $index",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
                mimeType = "audio/mpeg",
                relativePath = if (index % 50 == 0) "Music/Podcasts/" else "Music/Artist/",
                absolutePath = null,
                extension = "mp3",
                isMusic = true,
            )
        }

        fun finalCandidate(candidate: AudioScanCandidate, preflightFormat: DetectedAudioFormat? = null) =
            candidate.copy(
                detectedFormat = preflightFormat
                    ?: AudioScanCandidateMapper.fastDetectedFormat("mp3", candidate.mimeType),
            ).let { finalized ->
                if (candidate.id % 101L == 0L) {
                    finalized.copy(
                        detectedFormat = checkNotNull(finalized.detectedFormat).copy(
                            detectionSucceeded = true,
                            hasVideoTrack = true,
                        ),
                    )
                } else {
                    finalized
                }
            }

        val baseline = {
            candidates.map { candidate ->
                val fast = candidate.copy(
                    detectedFormat = AudioScanCandidateMapper.fastDetectedFormat("mp3", candidate.mimeType),
                )
                val preflight = filter.evaluate(fast)
                if (preflight is AudioFileFilterDecision.Exclude) preflight else filter.evaluate(finalCandidate(candidate))
            }
        }
        val optimized = {
            candidates.map { candidate ->
                val preflight = checkNotNull(MediaStoreScanPreflight.evaluateBeforeContainerDetection(candidate, filter))
                if (preflight.decision is AudioFileFilterDecision.Exclude) {
                    preflight.decision
                } else {
                    val final = finalCandidate(candidate, preflight.candidate.detectedFormat)
                    if (preflight.candidate == final) preflight.decision else filter.evaluate(final)
                }
            }
        }

        assertEquals(baseline(), optimized())
        measurePair(baseline, optimized)
    }

    private fun measurePair(baseline: () -> Any, candidate: () -> Any) {
        repeat(3) {
            baseline()
            candidate()
        }
        val times = Array(2) { mutableListOf<Double>() }
        val allocations = Array(2) { mutableListOf<Long>() }
        repeat(SAMPLE_COUNT) { sample ->
            val order = if (sample % 2 == 0) listOf(0, 1) else listOf(1, 0)
            order.forEach { variant ->
                val before = Debug.getRuntimeStat(ALLOCATED_BYTES_STAT).toLong()
                times[variant] += measureNanoTime {
                    if (variant == 0) baseline() else candidate()
                } / 1_000_000.0
                allocations[variant] += Debug.getRuntimeStat(ALLOCATED_BYTES_STAT).toLong() - before
            }
        }

        val baselineMedian = allocations[0].sorted()[SAMPLE_COUNT / 2]
        val candidateMedian = allocations[1].sorted()[SAMPLE_COUNT / 2]
        Log.i(
            TAG,
            "rows=${ROW_COUNT} baselineMs=${times[0]} candidateMs=${times[1]} " +
                "baselineBytes=${allocations[0]} candidateBytes=${allocations[1]}",
        )
        assertTrue(
            "MediaStore preflight allocation increased: $baselineMedian to $candidateMedian bytes",
            candidateMedian < baselineMedian,
        )
    }

    private companion object {
        const val ROW_COUNT = 2_000
        const val SAMPLE_COUNT = 7
        const val ALLOCATED_BYTES_STAT = "art.gc.bytes-allocated"
        const val TAG = "MediaStoreScanPerformance"
    }
}
