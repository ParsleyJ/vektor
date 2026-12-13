package com.parsleyj.vektor.perf

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.util.Locale

private const val EXIT_PASS: Int = 0
private const val EXIT_FAIL: Int = 1
private const val EXIT_UNSTABLE: Int = 2
private const val BASELINE_PREFIX: String = "baseline-"
private const val CANDIDATE_PREFIX: String = "candidate-"
private const val RUN_SUFFIX: String = ".jsonl"
private const val HALVES: Int = 2
private const val INDEX_FORMAT: String = "%02d"

private const val KEY_RUNS: String = "runs"
private const val KEY_WARMUP_SAMPLES: String = "warmupSamples"
private const val KEY_SAMPLES: String = "samples"
private const val KEY_ALPHA: String = "alpha"
private const val KEY_MAX_RELATIVE_IQR: String = "maxRelativeIqr"
private const val KEY_GATING: String = "gating"
private const val KEY_WORKLOADS: String = "workloads"
private const val KEY_WORKLOAD: String = "workload"
private const val KEY_VERDICT: String = "verdict"
private const val KEY_CHECKSUMS_MATCH: String = "checksumsMatch"
private const val KEY_CHECKSUMS: String = "checksums"
private const val KEY_CHECKSUM: String = "checksum"
private const val KEY_BASELINE_MEDIAN: String = "baselineMedianNsPerOp"
private const val KEY_CANDIDATE_MEDIAN: String = "candidateMedianNsPerOp"
private const val KEY_TIME: String = "time"
private const val KEY_ALLOC: String = "alloc"
private const val KEY_ALLOC_MISSING: String = "allocMissing"
private const val KEY_PAIRED_RATIO: String = "pairedMedianRatio"
private const val KEY_HALF_RATIOS: String = "halfRatios"
private const val KEY_P_SLOWER: String = "pSlower"
private const val KEY_BASELINE_IQR: String = "baselineRelativeIqr"
private const val KEY_CANDIDATE_IQR: String = "candidateRelativeIqr"
private const val KEY_MEDIAN_NS: String = "medianNsPerOp"
private const val KEY_BYTES_PER_OP: String = "bytesPerOp"
private const val KEY_OPS_PER_SAMPLE: String = "opsPerSample"
private const val KEY_SAMPLES_NS: String = "samplesNsPerOp"
private const val KEY_P95_NS: String = "p95NsPerOp"
private const val KEY_SINK: String = "sink"
private const val KEY_JAVA: String = "java"
private const val JAVA_VERSION_PROPERTY: String = "java.version"
private const val VERDICT_FILE: String = "verdict.json"
private const val ALLOC_UNSUPPORTED: String = "unsupported"

private const val ROW_FORMAT: String = "%-8s %-40s time x%.4f p=%.5f spread %.3f/%.3f   alloc %s%s"
private const val ALLOC_FORMAT: String = "x%.4f p=%.5f"
private const val CHECKSUM_MISMATCH_FORMAT: String = "   CHECKSUM MISMATCH %s"
private const val DIAGNOSTIC_FORMAT: String = "verdict: DIAGNOSTIC (non-gating, %d pairs < required %d)"
private const val GATING_FORMAT: String = "verdict: %s"
private const val BLOCKED_FORMAT: String = "verdict: BLOCKED (%s)"
private const val MANIFEST_FILE: String = "manifest.txt"
private const val MANIFEST_RUNS: String = "runs="

/** How the writer spells a checksum: `java.lang.Long.toHexString`, lowercase with no leading zeros. */
private const val CHECKSUM_PATTERN: String = "0|[1-9a-f][0-9a-f]{0,15}"
private val CHECKSUM: Regex = Regex(CHECKSUM_PATTERN)

/** The frozen comparison policy, `verification/policy/perf.json`. */
internal class Policy(
    internal val runs: Int,
    internal val protocol: Protocol,
    internal val alpha: Double,
    internal val maxRelativeIqr: Double,
)

internal enum class Verdict {
    PASS,
    FAIL,
    UNSTABLE,
}

/** One metric (time or allocation) of one workload across all process pairs. */
internal class MetricComparison(
    internal val pairedRatio: Double,
    internal val halfRatios: List<Double>,
    internal val pSlower: Double,
    internal val baselineSpread: Double,
    internal val candidateSpread: Double,
    internal val verdict: Verdict,
)

