package knotary.buildlogic

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KnotaryGraphEnforcerPluginTest {
    @Test
    fun `TS-03 SM-02 graph failure names the rule file`(
        @TempDir dir: File,
    ) {
        val result = verifyNotes(dir = dir, usedByFeatureA = ":shared-notes:domain").buildAndFail()
        assertTrue(
            actual =
                result.output.lineSequence().any {
                    "SM-02:" in it && it.endsWith(suffix = "→ .claude/rules/01-supermodules-dag.md")
                },
            message = result.output,
        )
    }

    @Test
    fun `SM-01 checks a sample launcher in a real build`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(
            path = "build.gradle.kts",
            text =
                """
                plugins { id("knotary.graph") }
                knotary { module(":sample") { tier(SupermoduleTier.APP); sample() } }
                """.trimIndent(),
        )
        project.write(
            path = "settings.gradle.kts",
            text = """include(":sample:shared", ":sample:desktop", ":core-id")""",
        )
        project.write(path = "sample/shared/build.gradle.kts", text = "plugins { `java-library` }")
        project.write(path = "core-id/build.gradle.kts", text = "plugins { `java-library` }")
        project.write(
            path = "sample/desktop/build.gradle.kts",
            text =
                """
                plugins { `java-library` }
                dependencies { implementation(project(":sample:shared")); implementation(project(":core-id")) }
                """.trimIndent(),
        )
        val output = project.gradle("writeModules", "verifySupermoduleGraph").buildAndFail().output
        assertTrue(
            actual = "SM-01: Launcher ':sample:desktop' may ship ONLY ':sample:shared', found ':core-id'." in output,
            message = output,
        )
        val written = project.file(path = ModuleDeclarations.PATH).readText()
        assertTrue(
            actual = written.endsWith(suffix = ":\tpackage=knotary\n:sample\ttier=app\tsample\n"),
            message = written,
        )
    }

    @Test
    fun `Gradle plugin fails real build on SM-02 subproject privacy breach`(
        @TempDir dir: File,
    ) {
        val result = verifyNotes(dir = dir, usedByFeatureA = ":shared-notes:domain").buildAndFail()

        assertTrue(
            actual = result.output.contains(other = "SM-02:"),
            message = "Expected SM-02 privacy error, got:\n${result.output}",
        )
    }

    @Test
    fun `Gradle plugin passes valid minimal graph with configuration cache`(
        @TempDir dir: File,
    ) {
        val result = verifyNotes(dir = dir, usedByFeatureA = ":shared-notes").build()

        assertEquals(expected = TaskOutcome.SUCCESS, actual = result.task(":verifySupermoduleGraph")?.outcome)
    }

    /** Detekt, ktlint and the module's `gate` come with that plugin: without it nothing looks at the module. */
    @Test
    fun `FV-04 a Kotlin module without the lint plugin fails`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { mavenCentral() } }
                include(":app", ":app-web", ":app-java")
                """.trimIndent(),
        )
        project.write(
            path = "app/build.gradle.kts",
            text = """plugins { id("org.jetbrains.kotlin.jvm"); id("knotary.lint") }""",
        )
        project.write(path = "app-web/build.gradle.kts", text = """plugins { id("org.jetbrains.kotlin.jvm") }""")
        project.write(path = "app-java/build.gradle.kts", text = "plugins { java }")

        val output = project.gradle("verifySupermoduleGraph", "--configuration-cache").buildAndFail().output

        assertEquals(
            expected = listOf(element = ":app-web"),
            actual =
                Regex(pattern = "FV-04: '(.*?)'")
                    .findAll(input = output)
                    .map { it.groupValues[1] }
                    .distinct()
                    .toList(),
            message = output,
        )
    }

    /** `knotary.lint` can't know the names of a module's test tasks. Who forgets them has a green gate all the same. */
    @Test
    fun `FV-04 a module whose gate leaves out its tests fails`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { mavenCentral() } }
                include(":app", ":app-check", ":app-forgotten", ":app-untested", ":app-shared")
                """.trimIndent(),
        )
        val kotlin = """plugins { id("org.jetbrains.kotlin.jvm"); id("knotary.lint") }"""
        project.write(path = "app/build.gradle.kts", text = "$kotlin\ntasks.named(\"gate\") { dependsOn(\"test\") }")
        project.write(
            path = "app-check/build.gradle.kts",
            text = "$kotlin\ntasks.named(\"gate\") { dependsOn(\"check\") }",
        )
        project.write(path = "app-forgotten/build.gradle.kts", text = kotlin)
        project.write(path = "app-untested/build.gradle.kts", text = kotlin)
        for (module in listOf("app", "app-check", "app-forgotten")) {
            project.write(path = "$module/src/test/kotlin/ATest.kt", text = "class ATest")
        }
        project.write(path = "app-untested/src/main/kotlin/A.kt", text = "class A")
        project.write(path = "app-untested/src/androidTest/kotlin/OnADevice.kt", text = "class OnADevice")
        // no Kotlin module: others compile its files with their own tests
        project.write(path = "app-shared/build.gradle.kts", text = """plugins { id("knotary.lint") }""")
        project.write(path = "app-shared/src/drawTest/kotlin/Canvas.kt", text = "class Canvas")
        val gates = listOf("app", "app-check", "app-forgotten", "app-untested", "app-shared").map { ":$it:gate" }

        val output = project.gradle("verifySupermoduleGraph", *gates.toTypedArray()).buildAndFail().output
        assertEquals(
            expected = listOf(element = ":app-forgotten"),
            actual = untested(output = output),
            message = output,
        )

        // the repo lane also runs each module's trigger tests, which are none of its gate's tests
        val repo = project.gradle("gate").buildAndFail().output
        assertEquals(expected = listOf(element = ":app-forgotten"), actual = untested(output = repo), message = repo)
    }

    private fun untested(output: String): List<String> =
        Regex(pattern = "FV-04: '(.*?)'")
            .findAll(input = output)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

    /** `build-logic` is a build of its own, so the main build doesn't run its gate by itself. */
    @Test
    fun `FV-04 a module's gate fails with that of build-logic`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                pluginManagement { includeBuild("build-logic") }
                dependencyResolutionManagement { repositories { mavenCentral() } }
                include(":app")
                """.trimIndent(),
        )
        project.write(path = "app/build.gradle.kts", text = """plugins { id("knotary.lint") }""")
        val gate = "build-logic/build.gradle.kts"

        project.write(path = gate, text = """tasks.register("gate") { doLast { error("planted offence") } }""")
        val failed = project.gradle(":app:gate").buildAndFail().output
        assertTrue(actual = "planted offence" in failed, message = failed)

        project.write(path = gate, text = """tasks.register("gate")""")
        project.gradle(":app:gate").build()
    }

    @Test
    fun `SM-01 sees a dependency in every configuration`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        project.write(
            path = "settings.gradle.kts",
            text = """include(":feature-a", ":core-a", ":core-b", ":core-c", ":core-d", ":core-ok")""",
        )
        project.write(path = "feature-a/build.gradle.kts", text = "plugins { `java-library` }")
        val used =
            mapOf(
                "core-a" to """compileOnly(project(":feature-a"))""",
                "core-b" to """compileOnlyApi(project(":feature-a"))""",
                "core-c" to """runtimeOnly(project(":feature-a"))""",
                "core-d" to """implementation(project(":feature-a"))""",
                "core-ok" to """annotationProcessor(project(":core-a"))""",
            )
        for ((module, dependency) in used) {
            project.write(
                path = "$module/build.gradle.kts",
                text = "plugins { `java-library` }\ndependencies { $dependency }",
            )
        }

        val output = project.gradle("verifySupermoduleGraph").buildAndFail().output

        val caught =
            Regex(pattern = "SM-01: Forbidden tier dependency '(.*?)'")
                .findAll(input = output)
                .map { it.groupValues[1] }
                .toSet()
        assertEquals(expected = setOf(":core-a", ":core-b", ":core-c", ":core-d"), actual = caught, message = output)
    }

    /** Edgepxl's build type `profile` makes a test picture, for which it needs more than `:app`. */
    @Test
    fun `SM-01 only what ships of a launcher has to be thin`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        val others = listOf(":core-free", ":core-latest", ":core-main", ":core-profile", ":core-release", ":core-test")
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { google(); mavenCentral() } }
                include(":app", ":app-android", ${others.joinToString { "\"$it\"" }})
                """.trimIndent(),
        )
        (others + ":app").forEach { module ->
            project.write(
                path = "${module.removePrefix(prefix = ":")}/build.gradle.kts",
                text = "plugins { `java-library` }",
            )
        }
        project.write(
            path = "app-android/build.gradle.kts",
            text =
                """
                plugins { id("com.android.application"); id("knotary.lint") }
                android {
                    namespace = "planted"
                    compileSdk = 37
                    buildTypes { create("profile") }
                    flavorDimensions += "price"
                    productFlavors { listOf("free", "latest").forEach { create(it) { dimension = "price" } } }
                }
                dependencies {
                    implementation(project(":app"))
                    implementation(project(":core-main"))
                    "freeImplementation"(project(":core-free"))
                    "latestImplementation"(project(":core-latest"))
                    "releaseImplementation"(project(":core-release"))
                    "profileImplementation"(project(":core-profile"))
                    testImplementation(project(":core-test"))
                }
                """.trimIndent(),
        )

        val output = project.gradle("verifySupermoduleGraph", "--configuration-cache").buildAndFail().output

        val caught =
            Regex(pattern = "SM-01: Launcher ':app-android'.*'(:core-.*?)'")
                .findAll(input = output)
                .map { it.groupValues[1] }
                .toSet()
        val expected = setOf(":core-free", ":core-latest", ":core-main", ":core-release")
        assertEquals(expected = expected, actual = caught, message = output)
    }

    /** KM-05: a device test package holds what its compilation compiles, also a folder with a name of its own. */
    @Test
    fun `KM-05 lists the folders that go into a device test package`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir)
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { google(); mavenCentral() } }
                include(":app", ":app-android")
                """.trimIndent(),
        )
        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("com.android.kotlin.multiplatform.library")
                    id("knotary.lint")
                }
                kotlin {
                    android {
                        namespace = "planted"
                        compileSdk = 37
                        withDeviceTest {}
                    }
                    val deviceBase = sourceSets.create("deviceBase")
                    val deviceShared = sourceSets.create("deviceShared") { dependsOn(deviceBase) }
                    sourceSets.named("androidDeviceTest") { kotlin.srcDir("src/gpuTest/kotlin"); dependsOn(deviceShared) }
                }
                """.trimIndent(),
        )
        project.write(
            path = "app-android/build.gradle.kts",
            text =
                """
                plugins { id("com.android.application"); id("knotary.lint") }
                android {
                    namespace = "planted.android"
                    compileSdk = 37
                    sourceSets.named("androidTest") { kotlin.directories += "src/sharedTest/kotlin" }
                }
                """.trimIndent(),
        )

        val output = project.gradle("verifySupermoduleGraph", "--configuration-cache").build().output

        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readLines()
        val listed = report.filter { it.startsWith(prefix = "KM-05 ") }
        val variants =
            listOf("androidTest", "androidTestDebug", "androidTestRelease").flatMap { set ->
                listOf("java", "kotlin").map { language -> "app-android/src/$set/$language" }
            }
        // deviceBase reaches androidDeviceTest only through deviceShared
        val added =
            listOf(element = "app-android/src/sharedTest/kotlin") +
                listOf("androidDeviceTest", "deviceShared", "deviceBase", "gpuTest").map { "app/src/$it/kotlin" }
        val expected = (variants + added).map { "$DEVICE_TEST_FOLDER$it" }.sorted()
        assertEquals(expected = expected, actual = listed.sorted(), message = output)
    }

    private fun verifyNotes(
        dir: File,
        usedByFeatureA: String,
    ): GradleRunner {
        val uses =
            mapOf(
                "shared-notes" to
                    """api(project(":shared-notes:in-facade")); implementation(project(":shared-notes:domain"))""",
                "shared-notes/in-facade" to """implementation(project(":shared-notes:domain"))""",
                "shared-notes/domain" to "",
                "feature-a" to """implementation(project("$usedByFeatureA"))""",
                "feature-b" to """implementation(project(":shared-notes"))""",
            )
        val includes =
            uses.keys.joinToString(separator = "\n") {
                """include(":${it.replace(oldValue = "/", newValue = ":")}")"""
            }
        File(dir, "settings.gradle.kts").writeText(text = includes)
        File(dir, "build.gradle.kts").writeText(text = """plugins { id("knotary.graph") }""")
        uses.forEach { (module, dependencies) ->
            File(dir, module).mkdirs()
            File(dir, "$module/build.gradle.kts")
                .writeText(text = "plugins { `java-library` }\ndependencies { $dependencies }")
        }
        return GradleRunner
            .create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments("verifySupermoduleGraph", "--configuration-cache")
    }
}
