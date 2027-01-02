package knotary.buildlogic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertTrue

class PublishedPlatformsTest {
    @Test
    fun `LB-02 accepts an Android KMP AAR exposed by api`(
        @TempDir dir: File,
    ) {
        val project = baseProject(dir = dir)
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("com.android.kotlin.multiplatform.library")
                }
                kotlin {
                    android { namespace = "surface"; compileSdk = 37 }
                    sourceSets.androidMain.dependencies {
                        api("androidx.compose.foundation:foundation-layout-android:1.9.4")
                    }
                }
                """.trimIndent(),
        )
        project.write(
            path = "published/src/androidMain/kotlin/Surface.kt",
            text =
                "package surface\npublic fun padding(): " +
                    "androidx.compose.foundation.layout.PaddingValues = error(\"unused\")",
        )
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `LB-02 accepts an Android AAR exposed by api`(
        @TempDir dir: File,
    ) {
        val project =
            fixture(
                dir = dir,
                dependencies = """api("androidx.compose.foundation:foundation-layout-android:1.9.4")""",
            )
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text =
                "package surface\npublic fun padding(): " +
                    "androidx.compose.foundation.layout.PaddingValues = error(\"unused\")",
        )
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 checks an Android library target`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, dependencies = """implementation(project(":foundation"))""")
        val output = project.gradle(":published:verifyPublishedApi", "--offline").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `LB-02 allows an Android api dependency and clears its report edge`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, dependencies = """api(project(":foundation"))""")
        project.gradle(":published:verifyPublishedApi", "--offline").build()
        project.gradle("supermoduleGraphReport", "--offline").build()
        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readText()
        assertTrue(actual = "LB-02 api: :published -> :foundation" !in report, message = report)
    }

    @Test
    fun `TS-03 LB-02 checks a multiplatform Android target`(
        @TempDir dir: File,
    ) {
        val project = baseProject(dir = dir)
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("com.android.kotlin.multiplatform.library")
                }
                kotlin {
                    android {
                        namespace = "surface"
                        compileSdk = 37
                    }
                    sourceSets {
                        androidMain.dependencies { implementation(project(":foundation")) }
                    }
                }
                """.trimIndent(),
        )
        project.write(
            path = "published/src/androidMain/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): layout.PaddingValues = error(\"unused\")",
        )
        val output = project.gradle(":published:verifyPublishedApi", "--offline").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `LB-02 allows a type visible through a multiplatform Android api dependency`(
        @TempDir dir: File,
    ) {
        val project = baseProject(dir = dir)
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.multiplatform")
                    id("com.android.kotlin.multiplatform.library")
                }
                kotlin {
                    android {
                        namespace = "surface"
                        compileSdk = 37
                    }
                    sourceSets {
                        androidMain.dependencies { api(project(":foundation")) }
                    }
                }
                """.trimIndent(),
        )
        project.write(
            path = "published/src/androidMain/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): layout.PaddingValues = error(\"unused\")",
        )
        project.gradle(":published:verifyPublishedApi", "--offline").build()
    }

    @Test
    fun `LB-02 leaves a module without a JVM or Android target to the source check`(
        @TempDir dir: File,
    ) {
        val project = baseProject(dir = dir)
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.multiplatform") }
                kotlin {
                    js { nodejs() }
                    sourceSets {
                        commonMain.dependencies { api(project(":foundation")) }
                    }
                }
                """.trimIndent(),
        )
        project.write(
            path = "published/src/commonMain/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): layout.PaddingValues = error(\"unused\")",
        )
        project.gradle("supermoduleGraphReport", "--offline").build()
        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readText()
        assertTrue(actual = "LB-02 api: :published -> :foundation" in report, message = report)
    }

    private fun fixture(
        dir: File,
        dependencies: String,
    ): TestProject {
        val project = baseProject(dir = dir)
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("com.android.library") }
                android {
                    namespace = "surface"
                    compileSdk = 37
                }
                dependencies {
                    $dependencies
                }
                """.trimIndent(),
        )
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): layout.PaddingValues = error(\"unused\")",
        )
        return project
    }

    private fun baseProject(dir: File): TestProject {
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { google(); mavenCentral() } }
                include(":published", ":foundation", ":layout")
                """.trimIndent(),
        )
        project.write(
            path = "build.gradle.kts",
            text =
                """
                plugins { id("knotary.graph") }
                knotary {
                    module(":published") { tier(SupermoduleTier.INFRA); published() }
                    module(":foundation") { tier(SupermoduleTier.INFRA); published() }
                }
                """.trimIndent(),
        )
        val kotlin = """plugins { id("org.jetbrains.kotlin.jvm"); `java-library` }"""
        project.write(path = "layout/build.gradle.kts", text = kotlin)
        project.write(
            path = "foundation/build.gradle.kts",
            text = "$kotlin\ndependencies { api(project(\":layout\")) }",
        )
        project.write(path = "layout/src/main/kotlin/Padding.kt", text = "package layout\ninterface PaddingValues")
        return project
    }
}