internal fun readPolicy(file: File): Policy {
    val json = Json.parseToJsonElement(file.readText()).jsonObject
    return Policy(
        runs = json.getValue(KEY_RUNS).jsonPrimitive.int,
        protocol =
            Protocol(
                warmupSamples = json.getValue(KEY_WARMUP_SAMPLES).jsonPrimitive.int,
                samples = json.getValue(KEY_SAMPLES).jsonPrimitive.int,
            ),
        alpha = json.getValue(KEY_ALPHA).jsonPrimitive.double,
        maxRelativeIqr = json.getValue(KEY_MAX_RELATIVE_IQR).jsonPrimitive.double,
    )
}

/** One validated workload line of one process; a `null` [bytesPerOp] means the figure is missing. */
private class ProcessLine(
    val medianNsPerOp: Double,
    val bytesPerOp: Double?,
    val checksum: String,
)

/** One process file's lines, by workload name; [label] names the process in reports. */
private class ProcessRun(
    val label: String,
    val lines: Map<String, ProcessLine>,
)

/** The process files of a run directory, checked before any statistic is computed. */
private class Inventory(
    val baseline: List<ProcessRun>,
    val candidate: List<ProcessRun>,
)

/** The run directory cannot be compared; the message says why. Reported as BLOCKED. */
private class IncompleteRunException(
    message: String,
) : Exception(message)

/**
 * Compares `baseline-NN.jsonl` with `candidate-NN.jsonl` in [runDir], writes `verdict.json`
 * there and returns the exit code: 0 all PASS, 1 any FAIL, 2 otherwise UNSTABLE. The inventory
 * must be complete, else BLOCKED (2): `manifest.txt` declares the pair count N, the directory
 * holds exactly the canonical regular files for indices 0..N-1 on both sides and no other process
 * file, every file reads, and each holds each of [expectedWorkloads] exactly once with a positive
 * finite median, a finite nonnegative allocation figure when present and a checksum in the writer's
 * hexadecimal form. A run with fewer pairs than [Policy.runs] is DIAGNOSTIC: rows are printed,
 * the exit is 2 and nothing is gated.
 */
internal fun compareRun(
    policy: Policy,
    runDir: File,
    expectedWorkloads: Set<String>,
): Int {
    val inventory =
        try {
            readInventory(runDir, expectedWorkloads, policy)
        } catch (incomplete: IncompleteRunException) {
            println(String.format(Locale.ROOT, BLOCKED_FORMAT, incomplete.message))
            return EXIT_UNSTABLE
        }
    return compareInventory(policy, runDir, inventory)
}

private fun compareInventory(
    policy: Policy,
    runDir: File,
    inventory: Inventory,
): Int {
    val pairs = inventory.baseline.size
    val gating = pairs >= policy.runs
    val rows = workloadOrder(inventory).map { name -> compareWorkload(name, inventory.baseline, inventory.candidate, policy) }
    File(runDir, VERDICT_FILE).writeText(
        buildJsonObject {
            put(KEY_RUNS, pairs)
            put(KEY_GATING, gating)
            put(KEY_ALPHA, policy.alpha)
            put(KEY_MAX_RELATIVE_IQR, policy.maxRelativeIqr)
            put(KEY_WORKLOADS, JsonArray(rows))
        }.toString() + "\n",
    )
    if (!gating) {
        println(String.format(Locale.ROOT, DIAGNOSTIC_FORMAT, pairs, policy.runs))
        return EXIT_UNSTABLE
    }
    val verdicts = rows.map { row -> Verdict.valueOf(row.getValue(KEY_VERDICT).jsonPrimitive.content) }
    val total =
        when {
            Verdict.FAIL in verdicts -> Verdict.FAIL
            Verdict.UNSTABLE in verdicts -> Verdict.UNSTABLE
            else -> Verdict.PASS
        }
    println(String.format(Locale.ROOT, GATING_FORMAT, total))
    return when (total) {
        Verdict.PASS -> EXIT_PASS
        Verdict.FAIL -> EXIT_FAIL
        Verdict.UNSTABLE -> EXIT_UNSTABLE
    }
}

/** Workload names in the order the first baseline process measured them. */
private fun workloadOrder(inventory: Inventory): List<String> =
    inventory.baseline
        .first()
        .lines.keys
        .toList()

