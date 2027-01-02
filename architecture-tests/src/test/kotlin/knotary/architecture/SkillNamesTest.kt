package knotary.architecture

import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import knotary.buildlogic.rules.ruleIds
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkillNamesTest {
    @Test
    fun `skills cite registered rule IDs`() {
        val known =
            (knotaryRules.values.flatten() + projectRules(loader = javaClass.classLoader))
                .flatMap(transform = ::ruleIds)
                .toSet()
        val root = locateRepoRoot()
        val skills = skillFiles(root = root)
        assertSkillScope(root = root, skills = skills)
        val unknown =
            skills.flatMap { file ->
                unknownSkillRules(text = file.readText(), known = known).map { file to it }
            }
        assertTrue(actual = unknown.isEmpty(), message = "Unknown rule IDs in skills: $unknown")
    }

    @Test
    fun `skills name existing packs`() {
        val root = locateRepoRoot()
        val skills = skillFiles(root = root)
        assertSkillScope(root = root, skills = skills)
        val unknown =
            skills.flatMap { file ->
                unknownSkillPacks(text = file.readText(), root = root).map { file to it }
            }
        assertTrue(actual = unknown.isEmpty(), message = "Unknown packs in skills: $unknown")
    }

    @Test
    fun `skills name registered scoped tasks`() {
        val root = locateRepoRoot()
        val sources =
            File(root, "build-logic/src/main")
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .map { it.readText() }
                .toList() + File(root, "architecture-tests/build.gradle.kts").readText()
        val projects = skillProjects(root = root)
        val skills = skillFiles(root = root)
        assertSkillScope(root = root, skills = skills)
        val unknown =
            skills.flatMap { file ->
                unknownSkillTasks(text = file.readText(), sources = sources, projects = projects).map { file to it }
            }
        assertTrue(actual = unknown.isEmpty(), message = "Unknown tasks in skills: $unknown")
    }

    @Test
    fun `TS-03 a scoped name passes as a project of the settings or a task, and fails otherwise`(
        @TempDir root: File,
    ) {
        File(root, "settings.gradle.kts").writeText(
            text =
                "include(\":app\")\n" +
                    "include(\":feature-list:in-presentation\")\n" +
                    "rootDir.resolve(\"cookbook\").walkTopDown().forEach { include(\":cookbook:${'$'}sample\") }\n",
        )
        File(root, "cookbook/in-presentation").mkdirs()
        File(root, "cookbook/in-presentation/build.gradle.kts").writeText(text = "// sample\n")
        val projects = skillProjects(root = root)
        assertEquals(
            expected = setOf(":app", ":feature-list:in-presentation", ":cookbook:in-presentation"),
            actual = projects,
        )
        val source = """tasks.register("gate") { }"""
        assertEquals(
            expected = listOf(":cookbook:nowhere", ":nowhere:at-all:gate"),
            actual =
                unknownSkillTasks(
                    text =
                        "`:app:gate` `:cookbook:in-presentation` `:x:gate` `:<m>:gate` " +
                            "`:cookbook:nowhere` `:nowhere:at-all:gate`",
                    sources = listOf(element = source),
                    projects = projects,
                ),
        )
    }

    @Test
    fun `TS-03 a library cookbook loop maps samples under samples cookbook`(
        @TempDir root: File,
    ) {
        File(root, "settings.gradle.kts").writeText(
            text =
                """
                include(":app")
                file("cookbook").listFiles().orEmpty().filter { it.resolve("build.gradle.kts").isFile }.forEach {
                    include(":samples:cookbook:${'$'}{it.name}")
                    project(":samples:cookbook:${'$'}{it.name}").projectDir = it
                }
                """.trimIndent(),
        )
        File(root, "cookbook/in-presentation").mkdirs()
        File(root, "cookbook/in-presentation/build.gradle.kts").writeText(text = "// sample\n")
        val projects = skillProjects(root = root)
        assertEquals(
            expected = setOf(":app", ":samples:cookbook:in-presentation"),
            actual = projects,
        )
        assertEquals(
            expected = listOf(element = ":samples:cookbook:nowhere"),
            actual =
                unknownSkillTasks(
                    text =
                        "`:cookbook:in-presentation` `:samples:cookbook:in-presentation` " +
                            "`:samples:cookbook:nowhere`",
                    sources = listOf(element = """tasks.register("gate") { }"""),
                    projects = projects,
                ),
        )
    }

    @Test
    fun `TS-03 the project before a task must be known, with placeholders`() {
        val source = """tasks.register("gate") { }"""
        assertEquals(
            expected = listOf(element = ":nowhere:at-all:gate"),
            actual =
                unknownSkillTasks(
                    text = "`:app:gate` `:x:gate` `:<m>:gate` `:x:sub:gate` `:nowhere:at-all:gate`",
                    sources = listOf(element = source),
                    projects = setOf(element = ":app"),
                ),
        )
    }

    @Test
    fun `TS-03 tasks after gradlew in backticks and code blocks are checked`() {
        val source = """tasks.register("gate") { }; tasks.register("fix") { }"""
        val text =
            """
            Run `./gradlew gate` and `./gradlew gaet`.
            ```bash
            ./gradlew gate --continue
            ./gradlew :x:gate
            ./gradlew -p build-logic fix
            ./gradlew :x:gaet
            ./gradlew -p build-logic gaet
            ```
            """.trimIndent()
        assertEquals(
            expected = listOf("gaet", ":x:gaet"),
            actual = unknownSkillTasks(text = text, sources = listOf(element = source)),
        )
    }

    @Test
    fun `skills name existing paths`() {
        val root = locateRepoRoot()
        val skills = skillFiles(root = root)
        assertSkillScope(root = root, skills = skills)
        val unknown =
            skills.flatMap { file ->
                unknownSkillPaths(text = file.readText(), root = root).map { file to it }
            }
        assertTrue(actual = unknown.isEmpty(), message = "Unknown paths in skills: $unknown")
    }

    @Test
    fun `skill files come from both skill folders`(
        @TempDir root: File,
    ) {
        File(root, "skills/one").mkdirs()
        File(root, "skills/one/SKILL.md").writeText(text = "one")
        File(root, ".claude/skills/two").mkdirs()
        File(root, ".claude/skills/two/SKILL.md").writeText(text = "two")
        assertEquals(
            expected = listOf("one", "two"),
            actual = skillFiles(root = root).map { file -> file.parentFile.name }.sorted(),
        )
    }

    @Test
    fun `skills-lock json skips only installed skills under dot claude`(
        @TempDir root: File,
    ) {
        val paths =
            listOf(
                "skills/knotary/SKILL.md",
                ".claude/skills/knotary/SKILL.md",
                ".claude/skills/own/SKILL.md",
            )
        for (path in paths) {
            File(root, path).apply { parentFile.mkdirs() }.writeText(text = "skill")
        }
        File(root, "skills-lock.json").writeText(
            text =
                """
                {
                  "skills": {
                    "knotary": {
                      "commit": "e2e398c",
                      "computedHash": "419610",
                      "skillPath": "skills/knotary/SKILL.md",
                      "source": "ParsleyJ/knotary"
                    }
                  },
                  "version": 2
                }
                """.trimIndent(),
        )

        assertEquals(expected = setOf(element = "knotary"), actual = installedSkills(root = root))
        assertEquals(
            expected = listOf("knotary", "own"),
            actual = skillFiles(root = root).map { file -> file.parentFile.name }.sorted(),
        )
    }

    @Test
    fun `TS-03 known placeholder folders pass and unknown ones fail`(
        @TempDir root: File,
    ) {
        val text =
            "`<project>/build-logic/convention/build.gradle.kts` `<out>/index.html` " +
                "`<elsewhere>/index.html` `docs/nowhere.md`"
        assertEquals(
            expected = listOf("<elsewhere>/index.html", "docs/nowhere.md"),
            actual = unknownSkillPaths(text = text, root = root),
        )
    }

    @Test
    fun `TS-03 unknown backticked rule IDs fail and registered IDs pass`() {
        assertEquals(
            expected = listOf(element = "LP-97"),
            actual = unknownSkillRules(text = "`ST-01` and `LP-97`; LP-96", known = setOf(element = "ST-01")),
        )
        assertEquals(
            expected = emptyList(),
            actual = unknownSkillRules(text = "Use `ST-01`.", known = setOf(element = "ST-01")),
        )
    }

    @Test
    fun `TS-03 task names come from plugin registrations`() {
        val source = """tasks.register("gate") { }; tasks.register<Test>(name = "triggers") { }"""
        assertEquals(
            expected = listOf(element = ":x:gaet"),
            actual = unknownSkillTasks(text = "`:x:gate` `:x:triggers` `:x:gaet`", sources = listOf(element = source)),
        )
        assertEquals(
            expected = emptyList(),
            actual = unknownSkillTasks(text = "`:x:gate`", sources = listOf(element = source)),
        )
    }

    @Test
    fun `task registrations can name a constant`() {
        val source = """const val TRIGGERS = "triggers"; tasks.register<Test>(name = TRIGGERS) { }"""
        assertEquals(
            expected = emptyList(),
            actual = unknownSkillTasks(text = "`:x:triggers`", sources = listOf(element = source)),
        )
    }

    @Test
    fun `TS-03 nonexistent paths fail and existing paths pass`(
        @TempDir root: File,
    ) {
        File(root, "docs").mkdirs()
        File(root, "docs/existing.md").writeText(text = "example")
        assertEquals(
            expected = listOf(element = "docs/nowhere.md"),
            actual = unknownSkillPaths(text = "`docs/existing.md` `docs/nowhere.md`", root = root),
        )
        assertEquals(expected = emptyList(), actual = unknownSkillPaths(text = "`docs/existing.md`", root = root))
    }

    @Test
    fun `paths include bare filenames and directory paths`(
        @TempDir root: File,
    ) {
        File(root, "docs").mkdirs()
        File(root, "docs/existing.md").writeText(text = "example")
        assertEquals(
            expected = listOf("missing.txt", "absent/"),
            actual = unknownSkillPaths(text = "`existing.md` `docs/` `missing.txt` `absent/`", root = root),
        )
    }

    @Test
    fun `module-relative paths resolve within the repository`(
        @TempDir root: File,
    ) {
        File(root, "feature/src/test").mkdirs()
        assertEquals(
            expected = emptyList(),
            actual = unknownSkillPaths(text = "`src/test`", root = root),
        )
    }

    @Test
    fun `TS-03 unknown packs fail and existing packs pass`(
        @TempDir root: File,
    ) {
        File(root, "packs/kmp").mkdirs()
        assertEquals(
            expected = listOf(element = "kmpp"),
            actual = unknownSkillPacks(text = "pack `kmp` and pack `kmpp`", root = root),
        )
        assertEquals(expected = emptyList(), actual = unknownSkillPacks(text = "pack `kmp`", root = root))
    }
}
