package knotary.buildlogic

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin
import java.util.concurrent.Callable

/**
 * The tasks that write source files: the edit lane (FV-06). `detektFix` has one more for each source set.
 * `updateKotlinAbi` writes the API dump of a public module, so it runs apart from `checkKotlinAbi` and every lane.
 */
private val writers =
    setOf(
        "fix",
        "ktlintFormat",
        "detektFix",
        "writeRules",
        "writeCookbook",
        "writeNotice",
        "updateKotlinAbi",
        "updateLegacyAbi",
    )

/** The lanes that check, and `staticChecks`, which `gate.sh` runs before them (FV-06 rule 5). */
private val lanes = setOf("gate", "gateFull", "staticChecks")

private val checkers = lanes + setOf("check", "ktlintCheck", "detekt", "checkKotlinAbi", "checkLegacyAbi")

private const val GUARDED = "knotary.lanesGuarded"

/**
 * The root project's lanes (FV-06): `gate` is the repo lane, `gateFull` the full one, `fix` the edit lane for every
 * module, and `staticChecks` every static check of the repo lane, which `gate.sh` runs first. Each module's `gate`
 * gets the checks that the whole build has once, and its tests wait for every static check of its lane (rule 5).
 */
internal fun Project.registerLanes(
    graph: TaskProvider<VerifySupermoduleGraphTask>,
    orphans: TaskProvider<VerifySupermoduleGraphTask>,
    published: TaskProvider<VerifyPublishedModulesTask>,
) {
    guardLanes()
    registerVerdict()
    val commits = registerCommitMessages()
    val ignored =
        tasks.register<VerifyIgnoredSourcesTask>(name = "verifyIgnoredSources") {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Fails on each file that Git ignores under a src/ folder (FV-06)."
            repository.set(layout.projectDirectory)
        }
    val statics =
        tasks.register("staticChecks") {
            it.group = LifecycleBasePlugin.VERIFICATION_GROUP
            it.description = "Every static check of the repo lane, which gate.sh runs before the tests (FV-06)."
            it.dependsOn(graph, orphans, published, ignored, commits)
        }
    val gate =
        tasks.register("gate") {
            it.group = LifecycleBasePlugin.VERIFICATION_GROUP
            it.description =
                "The repo lane (FV-06): every module's gate, SM-06 orphans, publication checks and trigger tests."
            it.dependsOn(graph, orphans, published, ignored, commits)
        }
    val gateFull =
        tasks.register("gateFull") {
            it.group = LifecycleBasePlugin.VERIFICATION_GROUP
            it.description = "The full lane (FV-06): the repo lane and every module's gateFull."
            it.dependsOn(gate)
        }
    val fix =
        tasks.register("fix") {
            it.group = "formatting"
            it.description = "The edit lane (FV-06) for every module and build-logic."
        }
    val root = RootLanes(gate = gate, gateFull = gateFull, fix = fix, statics = statics)
    gradle.projectsEvaluated { build ->
        val buildLogic = build.includedBuilds.filter { included -> included.name == "build-logic" }
        val architecture = findProject(":architecture-tests")
        val konsist =
            if (architecture != null && "test" in architecture.tasks.names) {
                architecture
            } else {
                null
            }
        val shared: List<Any> =
            listOfNotNull(graph, published, ignored, konsist?.let { "${konsist.path}:test" }) +
                buildLogic.map { included -> included.task(":gate") }
        statics.configure { task -> task.dependsOn(shared) }
        fix.configure { task -> task.dependsOn(buildLogic.map { included -> included.task(":fix") }) }
        subprojects.forEach { module -> wireModule(project = module, shared = shared, root = root, konsist = konsist) }
    }
    registerLicenseChecks()
}

private class RootLanes(
    val gate: TaskProvider<Task>,
    val gateFull: TaskProvider<Task>,
    val fix: TaskProvider<Task>,
    val statics: TaskProvider<Task>,
)

