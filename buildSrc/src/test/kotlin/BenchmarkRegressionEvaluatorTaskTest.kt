import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BenchmarkRegressionEvaluatorTaskTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun scenarioIterationsRemainScopedWhenResultsAreSplitAcrossFiles() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        val context = mapOf("model" to "test-device", "fingerprint" to "test-build")
        fun benchmark(name: String, iterations: Int) = mapOf(
            "className" to "ExampleBenchmark",
            "name" to name,
            "repeatIterations" to iterations,
            "metrics" to mapOf("timeToInitialDisplayMs" to mapOf("median" to 10.0)),
        )
        fun write(directory: File, file: String, benchmarks: List<Map<String, Any>>) {
            File(directory, file).writeText(JsonOutput.toJson(mapOf("context" to context, "benchmarks" to benchmarks)))
        }
        write(baseline, "combined.json", listOf(benchmark("cold", 5), benchmark("warm", 7)))
        write(current, "cold.json", listOf(benchmark("cold", 5)))
        write(current, "warm.json", listOf(benchmark("warm", 7)))
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        task.evaluate()

        write(current, "cold.json", listOf(benchmark("cold", 7)))
        write(current, "warm.json", listOf(benchmark("warm", 5)))
        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("changed metric set"))
    }

    @Test
    fun rejectsRegressionInMacrobenchmarkMedian() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        writeBenchmark(baseline, 10.0)
        writeBenchmark(current, 14.0)
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("gfxFrameTime90thPercentileMs"))
    }

    @Test
    fun recordsNamedMetricMediansInsteadOfIndividualRuns() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        writeBenchmark(baseline, 10.0)
        writeBenchmark(current, 11.0)
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        val summary = File(temporaryFolder.root, "summary.json")
        task.comparisonSummaryFile.set(summary)

        task.evaluate()

        val result = JsonSlurper().parse(summary) as Map<*, *>
        val observations = result["observations"] as List<*>
        val frame = observations.filterIsInstance<Map<*, *>>().single {
            it["metric"].toString().endsWith("gfxFrameTime90thPercentileMs")
        }
        assertEquals("interaction", frame["scenario"])
        assertEquals(10.0, (frame["baseline"] as Number).toDouble(), 0.0)
        assertEquals(11.0, (frame["current"] as Number).toDouble(), 0.0)
        assertTrue(observations.none { it.toString().contains("runs[") })
    }

    @Test
    fun matchesBenchmarkScenariosRegardlessOfResultOrder() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        fun write(directory: File, names: List<String>) {
            val benchmarks = names.map { name ->
                mapOf("className" to "ExampleBenchmark", "name" to name, "metrics" to mapOf(
                    "timeToInitialDisplayMs" to mapOf("median" to if (name == "cold") 100.0 else 20.0),
                ))
            }
            File(directory, "benchmark.json").writeText(JsonOutput.toJson(mapOf(
                "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
                "benchmarks" to benchmarks,
            )))
        }
        write(baseline, listOf("cold", "warm"))
        write(current, listOf("warm", "cold"))
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        task.evaluate()
    }

    @Test
    fun rejectsResultsContainingOnlyHarnessRuntime() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        val result = mapOf(
            "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
            "benchmarks" to listOf(mapOf("className" to "ExampleBenchmark", "name" to "interaction",
                "totalRunTimeNs" to 1_000_000L, "metrics" to emptyMap<String, Any>())),
        )
        listOf(baseline, current).forEach { File(it, "benchmark.json").writeText(JsonOutput.toJson(result)) }
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("no recognized metric samples"))
    }

    @Test
    fun rejectsAnyResultWithoutCompleteDeviceIdentityEvenWhenAnotherIsCompatible() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        fun write(directory: File, name: String, context: Map<String, String>) {
            val result = mapOf(
                "context" to context,
                "benchmarks" to listOf(mapOf("className" to "ExampleBenchmark", "name" to name,
                    "metrics" to mapOf("timeToInitialDisplayMs" to mapOf("median" to 10.0)))),
            )
            File(directory, "$name.json").writeText(JsonOutput.toJson(result))
        }
        listOf(baseline, current).forEach { directory ->
            write(directory, "valid", mapOf("model" to "test-device", "fingerprint" to "test-build"))
            write(directory, "missing-device", mapOf("iterations" to "5"))
        }
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("device"))
    }

    @Test
    fun reportsChangedTraceWorkloadSeparatelyFromPerformanceRegression() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        fun write(directory: File, count: Int) {
            val metrics = mapOf(
                "trace_library_refresh_scan_countCount" to mapOf("median" to count),
                "trace_library_refresh_scan_duration_msCount" to mapOf("median" to count),
                "trace_library_refresh_scan_duration_msSumMs" to mapOf("median" to count * 10.0),
                "gfxFrameTotalCount" to mapOf("median" to count * 1000),
            )
            File(directory, "benchmark.json").writeText(JsonOutput.toJson(mapOf(
                "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
                "benchmarks" to listOf(mapOf("className" to "ExampleBenchmark", "name" to "interaction", "metrics" to metrics)),
            )))
        }
        write(baseline, 1)
        write(current, 2)
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        val summary = File(temporaryFolder.root, "summary.json")
        task.comparisonSummaryFile.set(summary)

        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("workload"))
        val result = JsonSlurper().parse(summary) as Map<*, *>
        val observations = (result["observations"] as List<*>).filterIsInstance<Map<*, *>>()
        assertEquals("WORKLOAD_MISMATCH", observations.single { it["metric"].toString().endsWith("duration_msSumMs") }["classification"])
        assertEquals("DIAGNOSTIC", observations.single { it["metric"].toString().endsWith("gfxFrameTotalCount") }["classification"])
    }

    @Test
    fun rejectsDifferentTraceWorkloadDistributionsWithEqualMedians() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        fun write(directory: File, runs: List<Int>) {
            val metrics = mapOf(
                "trace_library_refresh_scan_duration_msCount" to mapOf("median" to 2, "runs" to runs),
                "trace_library_refresh_scan_duration_msSumMs" to mapOf("median" to 10.0),
            )
            File(directory, "benchmark.json").writeText(JsonOutput.toJson(mapOf(
                "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
                "benchmarks" to listOf(mapOf("className" to "ExampleBenchmark", "name" to "interaction", "metrics" to metrics)),
            )))
        }
        write(baseline, listOf(0, 2, 2))
        write(current, listOf(2, 0, 2))
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        task.evaluate()
        write(current, listOf(2, 2, 2))
        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("workload"))
        assertTrue(failure.message.orEmpty().contains("runs=[0.0, 2.0, 2.0] -> [2.0, 2.0, 2.0]"))
        val result = JsonSlurper().parse(File(temporaryFolder.root, "summary.json")) as Map<*, *>
        val counts = (result["observations"] as List<*>).filterIsInstance<Map<*, *>>()
            .single { it["metric"].toString().endsWith("Count") }
        assertEquals(listOf(0.0, 2.0, 2.0), (counts["baselineRuns"] as List<*>).map { (it as Number).toDouble() })
    }

    @Test
    fun comparesNamedMacrobenchmarkMetricsWithoutRecognizedKeywords() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        fun write(directory: File, routes: Int, searchDuration: Double) {
            val metrics = mapOf(
                "route_change_countCount" to mapOf("median" to routes),
                "search_query_full_sum_msSumMs" to mapOf("median" to searchDuration),
                "gfxFrameTime90thPercentileMs" to mapOf("median" to 10.0),
            )
            File(directory, "benchmark.json").writeText(JsonOutput.toJson(mapOf(
                "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
                "benchmarks" to listOf(mapOf("className" to "ExampleBenchmark", "name" to "interaction", "metrics" to metrics)),
            )))
        }
        write(baseline, routes = 2, searchDuration = 10.0)
        write(current, routes = 2, searchDuration = 14.0)
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("search_query_full_sum_msSumMs"))
        write(current, routes = 3, searchDuration = 10.0)
        val routeFailure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(routeFailure.message.orEmpty().contains("route_change_countCount"))
    }

    @Test
    fun treatsArtworkDecodeCountsAsMeasuredWorkRatherThanAWorkloadIdentity() {
        val baseline = temporaryFolder.newFolder("baseline")
        val current = temporaryFolder.newFolder("current")
        fun write(directory: File, median: Int, runs: List<Int>) {
            val metrics = mapOf(
                "route_change_countCount" to mapOf("median" to 19, "runs" to listOf(19, 19, 19)),
                "trace_artwork_decode_countCount" to mapOf("median" to median, "runs" to runs),
                "trace_artwork_decode_duration_msCount" to mapOf("median" to median, "runs" to runs),
                "trace_artwork_decode_duration_msSumMs" to mapOf("median" to 500.0),
            )
            File(directory, "benchmark.json").writeText(JsonOutput.toJson(mapOf(
                "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
                "benchmarks" to listOf(mapOf("className" to "ExampleBenchmark", "name" to "interaction", "metrics" to metrics)),
            )))
        }
        write(baseline, 100, listOf(98, 100, 101))
        write(current, 101, listOf(99, 101, 102))
        val project = ProjectBuilder.builder().withProjectDir(temporaryFolder.root).build()
        val task = project.tasks.register("regression", BenchmarkRegressionEvaluatorTask::class.java).get()
        task.baselineResultsDir.set(baseline)
        task.currentResultsDir.set(current)
        task.repositoryPath.set(temporaryFolder.root.absolutePath)
        task.comparisonSummaryFile.set(File(temporaryFolder.root, "summary.json"))

        task.evaluate()
        write(current, 140, listOf(139, 140, 141))
        val failure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(failure.message.orEmpty().contains("hard regression"))
        assertTrue(failure.message.orEmpty().contains("trace_artwork_decode_countCount"))
        write(baseline, 0, listOf(0, 0, 0))
        write(current, 1, listOf(1, 1, 1))
        val newWorkFailure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(newWorkFailure.message.orEmpty().contains("workload"))
        write(current, 0, listOf(0, 0, 3))
        val intermittentWorkFailure = assertThrows(IllegalStateException::class.java) { task.evaluate() }
        assertTrue(intermittentWorkFailure.message.orEmpty().contains("workload"))
    }

    private fun writeBenchmark(directory: File, median: Double) {
        val benchmark = mapOf(
            "context" to mapOf("model" to "test-device", "fingerprint" to "test-build"),
            "benchmarks" to listOf(
                mapOf(
                    "className" to "ExampleBenchmark",
                    "name" to "interaction",
                    "totalRunTimeNs" to 1_000_000L,
                    "metrics" to mapOf(
                        "gfxFrameTime90thPercentileMs" to mapOf(
                            "minimum" to median, "maximum" to median, "median" to median, "runs" to listOf(median),
                        ),
                    ),
                ),
            ),
        )
        File(directory, "benchmark.json").writeText(JsonOutput.toJson(benchmark))
    }
}