private fun readInventory(
    runDir: File,
    expectedWorkloads: Set<String>,
    policy: Policy,
): Inventory {
    val pairs = declaredPairs(runDir)
    val balanced =
        if (pairs >= policy.runs) {
            pairs % (2 * HALVES) == 0
        } else {
            pairs % HALVES == 0
        }
    if (!balanced) {
        throw IncompleteRunException("$pairs declared pairs cannot be split into ABBA-balanced halves")
    }
    val labels = (0 until pairs).flatMap { index -> listOf(processLabel(BASELINE_PREFIX, index), processLabel(CANDIDATE_PREFIX, index)) }
    val present =
        runDir
            .listFiles { file -> file.name.startsWith(BASELINE_PREFIX) || file.name.startsWith(CANDIDATE_PREFIX) }
            .orEmpty()
            .map { file -> file.name }
            .toSet()
    val canonical = labels.map { label -> label + RUN_SUFFIX }.toSet()
    if (present != canonical) {
        throw IncompleteRunException(
            "process files differ from the $pairs declared pairs: missing ${(canonical - present).sorted()}, " +
                "unexpected ${(present - canonical).sorted()}",
        )
    }
    val irregular = canonical.filter { name -> !File(runDir, name).isFile }.sorted()
    if (irregular.isNotEmpty()) {
        throw IncompleteRunException("process files are not regular files: $irregular")
    }
    return Inventory(
        baseline = (0 until pairs).map { index -> readProcess(runDir, processLabel(BASELINE_PREFIX, index), expectedWorkloads) },
        candidate = (0 until pairs).map { index -> readProcess(runDir, processLabel(CANDIDATE_PREFIX, index), expectedWorkloads) },
    )
}

/** The pair count `perf.sh` declared in `manifest.txt` before measuring, so a cut-short run cannot pass as a smaller one. */
private fun declaredPairs(runDir: File): Int {
    val manifest = File(runDir, MANIFEST_FILE)
    if (!manifest.isFile) {
        throw IncompleteRunException("no $MANIFEST_FILE declaring the pair count in $runDir")
    }
    val declared =
        readLinesOf(manifest)
            .filter { line -> line.startsWith(MANIFEST_RUNS) }
            .map { line -> line.removePrefix(MANIFEST_RUNS).toIntOrNull() }
    val pairs = declared.singleOrNull()
    if (pairs == null || pairs <= 0) {
        throw IncompleteRunException("$MANIFEST_FILE must declare one positive pair count, found $declared")
    }
    return pairs
}

private fun readLinesOf(file: File): List<String> =
    try {
        file.readLines()
    } catch (unreadable: IOException) {
        throw IncompleteRunException("cannot read $file: ${unreadable.message}")
    }

private fun processLabel(
    prefix: String,
    index: Int,
): String = prefix + String.format(Locale.ROOT, INDEX_FORMAT, index)

private fun readProcess(
    runDir: File,
    label: String,
    expectedWorkloads: Set<String>,
): ProcessRun {
    val lines = readLinesOf(File(runDir, label + RUN_SUFFIX)).filter { line -> line.isNotBlank() }
    if (lines.isEmpty()) {
        throw IncompleteRunException("$label is empty")
    }
    val objects = lines.map { line -> parseObject(line) ?: throw IncompleteRunException("$label has a line that is not a JSON object") }
    val names =
        objects.map { line ->
            stringField(line, KEY_WORKLOAD)
                ?: throw IncompleteRunException("$label has a line without a workload name")
        }
    val present = names.toSet()
    if (names.size != present.size || present != expectedWorkloads) {
        val duplicated =
            names
                .groupingBy { name -> name }
                .eachCount()
                .filterValues { seen -> seen > 1 }
                .keys
                .sorted()
        throw IncompleteRunException(
            "$label workloads: missing ${(expectedWorkloads - present).sorted()}, " +
                "unexpected ${(present - expectedWorkloads).sorted()}, duplicated $duplicated",
        )
    }
    return ProcessRun(label, names.zip(objects.map { line -> processLine(label, line) }).toMap())
}

