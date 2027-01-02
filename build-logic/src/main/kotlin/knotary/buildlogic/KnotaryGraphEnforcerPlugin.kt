package knotary.buildlogic

import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.withRulePath
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.Dependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin

/** What a [VerifySupermoduleGraphTask] fails on. */
enum class GraphCheck {
    /** Nothing: it writes the report that Konsist reads, so that a failing graph hides no Konsist finding. */
    Report,

    /** Everything but the orphans: the module lane (FV-06). */
    Graph,

    /** SM-06 orphans: the repo lane. */
    Orphans,
}

abstract class VerifySupermoduleGraphTask : DefaultTask() {
    init {
        hasLibraryPack.convention("library" in knotaryRules)
    }

    @get:Input
    abstract val fails: Property<GraphCheck>

    @get:Input
    abstract val modules: ListProperty<ModuleDescriptor>

    @get:Input
    abstract val edges: ListProperty<DependencyEdge>

    @get:Input
    abstract val externalDeps: ListProperty<ExternalDepDeclaration>

    @get:Input
    abstract val declarations: ListProperty<ModuleDeclaration>

    /** Whether the library pack is present in the rule registry. */
    @get:Input
    abstract val hasLibraryPack: Property<Boolean>

    /** Kotlin modules that Detekt and ktlint don't look at. */
    @get:Input
    abstract val unchecked: ListProperty<String>

    /** Modules with tests that their `gate` doesn't run. */
    @get:Input
    abstract val untested: ListProperty<String>

    /** The source folders that go into a device test package, whatever their names (KM-05). */
    @get:Input
    abstract val deviceTestFolders: ListProperty<String>

    @get:OutputFile
    @get:Optional
    abstract val reportFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val shownApiEdges: ConfigurableFileCollection

    @TaskAction
    fun verify() {
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules.get(),
                edges = edges.get(),
                externalDeps = externalDeps.get(),
                declarations = ModuleDeclarations(lines = declarations.get()),
                hasLibraryPack = hasLibraryPack.get(),
            )
        val violations =
            report.violations +
                unchecked.get().map {
                    "FV-04: '$it' has Kotlin, but neither Detekt nor ktlint nor a gate task. " +
                        "Apply the plugin `knotary.lint` in its build file."
                } +
                untested.get().map {
                    "FV-04: '$it' has tests, but its `gate` runs none. " +
                        "Say in its build file, or in your convention plugin, on which test tasks `gate` depends."
                }
        reportFile.orNull?.asFile?.let { out ->
            out.parentFile.mkdirs()
            out.writeText(text = reportText(report = report, failures = violations + report.orphans))
        }
        val failures =
            when (fails.get()) {
                GraphCheck.Report -> emptyList()
                GraphCheck.Graph -> violations
                GraphCheck.Orphans -> report.orphans
            }
        if (failures.isNotEmpty()) {
            throw GradleException(
                "Supermodule graph verification failed (${failures.size} violations):\n" +
                    failures.joinToString(separator = "\n") {
                        "  * ${withRulePath(message = it, loader = Thread.currentThread().contextClassLoader)}"
                    },
            )
        }
    }

    private fun reportText(
        report: GraphReport,
        failures: List<String>,
    ): String {
        val published = modules.get().filter { it.isPublished }.map { it.path }
        val passedOn =
            edges.get().filter { it.isApi && !it.isTest && it.fromPath in published && it.toPath in published }
        val outputLines = shownApiEdges.files.flatMap { it.readLines() }
        val apiLines = outputLines.filter { it.startsWith(prefix = PUBLISHED_API_LINE) }
        val compiled = outputLines.filter { it.startsWith(prefix = "LB-02 compiled: ") }.distinct()
        val shown = apiLines.filterNot { it.contains(other = PACKAGES_MARKER) }.toSet()
        val external =
            apiLines
                .filter { it.contains(other = PACKAGES_MARKER) }
                .groupBy { it.substringBefore(delimiter = PACKAGES_MARKER) }
                .mapValues { (_, lines) -> lines.flatMap { packagesIn(line = it) }.toSet() }
                .filterKeys { it !in shown }
                .map { (edge, packages) -> "$edge$PACKAGES_MARKER${packages.sorted().joinToString(separator = ", ")}]" }
                .sorted()
        return buildString {
            appendLine(value = "# Knotary Supermodule Graph Report")
            compiled.forEach { appendLine(value = it) }
            passedOn
                .map { "$PUBLISHED_API_LINE${it.fromPath} -> ${it.toPath}" }
                .filterNot { it in shown }
                .forEach { appendLine(value = it) }
            external.forEach { appendLine(value = it) }
            deviceTestFolders.get().forEach { appendLine(value = "$DEVICE_TEST_FOLDER$it") }
            report.fanIns.forEach { appendLine(value = fanInLine(fanIn = it)) }
            report.fanIns
                .filter { fanIn -> fanIn.tier == SupermoduleTier.SHARED }
                .forEach { fanIn -> appendLine(value = directFanInLine(fanIn = fanIn)) }
            if (failures.isEmpty()) {
                appendLine(value = "STATUS: OK")
            } else {
                appendLine(value = "STATUS: FAILED (${failures.size} violations)")
                failures.forEach { appendLine(value = " - $it") }
            }
        }
    }
}

