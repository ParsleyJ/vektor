package knotary.buildlogic

import java.io.Serializable

data class DependencyEdge(
    val fromPath: String,
    val toPath: String,
    val configuration: String,
    val isApi: Boolean,
    val isTest: Boolean,
    val isShipped: Boolean = !isTest,
) : Serializable {
    private companion object {
        private const val serialVersionUID: Long = 1L
    }
}

data class ExternalDepDeclaration(
    val modulePath: String,
    val group: String,
    val name: String,
    val isTest: Boolean,
) : Serializable {
    private companion object {
        private const val serialVersionUID: Long = 1L
    }
}

/** A `shared-*` or `core-*` supermodule and its consumers, as the graph report writes them (SM-06, SM-07). */
data class FanInInfo(
    val supermodule: String,
    val tier: SupermoduleTier,
    val consumers: List<String>,
    val direct: List<String> = emptyList(),
)

/** [orphans] fail only the repo lane (SM-06): a module that a branch is about to use has none yet. */
data class GraphReport(
    val violations: List<String>,
    val orphans: List<String>,
    val fanIns: List<FanInInfo>,
)

/** A dependency with the modules at its two ends. */
internal data class ModuleLink(
    val from: ModuleDescriptor,
    val to: ModuleDescriptor,
    val isApi: Boolean,
    val isTest: Boolean,
    val isShipped: Boolean,
)

object SupermoduleGraphValidator {
    /**
     * Checks module placement and dependencies, reporting violations and orphaned modules.
     * [hasLibraryPack] must reflect the installed rule registry; library mode fails when it is absent.
     */
    fun validate(
        modules: List<ModuleDescriptor>,
        edges: List<DependencyEdge>,
        externalDeps: List<ExternalDepDeclaration>,
        declarations: ModuleDeclarations = ModuleDeclarations(),
        hasLibraryPack: Boolean = true,
    ): GraphReport {
        val byPath = modules.associateBy { it.path }
        val links =
            edges.mapNotNull { edge ->
                val from = byPath[edge.fromPath]
                val to = byPath[edge.toPath]
                if (from == null || to == null) {
                    null
                } else {
                    ModuleLink(
                        from = from,
                        to = to,
                        isApi = edge.isApi,
                        isTest = edge.isTest,
                        isShipped = edge.isShipped,
                    )
                }
            }
        val fanIn = FanInRules(modules = modules, links = links)
        val launchers = SampleLauncherRules(links = links)
        val windowlessUiKits =
            WindowlessUiKits.of(modules = byPath, edges = edges, externalDeps = externalDeps)
        return GraphReport(
            violations =
                (
                    if (declarations.mode == KnotaryMode.LIBRARY && !hasLibraryPack) {
                        listOf(
                            element =
                                "LB-01: Library mode requires the library pack; " +
                                    "add the library pack to this project.",
                        )
                    } else {
                        emptyList()
                    }
                ) +
                    PlacementRules.violations(
                        modules = byPath,
                        externalDeps = externalDeps,
                        declarations = declarations,
                    ) +
                    launchers.violations() +
                    links.flatMap { LinkRules.violations(link = it, windowlessUiKits = windowlessUiKits) } +
                    PublicationRules.packageViolations(modules = modules, declarations = declarations) +
                    fanIn.cycles(),
            orphans = fanIn.orphans(),
            fanIns = fanIn.fanIns(),
        )
    }
}
