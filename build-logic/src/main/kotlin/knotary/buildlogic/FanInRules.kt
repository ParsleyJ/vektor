package knotary.buildlogic

/** Supermodules as a whole: no circles (SM-01), who needs them (SM-06) and who shares what (SM-07). */
internal class FanInRules(
    modules: List<ModuleDescriptor>,
    links: List<ModuleLink>,
) {
    /** How many need a supermodule. For `shared-*` that is counted in features, however far away. */
    private data class FanIn(
        val supermodule: String,
        val tier: SupermoduleTier,
        val users: Set<String>,
        val direct: Set<String>,
        val kind: String = "consumer",
    ) {
        /** `shared-*`, `core-*`, `infra-*`: the word the orphan message uses. */
        val word: String = "${tier.name.lowercase()}-*"
    }

    private val production: List<ModuleLink> = links.filter { !it.isTest && it.from.supermodule != it.to.supermodule }
    private val inTheApp: List<ModuleLink> = production.filterNot { it.from.isOutsideTheApp || it.to.isOutsideTheApp }
    private val uses: Map<String, Set<String>> =
        inTheApp
            .groupBy { it.from.supermodule }
            .mapValues { targets(of = it.value) }

    /** Without the published ones, whose users we can't see. */
    private val tiers: Map<String, SupermoduleTier> =
        modules
            .filterNot { it.isPublished }
            .groupBy { it.supermodule }
            .mapValues { it.value.first().tier }
            .toSortedMap()
    private val reach: Map<String, Set<String>> =
        tiers.filterValues { it == SupermoduleTier.FEATURE }.mapValues { reachableFrom(start = it.key) }
    private val allFanIns: List<FanIn> = tiers.mapNotNull { fanInOf(supermodule = it.key, tier = it.value) }

    fun cycles(): List<String> =
        CycleSearch(
            uses = uses,
        ).cycles().map { "SM-01: Supermodule cycle detected: ${it.joinToString(separator = " -> ")}" }

    fun orphans(): List<String> =
        allFanIns
            .filter { it.users.isEmpty() }
            .map { "SM-06: Orphan ${it.word} supermodule '${it.supermodule}' has 0 ${it.kind}s." }

    /** The `shared-*` and `core-*` fan-ins, as the graph report writes them for the SM-06 and SM-07 triggers. */
    fun fanIns(): List<FanInInfo> =
        allFanIns
            .filter { it.tier == SupermoduleTier.SHARED || it.tier == SupermoduleTier.CORE }
            .map {
                FanInInfo(
                    supermodule = it.supermodule,
                    tier = it.tier,
                    consumers = it.users.sorted(),
                    direct = it.direct.sorted(),
                )
            }.sortedBy { it.supermodule }

    private fun fanInOf(
        supermodule: String,
        tier: SupermoduleTier,
    ): FanIn? {
        val direct = uses.filterValues { supermodule in it }.keys
        return when (tier) {
            SupermoduleTier.SHARED -> {
                val features = reach.filterValues { supermodule in it }.keys
                FanIn(
                    supermodule = supermodule,
                    tier = SupermoduleTier.SHARED,
                    users = features,
                    direct = direct,
                    kind = "reachable feature-* consumer",
                )
            }

            SupermoduleTier.CORE -> {
                FanIn(supermodule = supermodule, tier = SupermoduleTier.CORE, users = direct, direct = direct)
            }

            SupermoduleTier.INFRA -> {
                FanIn(supermodule = supermodule, tier = SupermoduleTier.INFRA, users = direct, direct = direct)
            }

            SupermoduleTier.FEATURE,
            SupermoduleTier.APP,
            SupermoduleTier.LIB,
            SupermoduleTier.SAMPLE,
            SupermoduleTier.TESTING,
            SupermoduleTier.VERIFICATION,
            SupermoduleTier.UNKNOWN,
            -> {
                null
            }
        }
    }

    private fun reachableFrom(start: String): Set<String> {
        val reached = mutableSetOf<String>()
        val queue = ArrayDeque(elements = listOf(element = start))
        while (queue.isNotEmpty()) {
            queue += uses[queue.removeFirst()].orEmpty().filter { reached.add(element = it) }
        }
        return reached
    }

    private fun targets(of: List<ModuleLink>): Set<String> = of.map { it.to.supermodule }.toSortedSet()
}

/** Goes down every path once. A supermodule met again on the way closes a circle. */
private class CycleSearch(
    private val uses: Map<String, Set<String>>,
) {
    private val path = mutableListOf<String>()
    private val done = mutableSetOf<String>()
    private val found = mutableListOf<List<String>>()

    fun cycles(): List<List<String>> {
        uses.keys.sorted().forEach { visit(supermodule = it) }
        return found
    }

    private fun visit(supermodule: String) {
        if (supermodule in path) {
            found += path.dropWhile { it != supermodule } + supermodule
        } else if (supermodule !in done) {
            path += supermodule
            uses[supermodule].orEmpty().forEach { visit(supermodule = it) }
            path.removeAt(index = path.lastIndex)
            done += supermodule
        }
    }
}
