package knotary.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.FileCollectionDependency
import org.gradle.api.artifacts.component.ComponentSelector
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.artifacts.result.ComponentArtifactsResult
import org.gradle.api.artifacts.result.ResolutionResult
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.UnresolvedArtifactResult
import org.gradle.api.artifacts.result.UnresolvedComponentResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import java.io.File

private const val PARTS_OF_COORDINATE: Int = 3
private const val CORE_LIBRARY_DESUGARING: String = "coreLibraryDesugaring"
private const val JVM_TARGET: String = "jvm"
private const val ANDROID_TARGET: String = "android"
private const val METADATA_TARGET: String = "metadata"
private const val ANDROID_APPLICATION: String = "com.android.application"
private const val ANDROID_LIBRARY: String = "com.android.library"
private const val KOTLIN_JVM: String = "org.jetbrains.kotlin.jvm"

private val WHITESPACE: Regex = Regex(pattern = "\\s+")

/** What Gradle's artifact query found for a set of POMs, and why the others failed. */
internal data class PomQuery(
    val found: Map<String, File>,
    val failures: Map<String, String>,
)

/** One scanned configuration's resolution result and whether it belongs to a test source set. */
internal data class LicenseConfigurationResult(
    val result: ResolutionResult,
    val scope: String,
)

/** The configurations whose resolved dependencies the license check reads (FV-05). */
internal fun Project.licenseConfigurations(): List<Configuration> =
    configurations
        .filter { configuration ->
            configuration.isCanBeResolved &&
                (
                    configuration.name.endsWith(suffix = "RuntimeClasspath", ignoreCase = true) ||
                        configuration.name.endsWith(suffix = "CompileKlibraries", ignoreCase = true) ||
                        configuration.name == CORE_LIBRARY_DESUGARING
                )
        }.sortedBy { it.name }

/** A configuration is a test classpath when its name says Test, which covers androidDeviceTest too. */
internal fun licenseScope(name: String): String =
    if (name.contains(other = "Test", ignoreCase = true)) {
        LicenseCheck.TEST_SCOPE
    } else {
        LicenseCheck.RUNTIME_SCOPE
    }

/** `<scope>\t<coordinate>` for every resolved module, so a test-only EPL-1.0 stays apart from a runtime one. */
internal fun licenseCoordinates(inputs: List<LicenseConfigurationResult>): List<String> =
    inputs
        .flatMap { input ->
            input.result.allComponents.mapNotNull { component ->
                (component.id as? ModuleComponentIdentifier)?.let {
                    "${input.scope}$REPORT_SEPARATOR${it.group}:${it.module}:${it.version}"
                }
            }
        }.distinct()
        .sorted()

internal fun licenseResolutionProblems(inputs: List<LicenseConfigurationResult>): List<String> =
    inputs
        .flatMap { it.result.allDependencies }
        .filterIsInstance<UnresolvedDependencyResult>()
        .map { dependency ->
            val coordinate = selectorText(selector = dependency.requested)
            val reason = oneLine(text = dependency.failure.message ?: dependency.failure.toString())
            "$coordinate$REPORT_SEPARATOR$PROBLEM_PREFIX$reason"
        }.distinct()
        .sorted()

private fun selectorText(selector: ComponentSelector): String =
    when (selector) {
        is ModuleComponentSelector -> "${selector.group}:${selector.module}:${selector.version}"
        else -> selector.displayName
    }

private fun oneLine(text: String): String = text.replace(regex = WHITESPACE, replacement = " ").trim()

internal fun licenseDependencyProblems(
    module: Project,
    configurations: List<Configuration>,
): List<String> {
    val problems = mutableListOf<String>()
    for (npm in module.npmDependencies()) {
        problems +=
            "npm:$npm$REPORT_SEPARATOR${PROBLEM_PREFIX}npm dependency " +
            "'$npm' has no Maven POM; FV-05 cannot check its license"
    }
    for (configuration in configurations) {
        for (dependency in configuration.allDependencies.filterIsInstance<FileCollectionDependency>()) {
            problems += localFileProblems(module = module, dependency = dependency)
        }
    }
    val unmatched = licenseUnmatchedTargets(module = module, configurations = configurations)
    for (target in unmatched) {
        problems +=
            "${module.path}$REPORT_SEPARATOR${PROBLEM_PREFIX}no FV-05 configuration matched target '$target'"
    }
    return problems.distinct().sorted()
}

/**
 * The problems of one local file dependency: none for a task's output or a folder inside a project's build
 * directory, the path of every other file (FV-05).
 */
private fun localFileProblems(
    module: Project,
    dependency: FileCollectionDependency,
): List<String> {
    val isBuildOutput =
        NpmDependencies.isLegacyNpmDependency(dependency) ||
            dependency.files.buildDependencies
                .getDependencies(null)
                .isNotEmpty()
    if (isBuildOutput) {
        return emptyList()
    }
    return dependency.files.files
        .filterNot { file -> isBuildOutputFolder(module = module, file = file) }
        .map { file -> "${file.absolutePath}$REPORT_SEPARATOR${PROBLEM_PREFIX}a local file has no POM" }
}

/**
 * A folder inside the build directory of a project of this build; a missing path counts only without an extension.
 */
