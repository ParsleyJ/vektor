package com.parsleyj.vektor.replay

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.abs

internal const val POLICY_SCHEMA_ID: String = "vektor.replay.comparators/v1"

private const val MAX_REPORTED_DIFFERENCES: Int = 20

/** Outcome of comparing one case, or a whole run. */
internal sealed interface Verdict {
    data object Pass : Verdict

    /** The evidence is comparable and differs. */
    data class Fail(
        val reasons: List<String>,
    ) : Verdict

    /** The evidence is missing or not comparable; no claim either way. */
    data class Blocked(
        val reason: String,
    ) : Verdict
}

/** Per-field absolute tolerances for float fields; a field not listed uses [default]. */
internal data class ComparatorPolicy(
    val default: Double,
    val fields: Map<String, Double>,
) {
    fun toleranceFor(field: String): Double = fields[field] ?: default
}

internal data class CaseVerdict(
    val case: String,
    val verdict: Verdict,
)

internal sealed interface PolicyRead {
    data class Loaded(
        val policy: ComparatorPolicy,
    ) : PolicyRead

    data class Invalid(
        val reason: String,
    ) : PolicyRead
}

internal fun readPolicy(file: File): PolicyRead =
    if (!file.isFile) {
        PolicyRead.Invalid("no comparator policy at $file")
    } else {
        try {
            parsePolicy(Json.parseToJsonElement(file.readText()).jsonObject)
        } catch (error: SerializationException) {
            PolicyRead.Invalid("unreadable policy: ${error.message}")
        } catch (error: IllegalArgumentException) {
            PolicyRead.Invalid("policy schema mismatch: ${error.message}")
        }
    }

/** Compares every case of [oracleDir] against [runDir]. A case on only one side is BLOCKED. */
internal fun compareRuns(
    oracleDir: File,
    runDir: File,
    policy: ComparatorPolicy,
): List<CaseVerdict> {
    if (!oracleDir.isDirectory) {
        return listOf(CaseVerdict("*", Verdict.Blocked("missing oracle: $oracleDir")))
    }
    val oracleCases = discoverCases(oracleDir)
    if (oracleCases.isEmpty()) {
        return listOf(CaseVerdict("*", Verdict.Blocked("oracle has no cases: $oracleDir")))
    }
    val runCases =
        if (runDir.isDirectory) {
            discoverCases(runDir)
        } else {
            emptyMap()
        }
    return (oracleCases.keys + runCases.keys).sorted().map { case ->
        val oracle = oracleCases[case]
        val run = runCases[case]
        val verdict =
            when {
                oracle == null -> Verdict.Blocked("case not in oracle")
                run == null -> Verdict.Blocked("case missing from run")
                else -> compareCase(readCase(oracle), readCase(run), policy)
            }
        CaseVerdict(case, verdict)
    }
}

/** FAIL wins over BLOCKED: a comparable difference is the more useful signal. */
internal fun overall(verdicts: List<CaseVerdict>): Verdict {
    val fails = verdicts.filter { entry -> isFail(entry.verdict) }
    val blocked = verdicts.filter { entry -> isBlocked(entry.verdict) }
    return when {
        verdicts.isEmpty() -> Verdict.Blocked("no cases compared")
        fails.isNotEmpty() -> Verdict.Fail(fails.map { entry -> entry.case })
        blocked.isNotEmpty() -> Verdict.Blocked(blocked.joinToString(", ") { entry -> entry.case })
        else -> Verdict.Pass
    }
}

internal fun compareCase(
    oracle: CaseRead,
    run: CaseRead,
    policy: ComparatorPolicy,
): Verdict =
    when (oracle) {
        is CaseRead.Missing -> {
            Verdict.Blocked("oracle: ${oracle.what}")
        }

        is CaseRead.Malformed -> {
            Verdict.Blocked("oracle: ${oracle.reason}")
        }

        is CaseRead.Loaded -> {
            when (run) {
                is CaseRead.Missing -> Verdict.Blocked("run: ${run.what}")
                is CaseRead.Malformed -> Verdict.Blocked("run: ${run.reason}")
                is CaseRead.Loaded -> compareLoaded(oracle, run, policy)
            }
        }
    }

private fun isFail(verdict: Verdict): Boolean =
    when (verdict) {
        is Verdict.Fail -> true

        is Verdict.Pass,
        is Verdict.Blocked,
        -> false
    }