/** Validates the fields the comparison reads; only the allocation figure may be absent or null. */
private fun processLine(
    label: String,
    line: JsonObject,
): ProcessLine {
    val name = stringField(line, KEY_WORKLOAD)
    val median = numberField(line, KEY_MEDIAN_NS)
    if (median == null || !median.isFinite() || median <= 0.0) {
        throw IncompleteRunException("$label $name: $KEY_MEDIAN_NS is not a positive finite number")
    }
    val checksum = stringField(line, KEY_CHECKSUM)
    if (checksum == null || !CHECKSUM.matches(checksum)) {
        throw IncompleteRunException("$label $name: $KEY_CHECKSUM ${line[KEY_CHECKSUM]} is not a lowercase hexadecimal Long")
    }
    val rawBytes = line[KEY_BYTES_PER_OP]
    val bytes: Double? =
        if (rawBytes == null || rawBytes == JsonNull) {
            null
        } else {
            val number = numberField(line, KEY_BYTES_PER_OP)
            if (number == null || !number.isFinite() || number < 0.0) {
                throw IncompleteRunException("$label $name: $KEY_BYTES_PER_OP is $rawBytes, not a finite nonnegative number")
            }
            number
        }
    return ProcessLine(median, bytes, checksum)
}

private fun parseObject(line: String): JsonObject? {
    val element: JsonElement =
        try {
            Json.parseToJsonElement(line)
        } catch (malformed: SerializationException) {
            return null
        }
    return when (element) {
        is JsonObject -> element

        is JsonArray,
        is JsonPrimitive,
        -> null
    }
}

/** The field as a JSON string, or `null` when it is absent, null, a number, an object or an array. */
private fun stringField(
    line: JsonObject,
    key: String,
): String? =
    when (val value = line[key]) {
        null,
        is JsonObject,
        is JsonArray,
        -> {
            null
        }

        is JsonPrimitive -> {
            if (value.isString) {
                value.content
            } else {
                null
            }
        }
    }

/** The field as a JSON number, or `null` when it is absent, null, quoted, an object or an array. */
private fun numberField(
    line: JsonObject,
    key: String,
): Double? =
    when (val value = line[key]) {
        null,
        is JsonObject,
        is JsonArray,
        -> {
            null
        }

        is JsonPrimitive -> {
            if (value.isString) {
                null
            } else {
                value.doubleOrNull
            }
        }
    }

private fun compareWorkload(
    name: String,
    baseline: List<ProcessRun>,
    candidate: List<ProcessRun>,
    policy: Policy,
): JsonObject {
    val baseLines = baseline.map { run -> run.lines.getValue(name) }
    val candLines = candidate.map { run -> run.lines.getValue(name) }
    val checksums = (baseLines + candLines).map { line -> line.checksum }.toSet()
    val time = compareMetric(baseLines.map { line -> line.medianNsPerOp }, candLines.map { line -> line.medianNsPerOp }, policy)
    val baseBytes = baseLines.map { line -> line.bytesPerOp }
    val candBytes = candLines.map { line -> line.bytesPerOp }
    val allocMissing =
        baseline.filterIndexed { index, _ -> baseBytes[index] == null }.map { run -> run.label } +
            candidate.filterIndexed { index, _ -> candBytes[index] == null }.map { run -> run.label }
    val alloc: MetricComparison? =
        if (allocMissing.isEmpty()) {
            compareMetric(baseBytes.filterNotNull(), candBytes.filterNotNull(), policy)
        } else {
            null
        }
    val metricVerdicts = listOfNotNull(time.verdict, alloc?.verdict)
    val verdict =
        when {
            checksums.size != 1 -> Verdict.FAIL
            Verdict.FAIL in metricVerdicts -> Verdict.FAIL
            allocMissing.isNotEmpty() -> Verdict.UNSTABLE
            Verdict.UNSTABLE in metricVerdicts -> Verdict.UNSTABLE
            else -> Verdict.PASS
        }
    val allocText =
        if (alloc == null) {
            "$KEY_ALLOC_MISSING $allocMissing"
        } else {
            String.format(Locale.ROOT, ALLOC_FORMAT, alloc.pairedRatio, alloc.pSlower)
        }
    val checksumText =
        if (checksums.size == 1) {
            ""
        } else {
            String.format(Locale.ROOT, CHECKSUM_MISMATCH_FORMAT, checksums)
        }
    println(
        String.format(
            Locale.ROOT,
            ROW_FORMAT,
            verdict,
            name,
            time.pairedRatio,
            time.pSlower,
            time.baselineSpread,
            time.candidateSpread,
            allocText,
            checksumText,
        ),
    )
    return buildJsonObject {
        put(KEY_WORKLOAD, name)
        put(KEY_VERDICT, verdict.name)
        put(KEY_CHECKSUMS_MATCH, checksums.size == 1)
        put(KEY_CHECKSUMS, buildJsonArray { checksums.forEach { checksum -> add(JsonPrimitive(checksum)) } })
        put(KEY_BASELINE_MEDIAN, median(baseLines.map { line -> line.medianNsPerOp }))
        put(KEY_CANDIDATE_MEDIAN, median(candLines.map { line -> line.medianNsPerOp }))
        put(KEY_TIME, metricJson(time))
        put(KEY_ALLOC, alloc?.let(::metricJson) ?: JsonPrimitive(ALLOC_UNSUPPORTED))
        put(KEY_ALLOC_MISSING, buildJsonArray { allocMissing.forEach { label -> add(JsonPrimitive(label)) } })
    }
}

