package knotary.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin
import java.io.File

/** The root task that checks every module's third-party licenses and NOTICE (FV-05). */
internal const val VERIFY_LICENSES: String = "verifyLicenses"

/** The root task that writes NOTICE from the resolved dependencies (FV-05). */
internal const val WRITE_NOTICE: String = "writeNotice"

internal const val REPORT_SEPARATOR: String = "\t"
internal const val PROBLEM_PREFIX: String = "!"

private const val COLLECT_LICENSES: String = "collectLicenses"
private const val NOTICE_NAME: String = "NOTICE"
private const val LICENSE_REPORT: String = "reports/knotary/licenses.tsv"
private const val SPDX_JOIN: String = " OR "

/** Wires the FV-05 license check into the repo lane and registers its two writer/checker tasks. */
internal fun Project.registerLicenseChecks() {
    val noticeFile = layout.projectDirectory.file(NOTICE_NAME)
    val creditsFile = layout.projectDirectory.file(LicenseCheck.NOTICE_CREDITS)
    val verify =
        tasks.register<VerifyLicensesTask>(name = VERIFY_LICENSES) {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Checks every module's third-party licenses against the allowlist and NOTICE (FV-05)."
            notice.from(noticeFile)
            noticeCredits.from(creditsFile)
            noticeLocation.set(noticeFile.asFile.relativeTo(base = rootDir).path)
            report.set(layout.buildDirectory.file("reports/knotary/licenses-check.txt"))
        }
    val write =
        tasks.register<WriteNoticeTask>(name = WRITE_NOTICE) {
            group = "formatting"
            description = "Writes NOTICE from every module's runtime and test dependencies and their licenses (FV-05)."
            notice.set(noticeFile)
            noticeCredits.from(creditsFile)
        }
    tasks.named("gate") { it.dependsOn(verify) }
    gradle.projectsEvaluated {
        subprojects.forEach { module -> module.registerLicenseCollector(verify = verify, write = write) }
    }
}

private fun Project.registerLicenseCollector(
    verify: TaskProvider<VerifyLicensesTask>,
    write: TaskProvider<WriteNoticeTask>,
) {
    val configurations = licenseConfigurations()
    val inputs =
        configurations.map { configuration ->
            LicenseConfigurationResult(
                result = configuration.incoming.resolutionResult,
                scope = licenseScope(name = configuration.name),
            )
        }
    val coordinates = providers.provider { licenseCoordinates(inputs = inputs) }
    val problems =
        providers.provider {
            (
                licenseResolutionProblems(inputs = inputs) +
                    licenseDependencyProblems(module = this, configurations = configurations)
            ).distinct().sorted()
        }
    val poms =
        providers.provider {
            val names =
                coordinates
                    .get()
                    .map { it.substringAfter(delimiter = '\t') }
                    .distinct()
                    .sorted()
            resolveLicensePoms(dependencies = dependencies, coordinates = names)
        }
    val collect =
        tasks.register<CollectLicensesTask>(name = COLLECT_LICENSES) {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Resolves the runtime and test dependencies of $path for FV-05."
            this.coordinates.set(coordinates)
            this.problems.set(problems)
            this.poms.set(poms)
            report.set(layout.buildDirectory.file(LICENSE_REPORT))
        }
    verify.configure { task ->
        task.dependsOn(collect)
        task.reports.from(collect.flatMap { it.report })
    }
    write.configure { task ->
        task.dependsOn(collect)
        task.reports.from(collect.flatMap { it.report })
    }
}

private fun parsePomLines(lines: List<String>): Map<String, File> =
    lines
        .filter { line ->
            line.isNotBlank() &&
                !line.substringAfter(delimiter = '\t', missingDelimiterValue = "").startsWith(prefix = PROBLEM_PREFIX)
        }.associate { line ->
            line.substringBefore(delimiter = '\t') to
                File(line.substringAfter(delimiter = '\t', missingDelimiterValue = ""))
        }

private fun parsePomFailures(lines: List<String>): Map<String, String> =
    lines
        .filter { line ->
            line.isNotBlank() &&
                line.substringAfter(delimiter = '\t', missingDelimiterValue = "").startsWith(prefix = PROBLEM_PREFIX)
        }.associate { line ->
            line.substringBefore(delimiter = '\t') to
                line.substringAfter(delimiter = '\t', missingDelimiterValue = "").removePrefix(prefix = PROBLEM_PREFIX)
        }

