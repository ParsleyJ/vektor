package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoBaseDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.provider.KoContainingDeclarationProvider
import com.lemonappdev.konsist.api.provider.modifier.KoVisibilityModifierProvider
import knotary.buildlogic.KnotaryMode
import knotary.buildlogic.ModuleDeclarations
import knotary.buildlogic.SupermoduleTier
import java.io.File

internal typealias Tier = SupermoduleTier

internal enum class Zone {
    ROOT_ASSEMBLY,
    DOMAIN,
    IN_FACADE,
    IN_PRESENTATION,
    IN_OTHER,
    OUTBOUND,
    TESTING,
    OTHER,
}

internal data class SourceModuleInfo(
    val path: String,
    val supermodule: String,
    val submodule: String?,
    val tier: Tier,
    val zone: Zone,
    val canonicalPackage: String,
    val corePackages: List<String>,
    val foundation: Set<String>,
    val frontDoor: String?,
    val isUiKit: Boolean,
)

internal object ScopeHelpers {
    /** The zones of `:in-*` and `:out-*`, whose `di` package may declare Koin modules (LP-06). */
    val adapterZones: Set<Zone> = setOf(Zone.IN_FACADE, Zone.IN_PRESENTATION, Zone.IN_OTHER, Zone.OUTBOUND)

    /** The one package of an adapter module that may use DI (LP-06) and that no other package imports (FP-04). */
    const val DI_PACKAGE: String = "di"

    /** Test source sets whose name doesn't end in `Test`: Gradle's `testFixtures`, and variants such as `testDebug`. */
    private val TEST_SOURCE_SET: Regex = Regex(pattern = """(test|androidTest)[A-Z]\w*""")

    private val repositoryRoot: File by lazy { locateRepoRoot() }
    private val repositoryModules: ModuleDeclarations by lazy {
        ModuleDeclarations.fromDirectory(
            root = repositoryRoot,
        )
    }

    public val projectScope: KoScope by lazy {
        Konsist.scopeFromProject()
    }

    /** Hidden folders hold other checkouts of this repository (`.claude/worktrees`), not its code. */
    public fun allProjectFiles(): List<KoFileDeclaration> =
        projectScope.files.filterNot { file ->
            val p = relPath(file = file)
            p.startsWith(prefix = ".") || p.startsWith(prefix = "build-logic/") || isBuilt(path = p)
        }

    /** What Gradle built. Below `src` a package may be called `build`, and is code like any other. */
    public fun isBuilt(path: String): Boolean = "/build/" in "/${path.substringBefore(delimiter = "/src/")}/"

    /** They follow the code rules, not those on modules and layers. Planted offences lie in the test resources. */
    public fun buildLogicFiles(): List<KoFileDeclaration> =
        projectScope.files.filter { file ->
            val p = relPath(file = file)
            p.startsWith(prefix = "build-logic/") && !isBuilt(path = p) && "/src/test/resources/" !in p
        }

    public fun productionFiles(): List<KoFileDeclaration> =
        allProjectFiles().filterNot { file ->
            isTestFile(file = file) || classifyFile(file = file)?.tier == Tier.VERIFICATION
        }

    public fun testFiles(): List<KoFileDeclaration> = allProjectFiles().filter { file -> isTestFile(file = file) }

    /** The source set that [file] is in, such as `commonTest`. */
    public fun sourceSet(file: KoFileDeclaration): String =
        "/${relPath(file = file)}".substringAfter(delimiter = "/src/").substringBefore(delimiter = '/')

    public fun isTestFile(file: KoFileDeclaration): Boolean {
        val path = "/${relPath(file = file)}"
        val sourceSet = sourceSet(file = file)
        val module = classifyFile(file = file)
        val testHelperFolder =
            module?.tier != Tier.SAMPLE &&
                "/testing/" in "${path.substringBefore(delimiter = "/src/")}/"
        return sourceSet == "test" || sourceSet.endsWith(suffix = "Test") ||
            TEST_SOURCE_SET.matches(input = sourceSet) ||
            testHelperFolder || module?.tier == Tier.TESTING
    }

