package com.parsleyj.vektor.replay

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/** Negative controls: every tampering below must give FAIL or BLOCKED, never PASS. */
class ComparatorTest {
    private val strict = ComparatorPolicy(default = 0.0, fields = emptyMap())

    @Test
    fun identicalRunsPass() {
        assertEquals(Verdict.Pass, verdictOf(rows()))
    }

    @Test
    fun reorderedRowsFail() {
        val original = rows()
        val swapped = listOf(original[1].copy(ordinal = 0), original[0].copy(ordinal = 1)) + original.drop(2)
        assertFail(verdictOf(swapped))
    }

    @Test
    fun droppedRowFails() {
        assertFail(verdictOf(rows().dropLast(1)))
    }

    @Test
    fun corruptedHashFails() {
        val original = rows()
        val corrupted =
            original.map { row ->
                if (row.kind == "pixels") {
                    row.copy(payload = "4x4 sha256:00")
                } else {
                    row
                }
            }
        assertFail(verdictOf(corrupted))
    }

    @Test
    fun floatBeyondZeroToleranceFails() {
        assertFail(verdictOf(rows().map { row -> row.copy(floats = row.floats.mapValues { entry -> entry.value + 1e-6 }) }))
    }

    @Test
    fun floatWithinFieldToleranceStillPasses() {
        val loose = ComparatorPolicy(default = 0.0, fields = mapOf("box.x" to 1e-3))
        val nudged =
            rows().map { row ->
                row.copy(
                    floats =
                        row.floats.mapValues { entry ->
                            if (entry.key ==
                                "box.x"
                            ) {
                                entry.value + 1e-6
                            } else {
                                entry.value
                            }
                        },
                )
            }
        assertEquals(Verdict.Pass, verdictOf(nudged, policy = loose))
    }

    @Test
    fun missingFixtureIsBlocked() {
        val oracle = tempDir()
        val run = tempDir()
        writeCase(File(oracle, CASE), manifest(), rows())
        writeCase(File(oracle, "other/case"), manifest().copy(case = "other/case"), rows("other/case"))
        writeCase(File(run, CASE), manifest().copy(role = "candidate"), rows())
        val verdicts = compareRuns(oracle, run, strict)
        assertBlocked(overall(verdicts))
    }

    @Test
    fun changedFixtureHashIsBlocked() {
        assertBlocked(verdictOf(rows(), runManifest = manifest().copy(role = "candidate", fixtureHash = "sha256:changed")))
    }

    @Test
    fun oracleNotBaselineIsBlocked() {
        assertBlocked(verdictOf(rows(), oracleManifest = manifest().copy(role = "candidate")))
    }

    @Test
    fun schemaMismatchIsBlocked() {
        assertBlocked(verdictOf(rows(), runManifest = manifest().copy(role = "candidate", schema = "vektor.replay/v0")))
    }

    @Test
    fun malformedRowIsBlocked() {
        val oracle = tempDir()
        val run = tempDir()
        writeCase(File(oracle, CASE), manifest(), rows())
        writeCase(File(run, CASE), manifest().copy(role = "candidate"), rows())
        File(run, "$CASE/$OUTCOMES_FILE").appendText("{\"ordinal\":\"x\"}\n")
        assertBlocked(overall(compareRuns(oracle, run, strict)))
    }

    @Test
    fun missingOracleIsBlocked() {
        val run = tempDir()
        writeCase(File(run, CASE), manifest().copy(role = "candidate"), rows())
        assertBlocked(overall(compareRuns(File(tempDir(), "absent"), run, strict)))
    }

    @Test
    fun oracleFromAnotherRevisionIsBlocked() {
        val baseline = Provenance(expectedBaseline = "0".repeat(40))
        val elsewhere = manifest().copy(revision = "1".repeat(40))
        assertBlocked(verdictOf(rows(), oracleManifest = elsewhere, runManifest = candidate("2"), provenance = baseline))
        assertEquals(Verdict.Pass, verdictOf(rows(), runManifest = candidate("2"), provenance = baseline))
    }

    @Test
    fun oracleFromDirtyTreeIsBlocked() {
        val provenance = Provenance(expectedBaseline = "0".repeat(40))
        assertBlocked(
            verdictOf(rows(), oracleManifest = manifest().copy(cleanTree = false), runManifest = candidate("2"), provenance = provenance),
        )
    }

    @Test
    fun abbreviatedOrUppercaseRevisionIsBlockedEvenWhenEqual() {
        listOf("5217aff3", "A".repeat(40), "0".repeat(41)).forEach { revision ->
            val claimed = Provenance(expectedBaseline = revision)
            val oracle = manifest().copy(revision = revision)
            assertBlocked(verdictOf(rows(), oracleManifest = oracle, runManifest = candidate("2"), provenance = claimed))
        }
        val abbreviatedRun = manifest().copy(role = "candidate", revision = "2222")
        assertBlocked(verdictOf(rows(), runManifest = abbreviatedRun, provenance = Provenance("0".repeat(40))))
    }

    @Test
    fun identicalTimeoutTracesFail() {
        // Both sides timed out at the same wait: the rows agree, but nothing was observed.
        val timedOut = rows() + OutcomeRow(rows().size, CASE, "delayed", KIND_TIMEOUT, "resolver-entry", emptyMap())
        assertFail(verdictOf(timedOut, oracleRows = timedOut))
        assertFail(verdictOf(rows(), oracleRows = timedOut))
        assertFail(verdictOf(timedOut))
    }

    @Test
    fun timeoutInEitherCaptureRefusesTheSeal() {
        val timedOut = rows() + OutcomeRow(rows().size, CASE, "cancelled", KIND_TIMEOUT, "cancellation", emptyMap())
        assertFail(verdictOf(timedOut, oracleRows = timedOut, runManifest = manifest()))
    }

