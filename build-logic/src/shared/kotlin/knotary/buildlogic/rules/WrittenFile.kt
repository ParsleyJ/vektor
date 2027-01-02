package knotary.buildlogic.rules

import java.io.File

/**
 * A committed file that one of Knotary's writers renders (`GV-03`): its path, its text, and the task that rewrites it.
 */
internal data class WrittenFile(
    val path: String,
    val text: String,
    val rerun: String,
)

/**
 * The one list of every committed generated file, as path → the text its writer renders now (`GV-03`). Each entry is
 * rendered with the same function its writer calls, so the list cannot drift from what the writers write; a writer
 * that lands later joins it here.
 */
internal fun writtenFiles(
    root: File,
    loader: ClassLoader,
): List<WrittenFile> {
    val ruleFiles =
        expectedRuleFiles(
            knotary = knotaryRules,
            project = projectRules(loader = loader),
            hasPacks = File(root, "packs").isDirectory,
            limits = File(root, DETEKT_RULES_PATH).readLines(),
        )
    val written =
        ruleFiles
            .map { (path, text) -> WrittenFile(path = path, text = text, rerun = "./gradlew writeRules") }
            .toMutableList()
    if (File(root, "packs").isDirectory) {
        written +=
            WrittenFile(
                path = "packs/README.md",
                text = renderPackIndex(packs = knotaryRules),
                rerun = "./gradlew writeRules",
            )
    }
    written +=
        WrittenFile(path = Cookbook.PATH, text = Cookbook.expected(root = root), rerun = "./gradlew writeCookbook")
    return written
}

/**
 * Committed generated files whose staleness another check proves, as path → that check (`GV-03`): `NOTICE` needs
 * Gradle's dependency resolution, so [writtenFiles] can't render it, and `verifyLicenses` (`FV-05`) fails when it is
 * out of date.
 */
internal val separatelyCheckedFiles: Map<String, String> =
    mapOf(pair = "NOTICE" to "./gradlew verifyLicenses")

/** The listed files that are missing or differ from what their writer renders now (`GV-03`). */
internal fun staleWrittenFiles(
    root: File,
    written: List<WrittenFile>,
): List<WrittenFile> =
    written.filter { entry ->
        val file = File(root, entry.path)
        !file.isFile || file.readText() != entry.text
    }

/** Path of a project's optional hand-kept list of its own generated files (`GV-03`). */
internal const val GENERATED_FILES_PATH: String = "config/knotary/generated-files.txt"

/** One entry of a project's generated-files list: a committed file and the script that writes it (`GV-03`). */
internal data class ProjectWrittenFile(
    val path: String,
    val script: String,
)

/** A project's generated-files list: its entries, and the lines that are malformed (`GV-03`). */
internal data class ProjectGeneratedFiles(
    val files: List<ProjectWrittenFile>,
    val malformed: List<String>,
)

private val GENERATED_FILES_SEPARATOR: Regex = Regex(pattern = """\s+""")

/**
 * Reads a project's optional generated-files list (`GV-03`): one `<file> <script>` per line, repo-relative, with `#`
 * comments and blank lines allowed. Without the file there are no entries and no malformed lines.
 */
internal fun projectGeneratedFiles(root: File): ProjectGeneratedFiles {
    val list = File(root, GENERATED_FILES_PATH)
    if (!list.isFile) {
        return ProjectGeneratedFiles(files = emptyList(), malformed = emptyList())
    }
    val files = mutableListOf<ProjectWrittenFile>()
    val malformed = mutableListOf<String>()
    list.readLines().forEachIndexed { index, raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith(prefix = "#")) {
            return@forEachIndexed
        }
        val parts = line.split(regex = GENERATED_FILES_SEPARATOR)
        if (parts.size != 2) {
            malformed += "line ${index + 1} is malformed: expected `<file> <script>`"
        } else {
            files += ProjectWrittenFile(path = parts[0], script = parts[1])
        }
    }
    return ProjectGeneratedFiles(files = files, malformed = malformed)
}