/**
 * PASS unless one of: FAIL when the candidate is significantly larger (exact one-sided
 * rank-sum p below alpha) and the paired median ratio exceeds 1 in both halves of the
 * run (repeatable); UNSTABLE when significant but not repeatable, or when either side's
 * relative IQR across processes exceeds the frozen bound (too noisy to rule out a slowdown).
 */
private fun compareMetric(
    baseline: List<Double>,
    candidate: List<Double>,
    policy: Policy,
): MetricComparison {
    val ratios = baseline.indices.map { index -> ratio(candidate[index], baseline[index]) }
    val halfSize = ratios.size / HALVES
    val halfRatios = ratios.chunked(halfSize).map(::median)
    val pSlower = rankSumPGreater(baseline, candidate)
    val baselineSpread = relativeIqr(baseline)
    val candidateSpread = relativeIqr(candidate)
    val significant = pSlower < policy.alpha
    val repeatable = halfRatios.all { half -> half > 1.0 }
    val verdict =
        when {
            significant && repeatable -> Verdict.FAIL
            significant -> Verdict.UNSTABLE
            baselineSpread > policy.maxRelativeIqr || candidateSpread > policy.maxRelativeIqr -> Verdict.UNSTABLE
            else -> Verdict.PASS
        }
    return MetricComparison(median(ratios), halfRatios, pSlower, baselineSpread, candidateSpread, verdict)
}

private fun ratio(
    candidate: Double,
    baseline: Double,
): Double =
    if (baseline == 0.0) {
        if (candidate == 0.0) {
            1.0
        } else {
            Double.POSITIVE_INFINITY
        }
    } else {
        candidate / baseline
    }

private fun metricJson(metric: MetricComparison): JsonObject =
    buildJsonObject {
        put(KEY_VERDICT, metric.verdict.name)
        put(KEY_PAIRED_RATIO, metric.pairedRatio)
        put(KEY_HALF_RATIOS, buildJsonArray { metric.halfRatios.forEach { half -> add(JsonPrimitive(half)) } })
        put(KEY_P_SLOWER, metric.pSlower)
        put(KEY_BASELINE_IQR, metric.baselineSpread)
        put(KEY_CANDIDATE_IQR, metric.candidateSpread)
    }

/** Emits one JSON line for [measurement]. */
internal fun measurementJson(measurement: Measurement): String =
    buildJsonObject {
        put(KEY_WORKLOAD, measurement.workload)
        put(KEY_OPS_PER_SAMPLE, measurement.opsPerSample)
        put(KEY_SAMPLES_NS, buildJsonArray { measurement.nanosPerOp.forEach { sample -> add(JsonPrimitive(sample)) } })
        put(KEY_MEDIAN_NS, median(measurement.nanosPerOp))
        put(KEY_P95_NS, p95(measurement.nanosPerOp))
        put(KEY_BYTES_PER_OP, measurement.bytesPerOp)
        put(KEY_CHECKSUM, java.lang.Long.toHexString(measurement.checksum))
        put(KEY_SINK, java.lang.Long.toHexString(measurement.sink))
        put(KEY_JAVA, System.getProperty(JAVA_VERSION_PROPERTY))
    }.toString()
