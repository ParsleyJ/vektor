package knotary.buildlogic

import java.io.File
import java.io.Serializable

/** Project architecture selected in `knotary { }`; APP is the default. */
enum class KnotaryMode {
    /** Existing application architecture; used when no mode is selected. */
    APP,

    /** Library architecture with `lib-*` composition roots and `samples:<name>`. */
    LIBRARY,
}

/** What library mode publishes a module as. */
enum class PublicationVisibility {
    /**
     * Part of the library's public API: a `lib-*` root, a `feature-*` root or one of its `:in-*` submodules, or a
     * `core-*` module. It has a compatibility promise, a Kotlin ABI dump, and no `-internal` suffix.
     */
    PUBLIC,

    /**
     * Any other module behind a library: published with the `-internal` suffix on every publication, without a
     * compatibility promise or an API dump, and still listed in the BOM.
     */
    INTERNAL,
}

enum class SupermoduleTier {
    FEATURE,
    SHARED,
    INFRA,
    CORE,
    APP,

    /** Flat library composition root, available only in library mode. */
    LIB,

    /** Library-mode sample; its nested modules share one sample boundary. */
    SAMPLE,
    TESTING,
    VERIFICATION,
    UNKNOWN,
}

/**
 * One module of the `knotary { }` block, a line of [ModuleDeclarations.PATH]. What it leaves out goes by its name.
 * [mode] and [artifactPrefix] belong to the root project; absence means app mode and no prefix.
 * [artifactName] overrides the artifact base of a `lib-*` root.
 */
data class ModuleDeclaration(
    val path: String,
    val tier: SupermoduleTier? = null,
    val packageName: String? = null,
    val foundation: Set<String> = emptySet(),
    val frontDoor: String? = null,
    val isPublished: Boolean = false,
    val isUiKit: Boolean = false,
    val isSample: Boolean = false,
    val mode: KnotaryMode? = null,
    val artifactPrefix: String? = null,
    val artifactName: String? = null,
) : Serializable {
    private companion object {
        const val serialVersionUID: Long = 1L
    }
}

