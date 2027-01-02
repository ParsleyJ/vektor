package knotary.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/**
 * GV-04: checks the commit messages since the merge base.
 *
 * A repository without a commit has no message to check and passes. The base is [baseRef] when it is set, or else
 * the remote's default branch, then `origin/main`, as `gate.sh` does. A `generated with` line counts only when the
 * same line names an AI tool, and model names are read only in trailers that name an author or a tool.
 */
abstract class VerifyCommitMessagesTask
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:Internal
        abstract val repository: DirectoryProperty

        @get:Input
        @get:Optional
        abstract val baseRef: Property<String>

        @TaskAction
        fun verify() {
            checkRepository()
            if (!hasCommit()) {
                return
            }
            val base = findBase()
            val messages =
                git(command = listOf("log", "--format=%H%x00%B%x00%(trailers:unfold)%x00", "$base..HEAD"))
            val bad =
                messages.split('\u0000').chunked(size = COMMIT_FIELDS).filter {
                    it.size == COMMIT_FIELDS && isAttributed(body = it[1], trailers = it[2])
                }
            if (bad.isNotEmpty()) {
                throw GradleException("GV-04: attribution in commit messages: ${bad.joinToString { it[0].trim() }}")
            }
        }

        private fun checkRepository() {
            val result = run(command = listOf("rev-parse", "--is-inside-work-tree"))
            if (result.exit != 0) {
                throw GradleException("GV-04: git rev-parse --is-inside-work-tree failed: ${result.describe()}")
            }
        }

        /** No commit yet means no message to check. */
        private fun hasCommit(): Boolean = run(command = listOf("rev-parse", "--verify", "--quiet", "HEAD")).exit == 0

        private fun findBase(): String {
            val value = baseRef.orNull
            val named =
                if (value.isNullOrBlank()) {
                    null
                } else {
                    value
                }
            val candidates =
                if (named == null) {
                    DEFAULT_BASES
                } else {
                    listOf(element = named)
                }
            val failures = mutableListOf<String>()
            for (candidate in candidates) {
                val result = run(command = listOf("merge-base", candidate, "HEAD"))
                if (result.exit == 0 && result.output.isNotBlank()) {
                    return result.output.trim()
                }
                failures += "GV-04: git merge-base $candidate HEAD failed: ${result.describe()}"
            }
            throw GradleException(failures.joinToString(separator = "\n"))
        }

        private fun isAttributed(
            body: String,
            trailers: String,
        ): Boolean =
            ATTRIBUTION.containsMatchIn(input = body) ||
                generatedAttribution(input = body) ||
                trailerAttribution(trailers = trailers)

        private fun generatedAttribution(input: String): Boolean =
            GENERATION.findAll(input = input).any { match ->
                val rest = match.groupValues[1]
                AI_NAME.containsMatchIn(input = rest) || CLAUDE_NAME.containsMatchIn(input = rest)
            }

        private fun trailerAttribution(trailers: String): Boolean =
            trailers
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .any { line ->
                    val match = TRAILER.matchEntire(input = line) ?: return@any false
                    val name = match.groupValues[1].trim()
                    isAuthorOrToolTrailer(name = name) &&
                        namesAi(text = line, value = match.groupValues[2])
                }

        private fun isAuthorOrToolTrailer(name: String): Boolean {
            val lower = name.lowercase()
            return lower.endsWith(suffix = "-by") ||
                lower.endsWith(suffix = "-with") ||
                lower.endsWith(suffix = "-session") ||
                lower == "agent" ||
                lower == "model"
        }

        /** `Claude` alone may be a person: with a model name, the vendor's address, or no address at all it is AI. */
        private fun namesAi(
            text: String,
            value: String,
        ): Boolean {
            if (AI_NAME.containsMatchIn(input = text)) {
                return true
            }
            if (!CLAUDE_NAME.containsMatchIn(input = text)) {
                return false
            }
            if (CLAUDE_MODEL.containsMatchIn(input = text) || ANTHROPIC.containsMatchIn(input = text)) {
                return true
            }
            val domain = EMAIL_DOMAIN.find(input = value)?.groupValues?.get(index = 1)
            return domain == null || "anthropic.com" in domain
        }

        private fun git(command: List<String>): String {
            val result = run(command = command)
            if (result.exit != 0) {
                throw GradleException(
                    "GV-04: git ${command.joinToString(separator = " ")} failed: ${result.describe()}",
                )
            }
            return result.output
        }

        /** Stdout stays apart from stderr, which only a failure shows: git warns on stderr and still succeeds. */
        private fun run(command: List<String>): GitResult {
            val output = ByteArrayOutputStream()
            val errors = ByteArrayOutputStream()
            val result =
                exec.exec {
                    it.workingDir = repository.get().asFile
                    it.commandLine(listOf(element = "git") + command)
                    it.standardOutput = output
                    it.errorOutput = errors
                    it.isIgnoreExitValue = true
                }
            return GitResult(exit = result.exitValue, output = output.toString(), errors = errors.toString())
        }

        private companion object {
            const val COMMIT_FIELDS = 3
            val DEFAULT_BASES = listOf("origin/HEAD", "origin/main")
            val ATTRIBUTION = Regex(pattern = """(?im)^[^\p{L}\p{N}]*(?:Co-Authored-By\s*:|Claude-Session\b)""")
            val GENERATION =
                Regex(pattern = """(?im)^[^\p{L}\p{N}]*(?:generated|created|made|written)\s+(?:with|by|using)\b(.*)$""")
            val AI_NAME =
                Regex(
                    pattern =
                        """\b(?:ChatGPT|GPT(?:-[\w.]+)?|OpenAI|Anthropic|Gemini|Copilot|Codex|""" +
                            """Llama|Mistral|DeepSeek|Grok|Qwen|Cline|Aider|OpenCode|Cursor|Windsurf)\b""",
                )
            val CLAUDE_NAME = Regex(pattern = """\bClaude\b""")
            val CLAUDE_MODEL = Regex(pattern = """\bClaude\s+(?:Code|Sonnet|Opus|Haiku|Instant|\d[\w.]*)""")
            val ANTHROPIC = Regex(pattern = """(?i)\banthropic(?:\.com)?\b""")
            val EMAIL_DOMAIN = Regex(pattern = """@([\w.-]+)""")
            val TRAILER = Regex(pattern = """^([^:]+):\s*(.*)$""")
        }
    }

/** What one git command wrote, its stdout and stderr kept apart. */
private class GitResult(
    val exit: Int,
    val output: String,
    val errors: String,
) {
    /** What it wrote, for a failure message. */
    fun describe(): String = (output + errors).trim()
}
