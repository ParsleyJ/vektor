package knotary.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/** Folders that hold no source of the project: what a build writes, and installed packages. */
private val notSources = setOf("build", "node_modules")

/**
 * FV-06 rule 7: a file under a `src/` folder that Git ignores compiles here and nowhere else, so every lane that
 * checks fails on it, naming each one. A `src/` folder inside one of [notSources] is no source.
 */
abstract class VerifyIgnoredSourcesTask
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:Internal
        abstract val repository: DirectoryProperty

        @TaskAction
        fun verify() {
            val output = ByteArrayOutputStream()
            val result =
                exec.exec {
                    it.workingDir = repository.get().asFile
                    it.commandLine(
                        "git",
                        // names as they are, not quoted with their bytes in octal
                        "-c",
                        "core.quotePath=off",
                        "ls-files",
                        "--others",
                        "--ignored",
                        "--exclude-standard",
                        "--",
                        ":(glob)**/src/**",
                    )
                    it.standardOutput = output
                    it.errorOutput = output
                    it.isIgnoreExitValue = true
                }
            val lines = output.toString().lines().filter { it.isNotBlank() }
            if (result.exitValue != 0) {
                throw GradleException(
                    "FV-06: Git can't say which files it ignores here, so this lane can't check it:\n" +
                        lines.joinToString(separator = "\n"),
                )
            }
            val sources = lines.filter { isSource(path = it) }
            if (sources.isNotEmpty()) {
                throw GradleException(
                    "FV-06: Git ignores these files under src/:\n" +
                        sources.joinToString(separator = "\n") { "  $it: delete it or track it" },
                )
            }
        }
    }

/** No folder of [notSources] comes before the first `src/` folder of [path]. */
private fun isSource(path: String): Boolean = path.split('/').takeWhile { it != "src" }.none { it in notSources }
