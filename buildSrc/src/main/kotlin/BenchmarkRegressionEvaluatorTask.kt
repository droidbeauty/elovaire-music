import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File
import java.util.Locale
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class BenchmarkRegressionEvaluatorTask : DefaultTask() {
    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val currentResultsDir: DirectoryProperty

    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val baselineResultsDir: DirectoryProperty

    @get:Optional
    @get:Input
    abstract val baselineCommit: Property<String>

    @get:Input
    abstract val repositoryPath: Property<String>

    @get:OutputFile
    abstract val comparisonSummaryFile: RegularFileProperty

    @TaskAction
    fun evaluate() {
        if (!baselineResultsDir.isPresent) {
            writeSummary(
                mapOf(
                    "status" to "SKIPPED",
                    "reason" to "same-device baseline was not configured",
                    "candidateCommit" to currentCommit(),
                    "baselineCommit" to (baselineCommit.orNull ?: "unknown"),
                ),
            )
            logger.lifecycle("Benchmark regression evaluation skipped: set -Papp.benchmarkBaselineDir for a same-device baseline.")
            return
        }

        val currentRoot = currentResultsDir.orNull?.asFile
        check(currentRoot?.isDirectory == true) {
            "Benchmark regression evaluation requires current structured JSON results at " +
                currentResultsDir.orNull?.asFile
        }
        val baselineRoot = baselineResultsDir.orNull?.asFile
        check(baselineRoot?.isDirectory == true) {
            "Benchmark regression evaluation requires a baseline directory at $baselineRoot."
        }
        val currentFiles = jsonFiles(currentRoot)
        val baselineFiles = jsonFiles(baselineRoot)
        check(currentFiles.isNotEmpty()) {
            "Benchmark regression evaluation found no structured JSON results in $currentRoot."
        }
        check(baselineFiles.isNotEmpty()) {
            "Benchmark regression evaluation found no structured JSON results in $baselineRoot."
        }

        val baselineSamples = baselineFiles.flatMap(::readSamples)
        val currentSamples = currentFiles.flatMap(::readSamples)
        check((baselineSamples + currentSamples).all { benchmarkEnvironmentsCompatible(it.environment, it.environment) }) {
            "Benchmark regression evaluation requires a model and build fingerprint for every device result."
        }
        check(currentSamples.distinctBy { it.key to it.environment }.size == currentSamples.size) {
            "Benchmark regression evaluation found duplicate current samples; results are ambiguous."
        }
        check(baselineSamples.distinctBy { it.key to it.environment }.size == baselineSamples.size) {
            "Benchmark regression evaluation found duplicate baseline samples; results are ambiguous."
        }
        val baselineByKey = baselineSamples.associateBy { it.key to it.environment }
        val currentKeys = currentSamples.map { it.key to it.environment }.toSet()
        val baselineKeys = baselineSamples.map { it.key to it.environment }.toSet()
        check(currentKeys == baselineKeys) {
            val missing = (baselineKeys - currentKeys).take(MAX_DIAGNOSTIC_KEYS)
            val unexpected = (currentKeys - baselineKeys).take(MAX_DIAGNOSTIC_KEYS)
            "Benchmark regression evaluation found a changed metric set; " +
                "missing=${missing.joinToString()} unexpected=${unexpected.joinToString()}"
        }
        val observations = currentSamples
            .mapNotNull { current ->
                val baseline = baselineByKey[current.key to current.environment]
                    ?: return@mapNotNull null
                if (!benchmarkEnvironmentsCompatible(current.environment, baseline.environment)) return@mapNotNull null
                current to baseline
            }
        check(observations.isNotEmpty()) {
            "Benchmark regression evaluation found no compatible same-device samples."
        }

        val hardRegressions = mutableListOf<String>()
        val workloadMismatches = mutableListOf<String>()
        val observationsByKey = observations.associateBy { it.first.key to it.first.environment }
        val comparisonRecords = mutableListOf<Map<String, Any>>()
        observations.forEach { (current, baseline) ->
            val metricName = current.metric.substringAfterLast('.')
            // Decode counts are an outcome of scrolling and cache behavior, not a fixed input to
            // the journey. Compare them as costs while retaining strict checks for trace workloads.
            val artworkDecodeMetric = metricName.startsWith("trace_artwork_decode_")
            val traceMetric = !artworkDecodeMetric && (metricName.startsWith("trace_") ||
                metricName.startsWith("startup_trace_") || metricName.startsWith("route_"))
            val associatedCount = if (traceMetric && metricName.endsWith("SumMs")) {
                observationsByKey[current.key.removeSuffix("SumMs") + "Count" to current.environment]
            } else null
            val classification = when {
                metricName == "gfxFrameTotalCount" -> "DIAGNOSTIC"
                artworkDecodeMetric && metricName.endsWith("Count") && baseline.value == 0.0 &&
                    (current.value > 0.0 ||
                        (baseline.runs?.all { it == 0.0 } == true && current.runs?.any { it > 0.0 } == true)) ->
                    "WORKLOAD_MISMATCH"
                traceMetric && metricName.endsWith("Count") && !sameWorkload(current, baseline) -> "WORKLOAD_MISMATCH"
                traceMetric && metricName.endsWith("Count") -> "PASS"
                associatedCount != null && !sameWorkload(associatedCount.first, associatedCount.second) -> "WORKLOAD_MISMATCH"
                else -> classifyBenchmarkRegression(current.metric, baseline.value, current.value).name
            }
            val delta = regressionDelta(
                metric = current.metric,
                baseline = baseline.value,
                current = current.value,
            )
            val comparisonRecord = mutableMapOf<String, Any>(
                "scenario" to current.scenario,
                "metric" to current.metric,
                "environment" to current.environment,
                "baseline" to baseline.value,
                "current" to current.value,
                "delta" to delta,
                "classification" to classification,
            )
            if (classification == "WORKLOAD_MISMATCH" && metricName.endsWith("Count")) {
                baseline.runs?.let { comparisonRecord["baselineRuns"] = it }
                current.runs?.let { comparisonRecord["currentRuns"] = it }
            }
            comparisonRecords += comparisonRecord
            if (classification != "PASS" && classification != "DIAGNOSTIC") {
                logger.lifecycle(
                    "scenario=${current.scenario} metric=${current.metric} " +
                        "baseline=${format(baseline.value)} current=${format(current.value)} " +
                        "delta=${formatDelta(current.metric, delta)} classification=$classification",
                )
            }
            if (classification == "HARD_REGRESSION") {
                hardRegressions +=
                    "${current.scenario}/${current.metric} ${formatDelta(current.metric, delta)} " +
                    "(${format(baseline.value)} -> ${format(current.value)})"
            }
            if (classification == "WORKLOAD_MISMATCH") {
                val runs = if (metricName.endsWith("Count") && baseline.runs != current.runs) {
                    "; runs=${baseline.runs} -> ${current.runs}"
                } else ""
                workloadMismatches += "${current.scenario}/${current.metric} (${format(baseline.value)} -> ${format(current.value)}$runs)"
            }
        }
        writeSummary(
            mapOf(
                "status" to if (hardRegressions.isEmpty() && workloadMismatches.isEmpty()) "PASS" else "FAIL",
                "candidateCommit" to currentCommit(),
                "baselineCommit" to (baselineCommit.orNull ?: "unknown"),
                "environmentSignatures" to observations.map { it.first.environment }.distinct().sorted(),
                "observations" to comparisonRecords,
                "hardRegressions" to hardRegressions,
                "workloadMismatches" to workloadMismatches,
            ),
        )
        check(hardRegressions.isEmpty()) {
            "Benchmark hard regression detected (P2):\n${hardRegressions.joinToString("\n")}"
        }
        check(workloadMismatches.isEmpty()) {
            "Benchmark workload mismatch prevents comparison:\n${workloadMismatches.joinToString("\n")}"
        }
    }

    private fun writeSummary(summary: Map<String, Any?>) {
        val file = comparisonSummaryFile.get().asFile
        file.parentFile.mkdirs()
        file.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(summary)))
    }

    private fun currentCommit(): String {
        return runCatching {
            val process = ProcessBuilder("git", "rev-parse", "HEAD")
                .directory(File(repositoryPath.get()))
                .redirectErrorStream(true)
                .start()
            process.inputStream.bufferedReader().use { it.readText().trim() }.also {
                check(process.waitFor() == 0)
            }
        }.getOrDefault("unknown")
    }

    private fun jsonFiles(root: File): List<File> {
        return if (root.isDirectory) root.walkTopDown().filter { it.isFile && it.extension == "json" }.toList() else emptyList()
    }

    private fun readSamples(file: File): List<Sample> {
        val parsed = runCatching { JsonSlurper().parse(file) }.getOrElse { failure ->
            error("Unable to parse benchmark result ${file.absolutePath}: ${failure.message}")
        }
        val environment = if (parsed is Map<*, *> && parsed["benchmarks"] is List<*>) {
            benchmarkEnvironmentSignature(parsed.filterKeys { it != "benchmarks" })
        } else {
            benchmarkEnvironmentSignature(parsed)
        }
        val samples = mutableListOf<Sample>()
        collectSamples(parsed, file.nameWithoutExtension, "", environment, samples)
        check(samples.isNotEmpty()) {
            "Benchmark result ${file.absolutePath} contains no recognized metric samples."
        }
        return samples
    }

    private fun collectSamples(
        value: Any?,
        scenario: String,
        path: String,
        environment: String,
        samples: MutableList<Sample>,
    ) {
        when (value) {
            is Map<*, *> -> value.forEach { (rawKey, child) ->
                val key = rawKey?.toString().orEmpty()
                if (key == "totalRunTimeNs" && value.containsKey("metrics")) return@forEach
                val childScenario = (value["name"] as? String) ?: scenario
                val childPath = if (path.isBlank()) key else "$path.$key"
                val isMetric = path.endsWith(".metrics") || isMetricKey(key)
                val metricValue = when {
                    isMetric && child is Number -> child
                    isMetric && child is Map<*, *> && child.containsKey("median") ->
                        child["median"] as? Number ?: error("Benchmark result contains an invalid median for $childPath.")
                    else -> null
                }
                if (metricValue != null) {
                    val numericValue = metricValue.toDouble()
                    check(isUsableBenchmarkMetric(key, numericValue)) {
                        "Benchmark result contains an invalid value for $childPath."
                    }
                    samples += Sample(
                        key = "$childScenario|$childPath",
                        scenario = childScenario,
                        metric = childPath,
                        value = numericValue,
                        environment = environment,
                        runs = if (child is Map<*, *> && child.containsKey("runs")) {
                            val runs = child["runs"] as? List<*> ?: error("Invalid benchmark runs for $childPath.")
                            check(runs.isNotEmpty()) { "Empty benchmark runs for $childPath." }
                            runs.map { run ->
                                val sample = (run as? Number)?.toDouble() ?: error("Invalid benchmark run for $childPath.")
                                check(isUsableBenchmarkMetric(key, sample)) { "Invalid benchmark run for $childPath." }
                                sample
                            }
                        } else null,
                    )
                } else {
                    collectSamples(child, childScenario, childPath, environment, samples)
                }
            }
            is List<*> -> value.forEachIndexed { index, child ->
                val benchmark = child as? Map<*, *>
                val className = benchmark?.get("className") as? String
                val name = benchmark?.get("name") as? String
                val identity = if (path == "benchmarks" && className != null && name != null) {
                    "${className.length}:$className:${name.length}:$name"
                } else index.toString()
                val childEnvironment = if (path == "benchmarks" && benchmark != null) {
                    val metadata = benchmark.filterKeys { it !in setOf("metrics", "sampledMetrics", "profilerOutputs") }
                    listOf(environment, benchmarkEnvironmentSignature(metadata))
                        .filter(String::isNotBlank)
                        .flatMap { it.split('|') }
                        .sorted()
                        .joinToString("|")
                } else environment
                collectSamples(child, scenario, "$path[$identity]", childEnvironment, samples)
            }
        }
    }

    private fun isMetricKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.US)
        return normalized.contains("time") ||
            normalized.contains("frame") ||
            normalized.contains("jank") ||
            normalized.contains("memory") ||
            normalized.contains("heap") ||
            normalized.contains("rss") ||
            normalized.contains("trace") ||
            normalized.contains("power") ||
            normalized.contains("battery")
    }

    private fun format(value: Double): String = "%.2f".format(Locale.US, value)

    private fun sameWorkload(current: Sample, baseline: Sample): Boolean =
        current.value == baseline.value && current.runs?.sorted() == baseline.runs?.sorted()

    private fun formatPercent(value: Double): String = "%.1f%%".format(Locale.US, value * 100.0)

    private fun regressionDelta(metric: String, baseline: Double, current: Double): Double {
        return if (metric.endsWith("frameOverrunMs", ignoreCase = true)) {
            current - baseline
        } else if (baseline != 0.0) {
            (current - baseline) / baseline
        } else {
            current - baseline
        }
    }

    private fun formatDelta(metric: String, delta: Double): String {
        return if (metric.endsWith("frameOverrunMs", ignoreCase = true)) {
            "${if (delta >= 0.0) "+" else ""}${format(delta)}ms"
        } else {
            formatPercent(delta)
        }
    }

    private data class Sample(
        val key: String,
        val scenario: String,
        val metric: String,
        val value: Double,
        val environment: String,
        val runs: List<Double>?,
    )

    private companion object {
        const val MAX_DIAGNOSTIC_KEYS = 8
    }
}

