package knotary.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails unless the findings of all runs are exactly those of the counted list. */
abstract class DetektCheck : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val reports: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val known: ConfigurableFileCollection

    /** What `detektRules` writes: each finding names its rule ID and limits (K-18). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rules: RegularFileProperty

    @get:Input
    abstract val module: Property<String>

    @get:Input
    abstract val modules: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val findings =
            DetektLedger.labelled(
                findings = DetektLedger.findingsIn(reports = reports),
                rules = rules.get().asFile.readLines(),
            )
        val counts = findings.groupingBy { it.rule }.eachCount().toSortedMap()
        val summary = counts.map { (rule, count) -> "${module.get()} $rule $count" }
        report.get().asFile.writeText(text = (summary + "" + findings).joinToString(separator = "\n") + "\n")
        val lines = known.files.filter { it.exists() }.flatMap { it.readLines() }
        val problems =
            DetektLedger.problems(
                module = module.get(),
                findings = findings,
                known = lines,
                modules = modules.get(),
                rules = rules.get().asFile.readLines(),
            )
        if (problems.isNotEmpty()) {
            throw GradleException(
                problems.joinToString(separator = "\n") + "\nAll findings and their counts: ${report.get().asFile}",
            )
        }
    }
}
