package knotary.buildlogic

import knotary.buildlogic.rules.withRulePath
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

/**
 * Verifies a library mode build's publications (`LB-06`, `LB-07`): every module behind a lib is published,
 * internal publications carry the `-internal` suffix, public modules have Kotlin ABI validation in their gate and
 * internal ones have none, and the project's BOM lists every published artifact, target publications included.
 */
abstract class VerifyPublishedModulesTask : DefaultTask() {
    @get:Input
    abstract val mode: Property<KnotaryMode>

    @get:Input
    abstract val declarations: ListProperty<ModuleDeclaration>

    @get:Input
    abstract val modules: ListProperty<ModuleDescriptor>

    @get:Input
    abstract val edges: ListProperty<DependencyEdge>

    @get:Input
    abstract val publications: ListProperty<PublishedArtifact>

    @get:Input
    abstract val bomConstraints: ListProperty<BomConstraint>

    @get:Input
    abstract val bomPaths: ListProperty<String>

    @get:Input
    abstract val kotlinModules: ListProperty<String>

    @get:Input
    abstract val abiModules: ListProperty<String>

    @get:Input
    abstract val abiGates: ListProperty<String>

    @TaskAction
    fun verify() {
        val failures =
            PublicationRules.violations(
                facts =
                    PublicationFacts(
                        mode = mode.get(),
                        declarations = ModuleDeclarations(lines = declarations.get()),
                        modules = modules.get(),
                        edges = edges.get(),
                        publications = publications.get(),
                        bomConstraints = bomConstraints.get(),
                        bomPaths = bomPaths.get().toSet(),
                        kotlinModules = kotlinModules.get().toSet(),
                        abiModules = abiModules.get().toSet(),
                        abiGates = abiGates.get().toSet(),
                    ),
            )
        if (failures.isNotEmpty()) {
            throw GradleException(
                "Published module verification failed (${failures.size} violations):\n" +
                    failures.joinToString(separator = "\n") {
                        "  * ${withRulePath(message = it, loader = Thread.currentThread().contextClassLoader)}"
                    },
            )
        }
    }
}
