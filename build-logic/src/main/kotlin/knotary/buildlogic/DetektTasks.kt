package knotary.buildlogic

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/**
 * `detekt` checks the module, and `detektFix` adds the missing argument names (K-03) and braces (K-10), one rule
 * after the other, since Detekt corrects with one rule at a time. Files that only other targets
 * than the JVM and Android compile are read without their types, because Detekt knows no others.
 */
internal fun Project.registerDetekt(): TaskProvider<DetektCheck> {
    val tool =
        configurations.create("detekt") {
            it.isCanBeConsumed = false
            it.isCanBeResolved = true
        }
    dependencies.add(tool.name, libsCatalog.findLibrary("detekt-cli").get())
    val classpath = tool + files(DetektRun::class.java.protectionDomain.codeSource.location)
    val rules = registerRules(classpath = classpath)
    val check =
        tasks.register<DetektCheck>(name = "detekt") {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Runs Detekt (K-02..K-18, CT-02..CT-06) and compares its findings with ${DetektLedger.PATH}."
            this.rules.set(rules)
            known.from(repositoryDir.resolve(relative = DetektLedger.PATH))
            module.set(pathInRepository)
            modules.set(DetektLedger.modulesIn(repository = repositoryDir))
            report.set(layout.buildDirectory.file("reports/detekt/detekt.txt"))
        }
    val fix =
        tasks.register("detektFix") {
            it.group = "formatting"
            it.description =
                "Adds the missing argument names (K-03) and braces (K-10). Run ktlintFormat after it, as fix does."
        }
    gradle.projectsEvaluated {
        val seen = files()
        detektUnits().forEach { unit ->
            val before = files(seen.from.toList())
            val run = registerRun(prefix = "detekt", unit = unit, classpath = classpath, before = before)
            check.configure { task -> task.reports.from(run.flatMap { it.report }) }
            val fixes = Fixes(unit = unit, classpath = classpath, before = before, rules = rules, fix = fix)
            registerFixes(fixes = fixes, correcting = correcting)
            seen.from(unit.sources)
        }
        val rest = DetektUnit(name = "Rest", sources = kotlinSources, compilation = null, ownClasses = false)
        val restRun = registerRun(prefix = "detekt", unit = rest, classpath = classpath, before = seen)
        check.configure { task -> task.reports.from(restRun.flatMap { it.report }) }
        // without types only the braces go in (K-10): the names need them (K-03)
        val restFixes = Fixes(unit = rest, classpath = classpath, before = seen, rules = rules, fix = fix)
        registerFixes(fixes = restFixes, correcting = correcting.filter { (_, rule) -> rule == BRACES })
    }
    return check
}

private const val BRACES = "knotary:MandatoryBraces"

/** The rules that correct code, each in a run of its own: its prefix, then the rule. */
private val correcting =
    listOf(
        "detektFix" to "knotary:NamedCallArguments",
        "detektFixBraces" to BRACES,
    )

/** What the correcting runs of one unit need. */
private class Fixes(
    val unit: DetektUnit,
    val classpath: FileCollection,
    val before: FileCollection,
    val rules: Provider<RegularFile>,
    val fix: TaskProvider<Task>,
)

/** A run for each rule of [correcting] over the unit, one after the other, since they write the same files. */
private fun Project.registerFixes(
    fixes: Fixes,
    correcting: List<Pair<String, String>>,
) {
    val fixing =
        correcting.map { (prefix, rule) ->
            registerRun(prefix = prefix, unit = fixes.unit, classpath = fixes.classpath, before = fixes.before).also {
                it.configure { task ->
                    task.correcting.set(rule)
                    task.rules.set(fixes.rules)
                    task.outputs.upToDateWhen { false }
                    task.mustRunAfter(tasks.withType<KotlinJvmCompile>())
                }
            }
        }
    fixing.zipWithNext { first, second -> second.configure { it.mustRunAfter(first) } }
    fixes.fix.configure { it.dependsOn(fixing) }
    tasks.named("ktlintFormat") { it.mustRunAfter(fixing) }
}