/** What a project says about its modules; `build-logic` and `architecture-tests` both compile this file (LB-01). */
class ModuleDeclarations(
    val lines: List<ModuleDeclaration> = emptyList(),
) {
    /** The root project's architecture mode, defaulting to app mode. */
    val mode: KnotaryMode = lines.firstOrNull { it.path == ":" }?.mode ?: KnotaryMode.APP

    /** `<root>` in FP-01's formula: `knotary.package` in `gradle.properties`, the line of the root project. */
    val rootPackage: String = packageOf(path = ":") ?: "knotary"

    /** Resolves a declared or name-derived tier; library names are recognized only in library mode. */
    fun tierOf(path: String): SupermoduleTier =
        own(path = path)?.tier ?: own(path = topOf(path = path))?.tier ?: tierByName(top = topOf(path = path))

    fun isPublished(path: String): Boolean =
        own(path = path)?.isPublished == true || own(path = topOf(path = path))?.isPublished == true

    fun isUiKit(path: String): Boolean =
        own(path = path)?.isUiKit == true || own(path = topOf(path = path))?.isUiKit == true

    /** A sample app (`SM-01`): its nested modules that ship another one of it are launchers. */
    fun isSample(path: String): Boolean =
        own(path = path)?.isSample == true || own(path = topOf(path = path))?.isSample == true

    /**
     * In library mode, whether [path] belongs to a library's public API: a `lib-*` root, a `feature-*` root or one
     * of its `:in-*` submodules, or a `core-*` module. Everything else behind a library is internal.
     */
    fun isPublicApi(path: String): Boolean {
        val tier = tierOf(path = path)
        if (tier == SupermoduleTier.LIB || tier == SupermoduleTier.CORE) {
            return true
        }
        if (tier != SupermoduleTier.FEATURE) {
            return false
        }
        val child = path.removePrefix(prefix = ":").substringAfter(delimiter = ":", missingDelimiterValue = "")
        return child.isEmpty() || child.startsWith(prefix = "in-")
    }

    /** What library mode publishes [path] as: public API or `-internal`. */
    fun visibilityOf(path: String): PublicationVisibility =
        if (isPublicApi(path = path)) {
            PublicationVisibility.PUBLIC
        } else {
            PublicationVisibility.INTERNAL
        }

    /**
     * The package [path] declares (LB-01). In library mode only public modules may declare one: an internal module
     * keeps FP-01's package formula, so its declared package is ignored here.
     */
    fun packageOf(path: String): String? {
        if (keepsPackageFormula(path = path)) {
            return null
        }
        return declaredPackageOf(path = path)
    }

    /** The package written on the line of [path], whatever the mode or its visibility. */
    fun declaredPackageOf(path: String): String? = own(path = path)?.packageName

    fun foundationOf(path: String): Set<String> = own(path = path)?.foundation.orEmpty()

    fun frontDoorOf(path: String): String? = own(path = path)?.frontDoor

    fun corePackages(): List<String> =
        lines.filter { tierOf(path = it.path) == SupermoduleTier.CORE }.mapNotNull { it.packageName }

    private fun own(path: String): ModuleDeclaration? = lines.firstOrNull { it.path == path }

    private fun topOf(path: String): String = ":${path.removePrefix(prefix = ":").substringBefore(delimiter = ':')}"

    private fun tierByName(top: String): SupermoduleTier =
        when {
            mode == KnotaryMode.LIBRARY && top.startsWith(prefix = ":lib-") -> SupermoduleTier.LIB
            mode == KnotaryMode.LIBRARY && top == ":samples" -> SupermoduleTier.SAMPLE
            top == ":architecture-tests" || top == ":formal-verification" -> SupermoduleTier.VERIFICATION
            top == ":app" || top.startsWith(prefix = ":app-") -> SupermoduleTier.APP
            top.startsWith(prefix = ":feature-") -> SupermoduleTier.FEATURE
            top.startsWith(prefix = ":shared-") -> SupermoduleTier.SHARED
            top.startsWith(prefix = ":infra-") -> SupermoduleTier.INFRA
            top.startsWith(prefix = ":core-") -> SupermoduleTier.CORE
            else -> SupermoduleTier.UNKNOWN
        }

    companion object {
        /** Written by `writeModules` from the `knotary { }` block; `gate.sh` and `:architecture-tests` read it. */
        const val PATH: String = "build/generated/knotary/modules.tsv"

        const val SOURCE: String = "the knotary { } block of build.gradle.kts"

        /** Reads the generated module declarations, or returns an empty declaration when no file exists. */
        fun fromDirectory(root: File): ModuleDeclarations {
            val file = root.resolve(relative = PATH)
            return if (file.exists()) {
                parse(text = file.readText())
            } else {
                ModuleDeclarations()
            }
        }

        fun parse(text: String): ModuleDeclarations {
            val lines =
                text
                    .lines()
                    .map { it.substringBefore(delimiter = '#').trim() }
                    .filter { it.isNotEmpty() }
                    .map { parseLine(words = it.split(regex = Regex(pattern = "\\s+"))) }
            val twice = lines.groupBy { it.path }.filterValues { it.size > 1 }.keys
            require(value = twice.isEmpty()) { "$SOURCE names a module twice: $twice" }
            val declarations = ModuleDeclarations(lines = lines)
            val samples =
                lines
                    .filter { it.isSample && declarations.tierOf(path = it.path) != SupermoduleTier.APP }
                    .map { it.path }
            require(value = samples.isEmpty()) { "$SOURCE: only an app is a sample, and $samples have another tier" }
            return declarations
        }

        private fun parseLine(words: List<String>): ModuleDeclaration {
            val start = ModuleDeclaration(path = words.first())
            require(value = start.path.startsWith(prefix = ":")) { "$SOURCE: '${start.path}' isn't a module path" }
            val repeated =
                words
                    .drop(n = 1)
                    .groupingBy { it.substringBefore(delimiter = '=') }
                    .eachCount()
                    .filterValues { it > 1 }
            require(value = repeated.isEmpty()) { "$SOURCE: ${start.path} repeats ${repeated.keys}" }
            return words.drop(n = 1).fold(initial = start) { line, word -> withWord(line = line, word = word) }
        }
    }
}

/** Prefix and declared name, or flattened [path], before any target or internal suffix. */
fun ModuleDeclarations.artifactBase(path: String): String =
    lines.firstOrNull { it.path == ":" }?.artifactPrefix.orEmpty() +
        (
            lines.firstOrNull { it.path == path }?.artifactName
                ?: path.removePrefix(prefix = ":").replace(oldChar = ':', newChar = '-')
        )

/**
 * Whether [path] is one of the modules a library publishes: a `lib-*` root, a feature, a shared, an infra or a core.
 * Samples, test helpers and the checks stand outside that set.
 */
fun ModuleDeclarations.isLibraryModule(path: String): Boolean =
    when (tierOf(path = path)) {
        SupermoduleTier.LIB,
        SupermoduleTier.FEATURE,
        SupermoduleTier.SHARED,
        SupermoduleTier.INFRA,
        SupermoduleTier.CORE,
        -> true

        SupermoduleTier.APP,
        SupermoduleTier.SAMPLE,
        SupermoduleTier.TESTING,
        SupermoduleTier.VERIFICATION,
        SupermoduleTier.UNKNOWN,
        -> false
    }

