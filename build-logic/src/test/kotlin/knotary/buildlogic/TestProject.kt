package knotary.buildlogic

import org.gradle.testkit.runner.GradleRunner
import java.io.File

/**
 * A project of its own in [dir], with Knotary's plugins and Detekt rules, and modules from the resources. Its catalog
 * is the repository's; what only those modules need is added here, so that a project that takes over Knotary needn't
 * have it.
 */
internal class TestProject(
    private val dir: File,
    vararg modules: String,
    environment: Map<String, String> = System.getenv(),
) {
    /** The caller's Git and Knotary variables stay out of every Git and Gradle call (FV-04, GV-04). */
    private val cleanEnvironment: Map<String, String> =
        environment.filterKeys { key ->
            !key.startsWith(prefix = "GIT_") && !key.startsWith(prefix = "KNOTARY_") && key != "GITHUB_BASE_REF"
        } + mapOf(pair = "GIT_CONFIG_GLOBAL" to "/dev/null")

    init {
        val repository = File(System.getProperty("knotary.repository"))
        listOf(
            "gradle/libs.versions.toml",
            "config/detekt/detekt.yml",
            ".editorconfig",
            "local.properties",
        ).filter { it != "local.properties" || File(repository, it).isFile }
            .forEach { File(repository, it).copyTo(target = File(dir, it)) }
        // the package of Knotary's fixtures, not the one of the project that runs these tests
        write(
            path = "gradle.properties",
            text =
                File(repository, "gradle.properties")
                    .readText()
                    .replace(
                        regex = Regex(pattern = "(?m)^knotary\\.package=.*$"),
                        replacement = "knotary.package=knotary",
                    ),
        )
        modules.forEach { module ->
            File(javaClass.getResource("/$module").toURI()).copyRecursively(target = File(dir, module))
        }
        write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories { google(); mavenCentral() }
                    versionCatalogs.create("libs") {
                        version("android-compileSdkMinor", "0")
                        library("arrow-core", "io.arrow-kt:arrow-core:2.3.0")
                        library(
                            "kotlinx-collections-immutable",
                            "org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2",
                        )
                        library("kotlinx-coroutines-core", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
                    }
                }
                include(${modules.joinToString { "\":$it\"" }})
                """.trimIndent(),
        )
        // a repository of its own: the lanes ask Git which files it ignores (FV-06)
        git("init", "--quiet")
    }

    fun git(vararg arguments: String) {
        val process =
            ProcessBuilder(listOf(element = "git") + arguments)
                .directory(dir)
                .redirectErrorStream(true)
                .apply {
                    environment().clear()
                    environment().putAll(from = cleanEnvironment)
                }.start()
        val output = process.inputStream.bufferedReader().readText()
        check(value = process.waitFor() == 0) { "git ${arguments.joinToString(separator = " ")} failed: $output" }
    }

    /** A commit in the project, one paragraph of its message for each of [message]. */
    fun commit(vararg message: String) {
        git(
            "-c",
            "user.name=Test",
            "-c",
            "user.email=test@example.invalid",
            "commit",
            "--allow-empty",
            *message.flatMap { paragraph -> listOf("-m", paragraph) }.toTypedArray(),
        )
    }

    fun file(path: String): File = File(dir, path)

    fun write(
        path: String,
        text: String,
    ) {
        file(path = path).apply { parentFile.mkdirs() }.writeText(text = text)
    }

    fun gradle(
        vararg arguments: String,
        environment: Map<String, String> = emptyMap(),
    ): GradleRunner =
        GradleRunner
            .create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withTestKitDir(File(System.getProperty("knotary.gradleHome")))
            .withEnvironment(cleanEnvironment + environment)
            .withArguments(*arguments)
}

/** A project with the graph plugin and Kotlin modules [modules] whose gate runs their tests, committed on main. */
internal fun lanes(
    dir: File,
    vararg modules: String,
    environment: Map<String, String> = System.getenv(),
): TestProject {
    val project = TestProject(dir = dir, environment = environment)
    project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
    project.write(
        path = "settings.gradle.kts",
        text =
            """
            dependencyResolutionManagement { repositories { google(); mavenCentral() } }
            include(${modules.joinToString { "\"$it\"" }})
            """.trimIndent(),
    )
    modules.forEach { project.write(path = "${it.removePrefix(prefix = ":")}/build.gradle.kts", text = JVM) }
    project.git("add", "--all")
    project.commit("base")
    project.git("update-ref", "refs/remotes/origin/main", "HEAD")
    return project
}

/** A Kotlin module whose gate runs its tests. */
internal const val JVM =
    "plugins {\n    id(\"org.jetbrains.kotlin.jvm\")\n    id(\"knotary.lint\")\n}\n" +
        "tasks.named(\"gate\") { dependsOn(\"test\") }\n"
