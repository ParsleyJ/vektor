package knotary.buildlogic

import org.gradle.api.Action

/**
 * The `knotary { }` block of the root build file: what the names of the modules don't say.
 *
 * ```
 * knotary {
 *     module(":paint") { tier(SupermoduleTier.INFRA); published(); uiKit() }
 *     module(":core-draw") { foundation("text", "layout"); frontDoor("diagram") }
 * }
 * ```
 *
 * A module without a line, and what a line leaves out, goes by its name. Nested modules take tier, published, ui kit
 * and sample from their supermodule's line. The root package is `knotary.package` in `gradle.properties`.
 */
open class KnotaryExtension {
    internal val modules: MutableList<String> = mutableListOf()
    internal var mode: KnotaryMode = KnotaryMode.APP
    private var artifactPrefix: String? = null

    /**
     * Prefixes every library publication artifact ID, including the BOM.
     * [prefix] is nonempty lowercase letters, digits and hyphens; invalid or repeated declarations fail.
     */
    fun artifactPrefix(prefix: String) {
        require(value = artifactPrefix == null) { "knotary { }: artifactPrefix is declared twice" }
        artifactPrefix = prefix
    }

    /**
     * Selects app or library architecture for the project. In `knotary { }`, call `mode(KnotaryMode.LIBRARY)`
     * for library mode. That mode requires the library pack; the graph check fails if the pack is absent.
     */
    fun mode(mode: KnotaryMode) {
        this.mode = mode
    }

    internal fun declarationsText(rootPackage: String): String =
        formatModuleDeclarations(
            rootPackage = rootPackage,
            modules = modules,
            mode = mode,
            artifactPrefix = artifactPrefix,
        )

    fun module(
        path: String,
        configure: Action<ModuleSettings>,
    ) {
        require(value = path != ":") { "knotary { }: the root package is knotary.package in gradle.properties" }
        val settings = ModuleSettings().also { configure.execute(it) }
        modules += (listOf(element = path) + settings.words).joinToString(separator = "\t")
    }
}

/** One `module(":x") { }`, written as the words of its line in [ModuleDeclarations.PATH]. */
class ModuleSettings {
    internal val words: MutableList<String> = mutableListOf()

    /**
     * Overrides the artifact base name of a `lib-*` root.
     * [name] is nonempty lowercase letters and digits separated by single hyphens, and cannot end in `-internal`.
     * Invalid names and declarations on other modules fail when module declarations are read.
     */
    fun artifactName(name: String) {
        words += "artifact-name=$name"
    }

    /** In place of the tier of its name (pack `library`, LB-01). */
    fun tier(tier: SupermoduleTier) {
        words += "tier=${tier.name.lowercase()}"
    }

    /**
     * The module's base package, in place of FP-01's formula (pack `library`, LB-01). A published module whose
     * name follows the taxonomy declares its consumer package here too.
     */
    fun packageName(name: String) {
        words += "package=$name"
    }

    /** Others use it from outside this repository (pack `library`, LB-02, LB-03). */
    fun published() {
        words += "published"
    }

    /** May use Compose (pack `compose-ui`, UI-01). */
    fun uiKit() {
        words += "ui-kit"
    }

    /** A sample app, whose launchers ship only its app module (SM-01, pack `library`, LB-05). */
    fun sample() {
        words += "sample"
    }

    /** Packages under the base package that all others may import (FP-04). */
    fun foundation(vararg names: String) {
        words += "foundation=${names.joinToString(separator = ",")}"
    }

    /** The one package there that may import all others (FP-04). */
    fun frontDoor(name: String) {
        words += "front-door=$name"
    }
}
