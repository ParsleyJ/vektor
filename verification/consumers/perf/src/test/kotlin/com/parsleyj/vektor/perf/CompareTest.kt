package com.parsleyj.vektor.perf

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompareTest {
    private val policy = Policy(runs = 4, protocol = Protocol(warmupSamples = 1, samples = 1), alpha = 0.001, maxRelativeIqr = 0.15)
    private val workloads = setOf("a", "b")

    @Test
    fun `identical complete run passes`() {
        assertVerdict(0, "verdict: PASS", runDir(pairs = 4))
    }

    @Test
    fun `missing allocation figure is unstable whether null or absent`() {
        val nulled = runDir(pairs = 4)
        File(nulled, "candidate-02.jsonl").writeText(line("a", bytes = "null") + line("b"))
        assertVerdict(2, "verdict: UNSTABLE", nulled)
        val absent = runDir(pairs = 4)
        File(absent, "candidate-02.jsonl").writeText(line("a", bytes = null) + line("b"))
        assertVerdict(2, "verdict: UNSTABLE", absent)
    }

    @Test
    fun `missing process file is blocked`() {
        val dir = runDir(pairs = 4)
        File(dir, "candidate-01.jsonl").delete()
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `run cut short of its declared pair count is blocked`() {
        // Eight pairs declared, four measured: the four would satisfy the four-pair policy.
        val dir = runDir(pairs = 4, declared = 8)
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `missing manifest is blocked`() {
        val dir = runDir(pairs = 4)
        File(dir, "manifest.txt").delete()
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `non-canonical process file alias is blocked`() {
        val dir = runDir(pairs = 4)
        File(dir, "candidate-0.jsonl").writeText(line("a") + line("b"))
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `empty process file is blocked`() {
        val dir = runDir(pairs = 4)
        File(dir, "baseline-03.jsonl").writeText("")
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `duplicated or missing workload is blocked`() {
        val duplicated = runDir(pairs = 4)
        File(duplicated, "baseline-00.jsonl").writeText(line("a") + line("a") + line("b"))
        assertVerdict(2, "verdict: BLOCKED", duplicated)
        val missing = runDir(pairs = 4)
        File(missing, "baseline-00.jsonl").writeText(line("a"))
        assertVerdict(2, "verdict: BLOCKED", missing)
    }

    @Test
    fun `null checksums everywhere are blocked, not equal`() {
        val dir = runDir(pairs = 4, checksum = "null")
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `quoted or absent median is blocked`() {
        val quoted = runDir(pairs = 4)
        File(quoted, "baseline-01.jsonl").writeText(line("a").replace("100.0", "\"100.0\"") + line("b"))
        assertVerdict(2, "verdict: BLOCKED", quoted)
        val absent = runDir(pairs = 4)
        File(absent, "baseline-01.jsonl").writeText(line("a").replace("\"medianNsPerOp\":100.0,", "") + line("b"))
        assertVerdict(2, "verdict: BLOCKED", absent)
    }

    @Test
    fun `negative median in every process is blocked`() {
        assertVerdict(2, "verdict: BLOCKED", runDir(pairs = 4, median = "-1.0"))
    }

    @Test
    fun `zero median in every process is blocked`() {
        assertVerdict(2, "verdict: BLOCKED", runDir(pairs = 4, median = "0.0"))
    }

    @Test
    fun `negative allocation in every process is blocked`() {
        assertVerdict(2, "verdict: BLOCKED", runDir(pairs = 4, bytes = "-1.0"))
    }

    @Test
    fun `placeholder checksum string in every process is blocked`() {
        assertVerdict(2, "verdict: BLOCKED", runDir(pairs = 4, checksum = "\"null\""))
    }

    @Test
    fun `uppercase checksum in every process is blocked`() {
        assertVerdict(2, "verdict: BLOCKED", runDir(pairs = 4, checksum = "\"C\""))
    }

    @Test
    fun `zero-padded checksum in every process is blocked`() {
        assertVerdict(2, "verdict: BLOCKED", runDir(pairs = 4, checksum = "\"0c\""))
    }

    @Test
    fun `directory named like a process file is blocked`() {
        val dir = runDir(pairs = 4)
        val file = File(dir, "candidate-00.jsonl")
        file.delete()
        file.mkdir()
        assertVerdict(2, "verdict: BLOCKED", dir)
    }

    @Test
    fun `unreadable manifest or process file is blocked`() {
        val manifest = runDir(pairs = 4)
        revokeRead(File(manifest, "manifest.txt"))
        assertVerdict(2, "verdict: BLOCKED", manifest)
        val process = runDir(pairs = 4)
        revokeRead(File(process, "baseline-02.jsonl"))
        assertVerdict(2, "verdict: BLOCKED", process)
    }

    @Test
    fun `short run is diagnostic even when every row passes`() {
        assertVerdict(2, "verdict: DIAGNOSTIC", runDir(pairs = 2))
    }

    private fun assertVerdict(
        exit: Int,
        verdictPrefix: String,
        dir: File,
    ) {
        val out = ByteArrayOutputStream()
        val previous = System.out
        System.setOut(PrintStream(out))
        val status =
            try {
                compareRun(policy, dir, workloads)
            } finally {
                System.setOut(previous)
            }
        val last =
            out
                .toString()
                .trim()
                .lines()
                .last()
        assertEquals(exit, status, last)
        assertTrue(last.startsWith(verdictPrefix), last)
    }

    private fun runDir(
        pairs: Int,
        declared: Int = pairs,
        checksum: String = "\"c\"",
        median: String = "100.0",
        bytes: String = "8.0",
    ): File {
        val dir = createTempDirectory("perf-compare").toFile()
        File(dir, "manifest.txt").writeText("baseline=/b x\nruns=$declared\n")
        for (index in 0 until pairs) {
            for (side in listOf("baseline", "candidate")) {
                File(dir, "$side-%02d.jsonl".format(index)).writeText(
                    line("a", bytes, checksum, median) + line("b", bytes, checksum, median),
                )
            }
        }
        return dir
    }

    private fun line(
        workload: String,
        bytes: String? = "8.0",
        checksum: String = "\"c\"",
        median: String = "100.0",
    ): String {
        val alloc = bytes?.let { value -> ""","bytesPerOp":$value""" }.orEmpty()
        return """{"workload":"$workload","medianNsPerOp":$median$alloc,"checksum":$checksum}""" + "\n"
    }

    private fun revokeRead(file: File) {
        val writeOnly: Set<PosixFilePermission> = setOf(PosixFilePermission.OWNER_WRITE)
        Files.setPosixFilePermissions(file.toPath(), writeOnly)
    }
}