private fun problemsMessage(problems: List<String>): String =
    "FV-05: third-party licenses failed:\n" + problems.joinToString(separator = "\n") { "  $it" }

/** Resolves one module's runtime and test dependencies and writes each coordinate with its SPDX license IDs. */
abstract class CollectLicensesTask : DefaultTask() {
    @get:Input
    abstract val coordinates: ListProperty<String>

    @get:Input
    abstract val problems: ListProperty<String>

    @get:Input
    abstract val poms: ListProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun collect() {
        val pomFiles = parsePomLines(lines = poms.get())
        val pomFailures = parsePomFailures(lines = poms.get())
        val lines = mutableListOf<String>()
        lines += problems.get()
        for (row in coordinates.get().sorted()) {
            val scope = row.substringBefore(delimiter = '\t')
            val coordinate = row.substringAfter(delimiter = '\t')
            when (
                val lookup =
                    LicenseCheck.lookup(
                        coordinate = coordinate,
                        poms = pomFiles,
                        pomFailures = pomFailures,
                    )
            ) {
                is LicenseLookup.Found ->
                    lines +=
                        "$coordinate$REPORT_SEPARATOR$scope$REPORT_SEPARATOR" +
                        lookup.spdxIds.joinToString(separator = SPDX_JOIN)

                is LicenseLookup.Missing ->
                    lines +=
                        "$coordinate$REPORT_SEPARATOR$scope$REPORT_SEPARATOR$PROBLEM_PREFIX${lookup.reason}"
            }
        }
        val output = report.get().asFile
        output.parentFile.mkdirs()
        val text =
            if (lines.isEmpty()) {
                ""
            } else {
                lines.distinct().sorted().joinToString(separator = "\n", postfix = "\n")
            }
        output.writeText(text = text)
    }
}

/** Checks every module's license report against the allowlist and compares the generated NOTICE with the file. */
abstract class VerifyLicensesTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val reports: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val notice: ConfigurableFileCollection

    /** The optional hand-kept project credits appended to NOTICE. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val noticeCredits: ConfigurableFileCollection

    @get:Input
    abstract val noticeLocation: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val licenseReport = LicenseCheck.readReports(texts = reports.files.sortedBy { it.path }.map { it.readText() })
        if (licenseReport.problems.isNotEmpty()) {
            throw GradleException(problemsMessage(problems = licenseReport.problems))
        }
        val expected =
            LicenseCheck.noticeText(
                dependencies = licenseReport.dependencies,
                credits = creditsText(files = noticeCredits),
            )
        val noticeFile = notice.files.firstOrNull { it.name == NOTICE_NAME }
        val actual =
            if (noticeFile != null && noticeFile.isFile) {
                noticeFile.readText()
            } else {
                null
            }
        if (actual != expected) {
            throw GradleException("FV-05: ${noticeLocation.get()} is out of date; run ./gradlew $WRITE_NOTICE")
        }
        report.get().asFile.apply { parentFile.mkdirs() }.writeText(
            text = "FV-05: ${licenseReport.dependencies.size} dependencies match $NOTICE_NAME\n",
        )
    }
}

/** Writes NOTICE from every module's license report, or fails on an unapproved or unreadable license. */
abstract class WriteNoticeTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val reports: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val noticeCredits: ConfigurableFileCollection

    @get:OutputFile
    abstract val notice: RegularFileProperty

    @TaskAction
    fun write() {
        val licenseReport = LicenseCheck.readReports(texts = reports.files.sortedBy { it.path }.map { it.readText() })
        if (licenseReport.problems.isNotEmpty()) {
            throw GradleException(problemsMessage(problems = licenseReport.problems))
        }
        notice.get().asFile.apply { parentFile.mkdirs() }.writeText(
            text =
                LicenseCheck.noticeText(
                    dependencies = licenseReport.dependencies,
                    credits = creditsText(files = noticeCredits),
                ),
        )
    }
}

/** A project's hand-kept NOTICE credits, or an empty string when the optional file is absent. */
private fun creditsText(files: ConfigurableFileCollection): String =
    files.files
        .firstOrNull { it.isFile }
        ?.readText()
        .orEmpty()