    public fun relPath(file: KoFileDeclaration): String = file.path.removePrefix(prefix = "${repositoryRoot.path}/")

    /** The path of [file] in the repository, or in the folder of a test's planted files. */
    public fun pathInRoot(file: KoFileDeclaration): String =
        file.path.removePrefix(prefix = "${rootOf(path = file.path).path}/")

    public fun classifyFile(file: KoFileDeclaration): SourceModuleInfo? {
        val root = rootOf(path = file.path)
        val rel = file.path.removePrefix(prefix = "${root.path}/")
        val srcIdx = rel.indexOf(string = "/src/")
        if (srcIdx < 0) {
            return null
        }
        val modules =
            if (root == repositoryRoot) {
                repositoryModules
            } else {
                ModuleDeclarations.fromDirectory(root = root)
            }
        val folder = rel.substring(startIndex = 0, endIndex = srcIdx).split("/")
        val parts = moduleParts(modules = modules, folder = folder)
        val path = parts.joinToString(separator = "") { ":$it" }
        val top = parts.first()
        val tier = modules.tierOf(path = path)
        val child =
            parts.getOrNull(
                index =
                    if (tier == Tier.SAMPLE) {
                        2
                    } else {
                        1
                    },
            )
        val supermodule =
            if (tier == Tier.SAMPLE && parts.size > 1) {
                parts.take(n = 2).joinToString(separator = "/")
            } else {
                top
            }
        val zone =
            if (tier == Tier.SAMPLE) {
                Zone.OTHER
            } else {
                zoneOf(child = child)
            }
        return SourceModuleInfo(
            path = path,
            supermodule = supermodule,
            submodule = child,
            tier = tier,
            zone = zone,
            canonicalPackage =
                modules.packageOf(path = path) ?: canonicalPackageFor(
                    modules = modules,
                    path = path,
                    tier = tier,
                    zone = zone,
                ),
            corePackages = modules.corePackages() + "${modules.rootPackage}.core",
            foundation = modules.foundationOf(path = path),
            frontDoor = modules.frontDoorOf(path = path),
            isUiKit = modules.isUiKit(path = path),
        )
    }

    /**
     * The Gradle module path segments of a folder. In library mode the `cookbook/` samples are included as
     * `:samples:cookbook:<recipe>` (`LB-05`), as `skills/knotary/SKILL.md` lays them out.
     */
    private fun moduleParts(
        modules: ModuleDeclarations,
        folder: List<String>,
    ): List<String> =
        if (modules.mode == KnotaryMode.LIBRARY && folder.firstOrNull() == "cookbook") {
            listOf("samples", "cookbook") + folder.drop(n = 1)
        } else {
            folder
        }

    /**
     * The root that declares the modules of [path]: the repository, the folder of a test's planted files (that one has
     * a declaration file too, maybe empty), or a nested checkout inside it with its own declarations.
     */
    private fun rootOf(path: String): File {
        val inRepo = path.startsWith(prefix = "${repositoryRoot.path}/")
        val nearest =
            generateSequence(seed = File(path).parentFile) { it.parentFile }
                .firstOrNull { it.resolve(relative = ModuleDeclarations.PATH).exists() }
        return when {
            nearest != null && (!inRepo || nearest != repositoryRoot) -> nearest
            inRepo -> repositoryRoot
            else -> error(message = "No ${ModuleDeclarations.PATH} above $path")
        }
    }

    /** Where a module or the app is put together: a supermodule's root and `:app`. */
    public fun isAssembly(file: KoFileDeclaration): Boolean {
        val module = classifyFile(file = file)
        return module?.tier == Tier.APP || (module?.zone == Zone.ROOT_ASSEMBLY && module.tier != Tier.CORE)
    }

    /** A flat UI kit (LB-04): one module that holds what its `:in-*`, `:domain` and `:out-*` would. */
    public fun isFlatUiKit(file: KoFileDeclaration): Boolean {
        val info = classifyFile(file = file)
        return info?.isUiKit == true && info.zone == Zone.ROOT_ASSEMBLY
    }