/** `fan-in: <supermodule> <tier> <consumer> ...`: the lines the SM-06 and SM-07 trigger tests read. */
private fun fanInLine(fanIn: FanInInfo): String =
    (listOf("fan-in:", fanIn.supermodule, fanIn.tier.name.lowercase()) + fanIn.consumers).joinToString(separator = " ")

/** `direct-fan-in: <supermodule> <tier> <consumer> ...`: the direct consumers SM-07 compares for twins. */
private fun directFanInLine(fanIn: FanInInfo): String =
    (listOf("direct-fan-in:", fanIn.supermodule, fanIn.tier.name.lowercase()) + fanIn.direct).joinToString(
        separator = " ",
    )

/** Writes [ModuleDeclarations.PATH] for `gate.sh` and `:architecture-tests` (GV-03). */
abstract class WriteModulesTask : DefaultTask() {
    @get:Input
    abstract val text: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        output.get().asFile.writeText(text = text.get())
    }
}

class KnotaryGraphEnforcerPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val settings = target.extensions.create("knotary", KnotaryExtension::class.java)
        val writeTask =
            target.tasks.register<WriteModulesTask>(name = "writeModules") {
                description = "Writes ${ModuleDeclarations.PATH} from the knotary { } block."
                output.set(target.layout.projectDirectory.file(ModuleDeclarations.PATH))
            }

        val reportTask =
            target.tasks.register<VerifySupermoduleGraphTask>(name = "supermoduleGraphReport") {
                description = "Writes the supermodule graph report that Konsist reads, and fails on nothing."
                fails.set(GraphCheck.Report)
                reportFile.set(target.layout.buildDirectory.file("reports/knotary/supermodule-graph.txt"))
            }
        val verifyTask =
            target.tasks.register<VerifySupermoduleGraphTask>(name = "verifySupermoduleGraph") {
                group = LifecycleBasePlugin.VERIFICATION_GROUP
                description =
                    "Verifies the 4-tier DAG, subproject privacy, zone laws and link rules (SM-01..SM-05, " +
                    "LP-01, LP-04, KM-03), and that Detekt sees every module (FV-04). SM-06/SM-07 are triggers."
                fails.set(GraphCheck.Graph)
                dependsOn(reportTask)
            }
        val orphansTask =
            target.tasks.register<VerifySupermoduleGraphTask>(name = "verifySupermoduleOrphans") {
                group = LifecycleBasePlugin.VERIFICATION_GROUP
                description = "Fails on a shared-*, infra-* or core-* supermodule that nothing uses (SM-06)."
                fails.set(GraphCheck.Orphans)
            }
        val publishedTask = PublicationConvention.registerPublishedTask(target = target)
        val graphTasks = listOf(reportTask, verifyTask, orphansTask)
        target.registerLanes(graph = verifyTask, orphans = orphansTask, published = publishedTask)
        configureGraphInputs(
            target = target,
            settings = settings,
            writeTask = writeTask,
            graphTasks = graphTasks,
            reportTask = reportTask,
        )

        target.checkUntestedModules(graphTasks = graphTasks)

        PublicationConvention.configure(root = target, settings = settings)
    }
}

private fun configureGraphInputs(
    target: Project,
    settings: KnotaryExtension,
    writeTask: TaskProvider<WriteModulesTask>,
    graphTasks: List<TaskProvider<VerifySupermoduleGraphTask>>,
    reportTask: TaskProvider<VerifySupermoduleGraphTask>,
) {
    target.gradle.projectsEvaluated { _ ->
        val rootPackage = target.providers.gradleProperty("knotary.package").orElse("knotary")
        val text = settings.declarationsText(rootPackage = rootPackage.get())
        val declared = ModuleDeclarations.parse(text = text)
        writeTask.configure { it.text.set(text) }
        val projects = target.subprojects.sortedBy { it.path }
        target.configurePublishedChecks(projects = projects, declarations = declared, report = reportTask)
        graphTasks.forEach {
            it.configure { task ->
                task.modules.set(projects.map { it.describedBy(declarations = declared) })
                task.edges.set(projects.flatMap { it.edges() })
                task.externalDeps.set(projects.flatMap { it.libraries() })
                task.declarations.set(declared.lines)
                task.unchecked.set(projects.filter { it.hasKotlin() && !it.hasDetekt() }.map { it.path })
                task.deviceTestFolders.set(projects.flatMap { it.deviceTestFolders() })
            }
        }
    }
}

