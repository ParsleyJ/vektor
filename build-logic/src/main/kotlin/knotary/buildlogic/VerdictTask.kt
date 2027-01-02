package knotary.buildlogic

import knotary.buildlogic.rules.judgmentCase
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.process.ExecOperations
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import javax.inject.Inject

internal fun Project.registerVerdict() {
    tasks.register("verdict", VerdictTask::class.java) {
        it.repository.set(layout.projectDirectory)
        it.clock.set(Clock.systemUTC())
        it.doNotTrackState("judges the current repository and updates its ledger")
    }
}

/** Runs the trigger in collection mode and records the independent judge's verdict. */
abstract class VerdictTask
    @Inject
    constructor(
        private val processes: ExecOperations,
    ) : DefaultTask() {
        @get:Input
        @get:Option(option = "rule", description = "Rule ID with a judgment trigger")
        abstract val rule: Property<String>

        @get:Input
        @get:Option(option = "place", description = "File or module the judge examined")
        abstract val place: Property<String>

        @get:Input
        @get:Optional
        @get:Option(option = "reason", description = "Reason tied to the rule and finding")
        abstract val reason: Property<String>

        @get:Input
        @get:Optional
        @get:Option(option = "case", description = "Fingerprint captured before judgment")
        abstract val expectedCase: Property<String>

        @get:Internal
        abstract val repository: DirectoryProperty

        @get:Internal
        abstract val clock: Property<Clock>

        @TaskAction
        fun verdict() {
            val id = rule.get()
            val rules = knotaryRules.values.flatten() + projectRules(loader = javaClass.classLoader)
            val trigger = rules.flatMap { it.sections }.flatMap { it.rules }.firstOrNull { it.id == id }
            if (trigger?.trigger != true) {
                throw GradleException("$id has no judgment trigger")
            }
            val root = repository.get().asFile
            val path = place.get()
            val before = judgmentCase(root = root, rule = id, place = path)
            if (!reason.isPresent && !expectedCase.isPresent) {
                logger.lifecycle("case:$before")
                return
            }
            val why = reason.orNull
            val expected = expectedCase.orNull
            require(value = why != null && expected != null) { "Writing requires --reason and --case" }
            require(value = why.isNotBlank() && why.none { it in INVALID_LEDGER_CHARACTERS }) {
                "Reason must be plain single-line text"
            }
            require(value = before == expected) { "$path changed before judgment; the case must be judged again" }
            val findings = root.resolve(relative = "build/verdict/findings.txt")
            findings.parentFile.mkdirs()
            check(value = !findings.exists() || findings.delete()) { "Cannot clear $findings" }
            processes.exec {
                it.workingDir(root)
                it.commandLine("./gradlew", ":architecture-tests:verdictFindings", "--rerun-tasks", "--no-daemon")
                it.environment("KNOTARY_VERDICT_RULE", id)
                it.environment("KNOTARY_VERDICT_PLACE", path)
                it.environment("KNOTARY_VERDICT_FINDINGS", findings.absolutePath)
            }
            check(value = findings.isFile) { "$id did not report findings at $path" }
            val lines =
                findings.readLines().map {
                    String(
                        bytes = Base64.getDecoder().decode(it),
                        charset = Charsets.UTF_8,
                    )
                }
            val count = lines.size
            require(value = count > 0) { "$id found no offences at $path" }
            val names = Regex(pattern = """'([^']+)'""").findAll(input = lines.joinToString()).map { it.groupValues[1] }
            require(value = names.all { it in why }) { "Reason must name every quoted finding at $path" }
            require(value = before == judgmentCase(root = root, rule = id, place = path)) {
                "$path changed while judged; the case must be judged again"
            }
            val date = LocalDate.ofInstant(clock.get().instant(), ZoneOffset.UTC)
            val approval = "approved by judge:knotary-arch-decision-judge $date case:$before: $why"
            val ledger =
                root.resolve(
                    relative = "architecture-tests/src/test/kotlin/knotary/architecture/KnownEntries.kt",
                )
            val updated =
                verdictLedger(source = ledger.readText(), rule = id, place = path, count = count, why = approval)
            ledger.writeText(text = updated)
        }
    }