    @Test
    fun quotedBooleanOrNumberInManifestOrRowIsMalformed() {
        val dir = tempDir()
        writeCase(dir, manifest(), rows())
        val manifestFile = File(dir, MANIFEST_FILE)
        val original = manifestFile.readText()
        manifestFile.writeText(original.replace("\"cleanTree\":true", "\"cleanTree\":\"true\""))
        assertMalformed(readCase(dir))
        manifestFile.writeText(original)
        val outcomes = File(dir, OUTCOMES_FILE)
        outcomes.writeText(outcomes.readText().replaceFirst("\"ordinal\":0", "\"ordinal\":\"0\""))
        assertMalformed(readCase(dir))
    }

    @Test
    fun unreadableManifestIsBlockedNotThrown() {
        val oracle = tempDir()
        writeCase(File(oracle, CASE), manifest(), rows())
        val run = tempDir()
        writeCase(File(run, CASE), manifest().copy(role = "candidate"), rows())
        val manifestPath = File(run, "$CASE/$MANIFEST_FILE").toPath()
        val readable: Set<PosixFilePermission> = Files.getPosixFilePermissions(manifestPath)
        Files.setPosixFilePermissions(manifestPath, emptySet())
        try {
            assertBlocked(overall(compareRuns(oracle, run, strict)))
        } finally {
            Files.setPosixFilePermissions(manifestPath, readable)
        }
    }

    @Test
    fun printedDiagnosticCannotForgeAVerdictLine() {
        assertEquals("missing /tmp/x\\nverdict: PASS\\r", oneLine("missing /tmp/x\nverdict: PASS\r"))
    }

    @Test
    fun unreadablePolicyIsInvalidNotThrown() {
        val file = File(tempDir(), "policy.json")
        file.writeText("""{"schema":"$POLICY_SCHEMA_ID","floatTolerance":{"default":0,"fields":{}}}""")
        Files.setPosixFilePermissions(file.toPath(), emptySet())
        when (val read = readPolicy(file)) {
            is PolicyRead.Invalid -> Unit
            is PolicyRead.Loaded -> fail("unreadable policy loaded as ${read.policy}")
        }
    }

    @Test
    fun nonFiniteOrNegativeToleranceIsInvalid() {
        listOf("\"NaN\"", "\"0.1\"", "-1", "1e999", "null").forEach { bad ->
            val file = File(tempDir(), "policy.json")
            file.writeText("""{"schema":"$POLICY_SCHEMA_ID","floatTolerance":{"default":0,"fields":{"box.x":$bad}}}""")
            when (val read = readPolicy(file)) {
                is PolicyRead.Invalid -> Unit
                is PolicyRead.Loaded -> fail("tolerance $bad loaded as ${read.policy}")
            }
        }
        val good = File(tempDir(), "policy.json")
        good.writeText("""{"schema":"$POLICY_SCHEMA_ID","floatTolerance":{"default":0,"fields":{"box.x":0.001}}}""")
        assertEquals(PolicyRead.Loaded(ComparatorPolicy(0.0, mapOf("box.x" to 0.001))), readPolicy(good))
    }

    private fun candidate(digit: String): Manifest = manifest().copy(role = "candidate", revision = digit.repeat(40))

    private fun verdictOf(
        runRows: List<OutcomeRow>,
        oracleManifest: Manifest = manifest(),
        runManifest: Manifest = manifest().copy(role = "candidate"),
        policy: ComparatorPolicy = strict,
        provenance: Provenance? = null,
        oracleRows: List<OutcomeRow> = rows(),
    ): Verdict {
        val oracle = tempDir()
        val run = tempDir()
        writeCase(File(oracle, CASE), oracleManifest, oracleRows)
        writeCase(File(run, CASE), runManifest, runRows)
        return overall(compareRuns(oracle, run, policy, provenance))
    }

    private fun rows(case: String = CASE): List<OutcomeRow> {
        val trace = Trace(case)
        trace.add("load", "resolve", "asset://tile.png -> 70")
        trace.add("raster", "pixels", "4x4 sha256:abc")
        trace.add("slot", "element-box", "slot:leaf template units", mapOf("box.x" to 2.0, "box.y" to 2.0))
        trace.add("slot", "missing-anchors", "slot:none")
        return trace.rows
    }

    private fun manifest(): Manifest =
        Manifest(
            schema = SCHEMA_ID,
            case = CASE,
            revision = "0".repeat(40),
            role = ROLE_BASELINE,
            root = "/abs/root",
            cleanTree = true,
            recordedAt = "2026-01-01T00:00:00Z",
            jdk = "21",
            kotlin = "2.4.21",
            gradle = "9.8.2",
            os = "Mac OS X",
            arch = "aarch64",
            fixtureHash = "sha256:fixture",
            driverHash = "sha256:driver",
        )

    private fun tempDir(): File = Files.createTempDirectory("replay-test").toFile().also { dir -> dir.deleteOnExit() }

    private fun assertFail(verdict: Verdict) {
        when (verdict) {
            is Verdict.Fail -> Unit

            is Verdict.Pass,
            is Verdict.Blocked,
            -> fail("expected FAIL, got $verdict")
        }
    }

    private fun assertMalformed(read: CaseRead) {
        when (read) {
            is CaseRead.Malformed -> Unit

            is CaseRead.Loaded,
            is CaseRead.Missing,
            -> fail("expected Malformed, got $read")
        }
    }

    private fun assertBlocked(verdict: Verdict) {
        when (verdict) {
            is Verdict.Blocked -> Unit

            is Verdict.Pass,
            is Verdict.Fail,
            -> fail("expected BLOCKED, got $verdict")
        }
    }

    private companion object {
        const val CASE: String = "test/case"
    }
}
