package com.parsleyj.vektor.conformance

import java.io.File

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

private val MARKER = Regex("""(?:@covers\b|//\s*covers:)([^\n@]*)""")
private val ID_TOKEN = Regex("""SVG\d+\.[0-9A-Za-z]+(?:\.[0-9A-Za-z]+)+""")

private val TEST_SOURCE_SET = Regex("""[A-Za-z]*[Tt]est""")
private val PRUNED_DIRS = setOf("build", ".git", ".gradle", ".idea", "node_modules")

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
        .filter { it.isFile && it.extension == "kt" && it.isUnderTestSourceSet() }
        .forEach { out.add(it) }
    return out
}

private fun File.isUnderTestSourceSet(): Boolean {
    val segments = invariantSeparatorsPath.split('/')
    val srcIdx = segments.indexOf("src")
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
    var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
    while (dir != null) {
        val hasSettings = File(dir, "settings.gradle.kts").isFile
        val hasCatalog = File(dir, "docs/conformance").isDirectory
        if (hasSettings && hasCatalog) {
            return dir
        }
        dir = dir.parentFile
    }
    return null
}
