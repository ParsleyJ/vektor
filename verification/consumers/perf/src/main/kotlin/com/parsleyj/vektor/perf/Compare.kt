package com.parsleyj.vektor.perf

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
import java.util.Locale

private const val EXIT_PASS: Int = 0
private const val EXIT_FAIL: Int = 1
private const val EXIT_UNSTABLE: Int = 2
private const val BASELINE_PREFIX: String = "baseline-"
private const val CANDIDATE_PREFIX: String = "candidate-"
private const val RUN_SUFFIX: String = ".jsonl"
private const val HALVES: Int = 2

/** The frozen comparison policy, `verification/policy/perf.json`. */
internal class Policy(
    val runs: Int,
    val protocol: Protocol,
    val alpha: Double,
    val maxRelativeIqr: Double,
)

internal enum class Verdict {
    PASS,
    FAIL,
    UNSTABLE,
}

/** One metric (time or allocation) of one workload across all process pairs. */
internal class MetricComparison(
    val pairedRatio: Double,
    val halfRatios: List<Double>,
    val pSlower: Double,
    val baselineSpread: Double,
    val candidateSpread: Double,
    val verdict: Verdict,
)

internal fun readPolicy(file: File): Policy {
    val json = Json.parseToJsonElement(file.readText()).jsonObject
    return Policy(
        runs = json.getValue("runs").jsonPrimitive.int,
        protocol =
            Protocol(
                warmupSamples = json.getValue("warmupSamples").jsonPrimitive.int,
                samples = json.getValue("samples").jsonPrimitive.int,
            ),
        alpha = json.getValue("alpha").jsonPrimitive.double,
        maxRelativeIqr = json.getValue("maxRelativeIqr").jsonPrimitive.double,
    )
}

/**
 * Compares `baseline-NN.jsonl` with `candidate-NN.jsonl` in [runDir], writes
 * `verdict.json` there and returns the exit code: 0 all PASS, 1 any FAIL, 2 otherwise UNSTABLE.
 */
internal fun compareRun(
    policy: Policy,
    runDir: File,
): Int {
    val baseline = readSide(runDir, BASELINE_PREFIX)
    val candidate = readSide(runDir, CANDIDATE_PREFIX)
    require(baseline.size == candidate.size && baseline.isNotEmpty()) {
        "need the same non-zero number of baseline and candidate runs in $runDir, got ${baseline.size} and ${candidate.size}"
    }
    require(baseline.size % (2 * HALVES) == 0) { "runs must be a multiple of ${2 * HALVES} so each half is ABBA-balanced" }
    val workloads = baseline.first().keys
    val rows = workloads.map { name -> compareWorkload(name, baseline, candidate, policy) }
    File(runDir, "verdict.json").writeText(
        buildJsonObject {
            put("runs", baseline.size)
            put("alpha", policy.alpha)
            put("maxRelativeIqr", policy.maxRelativeIqr)
            put("workloads", JsonArray(rows))
        }.toString() + "\n",
    )
    val verdicts = rows.map { row -> Verdict.valueOf(row.getValue("verdict").jsonPrimitive.content) }
    return when {
        Verdict.FAIL in verdicts -> EXIT_FAIL
        Verdict.UNSTABLE in verdicts -> EXIT_UNSTABLE
        else -> EXIT_PASS
    }
}

/** Process index to (workload name to its JSON line). */
private fun readSide(
    runDir: File,
    prefix: String,
): List<Map<String, JsonObject>> =
    runDir
        .listFiles { file -> file.name.startsWith(prefix) && file.name.endsWith(RUN_SUFFIX) }
        .orEmpty()
        .sortedBy { file -> file.name }
        .map { file ->
            file
                .readLines()
                .filter { line -> line.isNotBlank() }
                .map { line -> Json.parseToJsonElement(line).jsonObject }
                .associateBy { line -> line.getValue("workload").jsonPrimitive.content }
        }

