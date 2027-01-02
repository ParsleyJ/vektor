package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FV-05: the `verifyLicenses` and `writeNotice` tasks against planted POM fixtures, without network. */
class LicenseGateTest {
    @Test
    fun `FV-05 an approved dependency passes and writeNotice lists it`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "clean", license = license(name = "MIT"))
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:clean:1.0")

        val written = project.gradle("writeNotice", "--offline").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = written.task(":writeNotice")?.outcome,
            message = written.output,
        )
        assertEquals(
            expected =
                LicenseCheck.NOTICE_HEADER +
                    "\n" +
                    "# Third-party dependencies\n" +
                    "org.knotary.fixture:clean:1.0 MIT\n",
            actual = project.file(path = "NOTICE").readText(),
        )
        val verified = project.gradle("verifyLicenses", "--offline").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = verified.task(":verifyLicenses")?.outcome,
            message = verified.output,
        )

        project.write(path = "NOTICE", text = "stale\n")
        val stale = project.gradle("verifyLicenses", "--offline").buildAndFail()
        assertTrue(actual = "NOTICE is out of date" in stale.output, message = stale.output)
    }

    @Test
    fun `FV-05 a license off the list fails with its coordinates`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "offlist", license = license(name = "GPL-3.0-only"))
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:offlist:1.0")

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "org.knotary.fixture:offlist:1.0" in failed.output, message = failed.output)
        assertTrue(actual = "GPL-3.0-only" in failed.output, message = failed.output)
        assertTrue(actual = "is not allowed" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 a POM without license metadata fails with its coordinates`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "nolicense", license = "")
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:nolicense:1.0")

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "org.knotary.fixture:nolicense:1.0" in failed.output, message = failed.output)
        assertTrue(actual = "no license metadata" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 a POM inheriting its license from a parent passes`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(
            artifact = "parent",
            license = license(name = "The Apache Software License, Version 2.0"),
            withJar = false,
        )
        fixture.artifact(
            artifact = "child",
            license = "",
            parent = "org.knotary.fixture:parent:1.0",
        )
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:child:1.0")

        val written = project.gradle("writeNotice", "--offline").build()

        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = written.task(":writeNotice")?.outcome,
            message = written.output,
        )
        assertTrue(
            actual = "org.knotary.fixture:child:1.0 Apache-2.0" in project.file(path = "NOTICE").readText(),
            message = project.file(path = "NOTICE").readText(),
        )
        val verified = project.gradle("verifyLicenses", "--offline").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = verified.task(":verifyLicenses")?.outcome,
            message = verified.output,
        )
    }

    @Test
    fun `FV-05 a license name the map does not know fails`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "unknown", license = license(name = "Custom License"))
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:unknown:1.0")

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "org.knotary.fixture:unknown:1.0" in failed.output, message = failed.output)
        assertTrue(actual = "unknown license name 'Custom License'" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 the repo lane runs the license check`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "clean", license = license(name = "MIT"))
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:clean:1.0")

        val planned = project.gradle("gate", "-m", "--offline").build().output

        assertTrue(actual = ":verifyLicenses SKIPPED" in planned, message = planned)
    }

    @Test
    fun `FV-05 an Android application's release classpath is checked`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "offlist", license = license(name = "GPL-3.0-only"))
        val project = fixture.project(modules = listOf(element = ":app-android"))
        project.write(
            path = "app-android/build.gradle.kts",
            text =
                """
                plugins {
                    id("com.android.application")
                    id("knotary.lint")
                }
                android {
                    namespace = "org.knotary.fixture.android"
                    compileSdk = 37
                }
                dependencies { implementation("org.knotary.fixture:offlist:1.0") }
                """.trimIndent(),
        )

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "org.knotary.fixture:offlist:1.0" in failed.output, message = failed.output)
        assertTrue(actual = "GPL-3.0-only" in failed.output, message = failed.output)
        assertTrue(actual = "is not allowed" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 a dependency that can't be resolved fails with its coordinates`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project()
        fixture.depend(project = project, coordinate = "org.knotary.fixture:absent:1.0")

        for (task in listOf("verifyLicenses", "writeNotice")) {
            val failed = project.gradle(task, "--offline").buildAndFail()
            assertTrue(actual = "org.knotary.fixture:absent:1.0" in failed.output, message = failed.output)
            assertTrue(
                actual = "Could not resolve org.knotary.fixture:absent:1.0." in failed.output,
                message = failed.output,
            )
        }
    }

    @Test
    fun `FV-05 a local jar fails with its path`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project()
        project.file(path = "app/libs/gpl.jar").apply {
            parentFile.mkdirs()
            writeBytes(array = byteArrayOf())
        }
        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                val runtimeClasspath = configurations.create("runtimeClasspath") {
                    isCanBeConsumed = false
                    isCanBeResolved = true
                }
                dependencies { add("runtimeClasspath", files("libs/gpl.jar")) }
                """.trimIndent(),
        )

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(
            actual = project.file(path = "app/libs/gpl.jar").absolutePath in failed.output,
            message = failed.output,
        )
        assertTrue(actual = "a local file has no POM" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 every target's classpath is read, and no tool's`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val targetArtifacts =
            mapOf(
                "desktop" to "desktop-lib",
                "ios" to "ios-lib",
                "wasm" to "wasm-lib",
                "android" to "android-lib",
            )
        for (artifact in targetArtifacts.values + "tool-lib") {
            fixture.artifact(artifact = artifact, license = license(name = "MIT"))
        }
        val project = fixture.project(modules = listOf(element = ":kmp"))
        project.write(path = "kmp/build.gradle.kts", text = KMP_TARGETS)

        val written = project.gradle("writeNotice", "--offline").build()

        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = written.task(":writeNotice")?.outcome,
            message = written.output,
        )
        val notice = project.file(path = "NOTICE").readText()
        for (artifact in targetArtifacts.values) {
            assertTrue(
                actual = "org.knotary.fixture:$artifact:1.0 MIT" in notice,
                message = notice,
            )
        }
        assertTrue(actual = "org.knotary.fixture:tool-lib:1.0" !in notice, message = notice)
        val verified = project.gradle("verifyLicenses", "--offline").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = verified.task(":verifyLicenses")?.outcome,
            message = verified.output,
        )
    }

    @Test
    fun `FV-05 a Kotlin or Android target with no matching configuration fails`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project(modules = listOf(element = ":kmp"))
        project.write(
            path = "kmp/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("com.android.kotlin.multiplatform.library")
                    id("knotary.lint")
                }
                kotlin {
                    jvm("desktop")
                    iosArm64()
                    android {
                        namespace = "org.knotary.fixture.kmp"
                        compileSdk = 37
                    }
                }
                configurations
                    .matching { it.name.startsWith("iosArm64") && it.name.endsWith("CompileKlibraries") }
                    .configureEach { isCanBeResolved = false }
                """.trimIndent(),
        )

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "iosArm64" in failed.output, message = failed.output)
        assertTrue(actual = "no FV-05 configuration matched" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 core library desugaring dependencies are checked`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "offlist", license = license(name = "GPL-3.0-only"))
        val project = fixture.project()
        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                val coreLibraryDesugaring = configurations.create("coreLibraryDesugaring") {
                    isCanBeConsumed = false
                    isCanBeResolved = true
                }
                dependencies { add("coreLibraryDesugaring", "org.knotary.fixture:offlist:1.0") }
                """.trimIndent(),
        )

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "org.knotary.fixture:offlist:1.0" in failed.output, message = failed.output)
        assertTrue(actual = "GPL-3.0-only" in failed.output, message = failed.output)
    }

    @Test
    @DisplayName("FV-05 EPL-1.0 passes on a test classpath and fails on a runtime one")
    fun `FV-05 EPL-1_0 passes on a test classpath and fails on a runtime one`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "junit4", license = license(name = "Eclipse Public License 1.0"))
        val project = fixture.project()
        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                val testRuntimeClasspath = configurations.create("testRuntimeClasspath") {
                    isCanBeConsumed = false
                    isCanBeResolved = true
                }
                dependencies { add("testRuntimeClasspath", "org.knotary.fixture:junit4:1.0") }
                """.trimIndent(),
        )

        val written = project.gradle("writeNotice", "--offline").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = written.task(":writeNotice")?.outcome,
            message = written.output,
        )
        assertTrue(
            actual = "org.knotary.fixture:junit4:1.0 EPL-1.0" in project.file(path = "NOTICE").readText(),
            message = project.file(path = "NOTICE").readText(),
        )
        val tested = project.gradle("verifyLicenses", "--offline").build()
        assertEquals(
            expected = TaskOutcome.SUCCESS,
            actual = tested.task(":verifyLicenses")?.outcome,
            message = tested.output,
        )

        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                val testRuntimeClasspath = configurations.create("testRuntimeClasspath") {
                    isCanBeConsumed = false
                    isCanBeResolved = true
                }
                val runtimeClasspath = configurations.create("runtimeClasspath") {
                    isCanBeConsumed = false
                    isCanBeResolved = true
                }
                dependencies {
                    add("testRuntimeClasspath", "org.knotary.fixture:junit4:1.0")
                    add("runtimeClasspath", "org.knotary.fixture:junit4:1.0")
                }
                """.trimIndent(),
        )

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()
        assertTrue(actual = "org.knotary.fixture:junit4:1.0" in failed.output, message = failed.output)
        assertTrue(actual = "EPL-1.0" in failed.output, message = failed.output)
        assertTrue(actual = "is not allowed" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 an npm dependency fails with a message`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        val project = fixture.project(modules = listOf(element = ":web"))
        project.write(
            path = "web/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("knotary.lint")
                }
                kotlin {
                    wasmJs()
                    sourceSets {
                        getByName("wasmJsMain") {
                            dependencies { npm("left-pad", "1.3.0") }
                        }
                    }
                }
                """.trimIndent(),
        )

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "left-pad" in failed.output, message = failed.output)
        assertTrue(actual = "npm dependency" in failed.output, message = failed.output)
    }

    @Test
    fun `FV-05 a POM that can't be fetched fails with Gradle's reason`(
        @TempDir dir: File,
    ) {
        val fixture = LicenseFixture(dir = dir)
        fixture.artifact(artifact = "artifact", license = "")
        fixture.deletePom(artifact = "artifact")
        val project = fixture.project(artifactOnly = true)
        fixture.depend(project = project, coordinate = "org.knotary.fixture:artifact:1.0")

        val failed = project.gradle("verifyLicenses", "--offline").buildAndFail()

        assertTrue(actual = "org.knotary.fixture:artifact:1.0" in failed.output, message = failed.output)
        assertTrue(
            actual = "Could not find artifact-1.0.pom" in failed.output,
            message = failed.output,
        )
    }

    private companion object {
        val KMP_TARGETS: String =
            """
            plugins {
                id("org.jetbrains.kotlin.multiplatform")
                id("com.android.kotlin.multiplatform.library")
                id("knotary.lint")
            }
            kotlin {
                jvm("desktop")
                iosArm64()
                wasmJs()
                android {
                    namespace = "org.knotary.fixture.kmp"
                    compileSdk = 37
                }
                sourceSets {
                    getByName("desktopMain") {
                        dependencies { implementation("org.knotary.fixture:desktop-lib:1.0") }
                    }
                    getByName("iosArm64Main") {
                        dependencies { implementation("org.knotary.fixture:ios-lib:1.0") }
                    }
                    getByName("wasmJsMain") {
                        dependencies { implementation("org.knotary.fixture:wasm-lib:1.0") }
                    }
                    getByName("androidMain") {
                        dependencies { implementation("org.knotary.fixture:android-lib:1.0") }
                    }
                }
            }
            val tlaRuntime = configurations.create("tlaRuntime") {
                isCanBeConsumed = false
                isCanBeResolved = true
            }
            dependencies { add("tlaRuntime", "org.knotary.fixture:tool-lib:1.0") }
            """.trimIndent()
    }
}
