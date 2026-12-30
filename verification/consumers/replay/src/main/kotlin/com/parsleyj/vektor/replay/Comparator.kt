package com.parsleyj.vektor.replay

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import kotlin.math.abs

internal const val POLICY_SCHEMA_ID: String = "vektor.replay.comparators/v1"

private const val MAX_REPORTED_DIFFERENCES: Int = 20

private const val KEY_SCHEMA: String = "schema"
private const val KEY_FLOAT_TOLERANCE: String = "floatTolerance"
private const val KEY_DEFAULT: String = "default"
private const val KEY_FIELDS: String = "fields"

private const val WILDCARD: String = "*"
private const val SLASH: String = "/"
private const val NO_POLICY_PREFIX: String = "no comparator policy at "
private const val UNREADABLE_POLICY_PREFIX: String = "unreadable policy: "
private const val POLICY_SCHEMA_MISMATCH_PREFIX: String = "policy schema mismatch: "
private const val MISSING_ORACLE_PREFIX: String = "missing oracle: "
private const val EMPTY_ORACLE_PREFIX: String = "oracle has no cases: "
private const val CASE_NOT_IN_ORACLE: String = "case not in oracle"
private const val CASE_MISSING_FROM_RUN: String = "case missing from run"
private const val NO_CASES_COMPARED: String = "no cases compared"
private const val ORACLE_PREFIX: String = "oracle: "
private const val RUN_PREFIX: String = "run: "
private const val ORACLE_SCHEMA_PREFIX: String = "oracle schema "
private const val RUN_SCHEMA_PREFIX: String = "run schema "
private const val EXPECTED_MIDDLE: String = ", expected "
private const val ORACLE_ROLE_PREFIX: String = "oracle role is "
private const val NOT_MIDDLE: String = ", not "
private const val CASE_NAME_PREFIX: String = "case name "
private const val CASE_NAME_MIDDLE: String = " does not match oracle "
private const val FIXTURE_HASH_PREFIX: String = "fixture hash differs (oracle "
private const val DRIVER_HASH_PREFIX: String = "driver hash differs (oracle "
private const val RUN_MIDDLE: String = ", run "
private const val CLOSING_PAREN: String = ")"
private const val HOST_DIFFERS_PREFIX: String = "host differs (oracle "
private const val ROW_COUNT_PREFIX: String = "row count "
private const val ORACLE_MIDDLE: String = ", oracle "
private const val ROW_PREFIX: String = "row "
private const val ROW_WHERE_OPEN: String = " ("
private const val CLOSING_PAREN_ROW: String = ")"
private const val ORDINAL_MIDDLE: String = ": ordinal "
private const val GOT_MIDDLE: String = ": got "
private const val PAYLOAD_MIDDLE: String = ": payload '"
private const val ORACLE_QUOTE_MIDDLE: String = "', oracle '"
private const val FLOAT_FIELDS_MIDDLE: String = ": float fields "
private const val FIELD_MIDDLE: String = ": "
private const val EQUALS: String = "="
private const val CLOSING_QUOTE: String = "'"
private const val POLICY_SCHEMA_PREFIX: String = "policy schema "

/** Outcome of comparing one case, or a whole run. */
internal sealed interface Verdict {
    public data object Pass : Verdict

    /** The evidence is comparable and differs. */
    public data class Fail(
        val reasons: List<String>,
    ) : Verdict

    /** The evidence is missing or not comparable; no claim either way. */
    public data class Blocked(
        val reason: String,
    ) : Verdict
}

/** Per-field absolute tolerances for float fields; a field not listed uses [default]. */
internal data class ComparatorPolicy(
    val default: Double,
    val fields: Map<String, Double>,
) {
    internal fun toleranceFor(field: String): Double = fields[field] ?: default
}

/**
 * What an oracle must have been recorded from: [expectedBaseline], a clean tree, and not the
 * candidate's own revision unless that revision is the baseline itself.
 */
internal data class Provenance(
    val expectedBaseline: String,
)

internal data class CaseVerdict(
    val case: String,
    val verdict: Verdict,
)

internal sealed interface PolicyRead {
    public data class Loaded(
        val policy: ComparatorPolicy,
    ) : PolicyRead

    public data class Invalid(
        val reason: String,
    ) : PolicyRead
}

internal fun readPolicy(file: File): PolicyRead =
    if (!file.isFile) {
        PolicyRead.Invalid(NO_POLICY_PREFIX + file)
    } else {
        try {
            parsePolicy(Json.parseToJsonElement(file.readText()).jsonObject)
        } catch (error: SerializationException) {
            PolicyRead.Invalid(UNREADABLE_POLICY_PREFIX + error.message)
        } catch (error: IllegalArgumentException) {
            PolicyRead.Invalid(POLICY_SCHEMA_MISMATCH_PREFIX + error.message)
        } catch (error: IOException) {
            PolicyRead.Invalid(error.toString())
        }
    }