/** `verifyCommitMessages` (GV-04): an empty base variable is the same as none, as in `gate.sh`. */
private fun Project.registerCommitMessages(): TaskProvider<VerifyCommitMessagesTask> =
    tasks.register<VerifyCommitMessagesTask>(name = "verifyCommitMessages") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails on AI attribution in commit messages since the base (GV-04)."
        repository.set(layout.projectDirectory)
        baseRef.set(
            providers
                .environmentVariable("KNOTARY_BASE_REF")
                .filter { it.isNotBlank() }
                .orElse(
                    providers
                        .environmentVariable("GITHUB_BASE_REF")
                        .filter { it.isNotBlank() }
                        .map { "origin/$it" },
                ),
        )
    }

private fun wireModule(
    project: Project,
    shared: List<Any>,
    root: RootLanes,
    konsist: Project?,
) {
    val names = project.tasks.names
    val own = listOf("ktlintCheck", "detekt").filter { it in names }.map { "${project.path}:$it" }
    root.statics.configure { it.dependsOn(own) }
    if ("gate" in names) {
        project.tasks.named("gate") { it.dependsOn(shared) }
        root.gate.configure { it.dependsOn("${project.path}:gate") }
    }
    if ("gateFull" in names) {
        // KN-12: a device test package is built with no phone, whichever Android plugin makes it
        if ("assembleAndroidTest" in names) {
            project.tasks.named("gateFull") { it.dependsOn("assembleAndroidTest") }
        }
        root.gateFull.configure { it.dependsOn("${project.path}:gateFull") }
    }
    if ("fix" in names) {
        root.fix.configure { it.dependsOn("${project.path}:fix") }
    }
    if (TRIGGERS in names) {
        root.gate.configure { it.dependsOn("${project.path}:$TRIGGERS") }
        root.statics.configure { it.dependsOn("${project.path}:$TRIGGERS") }
    }
    // rule 5, beside the module's own static checks that knotary.lint adds; Konsist's own tests are static checks
    if (project != konsist) {
        project.tasks
            .withType(
                AbstractTestTask::class.java,
            ).configureEach { it.dependsOn(project.inLanes(statics = shared)) }
    }
}

/**
 * FV-06 rule 5 is about lanes: the tests wait for [statics] unless every task asked for is a test task, so a test
 * called on its own runs at once and can fail before its fix. The tasks asked for are in the configuration cache key.
 */
internal fun Project.inLanes(statics: List<Any>): Callable<List<Any>> =
    Callable {
        val asked = asked(arguments = gradle.startParameter.taskNames)
        if (asked.isNotEmpty() && asked.all { isTestTask(name = it) }) {
            emptyList()
        } else {
            statics
        }
    }

/** The tasks in [arguments], without their options. `--tests` takes the next one. */
private fun asked(arguments: List<String>): List<String> =
    arguments.filterIndexed { index, argument ->
        !argument.startsWith(prefix = "-") && arguments.getOrNull(index = index - 1) != "--tests"
    }

/** By path, the task there; by name alone, each task of that name. A short name or another build's task is none. */
private fun Project.isTestTask(name: String): Boolean {
    if (':' !in name) {
        val tasks = rootProject.allprojects.mapNotNull { it.tasks.findByName(name) }
        return tasks.isNotEmpty() && tasks.all { it is AbstractTestTask }
    }
    val owner = ":" + name.substringBeforeLast(delimiter = ':').removePrefix(prefix = ":")
    return rootProject
        .findProject(
            owner,
        )?.tasks
        ?.findByName(name.substringAfterLast(delimiter = ':')) is AbstractTestTask
}

/**
 * FV-06: a lane runs every check of its list (`-x` fails it), updates no golden (`-PupdateGoldens` fails it), and
 * only the edit lane writes files, in a Gradle call of its own. Once for the whole build, whichever plugin comes first.
 * The configuration cache keeps the tasks asked for, `-x` and the properties read here, so a hit has passed this too.
 */
