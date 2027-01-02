package knotary.buildlogic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertTrue

class PublishedSignaturesTest {
    @Test
    fun `LB-02 ignores internal companion JVM fields`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text =
                "package surface\npublic class Surface { companion object { " +
                    "@JvmField internal val padding: layout.PaddingValues = error(\"unused\") } }",
        )
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `LB-02 ignores internal JVM fields`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text =
                "package surface\npublic class Surface { " +
                    "@JvmField internal val padding: layout.PaddingValues = error(\"unused\") }",
        )
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 catches hidden expanded alias types`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "foundation.Alias")
        project.write(
            path = "foundation/src/main/kotlin/Alias.kt",
            text = "package foundation\npublic typealias Alias = layout.PaddingValues",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `LB-02 accepts an exported Kotlin typealias`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "foundation.Alias")
        project.write(
            path = "foundation/src/main/kotlin/Alias.kt",
            text = "package foundation\npublic typealias Alias = layout.PaddingValues",
        )
        val build = project.file(path = "published/build.gradle.kts")
        build.writeText(text = build.readText().replace(oldValue = "implementation(", newValue = "api("))
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 catches a transitive type hidden from consumers`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "layout.PaddingValues")
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `TS-03 LB-02 catches a hidden type nested in a generic`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "List<layout.PaddingValues>")
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `LB-02 allows types visible through a transitive api dependency`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "layout.PaddingValues")
        val build = project.file(path = "published/build.gradle.kts")
        build.writeText(text = build.readText().replace(oldValue = "implementation(", newValue = "api("))
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `LB-02 ignores internal Kotlin declarations`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "layout.PaddingValues")
        val source = project.file(path = "published/src/main/kotlin/Surface.kt")
        source.writeText(text = source.readText().replace(oldValue = "public fun", newValue = "internal fun"))
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 catches a hidden supertype`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text = "package surface\npublic abstract class Surface : layout.PaddingValues",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `LB-02 ignores a supertype of an internal class`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text = "package surface\ninternal abstract class Surface : layout.PaddingValues",
        )
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 catches a hidden generic supertype argument`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text = "package surface\ninterface Wrapper<T>\nclass Surface : Wrapper<layout.PaddingValues>",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `TS-03 LB-02 checks a Kotlin multiplatform JVM target`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.multiplatform") }
                kotlin {
                    jvm()
                    sourceSets.jvmMain.dependencies { implementation(project(":foundation")) }
                }
                """.trimIndent(),
        )
        project.file(path = "published/src/main/kotlin/Surface.kt").delete()
        project.write(
            path = "published/src/jvmMain/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): layout.PaddingValues = error(\"unused\")",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `LB-02 allows a type visible through a multiplatform JVM api dependency`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.multiplatform") }
                kotlin {
                    jvm()
                    sourceSets.jvmMain.dependencies { api(project(":foundation")) }
                }
                """.trimIndent(),
        )
        project.file(path = "published/src/main/kotlin/Surface.kt").delete()
        project.write(
            path = "published/src/jvmMain/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): layout.PaddingValues = error(\"unused\")",
        )
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 catches a hidden type in a public JVM field`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text = "package surface\nclass Surface { @JvmField val padding: layout.PaddingValues = error(\"unused\") }",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `TS-03 LB-02 catches a hidden type in a Java field`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/java/surface/Surface.java",
            text = "package surface; public class Surface { public layout.PaddingValues padding; }",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `Kotlin JVM module without java-library still configures`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(path = "published/build.gradle.kts", text = """plugins { id("org.jetbrains.kotlin.jvm") }""")
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `JDK classes outside java base do not require api dependencies`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "javax.sql.DataSource")
        project.gradle(":published:verifyPublishedApi").build()
    }

    @Test
    fun `TS-03 LB-02 catches hidden Java generic field arguments`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/src/main/java/surface/Surface.java",
            text = "package surface; public class Surface { public java.util.List<layout.PaddingValues> padding; }",
        )
        val output = project.gradle(":published:verifyPublishedApi").buildAndFail().output
        assertTrue(actual = "LB-02" in output && "layout.PaddingValues" in output, message = output)
    }

    @Test
    fun `published module gate includes LB-02`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        val build = project.file(path = "published/build.gradle.kts")
        build.writeText(
            text =
                build.readText().replace(
                    oldValue = "`java-library`",
                    newValue = "`java-library`; id(\"knotary.lint\")",
                ),
        )
        val output = project.gradle(":published:gate", "--dry-run").build().output
        assertTrue(actual = ":published:verifyPublishedApi SKIPPED" in output, message = output)
    }

    @Test
    fun `compiled use removes an edge from the source check report`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "layout.PaddingValues")
        val build = project.file(path = "published/build.gradle.kts")
        build.writeText(text = build.readText().replace(oldValue = "implementation(", newValue = "api("))
        project.gradle("supermoduleGraphReport").build()
        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readText()
        assertTrue(
            actual = "LB-02 api: :published -> :foundation" !in report,
            message = report,
        )
    }

    @Test
    fun `unused compiled edge stays for source analysis`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        val build = project.file(path = "published/build.gradle.kts")
        build.writeText(text = build.readText().replace(oldValue = "implementation(", newValue = "api("))
        project.gradle("supermoduleGraphReport").build()
        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readText()
        assertTrue(actual = "LB-02 api: :published -> :foundation" in report, message = report)
    }

    @Test
    fun `TS-03 LB-02 catches a type from an external implementation dependency`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "kotlinx.coroutines.Job")
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.jvm"); `java-library` }
                dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0") }
                """.trimIndent(),
        )
        val output = project.gradle(":published:verifyPublishedApi", "--offline").buildAndFail().output
        assertTrue(
            actual =
                "LB-02" in output &&
                    "kotlinx.coroutines.Job" in output &&
                    "kotlinx-coroutines-core-jvm" in output,
            message = output,
        )
    }

    @Test
    fun `LB-02 allows a type from an external api dependency and clears its report edge`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "kotlinx.coroutines.Job")
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.jvm"); `java-library` }
                dependencies { api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0") }
                """.trimIndent(),
        )
        project.gradle(":published:verifyPublishedApi", "--offline").build()
        project.gradle("supermoduleGraphReport", "--offline").build()
        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readText()
        assertTrue(
            actual = "LB-02 api: :published -> org.jetbrains.kotlinx:kotlinx-coroutines-core" !in report,
            message = report,
        )
    }

    @Test
    fun `LB-02 report gives an external api dependency's packages to the source check`(
        @TempDir dir: File,
    ) {
        val project = fixture(dir = dir, returnType = "Unit")
        project.write(
            path = "published/build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.jvm"); `java-library` }
                dependencies { api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0") }
                """.trimIndent(),
        )
        project.gradle("supermoduleGraphReport", "--offline").build()
        val report = project.file(path = "build/reports/knotary/supermodule-graph.txt").readText()
        val line =
            report
                .lines()
                .singleOrNull {
                    it.startsWith(prefix = "LB-02 api: :published -> org.jetbrains.kotlinx:kotlinx-coroutines-core")
                }
        assertTrue(actual = line != null && "kotlinx.coroutines" in line, message = report)
    }

    private fun fixture(
        dir: File,
        returnType: String,
    ): TestProject {
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { mavenCentral() } }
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
        project.write(
            path = "published/build.gradle.kts",
            text = "$kotlin\ndependencies { implementation(project(\":foundation\")) }",
        )
        project.write(path = "layout/src/main/kotlin/Padding.kt", text = "package layout\ninterface PaddingValues")
        project.write(
            path = "published/src/main/kotlin/Surface.kt",
            text = "package surface\npublic fun padding(): $returnType = error(\"unused\")",
        )
        return project
    }
}
