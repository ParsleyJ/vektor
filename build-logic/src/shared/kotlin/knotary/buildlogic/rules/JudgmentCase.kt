package knotary.buildlogic.rules

import java.io.File
import java.security.MessageDigest

/**
 * Fingerprint of the rule, place and current content presented to an independent judge; for `SM-06` and `SM-07` on a
 * module place, of the module's build file only.
 */
public fun judgmentCase(
    root: File,
    rule: String,
    place: String,
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val folder = root.canonicalFile
    val relative =
        if (place.startsWith(prefix = ":")) {
            place.drop(n = 1).replace(oldChar = ':', newChar = '/')
        } else {
            place
        }
    val target = folder.resolve(relative = relative).canonicalFile
    require(value = target.toPath().startsWith(folder.toPath()) && target != folder) { "Invalid place: $place" }
    digest.addCasePart(text = rule)
    digest.addCasePart(text = place)
    if (place.startsWith(prefix = ":")) {
        require(value = target.isDirectory) { "Module not found: $place" }
        val build =
            listOf(
                "build.gradle.kts",
                "build.gradle",
            ).map { target.resolve(relative = it) }.firstOrNull { it.isFile }
        requireNotNull(value = build) { "Build file not found: $place" }
        require(
            value = build.canonicalFile.toPath().startsWith(target.toPath()),
        ) { "Build file escapes module: $build" }
        if (rule in BUILD_FILE_ONLY) {
            digest.addCasePart(text = build.name)
            digest.addCaseBytes(bytes = build.readBytes())
        } else {
            val files =
                target
                    .walkTopDown()
                    .onEnter {
                        require(
                            value = it.canonicalFile.toPath().startsWith(target.toPath()),
                        ) { "Directory escapes module: $it" }
                        it == target || it.name !in OUTPUT_DIRECTORIES
                    }.filter { it.isFile }
                    .sortedBy { it.relativeTo(base = target).invariantSeparatorsPath }
                    .toList()
            for (file in files.filterNot { ignored(root = folder, file = it) }) {
                require(
                    value = file.canonicalFile.toPath().startsWith(target.toPath()),
                ) { "Source escapes module: $file" }
                digest.addCasePart(text = file.relativeTo(base = target).invariantSeparatorsPath)
                digest.addCaseBytes(bytes = file.readBytes())
            }
        }
    } else {
        require(value = target.isFile) { "File not found: $place" }
        digest.addCasePart(text = target.readText())
    }
    return digest.digest().joinToString(separator = "") { "%02x".format(it) }.take(n = 12)
}

/**
 * `SM-06` and `SM-07` judge a module's place in the graph, which its build file declares, so on a module place their
 * case binds the build file only: an ordinary code edit must not lapse the approval. Every other rule hashes the
 * whole place.
 */
private val BUILD_FILE_ONLY: Set<String> = setOf("SM-06", "SM-07")
private val OUTPUT_DIRECTORIES: Set<String> = setOf("build", ".gradle", ".kotlin")

private fun ignored(
    root: File,
    file: File,
): Boolean {
    val process =
        ProcessBuilder("git", "-C", root.path, "check-ignore", "--no-index", "--quiet", "--", file.path)
            .start()
    val error = process.errorStream.readBytes().toString(charset = Charsets.UTF_8)
    val exit = process.waitFor()
    require(
        value = exit == 0 || exit == 1 || error.contains(other = "not a git repository"),
    ) { "git check-ignore: $error" }
    return exit == 0
}

private fun MessageDigest.addCasePart(text: String) {
    addCaseBytes(bytes = text.toByteArray(charset = Charsets.UTF_8))
}

private fun MessageDigest.addCaseBytes(bytes: ByteArray) {
    update(bytes.size.toString().toByteArray(charset = Charsets.UTF_8))
    update(0)
    update(bytes)
}
