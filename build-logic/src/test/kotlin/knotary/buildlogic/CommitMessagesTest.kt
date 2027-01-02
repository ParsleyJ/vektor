package knotary.buildlogic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommitMessagesTest {
    @Test
    fun `TS-03 GV-04 rejects attributed commits and passes a clean history`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("clean")
        project.gradle("verifyCommitMessages").build()
        project.commit("change", "Co-Authored-By: Example <test@example.invalid>")
        val output = project.gradle("verifyCommitMessages").buildAndFail().output
        assertTrue(actual = "GV-04: attribution in commit messages" in output, message = output)
        project.git("update-ref", "refs/remotes/origin/main", "HEAD")
        project.commit("change", "Claude-Session: abc")
        val session = project.gradle("verifyCommitMessages").buildAndFail().output
        assertTrue(actual = "GV-04: attribution in commit messages" in session, message = session)
    }

    @Test
    fun `TS-03 GV-04 rejects the attribution line that Claude Code writes`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change", "🤖 Generated with [Claude Code](https://claude.com/claude-code)")
        val output = project.gradle("verifyCommitMessages").buildAndFail().output
        assertTrue(actual = "GV-04: attribution in commit messages" in output, message = output)
    }

    @Test
    fun `TS-03 GV-04 rejects generation lines that name an AI tool, and ordinary text passes`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change", "Generated with Example")
        project.commit("change", "The rule files are\ngenerated with ./gradlew writeRules")
        project.gradle("verifyCommitMessages").build()
        for (line in listOf("Created with Claude Code", "Made by Cursor", "Written using ChatGPT")) {
            project.git("update-ref", "refs/remotes/origin/main", "HEAD")
            project.commit("change", line)
            val output = project.gradle("verifyCommitMessages").buildAndFail().output
            assertTrue(actual = "GV-04: attribution in commit messages" in output, message = "$line\n$output")
        }
    }

    @Test
    fun `TS-03 GV-04 rejects model names in author or tool trailers, but not ordinary discussion`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        for (body in listOf(
            "Explain how Gemini works.",
            "Note: the cursor keeps its column on undo",
            "Signed-off-by: Claude Dupont <claude@example.com>",
            "Signed-off-by: Jane Doe <jane@cursor.com>",
        )) {
            project.commit("document it", body)
            project.gradle("verifyCommitMessages").build()
        }
        for (body in listOf(
            "Reviewed-by: Gemini",
            "Model: GPT-4",
            "Generated-by: Claude",
            "Assisted-by: Cursor",
            "Signed-off-by: Claude <claude@anthropic.com>",
        )) {
            project.git("update-ref", "refs/remotes/origin/main", "HEAD")
            project.commit("change", body)
            val output = project.gradle("verifyCommitMessages").buildAndFail().output
            assertTrue(actual = "GV-04: attribution in commit messages" in output, message = "$body\n$output")
        }
    }

    @Test
    fun `TS-03 GV-04 runs in repo but not module lane`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        val repo = project.gradle(":gate", "-m").build().output
        val module = project.gradle(":app:gate", "-m").build().output
        assertTrue(actual = ":verifyCommitMessages" in repo, message = repo)
        assertTrue(actual = ":verifyCommitMessages" !in module, message = module)
    }

    @Test
    fun `TS-03 GV-04 uses the remote default branch when it is not main`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change", "Co-Authored-By: Example <test@example.invalid>")
        project.commit("clean")
        project.git("update-ref", "refs/remotes/origin/integration", "HEAD")
        project.git("symbolic-ref", "refs/remotes/origin/HEAD", "refs/remotes/origin/integration")
        project.gradle("verifyCommitMessages").build()
    }

    @Test
    fun `TS-03 GV-04 refuses a missing base`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change")
        val output =
            project
                .gradle("verifyCommitMessages", environment = mapOf(pair = "KNOTARY_BASE_REF" to "does-not-exist"))
                .buildAndFail()
                .output
        assertTrue(actual = "GV-04: git merge-base" in output, message = output)
    }

    @Test
    fun `TS-03 GV-04 treats an empty base variable as unset`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change")
        project.gradle("verifyCommitMessages", environment = mapOf(pair = "GITHUB_BASE_REF" to "")).build()
        project
            .gradle(
                "verifyCommitMessages",
                environment = mapOf("KNOTARY_BASE_REF" to "", "GITHUB_BASE_REF" to ""),
            ).build()
    }

    @Test
    fun `TS-03 GV-04 passes a repository without commits`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        project.gradle("verifyCommitMessages").build()
    }

    @Test
    fun `TS-03 GV-04 ignores git warnings on stderr`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change")
        project.git("branch", "base", "HEAD~1")
        project.git("tag", "base", "HEAD~1")
        project.gradle("verifyCommitMessages", environment = mapOf(pair = "KNOTARY_BASE_REF" to "base")).build()
    }

    @Test
    fun `TS-03 GV-04 falls back to origin main when origin HEAD names a deleted branch`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.commit("change")
        project.git("symbolic-ref", "refs/remotes/origin/HEAD", "refs/remotes/origin/deleted")
        project.gradle("verifyCommitMessages").build()
    }

    @Test
    fun `TS-03 GV-04 verifyCommitMessages is a verification task with a description`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        val output = project.gradle("tasks", "--group", "verification").build().output
        assertTrue(actual = "verifyCommitMessages - " in output, message = output)
    }

    @Test
    fun `TS-03 GV-04 test projects ignore the caller's GIT and KNOTARY variables`(
        @TempDir dir: File,
    ) {
        val sentinel = File(dir, "sentinel").apply { mkdirs() }
        gitIn(dir = sentinel, arguments = listOf("init", "--quiet"))
        gitIn(
            dir = sentinel,
            arguments =
                listOf(
                    "-c",
                    "user.name=Test",
                    "-c",
                    "user.email=t@example.invalid",
                    "commit",
                    "--allow-empty",
                    "-m",
                    "sentinel",
                ),
        )
        val before = gitIn(dir = sentinel, arguments = listOf("log", "--all", "--format=%H %s"))
        val project =
            lanes(
                dir = File(dir, "project"),
                ":app",
                environment =
                    System.getenv() +
                        mapOf(
                            "GIT_DIR" to sentinel.resolve(relative = ".git").path,
                            "GITHUB_BASE_REF" to "starter-first",
                            "KNOTARY_BASE_REF" to "starter-first",
                        ),
            )
        project.gradle("verifyCommitMessages").build()
        assertEquals(
            expected = before,
            actual = gitIn(dir = sentinel, arguments = listOf("log", "--all", "--format=%H %s")),
        )
    }

    private fun gitIn(
        dir: File,
        arguments: List<String>,
    ): String {
        val process =
            ProcessBuilder(listOf(element = "git") + arguments)
                .directory(dir)
                .redirectErrorStream(true)
                .apply {
                    environment().clear()
                    environment().putAll(
                        from =
                            System.getenv().filterKeys { key ->
                                !key.startsWith(prefix = "GIT_") && !key.startsWith(prefix = "KNOTARY_") &&
                                    key != "GITHUB_BASE_REF"
                            } + mapOf(pair = "GIT_CONFIG_GLOBAL" to "/dev/null"),
                    )
                }.start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(expected = 0, actual = process.waitFor(), message = output)
        return output
    }
}
