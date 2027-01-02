package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FV-06: what each lane runs, and what makes it fail. */
class LanesTest {
    @Test
    fun `FV-06 the module lane checks the graph and runs Konsist, and only the repo lane fails on an orphan`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app", ":architecture-tests", ":core-unused")
        project.write(path = "architecture-tests/build.gradle.kts", text = JVM)
        project.write(path = "core-unused/build.gradle.kts", text = "plugins { `java-library` }")

        val module = project.gradle(":app:gate", "--configuration-cache").build()
        for (task in listOf(":verifySupermoduleGraph", ":verifyIgnoredSources", ":architecture-tests:test")) {
            assertTrue(actual = module.task(task) != null, message = "$task\n${module.output}")
        }
        assertEquals(expected = null, actual = module.task(":verifySupermoduleOrphans"), message = module.output)
        project.gradle("writeNotice").build()

        val repo = project.gradle("gate", "--configuration-cache").buildAndFail().output
        assertTrue(
            actual = "SM-06: Orphan core-* supermodule ':core-unused'" in repo,
            message = repo,
        )
    }

    @Test
    fun `FV-06 a static failure stops the tests, and every static failure is reported`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        withTests(project = project, module = "app")
        val source = "app/src/main/kotlin/planted/Planted.kt"
        // ktlint: two spaces; Detekt: !! (K-02)
        project.write(path = source, text = "package planted\n\nfun length(text: String?): Int =  text!!.length\n")

        val failed = project.gradle(":app:gate").buildAndFail()
        assertEquals(expected = TaskOutcome.FAILED, actual = failed.task(":app:ktlintCheck")?.outcome)
        assertTrue(actual = "UnsafeCallOnNullableType" in failed.output, message = failed.output)
        assertEquals(expected = null, actual = failed.task(":app:test"), message = failed.output)

        project.write(path = source, text = "package planted\n\nfun length(text: String?): Int = text?.length ?: 0\n")
        val passed = project.gradle(":app:gate").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = passed.task(":app:test")?.outcome,
            message = passed.output,
        )
    }

    /** A project that took over Knotary needn't have `org.gradle.continue=true`: the lanes go on past a failure. */
    @Test
    fun `FV-06 a lane reports every static failure without the continue property`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        withTests(project = project, module = "app")
        val properties = project.file(path = "gradle.properties")
        properties.writeText(text = properties.readLines().filter { "continue" !in it }.joinToString(separator = "\n"))
        // ktlint: two spaces; Detekt: !! (K-02)
        project.write(
            path = "app/src/main/kotlin/planted/Planted.kt",
            text = "package planted\n\nfun length(text: String?): Int =  text!!.length\n",
        )

        repeat(times = 2) {
            val failed = project.gradle(":app:gate", "--configuration-cache").buildAndFail()
            assertEquals(expected = TaskOutcome.FAILED, actual = failed.task(":app:ktlintCheck")?.outcome)
            assertTrue(actual = "UnsafeCallOnNullableType" in failed.output, message = failed.output)
            assertEquals(expected = null, actual = failed.task(":app:test"), message = failed.output)
        }
        // a short name is no lane's name, so the lane can't go on past a failure by itself
        val short = project.gradle(":app:gF", "--configuration-cache").buildAndFail()
        assertTrue(
            actual = "so give its full name or --continue: :app:gate" in short.output,
            message = short.output,
        )
        assertEquals(expected = null, actual = short.task(":app:ktlintCheck"), message = short.output)
        val continued = project.gradle(":app:gF", "--continue", "--configuration-cache").buildAndFail()
        assertTrue(actual = "UnsafeCallOnNullableType" in continued.output, message = continued.output)
    }

    /** Rule 5 is about lanes: a test called on its own runs at once, so a test can fail first, before the fix. */
    @Test
    fun `FV-06 a test called on its own waits for no static check`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app", ":architecture-tests")
        project.write(path = "architecture-tests/build.gradle.kts", text = JVM)
        withTests(project = project, module = "app")
        // ktlint: two spaces
        project.write(
            path = "app/src/main/kotlin/planted/Planted.kt",
            text = "package planted\n\nfun length(text: String): Int =  text.length\n",
        )

        val direct = project.gradle(":app:test", "--tests", "planted.ModuleTest", "--configuration-cache").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = direct.task(":app:test")?.outcome,
            message = direct.output,
        )
        val statics = listOf(":app:ktlintCheck", ":app:detekt", ":verifySupermoduleGraph", ":architecture-tests:test")
        for (task in statics) {
            assertEquals(expected = null, actual = direct.task(task), message = "$task\n${direct.output}")
        }

        val lane = project.gradle(":app:gate", "--configuration-cache").buildAndFail()
        assertEquals(
            expected = TaskOutcome.FAILED,
            actual = lane.task(":app:ktlintCheck")?.outcome,
            message = lane.output,
        )
        assertEquals(expected = null, actual = lane.task(":app:test"), message = lane.output)
    }

    /** The skill's way to raise a project to 2.2: the plugin has the root's lanes, and the project adds to them. */
    @Test
    fun `FV-06 a project adds to the root lanes, and registers none`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        val root = "plugins { id(\"knotary.graph\") }\ntasks.register(\"extra\")\n"
        project.write(path = "build.gradle.kts", text = root + "tasks.named(\"gate\") { dependsOn(\"extra\") }\n")
        val planned = project.gradle("gate", "-m").build().output
        assertTrue(actual = ":extra SKIPPED" in planned, message = planned)
        project.write(path = "build.gradle.kts", text = root + "tasks.register(\"gate\")\n")
        val failed = project.gradle("gate", "-m").buildAndFail().output
        assertTrue(actual = "Cannot add task 'gate'" in failed, message = failed)
    }

    @Test
    fun `FV-06 a file that Git ignores under src fails, named`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.write(path = ".gitignore", text = "build/\nSecret.kt\nCittà.kt\nlocal/\nnode_modules/\n")
        val ignored =
            listOf(
                "app/src/main/kotlin/Secret.kt",
                "app/src/main/kotlin/Città.kt",
                // a package called build is source all the same
                "app/src/main/kotlin/planted/build/Step.kt",
                "local/src/notes.txt",
            )
        ignored.forEach { project.write(path = it, text = "\n") }
        // what a build writes, and an installed package
        project.write(path = "app/build/generated/src/Generated.kt", text = "class Generated\n")
        project.write(path = "tools/tex/node_modules/katex/src/katex.js", text = "\n")
        project.write(path = "notes.txt", text = "notes\n")

        val output = project.gradle("verifyIgnoredSources").buildAndFail().output
        val named = output.lines().filter { it.endsWith(suffix = ": delete it or track it") }.map { it.trim() }
        assertEquals(
            expected = ignored.map { "$it: delete it or track it" }.sorted(),
            actual = named.sorted(),
            message = output,
        )

        ignored.forEach { project.file(path = it).delete() }
        project.gradle("verifyIgnoredSources").build()
    }

    @Test
    fun `FV-06 a trigger test runs in the repo lane only`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        withTests(project = project, module = "app")
        project.write(
            path = "app/src/test/kotlin/planted/RepositoryTest.kt",
            text =
                """
                package planted

                import org.junit.jupiter.api.Tag
                import org.junit.jupiter.api.Test
                import kotlin.test.assertTrue

                class RepositoryTest {
                    @Test
                    @Tag("trigger")
                    fun `looks at the whole repository`() {
                        assertTrue(actual = true)
                    }
                }

                """.trimIndent(),
        )

        val module = project.gradle(":app:gate").build()
        assertEquals(expected = null, actual = module.task(":app:triggers"), message = module.output)
        assertEquals(expected = listOf(element = "ModuleTest"), actual = ran(project = project, task = "test"))
        project.gradle("writeNotice").build()

        val repo = project.gradle("gate").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = repo.task(":app:triggers")?.outcome,
            message = repo.output,
        )
        assertEquals(expected = listOf(element = "RepositoryTest"), actual = ran(project = project, task = "triggers"))
    }

    /** A module whose tests don't run on the JUnit Platform has no trigger tests, and its lanes run as before. */
    @Test
    fun `FV-06 a module with JUnit 4 tests passes the repo lane`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app")
        project.write(
            path = "app/build.gradle.kts",
            text =
                JVM + "dependencies { testImplementation(\"junit:junit:4.13.2\") }\n",
        )
        project.write(
            path = "app/src/test/kotlin/planted/ModuleTest.kt",
            text =
                """
                package planted

                import org.junit.Test

                class ModuleTest {
                    @Test
                    fun `looks at one module`() {
                        check(value = true)
                    }
                }

                """.trimIndent(),
        )

        project.gradle("writeNotice").build()
        val repo = project.gradle("gate").build()
        assertEquals(expected = TaskOutcome.SUCCESS, actual = repo.task(":app:test")?.outcome, message = repo.output)
        assertEquals(expected = listOf(element = "ModuleTest"), actual = ran(project = project, task = "test"))
    }

    /** KN-12: the full lane builds every device test package, with no phone. */
    @Test
    fun `FV-06 the full lane builds the device test packages`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":app", ":app-android")
        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("com.android.kotlin.multiplatform.library")
                    id("knotary.lint")
                }
                kotlin { android { namespace = "planted"; compileSdk = 37; withDeviceTest {} } }
                """.trimIndent(),
        )
        project.write(
            path = "app-android/build.gradle.kts",
            text =
                """
                plugins { id("com.android.application"); id("knotary.lint") }
                android { namespace = "planted.android"; compileSdk = 37 }
                """.trimIndent(),
        )

        val output = project.gradle("gateFull", "-m").build().output
        for (task in listOf(":app:assembleAndroidDeviceTest", ":app-android:assembleDebugAndroidTest")) {
            assertTrue(actual = output.lines().any { it.startsWith(prefix = "$task ") }, message = "$task\n$output")
        }
        assertFalse(actual = "connected" in output, message = output)
    }

    /** JUnit in [module], and a test that passes. */
    private fun withTests(
        project: TestProject,
        module: String,
    ) {
        val junit =
            """
            dependencies {
                testImplementation(kotlin("test"))
                testImplementation(libs.junit.jupiter)
                testRuntimeOnly(libs.junit.launcher)
            }
            tasks.test { useJUnitPlatform() }

            """.trimIndent()
        project.write(path = "$module/build.gradle.kts", text = JVM + junit)
        project.write(
            path = "$module/src/test/kotlin/planted/ModuleTest.kt",
            text =
                """
                package planted

                import org.junit.jupiter.api.Test
                import kotlin.test.assertTrue

                class ModuleTest {
                    @Test
                    fun `looks at one module`() {
                        assertTrue(actual = true)
                    }
                }

                """.trimIndent(),
        )
    }

    /** The test classes that [task] of `:app` ran. */
    private fun ran(
        project: TestProject,
        task: String,
    ): List<String> =
        project
            .file(path = "app/build/test-results/$task")
            .listFiles { file -> file.name.endsWith(suffix = ".xml") }
            .orEmpty()
            .map { it.name.removePrefix(prefix = "TEST-planted.").removeSuffix(suffix = ".xml") }
            .sorted()
}