internal fun Project.guardLanes() {
    val extra = gradle.extensions.extraProperties
    if (extra.has(GUARDED)) {
        return
    }
    extra.set(GUARDED, true)
    // an included build gets the root's --continue
    val root = gradle.parent == null
    if (root) {
        continueInLanes()
    }
    val goldens = providers.gradleProperty("updateGoldens")
    val excluded = gradle.startParameter.excludedTaskNames.sorted()
    // an included build's graph is ready before the root's, so the root sees its tasks only by the names in the call
    val named =
        if (root) {
            asked(arguments = gradle.startParameter.taskNames)
        } else {
            emptyList()
        }
    gradle.taskGraph.whenReady { graph ->
        val call = Call(planned = graph.allTasks, named = named)
        val failures =
            laneFailures(
                call = call,
                updatesGoldens = goldens.isPresent,
                excluded = excluded,
                continues = !root || gradle.startParameter.isContinueOnFailure,
            )
        if (failures.isNotEmpty()) {
            throw GradleException(failures.joinToString(separator = "\n"))
        }
    }
}

/**
 * FV-06 rule 5: a lane goes on past a failed task, so it reports every static failure, whether or not the project
 * sets `org.gradle.continue=true`. A configuration cache entry keeps no `--continue`, so without the property a build
 * that plans a lane keeps no entry, and is configured again each time.
 */
private fun Project.continueInLanes() {
    if (providers.gradleProperty("org.gradle.continue").orNull == "true") {
        return
    }
    if (asked(arguments = gradle.startParameter.taskNames).any { it.substringAfterLast(delimiter = ':') in lanes }) {
        gradle.startParameter.isContinueOnFailure = true
    }
    gradle.allprojects { project ->
        project.tasks.named { it in lanes }.configureEach {
            it.notCompatibleWithConfigurationCache("FV-06: a reused entry has no --continue")
        }
    }
}

/** The tasks that a Gradle call plans in this build, and the tasks it names, of every build. */
private class Call(
    val planned: List<Task>,
    val named: List<String>,
)

private fun isWriter(name: String): Boolean = name in writers || name.startsWith(prefix = "detektFix")

private fun laneFailures(
    call: Call,
    updatesGoldens: Boolean,
    excluded: List<String>,
    continues: Boolean,
): List<String> {
    val planned = call.planned
    val lane = planned.firstOrNull { it.name in lanes }?.path
    val writer =
        planned.firstOrNull { isWriter(name = it.name) }?.path
            ?: call.named.firstOrNull { isWriter(name = it.substringAfterLast(delimiter = ':')) }
    val checker =
        planned.firstOrNull { it.name in checkers || it is AbstractTestTask || it is DetektCheck }?.path
            ?: call.named.firstOrNull { it.substringAfterLast(delimiter = ':') in checkers }
    return buildList {
        if (lane != null && excluded.isNotEmpty()) {
            add(element = "FV-06: a lane runs every check of its list, so $lane fails with -x $excluded")
        }
        if (lane != null && !continues) {
            add(element = "FV-06: a lane reports every static failure, so give its full name or --continue: $lane")
        }
        goldenFailure(call = call, lane = lane, updatesGoldens = updatesGoldens)?.let { add(element = it) }
        if (writer != null && checker != null) {
            add(element = "FV-06: only the edit lane writes files, in a Gradle call of its own: $writer, not $checker")
        }
    }
}

private fun goldenFailure(
    call: Call,
    lane: String?,
    updatesGoldens: Boolean,
): String? {
    val edit =
        call.planned.firstOrNull { it.name == "fix" }?.path
            ?: call.named.firstOrNull { it.substringAfterLast(delimiter = ':') == "fix" }
    val affected = lane ?: edit
    return if (affected != null && updatesGoldens) {
        "FV-06: no lane updates goldens, so $affected fails with -PupdateGoldens: update them apart."
    } else {
        null
    }
}
