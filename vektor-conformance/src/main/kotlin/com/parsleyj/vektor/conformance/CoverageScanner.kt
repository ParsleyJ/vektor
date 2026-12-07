package com.parsleyj.vektor.conformance

import java.io.File

/** Separates the file path from the line number in [TestRef.toString]. */
private const val LOCATION_SEPARATOR: String = ":"

/** Marker syntax: `@covers` or a `// covers:` line comment; group 1 holds the ids. */
private const val MARKER_PATTERN: String = """(?:@covers\b|//\s*covers:)([^\n@]*)"""

/** One requirement id, such as `SVG11.9.2.09`. */
private const val ID_PATTERN: String = """SVG\d+\.[0-9A-Za-z]+(?:\.[0-9A-Za-z]+)+"""

/** Name of a source-set directory that holds tests, such as `jvmTest`. */
private const val TEST_SOURCE_SET_PATTERN: String = """[A-Za-z]*[Tt]est"""

/** Directory names skipped when walking the repository. */
private const val BUILD_DIR: String = "build"
private const val GIT_DIR: String = ".git"
private const val GRADLE_DIR: String = ".gradle"
private const val IDEA_DIR: String = ".idea"
private const val NODE_MODULES_DIR: String = "node_modules"

/** Extension of a Kotlin source file. */
private const val KOTLIN_EXTENSION: String = "kt"

/** Path segment that opens a source set, as in `module/src/jvmTest/kotlin`. */
private const val SOURCE_DIR: String = "src"

/** JVM system property holding the working directory. */
private const val USER_DIR_PROPERTY: String = "user.dir"

/** Fallback directory when the working directory is not known. */
private const val CURRENT_DIR: String = "."

/** Gradle settings file that marks the repository root. */
private const val SETTINGS_FILE: String = "settings.gradle.kts"

/** Catalog directory that marks the repository root. */
private const val CONFORMANCE_DIR: String = "docs/conformance"

/** A place in the test sources that declares coverage of a requirement. */
public data class TestRef(
    val file: String,
    val line: Int,
) {
    override fun toString(): String = file + LOCATION_SEPARATOR + line
}

/**
 * Outcome of checking the catalog against the markers found in test sources.
 * [ok] is true only when none of the four failure buckets has an entry.
 */
public data class CoverageResult(
    /** Markers whose id is not in the catalog (typos / stale ids). */
    val danglingMarkers: Map<RequirementId, Set<TestRef>>,
    /** `implemented` requirements with no covering marker. */
    val uncoveredImplemented: List<Requirement>,
    /** Backlog requirements that acquired a marker and should be graduated. */
    val markedBacklog: List<Requirement>,
    /** Excluded requirements missing the mandatory justification `notes`. */
    val unjustifiedExclusions: List<Requirement>,
) {
    val ok: Boolean
        get() =
            danglingMarkers.isEmpty() &&
                uncoveredImplemented.isEmpty() &&
                markedBacklog.isEmpty() &&
                unjustifiedExclusions.isEmpty()
}

/**
 * Pure coverage check: given the catalog and the id→markers map, sort the
 * requirements into the four failure buckets. Kept free of I/O so the checker's
 * bite can be exercised with synthetic inputs.
 */
public fun evaluateCoverage(
    requirements: List<Requirement>,
    markers: Map<RequirementId, Set<TestRef>>,
): CoverageResult {
    val catalogIds = requirements.mapTo(HashSet()) { it.id }
    val dangling = markers.filterKeys { it !in catalogIds }

    val uncovered =
        requirements.filter { it.status is Status.Enforced && it.id !in markers }
    val markedBacklog =
        requirements.filter { it.status is Status.Backlog && it.id in markers }
    val unjustified =
        requirements.filter { it.status is Status.Excluded && it.notes.isBlank() }

    return CoverageResult(dangling, uncovered, markedBacklog, unjustified)
}

private val MARKER = Regex(MARKER_PATTERN)
private val ID_TOKEN = Regex(ID_PATTERN)

private val TEST_SOURCE_SET = Regex(TEST_SOURCE_SET_PATTERN)
private val PRUNED_DIRS = setOf(BUILD_DIR, GIT_DIR, GRADLE_DIR, IDEA_DIR, NODE_MODULES_DIR)

/**
 * Walks every module's test source set under [repoRoot] and returns the
 * requirement ids declared by `@covers` / `// covers:` markers, each mapped to
 * the [TestRef]s that declare it. Production sources are ignored — markers only
 * live on tests.
 */
public fun scanMarkers(repoRoot: File): Map<RequirementId, Set<TestRef>> {
    val result = LinkedHashMap<RequirementId, MutableSet<TestRef>>()
    for (file in testSourceFiles(repoRoot)) {
        val text = file.readText()
        val relPath = file.relativeTo(repoRoot).invariantSeparatorsPath
        for (marker in MARKER.findAll(text)) {
            val line = text.substring(0, marker.range.first).count { it == '\n' } + 1
            for (idMatch in ID_TOKEN.findAll(marker.groupValues[1])) {
                val id = RequirementId(idMatch.value)
                result.getOrPut(id) { LinkedHashSet() }.add(TestRef(relPath, line))
            }
        }
    }
    return result
}

/** Kotlin files that live in a `src/<…>[Tt]est<…>/` source set, build dirs pruned. */
private fun testSourceFiles(repoRoot: File): List<File> {
    val out = ArrayList<File>()
    repoRoot
        .walkTopDown()
        .onEnter { it.name !in PRUNED_DIRS }
        .filter { it.isFile && it.extension == KOTLIN_EXTENSION && it.isUnderTestSourceSet() }
        .forEach { out.add(it) }
    return out
}

private fun File.isUnderTestSourceSet(): Boolean {
    val segments = invariantSeparatorsPath.split('/')
    val srcIdx = segments.indexOf(SOURCE_DIR)
    if (srcIdx < 0 || srcIdx + 1 >= segments.size) {
        return false
    }
    return TEST_SOURCE_SET.matches(segments[srcIdx + 1])
}

/**
 * Finds the repository root by walking up from the JVM working directory (the
 * module dir under Gradle) until a directory holds both `settings.gradle.kts`
 * and `docs/conformance/`. Returns null if not found, so callers can produce an
 * actionable assertion failure. Mirrors the walk in `BuildSourceGuardTest`.
 */
public fun findRepoRoot(): File? {
    var dir: File? = File(System.getProperty(USER_DIR_PROPERTY) ?: CURRENT_DIR).absoluteFile
    while (dir != null) {
        val hasSettings = File(dir, SETTINGS_FILE).isFile
        val hasCatalog = File(dir, CONFORMANCE_DIR).isDirectory
        if (hasSettings && hasCatalog) {
            return dir
        }
        dir = dir.parentFile
    }
    return null
}