private fun compareWorkload(
    name: String,
    baseline: List<Map<String, JsonObject>>,
    candidate: List<Map<String, JsonObject>>,
    policy: Policy,
): JsonObject {
    val baseLines = baseline.map { run -> run[name] ?: error("a baseline run lacks workload $name") }
    val candLines = candidate.map { run -> run[name] ?: error("a candidate run lacks workload $name") }
    val checksums = (baseLines + candLines).map { line -> line.getValue("checksum").jsonPrimitive.content }.toSet()
    val time = compareMetric(baseLines.map(::medianOf), candLines.map(::medianOf), policy)
    val baseBytes = baseLines.map(::bytesOf)
    val candBytes = candLines.map(::bytesOf)
    val alloc: MetricComparison? =
        if (null in baseBytes || null in candBytes) {
            null
        } else {
            compareMetric(baseBytes.filterNotNull(), candBytes.filterNotNull(), policy)
        }
    val metricVerdicts = listOfNotNull(time.verdict, alloc?.verdict)
    val verdict =
        when {
            checksums.size != 1 -> Verdict.FAIL
            Verdict.FAIL in metricVerdicts -> Verdict.FAIL
            Verdict.UNSTABLE in metricVerdicts -> Verdict.UNSTABLE
            else -> Verdict.PASS
        }
    println(
        String.format(
            Locale.ROOT,
            "%-8s %-40s time x%.4f p=%.5f spread %.3f/%.3f   alloc %s%s",
            verdict,
            name,
            time.pairedRatio,
            time.pSlower,
            time.baselineSpread,
            time.candidateSpread,
            alloc?.let { metric -> String.format(Locale.ROOT, "x%.4f p=%.5f", metric.pairedRatio, metric.pSlower) } ?: "unsupported",
            if (checksums.size == 1) "" else "   CHECKSUM MISMATCH $checksums",
        ),
    )
    return buildJsonObject {
        put("workload", name)
        put("verdict", verdict.name)
        put("checksumsMatch", checksums.size == 1)
        put("checksums", buildJsonArray { checksums.forEach { checksum -> add(JsonPrimitive(checksum)) } })
        put("baselineMedianNsPerOp", median(baseLines.map(::medianOf)))
        put("candidateMedianNsPerOp", median(candLines.map(::medianOf)))
        put("time", metricJson(time))
        put("alloc", alloc?.let(::metricJson) ?: JsonPrimitive("unsupported"))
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

private fun medianOf(line: JsonObject): Double = line.getValue("medianNsPerOp").jsonPrimitive.double

private fun bytesOf(line: JsonObject): Double? = line.getValue("bytesPerOp").jsonPrimitive.doubleOrNull

private fun metricJson(metric: MetricComparison): JsonObject =
    buildJsonObject {
        put("verdict", metric.verdict.name)
        put("pairedMedianRatio", metric.pairedRatio)
        put("halfRatios", buildJsonArray { metric.halfRatios.forEach { half -> add(JsonPrimitive(half)) } })
        put("pSlower", metric.pSlower)
        put("baselineRelativeIqr", metric.baselineSpread)
        put("candidateRelativeIqr", metric.candidateSpread)
    }

/** Emits one JSON line for [measurement]. */
internal fun measurementJson(measurement: Measurement): String =
    buildJsonObject {
        put("workload", measurement.workload)
        put("opsPerSample", measurement.opsPerSample)
        put("samplesNsPerOp", buildJsonArray { measurement.nanosPerOp.forEach { sample -> add(JsonPrimitive(sample)) } })
        put("medianNsPerOp", median(measurement.nanosPerOp))
        put("p95NsPerOp", p95(measurement.nanosPerOp))
        put("bytesPerOp", measurement.bytesPerOp)
        put("checksum", java.lang.Long.toHexString(measurement.checksum))
        put("sink", java.lang.Long.toHexString(measurement.sink))
        put("java", System.getProperty("java.version"))
    }.toString()
