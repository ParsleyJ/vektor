package knotary.buildlogic

import java.io.Serializable

enum class SubmoduleZone {
    ROOT_ASSEMBLY,
    DOMAIN,
    INBOUND,
    OUTBOUND,
    TESTING,
    OTHER,
}

data class ModuleDescriptor(
    val path: String,
    val supermodule: String,
    val tier: SupermoduleTier,
    val zone: SubmoduleZone,
    val hasComposePlugin: Boolean,
    val isUiKit: Boolean = false,
    val isPublished: Boolean = false,
    val isSample: Boolean = false,
    val isPublicApi: Boolean = false,
    val isPlatform: Boolean = false,
) : Serializable {
    /** Test helpers, the checks themselves and a `java-platform` BOM stand outside the four tiers. */
    internal val isOutsideTheApp: Boolean
        get() = tier == SupermoduleTier.TESTING || tier == SupermoduleTier.VERIFICATION || isPlatform

    /** `:app-<platform>`, which starts `:app` there. */
    internal val isLauncher: Boolean
        get() = tier == SupermoduleTier.APP && supermodule.startsWith(prefix = ":app-")

    private companion object {
        private const val serialVersionUID: Long = 1L
    }
}

object SupermoduleClassifier {
    /** Classifies [path] using [declarations]; library samples share their `:samples:<name>` boundary. */
    fun classify(
        path: String,
        hasComposePlugin: Boolean = false,
        declarations: ModuleDeclarations = ModuleDeclarations(),
        isPlatform: Boolean = false,
    ): ModuleDescriptor {
        val segments = path.removePrefix(prefix = ":").split(":")
        val tier = declarations.tierOf(path = path)
        val sample = tier == SupermoduleTier.SAMPLE && segments.size > 1
        val root =
            if (sample) {
                ":${segments[0]}:${segments[1]}"
            } else {
                ":${segments.first()}"
            }
        return ModuleDescriptor(
            path = path,
            supermodule = root,
            tier = tier,
            zone =
                zoneOf(
                    child =
                        segments.getOrNull(
                            index =
                                if (sample) {
                                    2
                                } else {
                                    1
                                },
                        ),
                ),
            hasComposePlugin = hasComposePlugin,
            isUiKit = declarations.isUiKit(path = path),
            isPublished = declarations.isPublished(path = path),
            isSample = declarations.isSample(path = path),
            isPublicApi =
                declarations.mode == KnotaryMode.LIBRARY &&
                    declarations.visibilityOf(path = path) == PublicationVisibility.PUBLIC,
            isPlatform = isPlatform,
        )
    }

    private fun zoneOf(child: String?): SubmoduleZone =
        when {
            child == null -> SubmoduleZone.ROOT_ASSEMBLY
            child == "domain" -> SubmoduleZone.DOMAIN
            child == "testing" -> SubmoduleZone.TESTING
            child.startsWith(prefix = "in-") -> SubmoduleZone.INBOUND
            child.startsWith(prefix = "out-") -> SubmoduleZone.OUTBOUND
            else -> SubmoduleZone.OTHER
        }
}