private fun isBuildOutputFolder(
    module: Project,
    file: File,
): Boolean {
    val path = file.canonicalFile.toPath()
    val insideBuildDirectory =
        module.rootProject.allprojects.any { project ->
            path.startsWith(
                project.layout.buildDirectory.asFile
                    .get()
                    .canonicalFile
                    .toPath(),
            )
        }
    if (!insideBuildDirectory) {
        return false
    }
    return if (file.exists()) {
        file.isDirectory
    } else {
        file.extension.isEmpty()
    }
}

private fun Project.npmDependencies(): Set<String> {
    val found = mutableSetOf<String>()
    val kotlin = extensions.findByName("kotlin")
    if (kotlin is KotlinMultiplatformExtension) {
        for (sourceSet in kotlin.sourceSets) {
            found += NpmDependencies.of(sourceSet)
        }
    }
    for (dependency in configurations.flatMap { it.allDependencies }) {
        if (NpmDependencies.isLegacyNpmDependency(dependency)) {
            found += "${dependency.name}@${dependency.version.orEmpty()}"
        }
    }
    return found
}

private fun Project.licenseTargets(): List<String> {
    val kotlin = extensions.findByName("kotlin")
    if (kotlin is KotlinMultiplatformExtension) {
        return kotlin.targets
            .map { it.name }
            .filterNot { it == METADATA_TARGET }
            .distinct()
            .sorted()
    }
    val targets = mutableListOf<String>()
    if (pluginManager.hasPlugin(KOTLIN_JVM)) {
        targets += JVM_TARGET
    }
    if (pluginManager.hasPlugin(ANDROID_APPLICATION) || pluginManager.hasPlugin(ANDROID_LIBRARY)) {
        targets += ANDROID_TARGET
    }
    return targets
}

private fun licenseUnmatchedTargets(
    module: Project,
    configurations: List<Configuration>,
): List<String> =
    module.licenseTargets().filter { target ->
        val androidApplicationOrLibrary =
            target == ANDROID_TARGET &&
                (
                    module.pluginManager.hasPlugin(ANDROID_APPLICATION) ||
                        module.pluginManager.hasPlugin(ANDROID_LIBRARY)
                )
        val matched =
            when {
                target == JVM_TARGET ->
                    configurations.any { it.name.endsWith(suffix = "RuntimeClasspath", ignoreCase = true) }

                androidApplicationOrLibrary ->
                    configurations.any { it.name.endsWith(suffix = "RuntimeClasspath", ignoreCase = true) }

                else -> configurations.any { it.name.startsWith(prefix = target, ignoreCase = true) }
            }
        !matched
    }

/** Lines for the poms that resolved, `<coordinate>\t<path>`, or why one failed, `<coordinate>\t!<reason>`. */
internal fun resolveLicensePoms(
    dependencies: DependencyHandler,
    coordinates: List<String>,
): List<String> {
    val found = sortedMapOf<String, File>()
    val failures = sortedMapOf<String, String>()
    val queried = mutableSetOf<String>()
    val candidates = coordinates.toSortedSet()
    while (true) {
        val unknown = candidates.filter { it !in found && it !in queried }
        if (unknown.isEmpty()) {
            break
        }
        queried += unknown
        val result = queryPoms(dependencies = dependencies, coordinates = unknown.toSet())
        found.putAll(from = result.found)
        failures.putAll(from = result.failures)
        val parents =
            candidates.mapNotNull { coordinate ->
                found[coordinate]?.let { pom -> LicenseCheck.parentCoordinate(pom = pom) }
            }
        candidates += parents
    }
    val lines = mutableListOf<String>()
    for ((coordinate, pom) in found) {
        lines += "$coordinate$REPORT_SEPARATOR${pom.absolutePath}"
    }
    for ((coordinate, reason) in failures) {
        if (coordinate !in found) {
            lines += "$coordinate$REPORT_SEPARATOR$PROBLEM_PREFIX$reason"
        }
    }
    return lines.sorted()
}

private fun queryPoms(
    dependencies: DependencyHandler,
    coordinates: Set<String>,
): PomQuery {
    val query =
        dependencies
            .createArtifactResolutionQuery()
            .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
    for (coordinate in coordinates) {
        val parts = coordinate.split(":")
        if (parts.size == PARTS_OF_COORDINATE) {
            query.forModule(parts[0], parts[1], parts[2])
        }
    }
    val result = query.execute()
    val found = mutableMapOf<String, File>()
    val failures = mutableMapOf<String, String>()
    for (component in result.components.filterIsInstance<ComponentArtifactsResult>()) {
        val id = component.id as? ModuleComponentIdentifier ?: continue
        val coordinate = "${id.group}:${id.module}:${id.version}"
        val artifacts = component.getArtifacts(MavenPomArtifact::class.java)
        val resolved = artifacts.filterIsInstance<ResolvedArtifactResult>().firstOrNull()
        if (resolved != null) {
            found[coordinate] = resolved.file
        } else {
            val failure = artifacts.filterIsInstance<UnresolvedArtifactResult>().firstOrNull()
            val reason = failure?.failure?.message ?: "no Maven POM artifact"
            failures[coordinate] = oneLine(text = reason)
        }
    }
    for (component in result.components.filterIsInstance<UnresolvedComponentResult>()) {
        val id = component.id as? ModuleComponentIdentifier ?: continue
        val coordinate = "${id.group}:${id.module}:${id.version}"
        failures[coordinate] = oneLine(text = component.failure.message ?: component.failure.toString())
    }
    return PomQuery(found = found, failures = failures)
}
