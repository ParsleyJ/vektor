package knotary.buildlogic.rules

import java.io.File
import java.util.ServiceLoader

internal const val DETEKT_RULES_PATH: String = "architecture-tests/build/generated/knotary/detekt-rules.txt"

/** Knotary's rules by pack (`GV-02`): a project keeps `core` and the packs it chose. */
internal val knotaryRules: Map<String, List<RuleFile>> =
    mapOf(
        "core" to
            listOf(
                supermodulesDag,
                layerPlacement,
                stateAndCookbook,
                verification,
                filePackageShapes,
                domainPurity,
                gradleBuild,
                kotlinContracts,
                kotlinStyle,
                testRules,
            ),
        "compose-ui" to listOf(element = packComposeUi),
        "immutable-collections" to listOf(element = packImmutableCollections),
        "kmp" to listOf(element = packKmp),
        "library" to listOf(element = packLibrary),
    )

/**
 * Every prefix of Knotary's rule IDs, in every pack: a project's rule takes none of them, also not one of a pack that
 * the project left out (`GV-02`).
 */
internal val knotaryPrefixes: Set<String> =
    setOf("AR", "BP", "CT", "FP", "FV", "GL", "GV", "IC", "K", "KM", "KMP", "LB", "LP", "SM", "ST", "TS", "UI")

/** Whether a project kept the opt-in `immutable-collections` pack in its registry (`IC-01`). */
internal fun immutableCollectionsEnabled(packs: Map<String, List<RuleFile>> = knotaryRules): Boolean =
    IMMUTABLE_COLLECTIONS_PACK in packs

/** The project's own rules, from every [ProjectRules] that a `META-INF/services` file names. */
internal fun projectRules(loader: ClassLoader): List<RuleFile> =
    ServiceLoader.load(ProjectRules::class.java, loader).flatMap { it.files }

/** Every rule file that the registry writes, by its path in the repository, with its text. */
internal fun expectedRuleFiles(
    knotary: Map<String, List<RuleFile>>,
    project: List<RuleFile>,
    hasPacks: Boolean,
    limits: List<String>,
): Map<String, String> {
    val twice = repeats(values = project.map { it.name })
    require(value = twice.isEmpty()) { "GV-02: more than one project rule file is called $twice; rename all but one." }
    val sharedIds = repeats(values = (knotary.values.flatten() + project).flatMap(transform = ::ruleIds))
    require(value = sharedIds.isEmpty()) { "GV-02: more than one rule has the ID $sharedIds; give each its own." }
    return buildMap {
        for (pack in knotary) {
            for (file in pack.value) {
                val text = render(file = file)
                put(key = ".claude/rules/${file.name}.md", value = text)
                if (hasPacks) {
                    put(key = "packs/${pack.key}/rules/${file.name}.md", value = text)
                }
            }
        }
        for (file in project) {
            put(key = ".claude/rules/project-${file.name}.md", value = render(file = file))
        }
        val cardFiles = knotary.values.flatten() + project.map { it.copy(name = "project-${it.name}") }
        put(key = "generated/rules-card.md", value = renderCard(files = cardFiles, limits = limits))
    }
}

/** Rule files that differ from what the registry writes: changed, missing, or not written by it at all. */
internal fun staleRuleFiles(
    root: File,
    expected: Map<String, String>,
): List<String> {
    val dirs =
        listOf(element = File(root, ".claude/rules")) +
            File(root, "packs").listFiles().orEmpty().map { File(it, "rules") }
    val extra =
        dirs
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.extension == "md" }.orEmpty().toList() }
            .map { it.relativeTo(base = root).invariantSeparatorsPath }
            .filterNot { it in expected }
    val changed =
        expected.filter { entry ->
            val file = File(root, entry.key)
            !file.isFile || file.readText() != entry.value
        }
    return (changed.keys + extra).sorted()
}

/** Project rule IDs whose prefix Knotary uses: a project rule takes a prefix of its own (`GV-02`). */
internal fun prefixCollisions(project: List<RuleFile>): List<String> =
    project.flatMap(transform = ::ruleIds).filter { prefixOf(id = it) in knotaryPrefixes }

/** Prefixes of Knotary's rules that [knotaryPrefixes] leaves out. */
internal fun unlistedPrefixes(knotary: List<RuleFile>): Set<String> =
    knotary.flatMap(transform = ::ruleIds).map(transform = ::prefixOf).toSet() - knotaryPrefixes

internal fun ruleIds(file: RuleFile): List<String> = file.sections.flatMap { it.rules }.map { it.id }

/** The generated rule-file path for [id], including project rules loaded from [loader], or null for an unknown ID. */
internal fun rulePath(
    id: String,
    loader: ClassLoader,
): String? {
    val core = knotaryRules.values.flatten().firstOrNull { id in ruleIds(file = it) }
    if (core != null) {
        return ".claude/rules/${core.name}.md"
    }
    val project = projectRules(loader = loader).firstOrNull { id in ruleIds(file = it) }
    return project?.let { ".claude/rules/project-${it.name}.md" }
}

/** Add the generated rule-file path to a message that starts with a registered rule ID. */
internal fun withRulePath(
    message: String,
    loader: ClassLoader,
): String =
    rulePath(id = message.substringBefore(delimiter = ':'), loader = loader)?.let { "$message → $it" } ?: message

private fun repeats(values: List<String>): Set<String> =
    values
        .groupingBy { it }
        .eachCount()
        .filterValues { it > 1 }
        .keys

private fun prefixOf(id: String): String = id.substringBeforeLast(delimiter = "-")
