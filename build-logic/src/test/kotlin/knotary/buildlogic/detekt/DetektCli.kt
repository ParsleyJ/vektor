package knotary.buildlogic.detekt

import java.io.File

/** Runs Detekt's command line over [dir] with Knotary's rules, and nothing but the rules in [config]. */
internal class DetektCli(
    private val dir: File,
    private val config: String,
) {
    fun check(vararg arguments: String): String = run(*arguments)

    fun fix(): String = run("--auto-correct")

    private fun run(vararg arguments: String): String {
        val configFile = File(dir.parentFile, "${dir.name}-detekt.yml").apply { writeText(text = config) }
        val classpath = System.getProperty("knotary.detektClasspath")
        val kotlin =
            classpath
                .split(File.pathSeparator)
                .filter { "kotlin-stdlib" in it }
                .joinToString(separator = File.pathSeparator)
        val process =
            ProcessBuilder(
                "java",
                "-cp",
                classpath,
                "dev.detekt.cli.Main",
                "--input",
                dir.path,
                "--config",
                configFile.path,
                "--disable-default-rulesets",
                "--analysis-mode",
                "full",
                "--jvm-target",
                "17",
                "--classpath",
                kotlin,
                "--debug",
                *arguments,
            ).redirectErrorStream(true).start()
        return process.inputStream
            .bufferedReader()
            .readText()
            .also { process.waitFor() }
    }
}