/**
 * `detektRules`: the rules that Detekt runs, with their rule IDs and limits (K-18),
 * for the rules card and findings.
 */
private fun Project.registerRules(classpath: FileCollection): Provider<RegularFile> {
    val config = repositoryDir.resolve(relative = DetektLedger.CONFIG)
    val list = layout.buildDirectory.file("generated/knotary/detekt-rules.txt")
    val task =
        tasks.register<JavaExec>(name = "detektRules") {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Writes the rules that Detekt runs, with their rule IDs and limits (K-18)."
            this.classpath = classpath
            mainClass.set("knotary.buildlogic.detekt.ActiveRulesKt")
            inputs.file(config).withPropertyName("config")
            outputs.file(list)
            args(config.path, list.get().asFile.path)
        }
    return task.map { list.get() }
}

private class DetektUnit(
    val name: String,
    val sources: FileCollection,
    val compilation: TaskProvider<KotlinJvmCompile>?,
    val ownClasses: Boolean,
)

/**
 * What Detekt reads in one go. It takes that for one module, but a multiplatform compilation is several: an `expect`
 * would hide its `actual`, and a private name in two source sets would clash. So there each source set is on its own,
 * with the compiled classes for the source sets it builds on.
 */
private fun Project.detektUnits(): List<DetektUnit> {
    val multiplatform = extensions.findByType(KotlinMultiplatformExtension::class.java)
    return tasks
        .withType<KotlinJvmCompile>()
        .names
        .sortedBy { "Android" in it }
        .map { tasks.named(it, KotlinJvmCompile::class.java) }
        .flatMap { task ->
            if (multiplatform == null) {
                val sources = files(task.map { it.sources })
                listOf(
                    element =
                        DetektUnit(
                            name = task.name.capitalized(),
                            sources = sources,
                            compilation = task,
                            ownClasses = false,
                        ),
                )
            } else {
                multiplatform.unitsOf(task = task)
            }
        }.distinctBy { it.name }
}

private fun KotlinMultiplatformExtension.unitsOf(task: TaskProvider<KotlinJvmCompile>): List<DetektUnit> =
    targets
        .flatMap { it.compilations }
        .first { it.compileKotlinTaskName == task.name }
        .allKotlinSourceSets
        .map { set ->
            DetektUnit(
                name = set.name.capitalized(),
                sources = set.kotlin,
                compilation = task,
                ownClasses = set.dependsOn.isNotEmpty(),
            )
        }

private fun String.capitalized(): String = replaceFirstChar { it.uppercase() }

private fun Project.registerRun(
    prefix: String,
    unit: DetektUnit,
    classpath: FileCollection,
    before: FileCollection,
): TaskProvider<DetektRun> =
    tasks.register<DetektRun>(name = prefix + unit.name) {
        tool.from(classpath)
        config.set(repositoryDir.resolve(relative = DetektLedger.CONFIG))
        report.set(layout.buildDirectory.file("$prefix/${unit.name}.xml"))
        sources.from(unit.sources)
        seenBefore.from(before)
        unit.compilation?.let { compilation ->
            libraries.from(compilation.map { it.libraries })
            // Java next to the Kotlin
            libraries.from(tasks.withType<JavaCompile>().map { it.destinationDirectory })
            friends.from(compilation.map { it.friendPaths })
            if (unit.ownClasses) {
                friends.from(compilation.flatMap { it.destinationDirectory })
            }
            jvmTarget.set(compilation.flatMap { it.compilerOptions.jvmTarget }.map { it.target })
            compilerArguments.addAll(compilation.map { argumentsOf(compilation = it) })
        }
    }

private fun argumentsOf(compilation: KotlinJvmCompile): List<String> =
    buildList {
        addAll(elements = compilation.compilerOptions.freeCompilerArgs.get())
        compilation.compilerOptions.optIn
            .get()
            .forEach { add(element = "-opt-in=$it") }
        if (compilation.multiPlatformEnabled.get()) {
            add(element = "-Xmulti-platform")
        }
        // ponytail: remove when Detekt's compiler has unnamed local variables (Kotlin 2.5).
        add(element = "-XXLanguage:+UnnamedLocalVariables")
    }
