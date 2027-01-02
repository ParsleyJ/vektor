package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import java.io.File
import kotlin.test.assertEquals

/** Writes [text] to [path] under [root], creating its parent folders. */
internal fun writeGenerated(
    root: File,
    path: String,
    text: String,
) {
    root.resolve(relative = path).apply { parentFile.mkdirs() }.writeText(text = text)
}

/** Tracked and new non-ignored files in [root], read with `-z` so that no name is quoted. */
internal fun trackedFiles(root: File): List<String> {
    val process =
        ProcessBuilder("git", "ls-files", "--cached", "--others", "--exclude-standard", "-z")
            .directory(root)
            .redirectErrorStream(true)
            .withoutGitEnvironment()
            .start()
    val listed = process.inputStream.bufferedReader().readText()
    check(value = process.waitFor() == 0) { "git ls-files failed in $root: $listed" }
    return listed.split('\u0000').filter { path -> path.isNotBlank() }
}

/** Runs `git` in [root] with a fixed identity and no inherited `GIT_*` variables, failing on a non-zero exit. */
internal fun git(
    root: File,
    vararg arguments: String,
    environment: Map<String, String> = emptyMap(),
) {
    val process =
        ProcessBuilder(
            listOf("git", "-c", "user.name=test", "-c", "user.email=test@example.invalid") + arguments,
        ).directory(root)
            .redirectErrorStream(true)
            .apply { environment().putAll(from = environment) }
            .withoutGitEnvironment()
            .start()
    val output = process.inputStream.bufferedReader().readText()
    assertEquals(expected = 0, actual = process.waitFor(), message = output)
}

/** The files of [project] and [buildLogic] that lie in a `generated/` folder (`GV-03`). */
internal fun generatedCodeFiles(
    project: List<KoFileDeclaration>,
    buildLogic: List<KoFileDeclaration>,
): List<KoFileDeclaration> =
    (project + buildLogic).filter { file -> "/generated/" in "/${ScopeHelpers.relPath(file = file)}" }

internal fun ProcessBuilder.withoutGitEnvironment(): ProcessBuilder =
    apply { environment().keys.removeIf { it.startsWith(prefix = "GIT_") } }
