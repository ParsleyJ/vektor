package knotary.buildlogic

import knotary.buildlogic.rules.withRulePath
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

private const val COMPILER_ERROR: String = ": error: "

/** An `actual` is read without its `expect`, which is in another source set. */
private const val WITHOUT_EXPECT: String = "has no corresponding expected declaration"

/** A call of the serializer that a compiler plugin generates, which Detekt cannot see (detekt#7531). */
private const val UNRESOLVED_SERIALIZER: String = "unresolved reference 'serializer'"

/**
 * One run of Detekt. With a [jvmTarget] it sees its files as the Kotlin compiler does, so that the rules that need
 * types work. Without, it reads single files, and those rules rest.
 */
abstract class DetektRun
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:Classpath
        abstract val tool: ConfigurableFileCollection

        @get:InputFiles
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val sources: ConfigurableFileCollection

        /** Files that another run looks at. */
        @get:InputFiles
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val seenBefore: ConfigurableFileCollection

        @get:Classpath
        abstract val libraries: ConfigurableFileCollection

        /** Classes whose internals the sources may use. */
        @get:Classpath
        abstract val friends: ConfigurableFileCollection

        /** Set for a run that sees a compilation. */
        @get:Input
        @get:Optional
        abstract val jvmTarget: Property<String>

        @get:Input
        abstract val compilerArguments: ListProperty<String>

        @get:InputFile
        @get:PathSensitive(PathSensitivity.NONE)
        abstract val config: RegularFileProperty

        /** The one rule to run, which then corrects the code. */
        @get:Input
        @get:Optional
        abstract val correcting: Property<String>

        /** For a run that corrects: what `detektRules` writes, to label what is left as `detekt` does (K-18). */
        @get:InputFile
        @get:Optional
        @get:PathSensitive(PathSensitivity.NONE)
        abstract val rules: RegularFileProperty

        @get:OutputFile
        abstract val report: RegularFileProperty

        @TaskAction
        fun run() {
            val output = report.get().asFile
            val files = (sources.files - seenBefore.files).filter { it.extension == "kt" && it.exists() }
            output.writeText(text = "<checkstyle/>")
            if (files.isEmpty()) {
                return
            }
            output.delete()
            val arguments = arguments(files = files, output = output)
            val log = detekt(arguments = arguments, file = File(output.path + ".arguments"))
            val errors = log.lines().filter { COMPILER_ERROR in it && WITHOUT_EXPECT !in it }
            if (errors.isNotEmpty()) {
                throw GradleException(
                    "Detekt can't read this code as the compiler does, so its rules can't be trusted:\n" +
                        errors.joinToString(separator = "\n") +
                        serializerHint(errors = errors),
                )
            }
            if (!output.exists()) {
                throw GradleException("Detekt failed:\n$log")
            }
            if (correcting.isPresent) {
                DetektLedger
                    .labelled(
                        findings = DetektLedger.findingsIn(reports = listOf(element = output)),
                        rules = rules.get().asFile.readLines(),
                    ).forEach { logger.warn(it.toString()) }
            }
        }

        private fun arguments(
            files: List<File>,
            output: File,
        ): List<String> =
            buildList {
                addAll(elements = listOf("--input", files.joinToString(separator = File.pathSeparator)))
                addAll(elements = listOf("--config", config.get().asFile.path, "--build-upon-default-config"))
                addAll(elements = listOf("--report", "checkstyle:${output.path}"))
                addAll(elements = listOf("--fail-on-severity", "Never", "--debug"))
                if (correcting.isPresent) {
                    addAll(elements = listOf("--auto-correct", "--run-rule", correcting.get()))
                }
                if (jvmTarget.isPresent) {
                    if (libraries.files.none { it.exists() }) {
                        throw GradleException("Detekt has no libraries for $path, so its rules can't see any types.")
                    }
                    val classpath = (libraries.files + friends.files).filter { it.exists() }
                    addAll(elements = listOf("--analysis-mode", "full", "--jvm-target", jvmTarget.get()))
                    addAll(elements = listOf("--classpath", classpath.joinToString(separator = File.pathSeparator)))
                    if (!friends.isEmpty) {
                        add(element = "-Xfriend-paths=${friends.files.joinToString(separator = ",")}")
                    }
                    addAll(elements = compilerArguments.get())
                }
            }

        /** Through a file, because a big module's paths are longer than a command may be. */
        private fun detekt(
            arguments: List<String>,
            file: File,
        ): String {
            file.writeText(text = arguments.joinToString(separator = "\n") { "\"$it\"" })
            val log = ByteArrayOutputStream()
            exec.javaexec {
                it.classpath = tool
                it.mainClass.set("dev.detekt.cli.Main")
                it.jvmArgs("--add-opens", "java.base/java.lang=ALL-UNNAMED")
                it.args("@${file.path}")
                it.standardOutput = log
                it.errorOutput = log
                it.isIgnoreExitValue = true
            }
            return log.toString().also { logger.info(it) }
        }
    }

/**
 * ponytail: remove when Detekt loads compiler plugins (detekt/detekt#7531). Until then a generated
 * `Foo.serializer()` is unresolved to Detekt, so the failure names the library function that resolves and
 * the rule that goes unchecked without it (K-03), as the other failure messages name their rule file.
 */
private fun serializerHint(errors: List<String>): String {
    if (errors.none { UNRESOLVED_SERIALIZER in it }) {
        return ""
    }
    return "\n" +
        withRulePath(
            message =
                "K-03: Detekt can't see compiler-plugin code (detekt#7531), write `serializer<Foo>()` " +
                    "(`import kotlinx.serialization.serializer`) instead of `Foo.serializer()`",
            loader = Thread.currentThread().contextClassLoader,
        )
}