private fun Project.checkUntestedModules(graphTasks: List<TaskProvider<VerifySupermoduleGraphTask>>) {
    gradle.taskGraph.whenReady { graph ->
        val planned = graph.allTasks
        val gates = planned.filter { it.name == "gate" }.map { it.project }
        val tested =
            planned
                .filterIsInstance<AbstractTestTask>()
                .filter { it.name != TRIGGERS }
                .map { it.project }
                .toSet()
        val untested = gates.filter { it !in tested && it.hasKotlin() && it.hasTests() }.map { it.path }.sorted()
        graphTasks.forEach { task -> task.configure { it.untested.set(untested) } }
    }
}

private fun Project.configurePublishedChecks(
    projects: List<Project>,
    declarations: ModuleDeclarations,
    report: TaskProvider<VerifySupermoduleGraphTask>,
) {
    if ("library" !in knotaryRules) {
        return
    }
    val checks =
        projects
            .filter { it.describedBy(declarations = declarations).isPublished }
            .flatMap { it.registerPublishedApiChecks() }
    report.configure { task -> task.shownApiEdges.from(checks.map { it.flatMap(PublishedApiTask::shownEdges) }) }
}

private const val PACKAGES_MARKER: String = " ["

private fun packagesIn(line: String): List<String> =
    line
        .substringAfter(delimiter = PACKAGES_MARKER, missingDelimiterValue = "")
        .removeSuffix(suffix = "]")
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

/** Configurations, next to `api`, that name what a module depends on. */
private val hiding = listOf("implementation", "compileOnly", "runtimeOnly")

/** The word in a configuration's name. A flavor may be called `latest`. */
private val testWord = Regex(pattern = "(^t|T)est(?![a-z])")

private val releaseClasspath = Regex(pattern = "(.*R|r)elease(Compile|Runtime)Classpath")

/** A dependency in the configuration that names it. */
private class DeclaredDependency(
    val configuration: String,
    val dependency: Dependency,
    isReleased: Boolean,
) {
    val isApi: Boolean = isApi(configuration = configuration)
    val isTest: Boolean = testWord.containsMatchIn(input = configuration)
    val isShipped: Boolean = isReleased && !isTest
}

private fun isApi(configuration: String): Boolean = configuration == "api" || configuration.endsWith(suffix = "Api")

private fun Project.declaredDependencies(): List<DeclaredDependency> {
    val released = releasedConfigurations()
    return configurations
        .filter {
            isApi(configuration = it.name) ||
                hiding.any { word -> it.name.endsWith(suffix = word, ignoreCase = true) }
        }.flatMap { configuration ->
            configuration.dependencies.map {
                DeclaredDependency(
                    configuration = configuration.name,
                    dependency = it,
                    isReleased = configuration in released,
                )
            }
        }
}

/** Of an Android app only what its build type `release` is made of, in every flavor. Other modules have no types. */
private fun Project.releasedConfigurations(): Set<Configuration> =
    configurations
        .filter { releaseClasspath.matches(input = it.name) }
        .flatMap { it.hierarchy }
        .toSet()
        .ifEmpty { configurations.toSet() }

internal fun Project.edges(): List<DependencyEdge> =
    declaredDependencies().mapNotNull { declared ->
        (declared.dependency as? ProjectDependency)?.let {
            DependencyEdge(
                fromPath = path,
                toPath = it.path,
                configuration = declared.configuration,
                isApi = declared.isApi,
                isTest = declared.isTest,
                isShipped = declared.isShipped,
            )
        }
    }

private fun Project.libraries(): List<ExternalDepDeclaration> =
    declaredDependencies()
        .filter { it.dependency !is ProjectDependency && !it.dependency.group.isNullOrBlank() }
        .map {
            ExternalDepDeclaration(
                modulePath = path,
                group = it.dependency.group.orEmpty(),
                name = it.dependency.name,
                isTest = it.isTest,
            )
        }

internal fun Project.describedBy(declarations: ModuleDeclarations): ModuleDescriptor =
    SupermoduleClassifier.classify(
        path = path,
        hasComposePlugin =
            pluginManager.hasPlugin("org.jetbrains.compose") ||
                pluginManager.hasPlugin("org.jetbrains.kotlin.plugin.compose"),
        declarations = declarations,
        isPlatform =
            declarations.mode == KnotaryMode.LIBRARY &&
                pluginManager.hasPlugin(PublicationCatalog.JAVA_PLATFORM),
    )

private fun Project.hasKotlin(): Boolean = extensions.findByName("kotlin") != null

private fun Project.hasDetekt(): Boolean = tasks.withType(DetektCheck::class.java).names.isNotEmpty()

/** Not those that need a device. */
private fun Project.hasTests(): Boolean =
    !fileTree("src") {
        it.include("test/**/*.kt", "*Test/**/*.kt")
        it.exclude("androidTest/**", "androidInstrumentedTest/**", "androidDeviceTest/**")
    }.isEmpty