internal fun benchmarkEnvironmentSignature(value: Any?): String {
    val entries = mutableListOf<String>()
    collectBenchmarkEnvironment(value, entries)
    return entries.sorted().joinToString("|")
}

internal fun benchmarkEnvironmentsCompatible(current: String, baseline: String): Boolean {
    if (current.isBlank() || current != baseline) return false
    val identity = current.split('|').mapNotNull { entry ->
        val separator = entry.indexOf('=')
        if (separator <= 0) null else entry.substring(0, separator).lowercase(Locale.US) to entry.substring(separator + 1).trim()
    }
    return listOf("model", "fingerprint").all { required ->
        val value = identity.filter { it.first == required }.map { it.second }.distinct().singleOrNull()
        !value.isNullOrBlank() && !value.equals("null", ignoreCase = true) && !value.equals("unknown", ignoreCase = true)
    }
}

private fun collectBenchmarkEnvironment(value: Any?, entries: MutableList<String>) {
    when (value) {
        is Map<*, *> -> value.forEach { (rawKey, child) ->
            val key = rawKey?.toString().orEmpty()
            if (key.lowercase(Locale.US) in BENCHMARK_ENVIRONMENT_KEYS &&
                child !is Map<*, *> && child !is List<*>
            ) {
                entries += "$key=$child"
            } else {
                collectBenchmarkEnvironment(child, entries)
            }
        }
        is List<*> -> value.forEach { collectBenchmarkEnvironment(it, entries) }
    }
}

private val BENCHMARK_ENVIRONMENT_KEYS = setOf(
    "device",
    "deviceid",
    "model",
    "fingerprint",
    "sdk",
    "sdkversion",
    "androidversion",
    "targetsdk",
    "abi",
    "architecture",
    "refreshrate",
    "displayrefreshrate",
    "compilationmode",
    "buildtype",
    "appbuildtype",
    "iterations",
    "repeatiterations",
    "fixture",
    "fixtureprofile",
    "battery",
    "charging",
    "thermal",
    "benchmarkframework",
    "schema",
    "baselineprofile",
)
