package knotary.buildlogic

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

/** Task names and markers of the library mode publishing convention (`LB-06`, `LB-07`). */
internal object PublicationCatalog {
    const val MAVEN_PUBLISH: String = "maven-publish"
    const val JAVA_PLATFORM: String = "java-platform"
    const val ABI_CHECK_TASK: String = "checkKotlinAbi"
    const val ABI_MARKER: String = "knotary.abiValidation"
    const val PUBLISHED_TASK: String = "verifyPublishedModules"
    const val GRAPH_TASK: String = "verifySupermoduleGraph"
    val KOTLIN_PLUGINS: List<String> =
        listOf(
            "org.jetbrains.kotlin.multiplatform",
            "org.jetbrains.kotlin.jvm",
            "org.jetbrains.kotlin.android",
        )
}

/**
 * Library mode publishing convention (`LB-06`, `LB-07`): visibility is derived from tiers.
 *
 * In library mode `maven-publish` is applied to every module that a library publishes. Every publication's
 * `artifactId` is the optional prefix and declared lib name or flattened module path (`feature-parse-domain`);
 * an internal module adds [INTERNAL_ARTIFACT_SUFFIX] on every publication (not `archivesName`, and
 * not only the root publication). Public modules get Kotlin ABI validation and their `gate` runs `checkKotlinAbi`;
 * `updateKotlinAbi` only writes the dump. Repository, signing and coordinates stay the project's.
 */
internal object PublicationConvention {
    fun registerPublishedTask(target: Project): TaskProvider<VerifyPublishedModulesTask> =
        target.tasks.register<VerifyPublishedModulesTask>(name = PublicationCatalog.PUBLISHED_TASK) {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description =
                "Verifies library-mode publications: public and internal modules derived from tiers, " +
                "-internal suffixes, Kotlin ABI validation and the BOM (LB-06, LB-07)."
            mode.convention(KnotaryMode.APP)
            declarations.convention(emptyList())
        }

    fun configure(
        root: Project,
        settings: KnotaryExtension,
    ) {
        root.afterEvaluate {
            if (settings.mode == KnotaryMode.LIBRARY) {
                val declarations = declarations(root = root, settings = settings)
                publishedProjects(root = root, declarations = declarations).forEach { project ->
                    project.pluginManager.apply(PublicationCatalog.MAVEN_PUBLISH)
                    if (declarations.isPublicApi(path = project.path)) {
                        wireAbiValidation(project = project)
                    }
                }
            }
        }
        root.gradle.projectsEvaluated {
            if (settings.mode == KnotaryMode.LIBRARY) {
                configurePublications(root = root, settings = settings)
            }
        }
    }

    /** Reads the `knotary { }` block as `build-logic` and `:architecture-tests` read it. */
    private fun declarations(
        root: Project,
        settings: KnotaryExtension,
    ): ModuleDeclarations {
        val rootPackage =
            root.providers
                .gradleProperty("knotary.package")
                .orElse("knotary")
                .get()
        return ModuleDeclarations.parse(text = settings.declarationsText(rootPackage = rootPackage))
    }

    private fun publishedProjects(
        root: Project,
        declarations: ModuleDeclarations,
    ): List<Project> =
        root.subprojects.sortedBy { it.path }.filter { declarations.tierOf(path = it.path) in PUBLISHED_TIERS }

    private fun configurePublications(
        root: Project,
        settings: KnotaryExtension,
    ) {
        val declarations = declarations(root = root, settings = settings)
        val projects = root.subprojects.sortedBy { it.path }
        val published = publishedProjects(root = root, declarations = declarations)
        published.forEach { project ->
            publishable(
                project = project,
                isPublic = declarations.isPublicApi(path = project.path),
                base = declarations.artifactBase(path = project.path),
            )
        }
        val bomProjects = root.allprojects.filter { it.plugins.hasPlugin(PublicationCatalog.JAVA_PLATFORM) }
        if (declarations.lines.firstOrNull { it.path == ":" }?.artifactPrefix != null) {
            bomProjects.forEach { project ->
                val base = declarations.artifactBase(path = project.path)
                publishable(
                    project = project,
                    isPublic = true,
                    base =
                        if (project == root) {
                            base + root.name
                        } else {
                            base
                        },
                )
            }
        }
        val bomPaths = bomProjects.map { it.path }.toSet()
        val kotlinModules = published.filter { it.isKotlin() }.map { it.path }
        val abiModules = published.filter { PublicationCatalog.ABI_CHECK_TASK in it.tasks.names }.map { it.path }
        val abiGates = published.filter { it.gateRuns(taskName = PublicationCatalog.ABI_CHECK_TASK) }.map { it.path }
        abiModules.forEach { path ->
            root.tasks.named("staticChecks").configure {
                it.dependsOn("$path:${PublicationCatalog.ABI_CHECK_TASK}")
            }
        }
        val publications = (published + bomProjects).distinctBy { it.path }.flatMap { artifactsOf(project = it) }
        val modules = projects.map { it.describedBy(declarations = declarations) }
        val edges = projects.flatMap { it.edges() }
        val task = root.tasks.named(PublicationCatalog.PUBLISHED_TASK, VerifyPublishedModulesTask::class.java)
        task.configure { publishedTask ->
            publishedTask.mode.set(settings.mode)
            publishedTask.declarations.set(declarations.lines)
            publishedTask.modules.set(modules)
            publishedTask.edges.set(edges)
            publishedTask.publications.set(publications)
            publishedTask.bomConstraints.set(bomProjects.flatMap { constraintsOf(project = it) })
            publishedTask.bomPaths.set(bomPaths.toList())
            publishedTask.kotlinModules.set(kotlinModules)
            publishedTask.abiModules.set(abiModules)
            publishedTask.abiGates.set(abiGates)
        }
        if (bomPaths.isNotEmpty()) {
            root.tasks.named(PublicationCatalog.GRAPH_TASK).configure { it.dependsOn(task) }
        }
    }