/**
 * Compares every case of [oracleDir] against [runDir]. A case on only one side is BLOCKED, and so
 * is every case whose oracle fails [provenance] (`null` when sealing, where both sides are fresh).
 */
internal fun compareRuns(
    oracleDir: File,
    runDir: File,
    policy: ComparatorPolicy,
    provenance: Provenance? = null,
): List<CaseVerdict> {
    if (!oracleDir.isDirectory) {
        return listOf(CaseVerdict(WILDCARD, Verdict.Blocked(MISSING_ORACLE_PREFIX + oracleDir)))
    }
    val oracleCases = discoverCases(oracleDir)
    if (oracleCases.isEmpty()) {
        return listOf(CaseVerdict(WILDCARD, Verdict.Blocked(EMPTY_ORACLE_PREFIX + oracleDir)))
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
                oracle == null -> Verdict.Blocked(CASE_NOT_IN_ORACLE)
                run == null -> Verdict.Blocked(CASE_MISSING_FROM_RUN)
                else -> compareCase(readCase(oracle), readCase(run), policy, provenance)
            }
        CaseVerdict(case, verdict)
    }
}

/** FAIL wins over BLOCKED: a comparable difference is the more useful signal. */
internal fun overall(verdicts: List<CaseVerdict>): Verdict {
    val fails = verdicts.filter { entry -> isFail(entry.verdict) }
    val blocked = verdicts.filter { entry -> isBlocked(entry.verdict) }
    return when {
        verdicts.isEmpty() -> Verdict.Blocked(NO_CASES_COMPARED)
        fails.isNotEmpty() -> Verdict.Fail(fails.map { entry -> entry.case })
        blocked.isNotEmpty() -> Verdict.Blocked(blocked.joinToString(", ") { entry -> entry.case })
        else -> Verdict.Pass
    }
}

