package knotary.buildlogic

/**
 * The `infra-*` UI kits that an `:out-*` adapter may depend on (`LP-01`): every Compose dependency of the kit and of
 * every project module it reaches through non-test edges is windowless, and none of them applies a Compose plugin.
 */
internal object WindowlessUiKits {
    fun of(
        modules: Map<String, ModuleDescriptor>,
        edges: List<DependencyEdge>,
        externalDeps: List<ExternalDepDeclaration>,
    ): Set<String> {
        val outgoing: Map<String, List<DependencyEdge>> = edges.filter { !it.isTest }.groupBy { it.fromPath }
        val libraries: Map<String, List<ExternalDepDeclaration>> =
            externalDeps.filter { !it.isTest }.groupBy { it.modulePath }
        return modules.values
            .filter { it.isUiKit && it.tier == SupermoduleTier.INFRA }
            .map { it.path }
            .filter { path -> isWindowless(path = path, modules = modules, outgoing = outgoing, libraries = libraries) }
            .toSet()
    }

    private fun isWindowless(
        path: String,
        modules: Map<String, ModuleDescriptor>,
        outgoing: Map<String, List<DependencyEdge>>,
        libraries: Map<String, List<ExternalDepDeclaration>>,
    ): Boolean {
        val visited = mutableSetOf<String>()
        val pending: MutableList<String> = mutableListOf(path)
        while (pending.isNotEmpty()) {
            val current = pending.removeAt(index = pending.lastIndex)
            if (visited.add(element = current)) {
                val module = modules[current]
                if (module == null) {
                    return false
                }
                if (module.hasComposePlugin) {
                    return false
                }
                val hasNonWindowless =
                    libraries[current].orEmpty().any {
                        WindowlessCompose.isCompose(group = it.group) &&
                            !WindowlessCompose.isWindowless(group = it.group, name = it.name)
                    }
                if (hasNonWindowless) {
                    return false
                }
                outgoing[current].orEmpty().forEach { edge ->
                    if (edge.toPath in modules) {
                        pending += edge.toPath
                    }
                }
            }
        }
        return true
    }
}
