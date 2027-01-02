package knotary.buildlogic

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Isolated Git repository for exercising the gate, with host Git configuration excluded. */
open class GateRepository {
    @TempDir
    lateinit var repository: File

    protected fun gate(
        vararg variables: Pair<String, String>,
        mode: String? = "--only-gv01",
    ): Pair<Int, String> = run(command = listOfNotNull("bash", "gate.sh", mode), *variables)

    protected fun commitOnMain() {
        git("add", "--all")
        git("commit", "--quiet", "-m", "main")
        git("update-ref", "refs/remotes/origin/main", "main")
    }

    /** This repository's `gate.sh`, with a `gradlew` that only says what it was asked to run. */
    protected fun copyGate() {
        write(path = "gate.sh", text = File(System.getProperty("knotary.repository"), "gate.sh").readText())
        write(path = "gradlew", text = "echo \"gradle $*\"")
        repository.resolve(relative = "gradlew").setExecutable(true)
        write(path = ".gitignore", text = "/build/\n")
    }

    protected fun write(
        path: String,
        text: String,
    ) {
        repository.resolve(relative = path).apply { parentFile.mkdirs() }.writeText(text = text)
    }

    protected fun git(vararg arguments: String) {
        val (code, output) =
            run(command = listOf("git", "-c", "user.name=test", "-c", "user.email=test@example.invalid") + arguments)
        assertEquals(expected = 0, actual = code, message = output)
    }

    protected fun run(
        command: List<String>,
        vararg variables: Pair<String, String>,
        directory: File = repository,
    ): Pair<Int, String> {
        val builder = ProcessBuilder(command).directory(directory).redirectErrorStream(true)
        builder.environment().keys.removeAll {
            it.startsWith(prefix = "GIT_") || it.startsWith(prefix = "KNOTARY_") ||
                it == "GITHUB_BASE_REF"
        }
        builder.environment() += mapOf("GIT_CONFIG_GLOBAL" to "/dev/null", *variables)
        val process = builder.start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }

    protected fun assertPasses(
        vararg variables: Pair<String, String>,
        mode: String? = "--only-gv01",
    ): String {
        val (code, output) = gate(*variables, mode = mode)
        assertEquals(expected = 0, actual = code, message = output)
        return output
    }

    protected fun assertFails(vararg files: String) {
        val (code, output) = gate()
        assertEquals(expected = 1, actual = code, message = output)
        for (file in files) {
            assertTrue(actual = "  $file\n" in output, message = "$file isn't in: $output")
        }
    }

    /** The knotary { } block of build.gradle.kts, and the modules.tsv that build-logic would write from it. */
    protected fun declare(
        block: String,
        modules: String,
    ) {
        write(path = BUILD, text = "knotary {\n$block\n}\n")
        write(path = MODULES, text = modules)
    }

    protected companion object {
        const val BUILD = "build.gradle.kts"
        const val MODULES = "build/generated/knotary/modules.tsv"
        const val HELPERS = "    module(\":helpers\") { tier(SupermoduleTier.TESTING) }"
        const val BLOCK =
            "    module(\":paint\") { tier(SupermoduleTier.INFRA); published() } // a kit\n" +
                "    module(\":paint-demo:shared\") { tier(SupermoduleTier.APP) }\n$HELPERS\n" +
                "    module(\":checks\") { tier(SupermoduleTier.VERIFICATION) }"
        const val TSV =
            ":paint\ttier=infra\tpublished # a kit\n:paint-demo:shared tier=app\n" +
                ":helpers tier=testing\n:checks tier=verification\n"
    }
}
