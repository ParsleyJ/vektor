package knotary.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/** Prefix of every line [PublishedApiTask] writes for the graph report and the source check. */
internal const val PUBLISHED_API_LINE: String = "LB-02 api: "

/**
 * Checks a published module's public compiled API against its consumer classpath (direction 1) and its direct `api`
 * dependencies against that API (direction 2, for what compiled signatures can show). Unproven `api` dependencies are
 * written to [shownEdges] for `supermoduleGraphReport` and the source check (`LB-02`).
 */
abstract class PublishedApiTask : DefaultTask() {
    @get:Classpath
    abstract val classes: ConfigurableFileCollection

    @get:Classpath
    abstract val compileClasspath: ConfigurableFileCollection

    @get:Classpath
    abstract val consumerClasspath: ConfigurableFileCollection

    @get:Nested
    abstract val apiDependencies: ListProperty<PublishedDependency>

    @get:Input
    abstract val modulePath: Property<String>

    @get:Input
    abstract val compiled: Property<Boolean>

    init {
        compiled.convention(true)
    }

    @get:OutputFile
    abstract val shownEdges: RegularFileProperty

    @TaskAction
    fun verify() {
        val own = classes.files.flatMap { classNames(file = it) }.toSet()
        val consumer = consumerClasspath.files.flatMap { classNames(file = it) }.toSet()
        val full = compileClasspath.files.associateWith { classNames(file = it) }
        val references = classes.files.flatMap { signatureTypes(file = it) }.toSet()
        val missing = (references - own - consumer).filterNot { isPlatformType(name = it) }
        if (missing.isNotEmpty()) {
            val messages =
                missing.sorted().map { name ->
                    val owners =
                        full
                            .filterValues { name in it }
                            .keys
                            .sorted()
                            .joinToString()
                    "LB-02: ${name.replace(oldChar = '/', newChar = '.')} is not visible to consumers; " +
                        "owner: ${owners.ifEmpty { "unknown" }}; declare api(...)"
                }
            throw GradleException(messages.joinToString(separator = "\n"))
        }
        val resolved =
            apiDependencies.get().map {
                ResolvedApiDependency(
                    dependency = it,
                    ownClasses =
                        it.ownArtifacts.files
                            .flatMap { file -> classNames(file = file) }
                            .toSet(),
                    closureClasses =
                        it.artifacts.files
                            .flatMap { file -> classNames(file = file) }
                            .toSet(),
                )
            }
        val apiReferences = references.filterNot { isPlatformType(name = it) }.toSet()
        val lines = resolved.flatMap { reportLines(resolved = it, all = resolved, references = apiReferences) }
        val output = shownEdges.get().asFile
        output.parentFile.mkdirs()
        val marker =
            if (compiled.get()) {
                listOf(element = "LB-02 compiled: ${modulePath.get()}")
            } else {
                emptyList()
            }
        output.writeText(text = (lines.sorted() + marker).joinToString(separator = "\n"))
    }

    private fun reportLines(
        resolved: ResolvedApiDependency,
        all: List<ResolvedApiDependency>,
        references: Set<String>,
    ): List<String> {
        val dependency = resolved.dependency
        val edge = "${modulePath.get()} -> ${dependency.name.get()}"
        val shownByOwn = references.any { it in resolved.ownClasses }
        val shownByTransitive =
            references.filter { it in resolved.closureClasses }.any { type ->
                all.all { other -> other === resolved || type !in other.closureClasses }
            }
        if (shownByOwn || shownByTransitive) {
            return listOf(element = "$PUBLISHED_API_LINE$edge")
        }
        if (!dependency.external.get()) {
            return emptyList()
        }
        val packages =
            packagesOf(files = dependency.ownArtifacts.files)
                .ifEmpty { packagesOf(files = dependency.artifacts.files) }
                .sorted()
        return listOf(element = "$PUBLISHED_API_LINE$edge [${packages.joinToString(separator = ", ")}]")
    }
}

/** A direct `api` dependency (a project path, or `group:name`) and the classes of it and its closure. */
interface PublishedDependency {
    @get:Input
    val name: Property<String>

    @get:Input
    val external: Property<Boolean>

    @get:Classpath
    val ownArtifacts: ConfigurableFileCollection

    @get:Classpath
    val artifacts: ConfigurableFileCollection
}

private class ResolvedApiDependency(
    val dependency: PublishedDependency,
    val ownClasses: Set<String>,
    val closureClasses: Set<String>,
)

private val platformPrefixes: List<String> =
    listOf("kotlin/", "org/jetbrains/annotations/", "android/", "dalvik/", "org/xml/", "org/w3c/", "org/json/")

/** Built-ins, stdlib, JDK and Android platform types need no `api(...)` dependency. */
private fun isPlatformType(name: String): Boolean =
    platformPrefixes.any { name.startsWith(prefix = it) } ||
        ClassLoader.getPlatformClassLoader().getResource("$name.class") != null