    /** Visible outside its module, with everything it is nested in. */
    public fun isPublic(declaration: KoBaseDeclaration): Boolean {
        val outer = (declaration as? KoContainingDeclarationProvider)?.containingDeclaration
        val visible = (declaration as? KoVisibilityModifierProvider)?.hasPublicOrDefaultModifier ?: true
        return visible && (outer == null || outer is KoFileDeclaration || isPublic(declaration = outer))
    }

    /** Private itself, or nested in something private. A file is its own container, so the way up ends there. */
    public fun isPrivate(declaration: KoBaseDeclaration): Boolean =
        generateSequence(seed = declaration) { (it as? KoContainingDeclarationProvider)?.containingDeclaration }
            .takeWhile { it !is KoFileDeclaration }
            .any { (it as? KoVisibilityModifierProvider)?.hasPrivateModifier == true }

    private fun zoneOf(child: String?): Zone =
        when {
            child == null -> Zone.ROOT_ASSEMBLY
            child == "domain" -> Zone.DOMAIN
            child == "in-facade" -> Zone.IN_FACADE
            child == "in-presentation" -> Zone.IN_PRESENTATION
            child.startsWith(prefix = "in-") -> Zone.IN_OTHER
            child.startsWith(prefix = "out-") -> Zone.OUTBOUND
            child == "testing" -> Zone.TESTING
            else -> Zone.OTHER
        }

    private fun canonicalPackageFor(
        modules: ModuleDeclarations,
        path: String,
        tier: Tier,
        zone: Zone,
    ): String {
        val segments = path.removePrefix(prefix = ":").split(":")
        val top = segments.first()
        val child = segments.getOrNull(index = 1)
        val tierWord = tierWordOf(tier = tier)
        return when {
            tier == Tier.APP -> {
                modules.packageOf(path = ":$top") ?: "${modules.rootPackage}.app"
            }

            tierWord == null -> {
                modules.rootPackage
            }

            else -> {
                val name = top.removePrefix(prefix = "$tierWord-").replace(oldValue = "-", newValue = "")
                // In library mode an internal module keeps FP-01 and does not inherit its public supermodule's package.
                val inherited =
                    if (modules.mode == KnotaryMode.LIBRARY && !modules.isPublicApi(path = path)) {
                        null
                    } else {
                        modules.packageOf(path = ":$top")
                    }
                val base = inherited ?: "${modules.rootPackage}.$tierWord.$name"
                if ((tier == Tier.CORE || tier == Tier.LIB) && child == null) {
                    base
                } else {
                    zonePackageFor(base = base, child = child, zone = zone)
                }
            }
        }
    }

    private fun tierWordOf(tier: Tier): String? =
        when (tier) {
            Tier.FEATURE -> "feature"
            Tier.SHARED -> "shared"
            Tier.INFRA -> "infra"
            Tier.CORE -> "core"
            Tier.LIB -> "lib"
            Tier.APP, Tier.SAMPLE, Tier.TESTING, Tier.VERIFICATION, Tier.UNKNOWN -> null
        }

    private fun zonePackageFor(
        base: String,
        child: String?,
        zone: Zone,
    ): String =
        when (zone) {
            Zone.ROOT_ASSEMBLY -> "$base.assembly"

            Zone.DOMAIN -> "$base.domain"

            Zone.IN_FACADE -> "$base.inbound.facade"

            Zone.IN_PRESENTATION -> "$base.inbound.presentation"

            Zone.IN_OTHER -> "$base.inbound.${child.orEmpty().removePrefix(
                prefix = "in-",
            ).replace(oldValue = "-", newValue = "")}"

            Zone.OUTBOUND -> "$base.outbound.${child.orEmpty().removePrefix(
                prefix = "out-",
            ).replace(oldValue = "-", newValue = "")}"

            Zone.TESTING -> "$base.testing"

            Zone.OTHER -> base
        }
}
