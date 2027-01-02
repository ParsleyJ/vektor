package knotary.buildlogic

import java.io.Serializable

/** The suffix library mode puts on the artifactId of every publication of a module that is not public API. */
const val INTERNAL_ARTIFACT_SUFFIX: String = "-internal"

/** Tiers that a library build publishes: `lib-*` roots, features, shareds, infras and cores. */
internal val PUBLISHED_TIERS: Set<SupermoduleTier> =
    setOf(
        SupermoduleTier.LIB,
        SupermoduleTier.FEATURE,
        SupermoduleTier.SHARED,
        SupermoduleTier.INFRA,
        SupermoduleTier.CORE,
    )

/** One Maven publication: the artifact it publishes and the module it comes from. */
data class PublishedArtifact(
    val modulePath: String,
    val publication: String,
    val groupId: String,
    val artifactId: String,
    val version: String,
) : Serializable {
    /** `group:artifact:version`, as a BOM constraint lists it. */
    val coordinate: String
        get() = "$groupId:$artifactId:$version"

    private companion object {
        private const val serialVersionUID: Long = 1L
    }
}

/** One constraint of a `java-platform` BOM. */
data class BomConstraint(
    val bomPath: String,
    val groupId: String,
    val artifactId: String,
    val version: String,
) : Serializable {
    private companion object {
        private const val serialVersionUID: Long = 1L
    }
}

/** What the publication checks know about a library build. */
data class PublicationFacts(
    val mode: KnotaryMode = KnotaryMode.APP,
    val modules: List<ModuleDescriptor> = emptyList(),
    val edges: List<DependencyEdge> = emptyList(),
    val publications: List<PublishedArtifact> = emptyList(),
    val bomConstraints: List<BomConstraint> = emptyList(),
    val bomPaths: Set<String> = emptySet(),
    val kotlinModules: Set<String> = emptySet(),
    val abiModules: Set<String> = emptySet(),
    val abiGates: Set<String> = emptySet(),
)

/** The publication rules of library mode: public and internal from tiers, `-internal`, ABI dumps and the BOM. */
object PublicationRules {
    /** Modules reachable from a `lib-*` root through non-test dependencies, the libs included. */
    fun libraryModules(
        modules: List<ModuleDescriptor>,
        edges: List<DependencyEdge>,
    ): Set<String> {
        val outgoing = edges.filter { !it.isTest }.groupBy { it.fromPath }
        val known = modules.map { it.path }.toSet()
        val pending = ArrayDeque(elements = modules.filter { it.tier == SupermoduleTier.LIB }.map { it.path })
        val seen = mutableSetOf<String>()
        while (pending.isNotEmpty()) {
            val path = pending.removeFirst()
            if (seen.add(element = path)) {
                outgoing[path]
                    .orEmpty()
                    .filter { it.toPath in known }
                    .forEach { pending.addLast(element = it.toPath) }
            }
        }
        return seen
    }

    /** In library mode an internal module may not declare a packageName: it keeps FP-01's formula (`LB-01`). */
    fun packageViolations(
        modules: List<ModuleDescriptor>,
        declarations: ModuleDeclarations,
    ): List<String> {
        if (declarations.mode != KnotaryMode.LIBRARY) {
            return emptyList()
        }
        return modules
            .filter {
                declarations.isLibraryModule(path = it.path) &&
                    !it.isPublicApi &&
                    declarations.declaredPackageOf(path = it.path) != null
            }.sortedBy { it.path }
            .map {
                "LB-01: Internal module '${it.path}' cannot declare packageName(...); in library mode it keeps " +
                    "FP-01's package formula."
            }
    }

    /**
     * All publication violations of a library build: every module behind a lib is published, internal publications
     * carry [INTERNAL_ARTIFACT_SUFFIX], public modules have Kotlin ABI validation in their gate and internal ones
     * have none, and the BOM lists every published artifact, target publications included.
     */
    fun violations(facts: PublicationFacts): List<String> {
        if (facts.mode != KnotaryMode.LIBRARY) {
            return emptyList()
        }
        val byPath = facts.modules.associateBy { it.path }
        val library = libraryModules(modules = facts.modules, edges = facts.edges)
        return unpublished(behind = library, publications = facts.publications) +
            unsuffixed(byPath = byPath, publications = facts.publications) +
            misnamed(byPath = byPath, publications = facts.publications) +
            abiViolations(
                library = library,
                byPath = byPath,
                kotlinModules = facts.kotlinModules,
                abiModules = facts.abiModules,
                abiGates = facts.abiGates,
            ) +
            bomViolations(
                publications = facts.publications,
                bomConstraints = facts.bomConstraints,
                bomPaths = facts.bomPaths,
            )
    }