internal fun compareCase(
    oracle: CaseRead,
    run: CaseRead,
    policy: ComparatorPolicy,
    provenance: Provenance? = null,
): Verdict =
    when (oracle) {
        is CaseRead.Missing -> {
            Verdict.Blocked(ORACLE_PREFIX + oracle.what)
        }

        is CaseRead.Malformed -> {
            Verdict.Blocked(ORACLE_PREFIX + oracle.reason)
        }

        is CaseRead.Loaded -> {
            when (run) {
                is CaseRead.Missing -> Verdict.Blocked(RUN_PREFIX + run.what)
                is CaseRead.Malformed -> Verdict.Blocked(RUN_PREFIX + run.reason)
                is CaseRead.Loaded -> compareLoaded(oracle, run, policy, provenance)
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
    provenance: Provenance?,
): Verdict {
    val blocker =
        try {
            provenance?.let { expected -> requireTrustedOracle(oracle.manifest, run.manifest, expected) }
            comparabilityProblem(oracle.manifest, run.manifest)
        } catch (untrusted: UntrustedOracleException) {
            untrusted.reason
        }
    if (blocker != null) {
        return Verdict.Blocked(blocker)
    }
    // A timeout means the behaviour was never observed, so matching timeouts are not agreement.
    val timeouts = timeoutReasons(ORACLE_PREFIX, oracle.rows) + timeoutReasons(RUN_PREFIX, run.rows)
    val differences = timeouts + rowDifferences(oracle.rows, run.rows, policy)
    return if (differences.isEmpty()) {
        Verdict.Pass
    } else {
        Verdict.Fail(differences.take(MAX_REPORTED_DIFFERENCES))
    }
}

private fun timeoutReasons(
    side: String,
    rows: List<OutcomeRow>,
): List<String> = rows.filter { row -> row.kind == KIND_TIMEOUT }.map { row -> "$side${row.step}/${row.kind}/${row.payload}" }

/** The oracle cannot stand for the expected baseline; the message says why. Reported as BLOCKED. */
private class UntrustedOracleException(
    val reason: String,
) : Exception(reason)

/** Revisions must be full commit ids before they are compared, so an abbreviation cannot match itself. */
private fun requireTrustedOracle(
    oracle: Manifest,
    run: Manifest,
    provenance: Provenance,
) {
    if (!COMMIT_ID.matches(provenance.expectedBaseline)) {
        throw UntrustedOracleException("expected baseline ${provenance.expectedBaseline} is not a 40-digit lowercase commit id")
    }
    if (!COMMIT_ID.matches(oracle.revision)) {
        throw UntrustedOracleException("oracle revision ${oracle.revision} is not a 40-digit lowercase commit id")
    }
    if (!COMMIT_ID.matches(run.revision)) {
        throw UntrustedOracleException("run revision ${run.revision} is not a 40-digit lowercase commit id")
    }
    if (oracle.revision != provenance.expectedBaseline) {
        throw UntrustedOracleException("oracle was recorded at ${oracle.revision}, expected baseline ${provenance.expectedBaseline}")
    }
    if (!oracle.cleanTree) {
        throw UntrustedOracleException("oracle was recorded from a dirty tree at ${oracle.revision}")
    }
}

private fun comparabilityProblem(
    oracle: Manifest,
    run: Manifest,
): String? =
    when {
        oracle.schema != SCHEMA_ID -> {
            ORACLE_SCHEMA_PREFIX + oracle.schema + EXPECTED_MIDDLE + SCHEMA_ID
        }

        run.schema != SCHEMA_ID -> {
            RUN_SCHEMA_PREFIX + run.schema + EXPECTED_MIDDLE + SCHEMA_ID
        }

        oracle.role != ROLE_BASELINE -> {
            ORACLE_ROLE_PREFIX + oracle.role + NOT_MIDDLE + ROLE_BASELINE
        }

        oracle.case != run.case -> {
            CASE_NAME_PREFIX + run.case + CASE_NAME_MIDDLE + oracle.case
        }

        oracle.fixtureHash != run.fixtureHash -> {
            FIXTURE_HASH_PREFIX + oracle.fixtureHash + RUN_MIDDLE + run.fixtureHash + CLOSING_PAREN
        }

        oracle.driverHash != run.driverHash -> {
            DRIVER_HASH_PREFIX + oracle.driverHash + RUN_MIDDLE + run.driverHash + CLOSING_PAREN
        }

        oracle.os != run.os || oracle.arch != run.arch -> {
            HOST_DIFFERS_PREFIX + oracle.os + SLASH + oracle.arch + RUN_MIDDLE + run.os + SLASH + run.arch + CLOSING_PAREN
        }

        else -> {
            null
        }
    }

private fun rowDifferences(
    expected: List<OutcomeRow>,
    actual: List<OutcomeRow>,
    policy: ComparatorPolicy,
): List<String> {
    val differences = mutableListOf<String>()
    if (expected.size != actual.size) {
        differences += ROW_COUNT_PREFIX + actual.size + ORACLE_MIDDLE + expected.size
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
    val where = ROW_PREFIX + index + ROW_WHERE_OPEN + expected.step + SLASH + expected.kind + CLOSING_PAREN_ROW
    val differences = mutableListOf<String>()
    if (expected.ordinal != actual.ordinal || actual.ordinal != index) {
        differences += where + ORDINAL_MIDDLE + actual.ordinal + ORACLE_MIDDLE + expected.ordinal
    }
    if (expected.case != actual.case || expected.step != actual.step || expected.kind != actual.kind) {
        differences += where + GOT_MIDDLE + actual.case + SLASH + actual.step + SLASH + actual.kind
    }
    if (expected.payload != actual.payload) {
        differences += where + PAYLOAD_MIDDLE + actual.payload + ORACLE_QUOTE_MIDDLE + expected.payload + CLOSING_QUOTE
    }
    if (expected.floats.keys.toList() != actual.floats.keys.toList()) {
        differences += where + FLOAT_FIELDS_MIDDLE + actual.floats.keys + ORACLE_MIDDLE + expected.floats.keys
    } else {
        expected.floats.forEach { entry ->
            val got = actual.floats.getValue(entry.key)
            if (abs(got - entry.value) > policy.toleranceFor(entry.key) || got.isNaN() != entry.value.isNaN()) {
                differences += where + FIELD_MIDDLE + entry.key + EQUALS + got + ORACLE_MIDDLE + entry.value
            }
        }
    }
    return differences
}

private fun parsePolicy(json: JsonObject): PolicyRead {
    val schema = json[KEY_SCHEMA]?.jsonPrimitive?.content
    if (schema != POLICY_SCHEMA_ID) {
        return PolicyRead.Invalid(POLICY_SCHEMA_PREFIX + schema + EXPECTED_MIDDLE + POLICY_SCHEMA_ID)
    }
    val tolerances = requireNotNull(json[KEY_FLOAT_TOLERANCE]) { "missing floatTolerance" }.jsonObject
    val default = tolerance(tolerances[KEY_DEFAULT], KEY_DEFAULT)
    val fields =
        tolerances[KEY_FIELDS]?.jsonObject?.mapValues { entry -> tolerance(entry.value, entry.key) } ?: emptyMap()
    return PolicyRead.Loaded(ComparatorPolicy(default, fields))
}

/** A tolerance must be a finite JSON number, not below zero; a quoted `"NaN"` would pass every comparison. */
private fun tolerance(
    value: JsonElement?,
    name: String,
): Double {
    val primitive = requireNotNull(value) { "missing tolerance $name" }.jsonPrimitive
    require(!primitive.isString) { "tolerance $name is a string, not a number" }
    val number = requireNotNull(primitive.doubleOrNull) { "tolerance $name is not a number" }
    require(number.isFinite() && number >= 0.0) { "tolerance $name must be finite and at least 0, got $number" }
    return number
}
