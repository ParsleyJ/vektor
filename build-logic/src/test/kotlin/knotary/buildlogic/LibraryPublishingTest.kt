package knotary.buildlogic

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryPublishingTest {
    @Test
    fun `TS-03 LB-06 internal KMP publications get the -internal suffix on root and target publications`(
        @TempDir dir: File,
    ) {
        val project = libraryProject(dir = dir, modules = listOf(":lib-svg", ":feature-svg", ":feature-svg:domain"))
        project.write(
            path = "lib-svg/build.gradle.kts",
            text = kmpModule(group = "com.example", version = "1.0", dependencies = """api(project(":feature-svg"))"""),
        )
        project.write(
            path = "feature-svg/build.gradle.kts",
            text =
                kmpModule(
                    group = "com.example",
                    version = "1.0",
                    dependencies = """implementation(project(":feature-svg:domain"))""",
                ),
        )
        project.write(
            path = "feature-svg/domain/build.gradle.kts",
            text = kmpModule(group = "com.example", version = "1.0", dependencies = ""),
        )
        val repo = File(dir, "repo")
        val result =
            project
                .gradle(
                    ":lib-svg:publishToMavenLocal",
                    ":feature-svg:publishToMavenLocal",
                    ":feature-svg:domain:publishToMavenLocal",
                    "-Dmaven.repo.local=${repo.absolutePath}",
                    "--offline",
                ).build()

        val published =
            listOf(
                "com/example/lib-svg/1.0/lib-svg-1.0.pom",
                "com/example/lib-svg-jvm/1.0/lib-svg-jvm-1.0.pom",
                "com/example/feature-svg/1.0/feature-svg-1.0.pom",
                "com/example/feature-svg-jvm/1.0/feature-svg-jvm-1.0.pom",
                "com/example/feature-svg-domain-internal/1.0/feature-svg-domain-internal-1.0.pom",
                "com/example/feature-svg-domain-jvm-internal/1.0/feature-svg-domain-jvm-internal-1.0.pom",
            )
        for (path in published) {
            assertTrue(actual = File(repo, path).isFile, message = "missing $path\n${result.output}")
        }
        assertFalse(
            actual = File(repo, "com/example/feature-svg-domain").exists(),
            message = "internal root was published unsuffixed",
        )
        assertFalse(
            actual = File(repo, "com/example/feature-svg-domain-jvm").exists(),
            message = "internal target was published unsuffixed",
        )
        assertContains(
            charSequence = File(repo, "com/example/feature-svg-jvm/1.0/feature-svg-jvm-1.0.pom").readText(),
            other = "<artifactId>feature-svg-domain-jvm-internal</artifactId>",
        )
    }

    @Test
    fun `TS-03 LB-06 public modules get Kotlin ABI validation in their gate and internal ones get none`(
        @TempDir dir: File,
    ) {
        val project = libraryProject(dir = dir, modules = listOf(":lib-svg", ":feature-svg", ":feature-svg:domain"))
        project.write(
            path = "lib-svg/build.gradle.kts",
            text = jvmModule(group = "com.example", version = "1.0", dependencies = """api(project(":feature-svg"))"""),
        )
        project.write(
            path = "feature-svg/build.gradle.kts",
            text =
                jvmModule(
                    group = "com.example",
                    version = "1.0",
                    dependencies = """implementation(project(":feature-svg:domain"))""",
                ),
        )
        project.write(
            path = "feature-svg/domain/build.gradle.kts",
            text = jvmModule(group = "com.example", version = "1.0"),
        )
        project.write(path = "lib-svg/src/main/kotlin/Exposed.kt", text = "public class Exposed")
        project.write(path = "feature-svg/src/main/kotlin/Api.kt", text = "public class Api")
        project.write(path = "feature-svg/domain/src/main/kotlin/Hidden.kt", text = "internal class Hidden")

        val gate = project.gradle(":lib-svg:gate", "-m", "--offline").build().output
        assertTrue(actual = ":lib-svg:checkKotlinAbi" in gate, message = gate)
        assertFalse(actual = "updateKotlinAbi" in gate, message = gate)

        val internalTasks = project.gradle(":feature-svg:domain:tasks", "--all", "--offline").build().output
        assertFalse(actual = "checkKotlinAbi" in internalTasks, message = internalTasks)
        assertFalse(actual = "updateKotlinAbi" in internalTasks, message = internalTasks)

        project.gradle(":lib-svg:updateKotlinAbi", "--offline").build()
        assertTrue(actual = project.file(path = "lib-svg/api/lib-svg.api").isFile)
        project.gradle(":lib-svg:checkKotlinAbi", "--offline").build()
        assertFalse(actual = project.file(path = "feature-svg/domain/api").exists())

        val refused = project.gradle(":lib-svg:gate", ":lib-svg:updateKotlinAbi", "--offline").buildAndFail().output
        assertTrue(actual = "FV-06: only the edit lane writes files" in refused, message = refused)
        assertTrue(actual = "updateKotlinAbi" in refused, message = refused)

        val together =
            project
                .gradle(":lib-svg:updateKotlinAbi", ":lib-svg:checkKotlinAbi", "--offline")
                .buildAndFail()
                .output
        assertTrue(actual = "FV-06: only the edit lane writes files" in together, message = together)
    }

    @Test
    fun `TS-03 LB-06 an internal module with Kotlin ABI validation fails`(
        @TempDir dir: File,
    ) {
        val project = libraryProject(dir = dir, modules = listOf(":lib-svg", ":feature-svg:domain"))
        project.write(
            path = "lib-svg/build.gradle.kts",
            text =
                kmpModule(
                    group = "com.example",
                    version = "1.0",
                    dependencies = """implementation(project(":feature-svg:domain"))""",
                ),
        )
        project.write(
            path = "feature-svg/domain/build.gradle.kts",
            text =
                """
                plugins {
                    id("org.jetbrains.kotlin.jvm")
                    id("knotary.lint")
                }
                group = "com.example"
                version = "1.0"
                kotlin {
                    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
                    abiValidation()
                }
                """.trimIndent(),
        )

        val output = project.gradle(":verifyPublishedModules", "--offline").buildAndFail().output
        assertTrue(actual = "LB-06" in output, message = output)
        assertTrue(
            actual = "Internal module ':feature-svg:domain' has Kotlin ABI validation" in output,
            message = output,
        )
    }

    @Test
    fun `TS-03 LB-06 an internal Kotlin JVM module with a publication gets the suffix`(
        @TempDir dir: File,
    ) {
        val project = libraryProject(dir = dir, modules = listOf(":lib-svg", ":shared-notes"))
        project.write(
            path = "lib-svg/build.gradle.kts",
            text =
                jvmModule(
                    group = "com.example",
                    version = "1.0",
                    dependencies = """implementation(project(":shared-notes"))""",
                ),
        )
        project.write(
            path = "shared-notes/build.gradle.kts",
            text =
                """
                import org.gradle.api.publish.maven.MavenPublication

                plugins {
                    id("org.jetbrains.kotlin.jvm")
                    id("maven-publish")
                    id("knotary.lint")
                }
                group = "com.example"
                version = "1.0"
                publishing {
                    publications {
                        create<MavenPublication>("maven") {
                            from(components["java"])
                        }
                    }
                }
                """.trimIndent(),
        )
        val repo = File(dir, "repo")
        project
            .gradle(
                ":shared-notes:publishToMavenLocal",
                "-Dmaven.repo.local=${repo.absolutePath}",
                "--offline",
            ).build()

        assertTrue(
            actual = File(repo, "com/example/shared-notes-internal/1.0/shared-notes-internal-1.0.pom").isFile,
            message = "the internal publication was not suffixed",
        )
        assertFalse(actual = File(repo, "com/example/shared-notes").exists())
    }

    @Test
    fun `TS-03 LB-07 the BOM gate check fails naming a missing target artifact and passes when complete`(
        @TempDir dir: File,
    ) {
        val project =
            libraryProject(dir = dir, modules = listOf(":lib-svg", ":feature-svg", ":feature-svg:domain", ":bom"))
        project.write(
            path = "lib-svg/build.gradle.kts",
            text = kmpModule(group = "com.example", version = "1.0", dependencies = """api(project(":feature-svg"))"""),
        )
        project.write(
            path = "feature-svg/build.gradle.kts",
            text =
                kmpModule(
                    group = "com.example",
                    version = "1.0",
                    dependencies = """implementation(project(":feature-svg:domain"))""",
                ),
        )
        project.write(
            path = "feature-svg/domain/build.gradle.kts",
            text = kmpModule(group = "com.example", version = "1.0", dependencies = ""),
        )
        project.write(path = "bom/build.gradle.kts", text = bom(artifacts = baseArtifacts()))
        project.gradle(":lib-svg:updateKotlinAbi", ":feature-svg:updateKotlinAbi", "--offline").build()

        val missing = project.gradle(":verifyPublishedModules", "--offline").buildAndFail().output
        assertTrue(actual = "LB-07" in missing, message = missing)
        assertTrue(actual = "'com.example:feature-svg-domain-jvm-internal:1.0'" in missing, message = missing)
        assertTrue(actual = ":feature-svg:domain" in missing, message = missing)

        val graph = project.gradle("verifySupermoduleGraph", "--offline").buildAndFail().output
        assertTrue(actual = "LB-07" in graph, message = graph)

        val statics = project.gradle("staticChecks", "gate", "-m", "--offline").build().output
        assertTrue(actual = ":verifyPublishedModules" in statics, message = statics)

        project.write(
            path = "bom/build.gradle.kts",
            text = bom(artifacts = baseArtifacts() + "com.example:feature-svg-domain-jvm-internal:1.0"),
        )
        project.gradle(":verifyPublishedModules", "--offline").build()
        project.gradle("verifySupermoduleGraph", "--offline").build()
    }

    @Test
    fun `TS-03 LB-06 a module behind a lib without a publication fails naming it`(
        @TempDir dir: File,
    ) {
        val project = libraryProject(dir = dir, modules = listOf(":lib-svg", ":shared-ghost"))
        project.write(
            path = "lib-svg/build.gradle.kts",
            text =
                kmpModule(
                    group = "com.example",
                    version = "1.0",
                    dependencies = """implementation(project(":shared-ghost"))""",
                ),
        )
        project.write(
            path = "shared-ghost/build.gradle.kts",
            text = jvmModule(group = "com.example", version = "1.0"),
        )

        val output = project.gradle(":verifyPublishedModules", "--offline").buildAndFail().output
        assertTrue(actual = "LB-06" in output, message = output)
        assertTrue(
            actual = "Module ':shared-ghost' is behind a library but is not published" in output,
            message = output,
        )
    }

    @Test
    fun `TS-03 LB-01 a public library module may declare its package and an internal one keeps FP-01`(
        @TempDir dir: File,
    ) {
        val project =
            libraryProject(
                dir = dir,
                modules = listOf(":feature-svg", ":feature-svg:domain"),
                declarations =
                    """
                    module(":feature-svg") { packageName("com.example.svg") }
                    module(":feature-svg:domain") { packageName("com.example.domain") }
                    """.trimIndent(),
            )
        project.write(path = "feature-svg/build.gradle.kts", text = """plugins { `java-library` }""")
        project.write(path = "feature-svg/domain/build.gradle.kts", text = """plugins { `java-library` }""")

        val output = project.gradle("verifySupermoduleGraph", "--offline").buildAndFail().output
        assertTrue(actual = "LB-01" in output, message = output)
        assertTrue(
            actual = "Internal module ':feature-svg:domain' cannot declare packageName(...)" in output,
            message = output,
        )
    }

    @Test
    fun `LB-01 a public library module with a declared package passes the graph`(
        @TempDir dir: File,
    ) {
        val project =
            libraryProject(
                dir = dir,
                modules = listOf(element = ":feature-svg"),
                declarations = """module(":feature-svg") { packageName("com.example.svg") }""",
            )
        project.write(path = "feature-svg/build.gradle.kts", text = """plugins { `java-library` }""")

        project.gradle("verifySupermoduleGraph", "--offline").build()
    }

    @Test
    fun `TS-03 LB-06 app mode gets no publication wiring and no ABI validation`(
        @TempDir dir: File,
    ) {
        val project = projectWithSettings(dir = dir, modules = listOf(element = ":feature-svg"))
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        project.write(
            path = "feature-svg/build.gradle.kts",
            text = jvmModule(group = "com.example", version = "1.0", dependencies = ""),
        )

        val tasks = project.gradle(":feature-svg:tasks", "--all", "--offline").build().output
        assertFalse(actual = "checkKotlinAbi" in tasks, message = tasks)
        assertFalse(actual = "updateKotlinAbi" in tasks, message = tasks)
        assertFalse(actual = "publishToMavenLocal" in tasks, message = tasks)
        project.gradle("verifyPublishedModules", "--offline").build()
    }

    @Test
    fun `TS-03 LB-06 LB-07 a trial library passes, publishes and a consumer compiles against lib-parse`(
        @TempDir dir: File,
    ) {
        val project =
            libraryProject(
                dir = dir,
                modules = TRIAL_MODULES,
                declarations = TRIAL_DECLARATIONS,
            )
        writeTrialLibrary(project = project)
        project.gradle("verifySupermoduleGraph", "verifyPublishedModules", "--offline").build()
        project
            .gradle(*publishedModules().map { ":$it:publish" }.toTypedArray(), "--offline")
            .build()

        val repo = File(dir, "repo")
        assertPublishedArtifacts(repo = repo)
        compileConsumer(dir = dir, repo = repo)
    }

    private fun assertPublishedArtifacts(repo: File) {
        val publicArtifacts =
            listOf(
                "lib-parse",
                "feature-parse",
                "feature-parse-in-facade",
                "core-model",
                "lib-render",
                "feature-render",
                "feature-render-in-facade",
            )
        val internalArtifacts =
            listOf(
                "feature-parse-domain-internal",
                "shared-parse-internal",
                "shared-parse-in-facade-internal",
                "shared-parse-domain-internal",
                "feature-render-domain-internal",
                "feature-render-out-render-internal",
                "infra-draw-internal",
            )
        for (artifact in publicArtifacts + internalArtifacts) {
            val pom = File(repo, "com/example/$artifact/1.0/$artifact-1.0.pom")
            assertTrue(actual = pom.isFile, message = "missing artifact $artifact")
            assertContains(charSequence = pom.readText(), other = "<artifactId>$artifact</artifactId>")
        }
        assertFalse(actual = File(repo, "com/example/domain-internal").exists())
        assertFalse(actual = File(repo, "com/example/in-facade").exists())
    }

    private fun compileConsumer(
        dir: File,
        repo: File,
    ) {
        val consumer = TestProject(dir = File(dir, "consumer"))
        consumer.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories {
                        maven { url = uri("${repo.toURI()}") }
                        mavenCentral()
                    }
                }
                """.trimIndent(),
        )
        consumer.write(
            path = "build.gradle.kts",
            text =
                """
                plugins { id("org.jetbrains.kotlin.jvm") }
                group = "com.example.consumer"
                version = "1.0"
                dependencies { implementation("com.example:lib-parse:1.0") }
                """.trimIndent(),
        )
        consumer.write(
            path = "src/main/kotlin/Consumer.kt",
            text =
                """
                package com.example.consumer

                import com.example.model.ParseResult
                import com.example.parse.Parse

                fun parse(text: String): ParseResult = Parse().parse(text)
                """.trimIndent(),
        )
        consumer.gradle(":compileKotlin", "--offline").build()
    }

    private fun baseArtifacts(): List<String> =
        listOf(
            "com.example:lib-svg:1.0",
            "com.example:lib-svg-jvm:1.0",
            "com.example:feature-svg:1.0",
            "com.example:feature-svg-jvm:1.0",
            "com.example:feature-svg-domain-internal:1.0",
        )

    private fun projectWithSettings(
        dir: File,
        modules: List<String>,
    ): TestProject {
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories { google(); mavenCentral() }
                    versionCatalogs.create("libs") {
                        version("android-compileSdkMinor", "0")
                    }
                }
                include(${modules.joinToString { "\"$it\"" }})
                """.trimIndent(),
        )
        return project
    }

    private fun libraryProject(
        dir: File,
        modules: List<String>,
        declarations: String = "",
    ): TestProject {
        assumeLibraryPack()
        val project = projectWithSettings(dir = dir, modules = modules)
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary {
                    mode(KnotaryMode.LIBRARY)
                    $declarations
                }
                """.trimIndent(),
        )
        return project
    }

    private fun kmpModule(
        group: String,
        version: String,
        dependencies: String = "",
    ): String =
        """
        plugins {
            id("org.jetbrains.kotlin.multiplatform")
            id("knotary.lint")
        }
        group = "$group"
        version = "$version"
        kotlin {
            jvm()
            sourceSets {
                commonMain.dependencies {
                    $dependencies
                }
            }
        }
        """.trimIndent()
}
