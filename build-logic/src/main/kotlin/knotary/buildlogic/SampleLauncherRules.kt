package knotary.buildlogic

/** In an app marked `sample`, a launcher ships only the app module it starts; other apps may have modules of theirs. */
internal class SampleLauncherRules(
    private val links: List<ModuleLink>,
) {
    private val starts: Map<String, String> =
        links
            .filter {
                it.isShipped && it.from.tier == SupermoduleTier.APP && it.to.tier == SupermoduleTier.APP &&
                    it.from.supermodule == it.to.supermodule && it.from.isSample &&
                    it.from.path != it.to.path
            }.groupBy { it.from.path }
            .mapValues {
                it.value
                    .first()
                    .to.path
            }

    fun violations(): List<String> =
        links.mapNotNull { link ->
            val target = starts[link.from.path]
            val extraShipped = link.isShipped && link.to.path != target
            val targetIsLauncher = link.to.path in starts || link.to.isLauncher
            if (target != null && (extraShipped || targetIsLauncher)) {
                "SM-01: Launcher '${link.from.path}' may ship ONLY '$target', found '${link.to.path}'."
            } else {
                null
            }
        }
}
