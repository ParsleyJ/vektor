package com.parsleyj.vektor.conformance

import java.io.File

/** Marker syntax: `@covers` or a `// covers:` line comment; group 1 holds the ids. */
private const val MARKER_PATTERN: String = """(?:@covers\b|//\s*covers:)([^\n@]*)"""

/** One requirement id, such as `SVG11.9.2.09`. */
private const val ID_PATTERN: String = """SVG\d+\.[0-9A-Za-z]+(?:\.[0-9A-Za-z]+)+"""

/** Name of a source-set directory that holds tests, such as `jvmTest`. */
private const val TEST_SOURCE_SET_PATTERN: String = """[A-Za-z]*[Tt]est"""

/** Extension of a Kotlin source file. */
private const val KOTLIN_EXTENSION: String = "kt"

/** JVM system property holding the working directory. */
private const val USER_DIR_PROPERTY: String = "user.dir"

/** Gradle settings file that marks the repository root. */
private const val SETTINGS_FILE: String = "settings.gradle.kts"

/** Catalog directory that marks the repository root. */
private const val CONFORMANCE_DIR: String = "docs/conformance"

/** A place in the test sources that declares coverage of a requirement. */
public data class TestRef(
    val file: String,
    val line: Int,
) {
    override fun toString(): String = "$file:$line"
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
    val catalogIds = requirements.mapTo(destination = HashSet()) { it.id }
    val dangling = markers.filterKeys { it !in catalogIds }

    val uncovered =
        requirements.filter { it.status is Status.Enforced && it.id !in markers }
    val markedBacklog =
        requirements.filter { it.status is Status.Backlog && it.id in markers }
    val unjustified =
        requirements.filter { it.status is Status.Excluded && it.notes.isBlank() }

    return CoverageResult(
        danglingMarkers = dangling,
        uncoveredImplemented = uncovered,
        markedBacklog = markedBacklog,
        unjustifiedExclusions = unjustified,
    )
}

private val MARKER = Regex(pattern = MARKER_PATTERN)
private val ID_TOKEN = Regex(pattern = ID_PATTERN)

private val TEST_SOURCE_SET = Regex(pattern = TEST_SOURCE_SET_PATTERN)
private val PRUNED_DIRS = setOf("build", ".git", ".gradle", ".idea", "node_modules")

/**
 * Walks every module's test source set under [repoRoot] and returns the
 * requirement ids declared by `@covers` / `// covers:` markers, each mapped to
 * the [TestRef]s that declare it. Production sources are ignored — markers only
 * live on tests.
 */
public fun scanMarkers(repoRoot: File): Map<RequirementId, Set<TestRef>> {
    val result = LinkedHashMap<RequirementId, MutableSet<TestRef>>()
    for (file in testSourceFiles(repoRoot = repoRoot)) {
        val text = file.readText()
        val relPath = file.relativeTo(base = repoRoot).invariantSeparatorsPath
        for (marker in MARKER.findAll(input = text)) {
            val line = text.substring(startIndex = 0, endIndex = marker.range.first).count { it == '\n' } + 1
            for (idMatch in ID_TOKEN.findAll(input = marker.groupValues[1])) {
                val id = RequirementId(value = idMatch.value)
                result.getOrPut(key = id) { LinkedHashSet() }.add(element = TestRef(file = relPath, line = line))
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
    val srcIdx = segments.indexOf(element = "src")
    if (srcIdx < 0 || srcIdx + 1 >= segments.size) {
        return false
    }
    return TEST_SOURCE_SET.matches(input = segments[srcIdx + 1])
}

/**
 * Finds the repository root by walking up from the JVM working directory (the
 * module dir under Gradle) until a directory holds both `settings.gradle.kts`
 * and `docs/conformance/`. Returns null if not found, so callers can produce an
 * actionable assertion failure. Mirrors the walk in `BuildSourceGuardTest`.
 */
public fun findRepoRoot(): File? {
    var dir: File? = File(System.getProperty(USER_DIR_PROPERTY) ?: ".").absoluteFile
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
