package knotary.buildlogic

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `skills/knotary/SKILL.md`: what a project that follows it gets. */
class SkillTest {
    private val root = File(System.getProperty("knotary.repository"))

    @Test
    fun `library bootstrap maps cookbook recipes into one sample`(
        @TempDir dir: File,
    ) {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()
        assertTrue(actual = ":samples:cookbook" in skill)
        val project = TestProject(dir = dir)
        copyCookbookWithoutPresentation(project = project)
        root.resolve(relative = "cookbook/in-presentation").copyRecursively(
            target = project.file(path = "cookbook/in-presentation"),
        )
        val presentation = project.file(path = "cookbook/in-presentation/build.gradle.kts")
        presentation.writeText(
            text =
                presentation.readText().replace(
                    oldValue = "project(\":cookbook:domain\")",
                    newValue = "project(\":samples:cookbook:domain\")",
                ),
        )
        project.write(path = "gradle/libs.versions.toml", text = cookbookCatalog(skill = skill))
        project.write(path = "samples/build.gradle.kts", text = "")
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { google(); mavenCentral() } }
                include(":samples", ":samples:cookbook")
                project(":samples:cookbook").projectDir = file("cookbook")
                file("cookbook").listFiles().orEmpty().filter { it.resolve("build.gradle.kts").isFile }.forEach {
                    include(":samples:cookbook:${'$'}{it.name}")
                    project(":samples:cookbook:${'$'}{it.name}").projectDir = it
                }
                """.trimIndent(),
        )
        project.write(
            path = "build.gradle.kts",
            text =
                """
                import knotary.buildlogic.KnotaryMode
                plugins { id("knotary.graph") }
                knotary { mode(KnotaryMode.LIBRARY) }
                """.trimIndent(),
        )
        project.gradle("verifySupermoduleGraph", ":samples:cookbook:wiring:gate").build()
    }

    @Test
    fun `the skill delivers every module that a core rule names`() {
        assumeKnotaryRepository()
        val included =
            INCLUDE.findAll(input = root.resolve(relative = "settings.gradle.kts").readText()).map { it.groupValues[1] }
        val named =
            root
                .resolve(relative = "packs/core/rules")
                .listFiles()
                .orEmpty()
                .flatMap { file -> NAMED.findAll(input = file.readText()).map { it.groupValues[1] }.toList() }
                .toSet()
        // every project writes its own :app
        val modules = included.filter { it in named && it != "app" }.toList()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()

        assertTrue(actual = modules.isNotEmpty(), message = "no module of Knotary's is named in a core rule")
        assertEquals(
            expected = emptyList(),
            actual = modules.filterNot { "`$it/`" in skill && "`include(\":$it\")`" in skill },
            message = "a core rule names these modules, but the skill neither copies nor includes them",
        )
    }

    @Test
    fun `the skill and README state the Kotlin 2_5_0 floor in new project, adoption and upgrade`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()
        val readme = root.resolve(relative = "README.md").readText()
        val sections =
            mapOf(
                "new project" to skill.substringAfter(delimiter = "## 1.").substringBefore(delimiter = "## 2."),
                "adoption" to skill.substringAfter(delimiter = "## 2.").substringBefore(delimiter = "## Upgrading"),
                "upgrade" to skill.substringAfter(delimiter = "## Upgrading"),
                "README requirements" to
                    readme.substringAfter(delimiter = "## Requirements").substringBefore(delimiter = "## Install"),
            )

        for ((where, text) in sections) {
            assertTrue(actual = "Kotlin 2.5.0 or later" in text, message = where)
        }
    }

    @Test
    fun `the skill copies the cookbook samples and the generated cookbook`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()

        assertEquals(
            expected = emptyList(),
            actual = listOf("cookbook/", "docs/cookbook.md").filterNot { "`$it`" in skill },
            message = "a new project gets the cookbook samples and the generated docs/cookbook.md",
        )
        assertEquals(
            expected = emptyList(),
            actual =
                listOf(element = "writeCookbook").filterNot {
                    "./gradlew $it" in skill
                },
            message = "the skill names the task that writes docs/cookbook.md",
        )
    }

    @Test
    fun `the skill copies tools and formal verification when selected`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()
        val scaffold = skill.substringBefore(delimiter = "Trim unselected pack wiring")
        val tools =
            root
                .resolve(relative = "tools")
                .listFiles()
                .orEmpty()
                .filter { it.isFile }

        assertTrue(actual = tools.isNotEmpty(), message = "no tools found")
        assertEquals(
            expected = emptyList(),
            actual = tools.map { "tools/${it.name}" }.filterNot { "`$it`" in scaffold },
            message = "the scaffold must copy each tool before trimming unselected packs",
        )
        assertTrue(actual = "`formal-verification/`" in scaffold, message = "formal-tla needs its module folder")
        assertTrue(
            actual = "`include(\":formal-verification\")`" in scaffold,
            message = "formal-tla needs its module included",
        )
    }

    @Test
    fun `the cookbook samples pass the graph in a project without compose-ui and with its own root`(
        @TempDir dir: File,
    ) {
        assumeKnotaryRepository()
        val project = TestProject(dir = dir)
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()
        copyCookbookWithoutPresentation(project = project)
        val properties = project.file(path = "gradle.properties")
        properties.writeText(
            text =
                properties.readText().replace(
                    oldValue = "knotary.package=knotary",
                    newValue = "knotary.package=org.acme",
                ),
        )
        project.write(path = "gradle/libs.versions.toml", text = cookbookCatalog(skill = skill))
        writeSampleSettings(project = project)
        writeSampleBuildFile(project = project, skill = skill)

        val result = project.gradle("verifySupermoduleGraph", ":cookbook:wiring:gate").build()

        val ran = setOf(TaskOutcome.SUCCESS, TaskOutcome.FROM_CACHE)
        for (task in listOf(":verifySupermoduleGraph", ":cookbook:wiring:gate", ":cookbook:wiring:compileKotlin")) {
            assertTrue(actual = result.task(task)?.outcome in ran, message = "$task: ${result.output}")
        }
    }

    private fun copyCookbookWithoutPresentation(project: TestProject) {
        val samples = root.resolve(relative = "cookbook")
        samples
            .walkTopDown()
            .onEnter { it.name != "build" }
            .filter { file ->
                file.isFile &&
                    !file.relativeTo(base = samples).invariantSeparatorsPath.startsWith(prefix = "in-presentation/")
            }.forEach { file ->
                val target = project.file(path = "cookbook/${file.relativeTo(base = samples).invariantSeparatorsPath}")
                target.parentFile.mkdirs()
                file.copyTo(target = target)
            }
    }

    private fun writeSampleSettings(project: TestProject) {
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement { repositories { google(); mavenCentral() } }

                rootDir
                    .resolve("cookbook")
                    .walkTopDown()
                    .onEnter { folder -> folder.name != "build" }
                    .filter { file -> file.isFile && file.name == "build.gradle.kts" }
                    .sortedBy { file -> file.path }
                    .forEach { buildFile ->
                        val sample =
                            buildFile.parentFile
                                .relativeTo(rootDir.resolve("cookbook"))
                                .invariantSeparatorsPath
                                .replace(oldValue = "/", newValue = ":")
                        include(":cookbook:${'$'}sample")
                    }
                """.trimIndent(),
        )
    }

    private fun writeSampleBuildFile(
        project: TestProject,
        skill: String,
    ) {
        val declarations =
            listOf(
                element =
                    """module(":cookbook") { tier(SupermoduleTier.APP); packageName("knotary.app"); sample() }""",
            ).filter { line -> line in skill }
        project.write(
            path = "build.gradle.kts",
            text =
                (
                    listOf("plugins { id(\"knotary.graph\") }", "", "knotary {") +
                        declarations.map { line -> "    $line" } +
                        "}"
                ).joinToString(separator = "\n") + "\n",
        )
    }

    /** Only the catalog entries that the skill names, plus the lint toolchain every sample needs. */
    private fun cookbookCatalog(skill: String): String {
        val versions = listOf("kotlin", "compose-multiplatform", "coroutines", "koin", "lifecycle", "detekt", "ktlint")
        val catalog = root.resolve(relative = "gradle/libs.versions.toml").readText()
        val versionLines =
            versions.map { name ->
                val found =
                    Regex(
                        pattern = """^${Regex.escape(literal = name)}\s*=\s*"([^"]+)"$""",
                        option = RegexOption.MULTILINE,
                    ).find(input = catalog)
                "$name = \"${found?.groupValues?.get(index = 1).orEmpty()}\""
            }
        val libraries =
            mapOf(
                "kotlinx-coroutines-core" to
                    """{ module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "coroutines" }""",
                "koin-core" to """{ module = "io.insert-koin:koin-core", version.ref = "koin" }""",
                "koin-compose-viewmodel" to
                    """{ module = "io.insert-koin:koin-compose-viewmodel", version.ref = "koin" }""",
                "lifecycle-viewmodel" to
                    """{ module = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel", version.ref = "lifecycle" }""",
                "lifecycle-viewmodel-compose" to
                    """{ module = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }""",
                "compose-runtime" to
                    """{ module = "org.jetbrains.compose.runtime:runtime", version.ref = "compose-multiplatform" }""",
                "compose-foundation" to
                    """{ module = "org.jetbrains.compose.foundation:foundation", version.ref = "compose-multiplatform" }""",
                "compose-ui" to
                    """{ module = "org.jetbrains.compose.ui:ui", version.ref = "compose-multiplatform" }""",
            )
        val libraryLines =
            listOf(element = "detekt-cli = { module = \"dev.detekt:detekt-cli\", version.ref = \"detekt\" }") +
                libraries.filterKeys { name -> "`$name`" in skill }.map { (name, line) -> "$name = $line" }
        val pluginLines =
            listOf(
                "kotlinJvm = { id = \"org.jetbrains.kotlin.jvm\" }",
                "knotary-lint = { id = \"knotary.lint\" }",
            ) +
                if ("`composeCompiler`" in skill) {
                    listOf(element = "composeCompiler = { id = \"org.jetbrains.kotlin.plugin.compose\" }")
                } else {
                    emptyList()
                }
        return listOf(
            "[versions]",
            versionLines.joinToString(separator = "\n"),
            "[libraries]",
            libraryLines.joinToString(separator = "\n"),
            "[plugins]",
            pluginLines.joinToString(separator = "\n"),
        ).joinToString(separator = "\n") + "\n"
    }

    @Test
    fun `GV-03 the skill names a project's generated-files list`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()

        assertTrue(actual = "config/knotary/generated-files.txt" in skill, message = skill)
        assertTrue(actual = "one `<file> <script>` per line" in skill, message = skill)
    }

    @Test
    fun `FV-04 the skill names a project's review-only checklist`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()

        assertTrue(actual = "config/knotary/review-checklist.txt" in skill, message = skill)
        assertTrue(actual = "Review-only checklist" in skill, message = skill)
    }

    @Test
    fun `the skill says Knotary-only self-tests skip in an adopter`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()

        assertTrue(actual = "run only in Knotary's repository" in skill, message = skill)
    }

    /** FV-05: the skill makes an adopter generate NOTICE from its own dependencies, after the build is wired. */
    @Test
    fun `FV-05 the skill generates NOTICE for a project's own dependencies`() {
        assumeKnotaryRepository()
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readText()

        val firstWrite = skill.indexOf(string = "`./gradlew writeNotice`")
        val wire = skill.indexOf(string = "Wire it in")
        assertTrue(actual = firstWrite >= 0, message = skill)
        assertTrue(actual = wire >= 0, message = skill)
        assertTrue(
            actual = firstWrite > wire,
            message = "the first writeNotice comes before 'Wire it in', so the task doesn't exist yet",
        )
        assertTrue(actual = "`NOTICE`" in skill, message = skill)
        assertTrue(actual = "FV-05" in skill, message = skill)
    }

    /** "Without `kmp`" in the skill: `:test-clock` on the JVM, with `kotlin("test")` for its users, runs its tests. */
    @Test
    fun `TS-01 the clock helpers pass their gate in a project without kmp`(
        @TempDir dir: File,
    ) {
        val project = lanes(dir = dir, ":test-clock")
        val properties = project.file(path = "gradle.properties")
        properties.writeText(text = properties.readText().replace(oldValue = "=knotary\n", newValue = "=org.acme\n"))
        project.write(
            path = "build.gradle.kts",
            text =
                """
                plugins { id("knotary.graph") }
                knotary { module(":test-clock") { tier(SupermoduleTier.TESTING); packageName("knotary.testclock") } }
                """.trimIndent(),
        )
        project.write(
            path = "test-clock/build.gradle.kts",
            text =
                JVM +
                    "tasks.test { useJUnitPlatform() }\n" +
                    "dependencies { implementation(kotlin(\"test\")) }\n",
        )
        for ((from, to) in mapOf("commonMain" to "main", "commonTest" to "test")) {
            root.resolve(relative = "test-clock/src/$from/kotlin").copyRecursively(
                target = project.file(path = "test-clock/src/$to/kotlin"),
            )
        }

        project.gradle("writeNotice").build()
        val result = project.gradle("gate").build()

        val ran = setOf(TaskOutcome.SUCCESS, TaskOutcome.FROM_CACHE)
        for (task in CLOCK_LANE) {
            assertTrue(actual = result.task(task)?.outcome in ran, message = "$task: ${result.output}")
        }
        val report = project.file(path = "test-clock/build/test-results/test/TEST-knotary.testclock.TestClockTest.xml")
        assertTrue(actual = report.isFile, message = result.output)
    }

    /** Runs only in Knotary's repository (`packs/` exists); there a missing file still fails the test. */
    private fun assumeKnotaryRepository() {
        Assumptions.assumeTrue(
            File(root, "packs").isDirectory,
            "runs only in Knotary's repository (packs/ exists)",
        )
    }

    private companion object {
        val INCLUDE: Regex = Regex(pattern = """^include\(":([\w-]+)"\)""", option = RegexOption.MULTILINE)
        val NAMED: Regex = Regex(pattern = """`:([\w-]+)`""")
        val CLOCK_LANE: List<String> =
            listOf(":verifySupermoduleGraph", ":test-clock:detekt", ":test-clock:ktlintCheck", ":test-clock:test")
    }
}