    private fun publishable(
        project: Project,
        isPublic: Boolean,
        base: String,
    ) {
        val publishing = project.extensions.findByType(PublishingExtension::class.java) ?: return
        publishing.publications.withType(MavenPublication::class.java).configureEach { publication ->
            val artifactId =
                artifactIdFor(project = project, current = publication.artifactId, isPublic = isPublic, base = base)
            if (artifactId != publication.artifactId) {
                publication.artifactId = artifactId
            }
        }
    }

    /** The module path as an artifactId, with the internal suffix when the module isn't public API. */
    private fun artifactIdFor(
        project: Project,
        current: String,
        isPublic: Boolean,
        base: String,
    ): String {
        val name = project.name
        val variant =
            when {
                current == name -> ""
                current.startsWith(prefix = "$name-") -> current.removePrefix(prefix = name)
                else -> null
            }
        val flattened =
            if (variant == null) {
                current
            } else {
                base + variant
            }
        return if (!isPublic && !flattened.endsWith(suffix = INTERNAL_ARTIFACT_SUFFIX)) {
            flattened + INTERNAL_ARTIFACT_SUFFIX
        } else {
            flattened
        }
    }

    private fun wireAbiValidation(project: Project) {
        PublicationCatalog.KOTLIN_PLUGINS.forEach { id ->
            project.pluginManager.withPlugin(id) {
                enableAbiValidation(project = project)
            }
        }
    }

    @OptIn(ExperimentalAbiValidation::class)
    private fun enableAbiValidation(project: Project) {
        val extra = project.extensions.extraProperties
        if (extra.has(PublicationCatalog.ABI_MARKER)) {
            return
        }
        val kotlin = project.extensions.findByType(KotlinProjectExtension::class.java) ?: return
        extra.set(PublicationCatalog.ABI_MARKER, true)
        kotlin.abiValidation()
        project.tasks.matching { it.name == "gate" }.configureEach { gate ->
            gate.dependsOn(PublicationCatalog.ABI_CHECK_TASK)
        }
    }

    private fun artifactsOf(project: Project): List<PublishedArtifact> {
        val publishing = project.extensions.findByType(PublishingExtension::class.java) ?: return emptyList()
        return publishing.publications.withType(MavenPublication::class.java).map { publication ->
            PublishedArtifact(
                modulePath = project.path,
                publication = publication.name,
                groupId = publication.groupId ?: project.group.toString(),
                artifactId = publication.artifactId,
                version = publication.version ?: project.version.toString(),
            )
        }
    }

    private fun constraintsOf(project: Project): List<BomConstraint> =
        project.configurations
            .flatMap { configuration ->
                configuration.dependencyConstraints.map { constraint ->
                    BomConstraint(
                        bomPath = project.path,
                        groupId = constraint.group,
                        artifactId = constraint.name,
                        version = constraint.version.orEmpty(),
                    )
                } +
                    configuration.dependencies
                        .filter { dependency -> dependency.group != null }
                        .map { dependency ->
                            BomConstraint(
                                bomPath = project.path,
                                groupId = dependency.group.orEmpty(),
                                artifactId = dependency.name,
                                version = dependency.version.orEmpty(),
                            )
                        }
            }.distinct()

    private fun Project.isKotlin(): Boolean = PublicationCatalog.KOTLIN_PLUGINS.any { plugins.hasPlugin(it) }

    private fun Project.gateRuns(taskName: String): Boolean {
        val gate = tasks.findByName("gate") ?: return false
        return gate.dependsOn.any { dependency ->
            when (dependency) {
                is String -> dependency == taskName
                is Task -> dependency.name == taskName
                is TaskProvider<*> -> dependency.name == taskName
                else -> false
            }
        }
    }
}