    private fun unpublished(
        behind: Set<String>,
        publications: List<PublishedArtifact>,
    ): List<String> {
        val published = publications.map { it.modulePath }.toSet()
        return behind.filterNot { it in published }.sorted().map {
            "LB-06: Module '$it' is behind a library but is not published: no MavenPublication is configured for it."
        }
    }

    /**
     * A published module's artifactId is its module path flattened with dashes, the target suffix kept and
     * `-internal` added where due (`LB-06`): a custom artifactId fails, naming the publication and the expected name.
     */
    private fun misnamed(
        byPath: Map<String, ModuleDescriptor>,
        publications: List<PublishedArtifact>,
    ): List<String> =
        publications
            .mapNotNull { artifact -> byPath[artifact.modulePath]?.let { module -> artifact to module } }
            .filter { (_, module) -> module.tier in PUBLISHED_TIERS }
            .filterNot { (artifact, _) ->
                val flat = flatName(path = artifact.modulePath)
                artifact.artifactId == flat || artifact.artifactId.startsWith(prefix = "$flat-")
            }.sortedBy { (artifact, _) -> artifact.coordinate }
            .map { (artifact, module) ->
                val expected =
                    flatName(path = artifact.modulePath) +
                        if (!module.isPublicApi) {
                            INTERNAL_ARTIFACT_SUFFIX
                        } else {
                            ""
                        }
                "LB-06: Publication '${artifact.publication}' of '${artifact.modulePath}' has artifactId " +
                    "'${artifact.artifactId}', not the module path flattened with dashes: expected '$expected'."
            }

    private fun flatName(path: String): String = path.removePrefix(prefix = ":").replace(oldChar = ':', newChar = '-')

    private fun unsuffixed(
        byPath: Map<String, ModuleDescriptor>,
        publications: List<PublishedArtifact>,
    ): List<String> =
        publications
            .filter { artifact ->
                val module = byPath[artifact.modulePath]
                module != null &&
                    module.tier in PUBLISHED_TIERS &&
                    !module.isPublicApi &&
                    !artifact.artifactId.endsWith(suffix = INTERNAL_ARTIFACT_SUFFIX)
            }.sortedBy { it.coordinate }
            .map {
                "LB-06: Internal module '${it.modulePath}' publishes '${it.coordinate}' without the " +
                    "'$INTERNAL_ARTIFACT_SUFFIX' suffix on every publication."
            }

    private fun abiViolations(
        library: Set<String>,
        byPath: Map<String, ModuleDescriptor>,
        kotlinModules: Set<String>,
        abiModules: Set<String>,
        abiGates: Set<String>,
    ): List<String> =
        library.sorted().flatMap { path ->
            val module = byPath[path]
            if (module == null || path !in kotlinModules) {
                emptyList()
            } else if (module.isPublicApi) {
                buildList {
                    if (path !in abiModules) {
                        add(
                            element =
                                "LB-06: Public module '$path' has no Kotlin ABI dump: enable abiValidation() for it.",
                        )
                    } else if (path !in abiGates) {
                        add(
                            element =
                                "LB-06: Public module '$path' does not run 'checkKotlinAbi' in its gate.",
                        )
                    }
                }
            } else if (path in abiModules) {
                listOf(
                    element =
                        "LB-06: Internal module '$path' has Kotlin ABI validation; internal modules get no API dump.",
                )
            } else {
                emptyList()
            }
        }

    private fun bomViolations(
        publications: List<PublishedArtifact>,
        bomConstraints: List<BomConstraint>,
        bomPaths: Set<String>,
    ): List<String> {
        val listed = bomConstraints.map { "${it.groupId}:${it.artifactId}:${it.version}" }.toSet()
        return publications
            .filter { it.modulePath !in bomPaths }
            .distinctBy { it.coordinate }
            .sortedBy { it.coordinate }
            .filterNot { it.coordinate in listed }
            .map {
                "LB-07: Published artifact '${it.coordinate}' of '${it.modulePath}' is not listed in the project's " +
                    "BOM (java-platform) at that version."
            }
    }
}
