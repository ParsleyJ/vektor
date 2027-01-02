package knotary.buildlogic

/** What a module may be and hold, whoever depends on it: SM-01 for its name, FP-01, LP-01, LP-03 and LP-04. */
internal object PlacementRules {
    private val impure: List<String> =
        listOf("io.insert-koin", "io.ktor", "org.jetbrains.kotlinx:kotlinx-serialization", "androidx.")

    fun violations(
        modules: Map<String, ModuleDescriptor>,
        externalDeps: List<ExternalDepDeclaration>,
        declarations: ModuleDeclarations,
    ): List<String> =
        modules.values.flatMap { roleOf(module = it, mode = declarations.mode) } +
            declarations.lines
                .filter { it.path !in modules && it.path != ":" }
                .map { "SM-01: ${ModuleDeclarations.SOURCE} names '${it.path}', which isn't a module of this build." } +
            modules.values
                .filter { it.hasComposePlugin && !mayUseCompose(module = it) }
                .map {
                    "LP-01: Compose plugin is forbidden in '${it.path}' " +
                        "(allowed only in :in-presentation, configured UI infra kits, and :app)."
                } +
            externalDeps.filterNot { it.isTest }.flatMap { dependency ->
                modules[dependency.modulePath]?.let { librariesOf(module = it, dependency = dependency) }.orEmpty()
            }

    private fun roleOf(
        module: ModuleDescriptor,
        mode: KnotaryMode,
    ): List<String> =
        buildList {
            addAll(elements = modeViolations(module = module, mode = mode))
            addAll(elements = libraryNames(module = module))
            if (module.tier == SupermoduleTier.LIB && module.path != module.supermodule) {
                add(element = "SM-01: Library '${module.supermodule}' must be flat; found '${module.path}'.")
            }
            if (module.tier == SupermoduleTier.UNKNOWN && !module.isPlatform) {
                add(
                    element =
                        "SM-01: Unclassified Gradle project '${module.path}'. Prefix supermodules with feature-, " +
                            "shared-, infra-, core-, or app, or declare the tier in ${ModuleDeclarations.SOURCE} (pack library).",
                )
            }
            if (module.tier == SupermoduleTier.CORE && module.zone == SubmoduleZone.OUTBOUND) {
                add(element = "LP-04: core-* module '${module.path}' must not contain outbound adapter submodules.")
            }
            val hasHexagon =
                !module.isOutsideTheApp && module.tier != SupermoduleTier.APP && module.tier != SupermoduleTier.SAMPLE
            if (hasHexagon && module.zone == SubmoduleZone.OTHER) {
                add(
                    element =
                        "FP-01: Submodule '${module.path}' does not match allowed hexagonal roles " +
                            "(domain, in-*, out-*, testing).",
                )
            }
        }

    private fun libraryNames(module: ModuleDescriptor): List<String> =
        buildList {
            if (module.tier == SupermoduleTier.LIB && !module.supermodule.startsWith(prefix = ":lib-")) {
                add(element = "SM-01: Library '${module.path}' must be named lib-*.")
            }
            if (module.tier == SupermoduleTier.SAMPLE &&
                module.path != ":samples" && !module.path.startsWith(prefix = ":samples:")
            ) {
                add(element = "SM-01: Sample '${module.path}' must be under :samples:<name>.")
            }
        }

    private fun modeViolations(
        module: ModuleDescriptor,
        mode: KnotaryMode,
    ): List<String> =
        buildList {
            if (mode == KnotaryMode.LIBRARY && module.supermodule.startsWith(prefix = ":lib-") &&
                module.tier != SupermoduleTier.LIB
            ) {
                add(element = "SM-01: '${module.path}' must have the LIB tier in library mode.")
            }
            if (mode == KnotaryMode.LIBRARY && module.path.startsWith(prefix = ":samples:") &&
                module.tier != SupermoduleTier.SAMPLE
            ) {
                add(element = "SM-01: '${module.path}' must have the SAMPLE tier in library mode.")
            }
            if (mode == KnotaryMode.APP && module.tier in setOf(SupermoduleTier.LIB, SupermoduleTier.SAMPLE)) {
                add(element = "SM-01: Library tier '${module.path}' is forbidden in app mode.")
            }
            val appName = module.supermodule == ":app" || module.supermodule.startsWith(prefix = ":app-")
            if (mode == KnotaryMode.LIBRARY && (module.tier == SupermoduleTier.APP || appName)) {
                add(element = "SM-01: App module '${module.path}' is forbidden in library mode.")
            }
        }

    private fun mayUseCompose(module: ModuleDescriptor): Boolean =
        module.isOutsideTheApp ||
            module.isUiKit ||
            module.tier == SupermoduleTier.SAMPLE ||
            module.tier == SupermoduleTier.LIB ||
            module.tier == SupermoduleTier.APP ||
            module.path.endsWith(suffix = ":in-presentation") ||
            (module.zone == SubmoduleZone.ROOT_ASSEMBLY && module.tier == SupermoduleTier.FEATURE)

    private fun librariesOf(
        module: ModuleDescriptor,
        dependency: ExternalDepDeclaration,
    ): List<String> {
        if (module.tier == SupermoduleTier.SAMPLE) {
            return emptyList()
        }
        val coordinates = "${dependency.group}:${dependency.name}"
        val isCompose = WindowlessCompose.isCompose(group = dependency.group)
        val isDrawing =
            module.zone == SubmoduleZone.OUTBOUND &&
                WindowlessCompose.isWindowless(group = dependency.group, name = dependency.name)
        val isPure = module.tier == SupermoduleTier.CORE || module.zone == SubmoduleZone.DOMAIN
        return buildList {
            if (isCompose && !isDrawing && !mayUseCompose(module = module)) {
                add(element = "LP-01: Compose dependency '$coordinates' is forbidden in '${module.path}'.")
            }
            if (isPure && impure.any { coordinates.startsWith(prefix = it) }) {
                val rule =
                    if (module.tier == SupermoduleTier.CORE) {
                        "LP-04"
                    } else {
                        "LP-03"
                    }
                add(element = "$rule: Forbidden dependency '$coordinates' in pure module '${module.path}'.")
            }
        }
    }
}