private fun isBlocked(verdict: Verdict): Boolean =
    when (verdict) {
        is Verdict.Blocked -> true

        is Verdict.Pass,
        is Verdict.Fail,
        -> false
    }

private fun compareLoaded(
    oracle: CaseRead.Loaded,
    run: CaseRead.Loaded,
    policy: ComparatorPolicy,
): Verdict {
    val blocker = comparabilityProblem(oracle.manifest, run.manifest)
    if (blocker != null) {
        return Verdict.Blocked(blocker)
    }
    val differences = rowDifferences(oracle.rows, run.rows, policy)
    return if (differences.isEmpty()) {
        Verdict.Pass
    } else {
        Verdict.Fail(differences.take(MAX_REPORTED_DIFFERENCES))
    }
}

private fun comparabilityProblem(
    oracle: Manifest,
    run: Manifest,
): String? =
    when {
        oracle.schema != SCHEMA_ID -> "oracle schema ${oracle.schema}, expected $SCHEMA_ID"
        run.schema != SCHEMA_ID -> "run schema ${run.schema}, expected $SCHEMA_ID"
        oracle.role != ROLE_BASELINE -> "oracle role is ${oracle.role}, not $ROLE_BASELINE"
        oracle.case != run.case -> "case name ${run.case} does not match oracle ${oracle.case}"
        oracle.fixtureHash != run.fixtureHash -> "fixture hash differs (oracle ${oracle.fixtureHash}, run ${run.fixtureHash})"
        oracle.driverHash != run.driverHash -> "driver hash differs (oracle ${oracle.driverHash}, run ${run.driverHash})"
        oracle.os != run.os || oracle.arch != run.arch -> "host differs (oracle ${oracle.os}/${oracle.arch}, run ${run.os}/${run.arch})"
        else -> null
    }

private fun rowDifferences(
    expected: List<OutcomeRow>,
    actual: List<OutcomeRow>,
    policy: ComparatorPolicy,
): List<String> {
    val differences = mutableListOf<String>()
    if (expected.size != actual.size) {
        differences += "row count ${actual.size}, oracle ${expected.size}"
    }
    expected.zip(actual).forEachIndexed { index, pair ->
        differences += rowDifference(index, pair.first, pair.second, policy)
    }
    return differences
}

private fun rowDifference(
    index: Int,
    expected: OutcomeRow,
    actual: OutcomeRow,
    policy: ComparatorPolicy,
): List<String> {
    val where = "row $index (${expected.step}/${expected.kind})"
    val differences = mutableListOf<String>()
    if (expected.ordinal != actual.ordinal || actual.ordinal != index) {
        differences += "$where: ordinal ${actual.ordinal}, oracle ${expected.ordinal}"
    }
    if (expected.case != actual.case || expected.step != actual.step || expected.kind != actual.kind) {
        differences += "$where: got ${actual.case}/${actual.step}/${actual.kind}"
    }
    if (expected.payload != actual.payload) {
        differences += "$where: payload '${actual.payload}', oracle '${expected.payload}'"
    }
    if (expected.floats.keys.toList() != actual.floats.keys.toList()) {
        differences += "$where: float fields ${actual.floats.keys}, oracle ${expected.floats.keys}"
    } else {
        expected.floats.forEach { entry ->
            val got = actual.floats.getValue(entry.key)
            if (abs(got - entry.value) > policy.toleranceFor(entry.key) || got.isNaN() != entry.value.isNaN()) {
                differences += "$where: ${entry.key}=$got, oracle ${entry.value}"
            }
        }
    }
    return differences
}

private fun parsePolicy(json: JsonObject): PolicyRead {
    val schema = json["schema"]?.jsonPrimitive?.content
    if (schema != POLICY_SCHEMA_ID) {
        return PolicyRead.Invalid("policy schema $schema, expected $POLICY_SCHEMA_ID")
    }
    val tolerances = requireNotNull(json["floatTolerance"]) { "missing floatTolerance" }.jsonObject
    val default = requireNotNull(tolerances["default"]?.jsonPrimitive?.doubleOrNull) { "missing floatTolerance.default" }
    val fields =
        tolerances["fields"]?.jsonObject?.mapValues { entry ->
            requireNotNull(entry.value.jsonPrimitive.doubleOrNull) { "tolerance ${entry.key} is not a number" }
        } ?: emptyMap()
    return PolicyRead.Loaded(ComparatorPolicy(default, fields))
}
