package com.parsleyj.vektor.replay

import java.io.File
import java.nio.file.Files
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

    private fun verdictOf(
        runRows: List<OutcomeRow>,
        oracleManifest: Manifest = manifest(),
        runManifest: Manifest = manifest().copy(role = "candidate"),
        policy: ComparatorPolicy = strict,
    ): Verdict {
        val oracle = tempDir()
        val run = tempDir()
        writeCase(File(oracle, CASE), oracleManifest, rows())
        writeCase(File(run, CASE), runManifest, runRows)
        return overall(compareRuns(oracle, run, policy))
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
