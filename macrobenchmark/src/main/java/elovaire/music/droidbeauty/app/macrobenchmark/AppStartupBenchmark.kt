package elovaire.music.droidbeauty.app.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.benchmark.traceprocessor.TraceProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalMetricApi::class)
class AppStartupBenchmark : BenchmarkFixtureOwner() {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartup() {
        assumeMacrobenchmarksEnabled()
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = startupMetrics(),
            compilationMode = CompilationMode.None(),
            startupMode = StartupMode.COLD,
            iterations = benchmarkIterations(),
            setupBlock = {
                grantMediaPermission()
                pressHome()
            },
        ) {
            startActivityAndWait()
            waitForAppVisible()
            waitForHomeNavigation()
        }
    }

    @Test
    fun warmStartup() {
        assumeMacrobenchmarksEnabled()
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = startupMetrics(),
            compilationMode = CompilationMode.None(),
            startupMode = StartupMode.WARM,
            iterations = benchmarkIterations(),
            setupBlock = {
                grantMediaPermission()
                pressHome()
            },
        ) {
            startActivityAndWait()
            waitForAppVisible()
            waitForHomeNavigation()
        }
    }

    @Test
    fun coldStartupWithBaselineProfile() {
        assumeMacrobenchmarksEnabled()
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = startupMetrics(),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.Require,
            ),
            startupMode = StartupMode.COLD,
            iterations = benchmarkIterations(),
            setupBlock = {
                grantMediaPermission()
                pressHome()
            },
        ) {
            startActivityAndWait()
            waitForAppVisible()
            waitForHomeNavigation()
        }
    }

    @Test
    fun commonInteractionFrameTiming() {
        assumeMacrobenchmarksEnabled()
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = diagnosticFrameMetrics(),
            compilationMode = CompilationMode.None(),
            startupMode = StartupMode.WARM,
            iterations = benchmarkIterations(),
            setupBlock = {
                grantMediaPermission()
                pressHome()
                startActivityAndWait()
                waitForAppVisible()
            },
        ) {
            homeJourney()
            topLevelNavigationJourney()
            searchJourney()
            playerJourney()
            routeOpenBackJourney()
        }
    }

    @Test
    fun commonInteractionFrameTimingWithBaselineProfile() {
        assumeMacrobenchmarksEnabled()
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = diagnosticFrameMetrics(),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.Require,
            ),
            startupMode = StartupMode.WARM,
            iterations = benchmarkIterations(),
            setupBlock = {
                grantMediaPermission()
                pressHome()
                startActivityAndWait()
                waitForAppVisible()
            },
        ) {
            homeJourney()
            topLevelNavigationJourney()
            searchJourney()
            playerJourney()
            routeOpenBackJourney()
        }
    }

    private fun diagnosticFrameMetrics() = frameTimingMetrics() + listOf(
        TraceSectionMetric(
            sectionName = "route_change",
            mode = TraceSectionMetric.Mode.Count,
            label = "route_change_count",
        ),
        RouteNextFrameMetric(),
    ) + BACKEND_TRACE_SECTIONS.flatMap { section ->
        buildList {
            add(
                TraceSectionMetric(
                    sectionName = section,
                    mode = TraceSectionMetric.Mode.Count,
                    label = "trace_${section}_count",
                ),
            )
            if (section in DURATION_TRACE_SECTIONS) {
                add(
                    TraceSectionMetric(
                        sectionName = section,
                        mode = TraceSectionMetric.Mode.Sum,
                        label = "trace_${section}_duration_ms",
                    ),
                )
            }
        }
    }

    private fun startupMetrics() = listOf(StartupTimingMetric()) + STARTUP_TRACE_SECTIONS.flatMap { section ->
        listOf(
            TraceSectionMetric(
                sectionName = section,
                mode = TraceSectionMetric.Mode.Count,
                label = "startup_trace_${section}_count",
            ),
            TraceSectionMetric(
                sectionName = section,
                mode = TraceSectionMetric.Mode.Sum,
                label = "startup_trace_${section}_duration_ms",
            ),
        )
    }

    private companion object {
        val STARTUP_TRACE_SECTIONS = listOf(
            "app_container_create",
            "app_foreground_tracker_init",
            "portable_settings_restore",
            "app_services_init",
            "playback_player_create",
            "network_services_start",
            "deferred_app_start",
            "deferred_startup",
        )
        val DURATION_TRACE_SECTIONS = setOf(
            "library_refresh_scan",
            "library_prepare_content",
            "library_diff",
            "library_snapshot_persist",
            "library_room_index_commit",
            "mediastore_discovery",
            "mediastore_query_full",
            "mediastore_query_delta",
            "mediastore_metadata_enrichment",
            "network_source_list",
            "network_metadata_enrichment",
            "artwork_remote_fetch",
            "artwork_decode",
        )
        val BACKEND_TRACE_SECTIONS = listOf(
            "library_refresh_scan",
            "library_prepare_content",
            "library_diff",
            "library_snapshot_persist",
            "library_room_index_commit",
            "mediastore_discovery",
            "mediastore_query_full",
            "mediastore_query_delta",
            "mediastore_metadata_enrichment",
            "network_source_list",
            "network_metadata_enrichment",
            "lyrics_cache_read",
            "lyrics_cache_write",
            "settings_backup_checkpoint",
            "user_recovery_checkpoint",
            "artwork_remote_fetch",
            "artwork_decode",
            "artwork_disk_commit",
        )
    }
}

@OptIn(ExperimentalMetricApi::class)
private class RouteNextFrameMetric : TraceMetric() {
    override fun getMeasurements(
        captureInfo: CaptureInfo,
        traceSession: TraceProcessor.Session,
    ): List<Measurement> {
        val timings = traceSession.query(
            """
            WITH frames AS (
                SELECT track_id, ts, dur FROM slice
                WHERE name LIKE 'Choreographer#doFrame%'
                  AND name NOT LIKE 'Choreographer#doFrame - resynced to%'
                  AND dur > 0
            )
            SELECT (
                SELECT f.ts + f.dur - s.ts FROM frames f
                WHERE f.track_id = s.track_id AND f.ts >= s.ts
                ORDER BY f.ts LIMIT 1
            ) AS latency_ns
            FROM slice s
            JOIN thread_track t ON s.track_id = t.id
            JOIN thread USING (utid)
            JOIN process USING (upid)
            WHERE s.name = 'route_change' AND process.name = '${captureInfo.targetPackageName}'
            """.trimIndent(),
        ).map { checkNotNull(it.nullableLong("latency_ns")) { "Missing UI frame after route change" } }.toList()
        check(timings.isNotEmpty()) { "No route changes captured" }
        return listOf(
            Measurement("route_next_frame_msCount", timings.size.toDouble()),
            Measurement("route_next_frame_msSumMs", timings.sum() / 1_000_000.0),
        )
    }
}
