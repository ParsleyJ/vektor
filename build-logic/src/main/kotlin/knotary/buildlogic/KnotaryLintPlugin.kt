package knotary.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.attributes.Bundling
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin

class KnotaryLintPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.guardLanes()
        val ktlintCheck = target.registerKtlint()
        val detektCheck = target.registerDetekt()

        // a build of its own, so nothing else runs its gate
        val buildLogic = target.gradle.includedBuilds.filter { it.name == "build-logic" }
        val statics = listOf(ktlintCheck, detektCheck) + buildLogic.map { it.task(":gate") }

        target.tasks.register("gate") { gate ->
            gate.group = LifecycleBasePlugin.VERIFICATION_GROUP
            gate.description = "The module lane (FV-06)."
            gate.dependsOn(statics)
        }
        // FV-06 rule 5: in a lane the tests wait for the static checks, and with --continue don't run when one failed
        target.tasks
            .withType(
                AbstractTestTask::class.java,
            ).configureEach { it.dependsOn(target.inLanes(statics = statics)) }
        target.tasks.register("gateFull") {
            it.group = LifecycleBasePlugin.VERIFICATION_GROUP
            it.description = "The full lane (FV-06) for this module: every target."
            it.dependsOn("gate")
        }
        // ktlint formats last: DetektTasks orders it after detektFix
        target.tasks.register("fix") {
            it.group = "formatting"
            it.description = "The edit lane (FV-06): detektFix, then ktlintFormat."
            it.dependsOn("detektFix", "ktlintFormat")
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") { _ ->
            // after the build file, which may choose the test framework again and so drop what is set here
            target.afterEvaluate { it.registerTriggers() }
        }

        target.plugins.withType(LifecycleBasePlugin::class.java) { _ ->
            target.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME) {
                it.dependsOn(ktlintCheck, detektCheck)
            }
        }
    }
}

/** The task that runs the tests tagged [TRIGGER]. */
internal const val TRIGGERS = "triggers"

/** The tests tagged [TRIGGER] leave `test` for [TRIGGERS], a task of their own that only the repo lane runs (FV-06). */
private fun Project.registerTriggers() {
    // only the JUnit Platform knows tags: JUnit 4 and TestNG tests all stay in `test`
    val platform = tasks.named("test", Test::class.java).get().options as? JUnitPlatformOptions ?: return
    platform.excludeTags(TRIGGER)
    val tests = extensions.getByType(SourceSetContainer::class.java).getByName("test")
    tasks.register<Test>(name = TRIGGERS) {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Runs the tests tagged `$TRIGGER`, which only the repo lane runs (FV-06)."
        testClassesDirs = tests.output.classesDirs
        classpath = tests.runtimeClasspath
        useJUnitPlatform { it.includeTags(TRIGGER) }
        failOnNoDiscoveredTests.set(false)
    }
}

/** `ktlintCheck`, which is returned, and `ktlintFormat`. */
private fun Project.registerKtlint(): TaskProvider<JavaExec> {
    val ktlint =
        configurations.create("ktlint") {
            it.isCanBeConsumed = false
            it.isCanBeResolved = true
        }
    val bundling = objects.named(Bundling::class.java, Bundling.EXTERNAL)
    val cli = dependencyFactory.create("com.pinterest.ktlint:ktlint-cli:${libsCatalog.reqVersion(alias = "ktlint")}")
    dependencies.add(ktlint.name, cli.attributes { it.attribute(Bundling.BUNDLING_ATTRIBUTE, bundling) })
    val sources = kotlinSources
    val namedFiles =
        (sources.files + buildFile)
            .filter { it.exists() }
            .map { it.relativeTo(base = projectDir).path }
            .sorted()
    val editorconfig = repositoryDir.resolve(relative = ".editorconfig")
    val marker = layout.buildDirectory.file("ktlint/checked")
    val hasKotlinSources = !sources.isEmpty

    tasks.register<JavaExec>(name = "ktlintFormat") {
        group = "formatting"
        description = "Auto-formats Kotlin sources with ktlint."
        runKtlint(ktlint = ktlint, arguments = listOf(element = "-F") + namedFiles)
        onlyIf { hasKotlinSources }
    }
    return tasks.register<JavaExec>(name = "ktlintCheck") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Checks Kotlin source formatting with ktlint (GL-03)."
        runKtlint(ktlint = ktlint, arguments = namedFiles)
        inputs.files(sources, buildFile).withPropertyName("sources")
        inputs.file(editorconfig).withPropertyName("editorconfig")
        outputs.file(marker)
        onlyIf { hasKotlinSources }
        doLast {
            marker.get().asFile.apply {
                parentFile.mkdirs()
                writeText(text = "ok\n")
            }
        }
    }
}

private fun JavaExec.runKtlint(
    ktlint: FileCollection,
    arguments: List<String>,
) {
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(listOf(element = "--relative") + arguments)
}