/** In library mode an internal library module keeps FP-01, whatever packageName its line declares. */
private fun ModuleDeclarations.keepsPackageFormula(path: String): Boolean {
    if (mode != KnotaryMode.LIBRARY || path == ":") {
        return false
    }
    return isLibraryModule(path = path) && !isPublicApi(path = path)
}

private const val HEADER =
    "# GENERATED by build-logic/src/main/kotlin/knotary/buildlogic/KnotaryGraphEnforcerPlugin.kt — DO NOT EDIT"

/**
 * Formats module declarations for [ModuleDeclarations.PATH], omitting default app mode and an absent [artifactPrefix].
 * Parsing the result validates names and module placement.
 */
fun formatModuleDeclarations(
    rootPackage: String,
    modules: List<String>,
    mode: KnotaryMode = KnotaryMode.APP,
    artifactPrefix: String? = null,
): String {
    val selected =
        if (mode == KnotaryMode.APP) {
            ""
        } else {
            "\tmode=${mode.name.lowercase()}"
        }
    val prefix = artifactPrefix?.let { "\tartifact-prefix=$it" }.orEmpty()
    return (listOf(HEADER, ":\tpackage=$rootPackage$selected$prefix") + modules)
        .joinToString(separator = "\n", postfix = "\n")
}

private fun withWord(
    line: ModuleDeclaration,
    word: String,
): ModuleDeclaration {
    val value = word.substringAfter(delimiter = '=')
    return when (word.substringBefore(delimiter = '=')) {
        "mode" -> {
            require(value = line.path == ":") { "${ModuleDeclarations.SOURCE}: mode belongs on the root project" }
            val mode = KnotaryMode.entries.firstOrNull { it.name.lowercase() == value }
            line.copy(mode = requireNotNull(value = mode) { "${ModuleDeclarations.SOURCE}: unknown mode '$value'" })
        }

        "tier" -> line.copy(tier = tierNamed(name = value, path = line.path))

        "package" -> line.copy(packageName = value)

        "artifact-prefix" -> {
            require(
                value =
                    '=' in word && line.path == ":" &&
                        value.matches(regex = Regex(pattern = "[a-z0-9]+(?:[a-z0-9-]*[a-z0-9])?-?")),
            ) {
                "${ModuleDeclarations.SOURCE}: invalid artifact-prefix '$value' on ${line.path}"
            }
            line.copy(artifactPrefix = value)
        }

        "artifact-name" -> {
            require(value = '=' in word && line.path.matches(regex = Regex(pattern = ":lib-[^:]+"))) {
                "${ModuleDeclarations.SOURCE}: artifact-name belongs on a lib-* root"
            }
            require(
                value =
                    value.matches(regex = Regex(pattern = "[a-z0-9]+(?:-[a-z0-9]+)*")) &&
                        !value.endsWith(suffix = "-internal"),
            ) {
                "${ModuleDeclarations.SOURCE}: invalid artifact-name '$value' on ${line.path}"
            }
            line.copy(artifactName = value)
        }

        "foundation" -> line.copy(foundation = value.split(",").toSet())

        "front-door" -> line.copy(frontDoor = frontDoorNamed(name = value, line = line))

        "published" -> line.copy(isPublished = isFlag(word = word, path = line.path))

        "ui-kit" -> line.copy(isUiKit = isFlag(word = word, path = line.path))

        "sample" -> line.copy(isSample = isFlag(word = word, path = line.path))

        else -> throw IllegalArgumentException(
            "${ModuleDeclarations.SOURCE}: ${line.path} has the unknown word '$word'",
        )
    }
}

/** A flag is there or not: `sample=false` would read as a yes. */
private fun isFlag(
    word: String,
    path: String,
): Boolean {
    require(value = '=' !in word) {
        "${ModuleDeclarations.SOURCE}: $path writes '$word', but a flag takes no value: leave it out for no"
    }
    return true
}

private fun frontDoorNamed(
    name: String,
    line: ModuleDeclaration,
): String {
    require(value = ',' !in name) {
        "${ModuleDeclarations.SOURCE}: ${line.path} has more than one front door"
    }
    return name
}

private fun tierNamed(
    name: String,
    path: String,
): SupermoduleTier =
    requireNotNull(
        value =
            SupermoduleTier.entries.firstOrNull {
                it != SupermoduleTier.UNKNOWN && it.name.lowercase() == name
            },
    ) { "${ModuleDeclarations.SOURCE}: $path has the unknown tier '$name'" }
