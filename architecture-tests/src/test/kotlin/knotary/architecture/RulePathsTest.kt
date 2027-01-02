package knotary.architecture

import knotary.buildlogic.rules.ProjectRules
import knotary.buildlogic.rules.RuleFile
import knotary.buildlogic.rules.expectedRuleFiles
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import knotary.buildlogic.rules.ruleIds
import knotary.buildlogic.rules.rulePath
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URL
import java.net.URLClassLoader
import java.util.Collections
import java.util.Enumeration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A second project's rules, distinct from [FixtureProjectRules] so a test can tell which service answered. */
class OtherFixtureProjectRules : ProjectRules {
    override val files: List<RuleFile> = listOf(element = RuleFile(name = "other", title = "Other"))
}

class RulePathsTest {
    @Test
    fun `TS-03 GV-02 project rules come from a services file`(
        @TempDir dir: File,
    ) {
        val loader = WithoutProjectRules(parent = javaClass.classLoader)
        assertEquals(expected = emptyList(), actual = projectRules(loader = loader))
        File(dir, PROJECT_RULES_SERVICE)
            .apply { parentFile.mkdirs() }
            .writeText(text = FixtureProjectRules::class.java.name)
        val files = URLClassLoader(arrayOf(dir.toURI().toURL()), loader).use { projectRules(loader = it) }
        assertEquals(expected = FixtureProjectRules().files, actual = files)
        assertEquals(
            expected = setOf(".claude/rules/project-fixture.md", "generated/rules-card.md"),
            actual =
                expectedRuleFiles(
                    knotary = emptyMap(),
                    project = files,
                    hasPacks = false,
                    limits = emptyList(),
                ).keys,
        )
    }

    @Test
    fun `TS-03 GV-02 project rules already on the classpath do not hide the fixture service`(
        @TempDir dir: File,
    ) {
        val projectDir = File(dir, "project").apply { mkdirs() }
        File(projectDir, PROJECT_RULES_SERVICE)
            .apply { parentFile.mkdirs() }
            .writeText(text = FixtureProjectRules::class.java.name)
        val projectLoader =
            URLClassLoader(
                arrayOf(projectDir.toURI().toURL()),
                WithoutProjectRules(parent = javaClass.classLoader),
            )
        assertEquals(expected = FixtureProjectRules().files, actual = projectRules(loader = projectLoader))
        val fixtureDir = File(dir, "fixture").apply { mkdirs() }
        File(fixtureDir, PROJECT_RULES_SERVICE)
            .apply { parentFile.mkdirs() }
            .writeText(text = OtherFixtureProjectRules::class.java.name)

        val files =
            URLClassLoader(arrayOf(fixtureDir.toURI().toURL()), WithoutProjectRules(parent = projectLoader))
                .use { projectRules(loader = it) }

        assertEquals(expected = OtherFixtureProjectRules().files, actual = files)
    }

    private class WithoutProjectRules(
        parent: ClassLoader,
    ) : ClassLoader(parent) {
        override fun getResources(name: String): Enumeration<URL> =
            if (name == PROJECT_RULES_SERVICE) {
                Collections.emptyEnumeration()
            } else {
                super.getResources(name)
            }
    }

    @Test
    fun `TS-03 GV-02 rule paths include pack and project rules`(
        @TempDir dir: File,
    ) {
        val loader = javaClass.classLoader
        File(dir, "META-INF/services/${ProjectRules::class.java.name}")
            .apply { parentFile.mkdirs() }
            .writeText(text = FixtureProjectRules::class.java.name)
        URLClassLoader(arrayOf(dir.toURI().toURL()), loader).use { projectLoader ->
            assertEquals(
                expected = ".claude/rules/pack-compose-ui.md",
                actual = rulePath(id = "UI-01", loader = projectLoader),
            )
            val projectId = ruleIds(file = FixtureProjectRules().files.single()).single()
            assertEquals(
                expected = ".claude/rules/project-fixture.md",
                actual = rulePath(id = projectId, loader = projectLoader),
            )
            assertEquals(expected = null, actual = rulePath(id = "LP-9998", loader = projectLoader))
            for (id in knotaryRules.values.flatten().flatMap(transform = ::ruleIds)) {
                val path = rulePath(id = id, loader = projectLoader)
                assertTrue(actual = path != null && File(locateRepoRoot(), path).isFile, message = id)
            }
        }
    }

    private companion object {
        val PROJECT_RULES_SERVICE: String = "META-INF/services/${ProjectRules::class.java.name}"
    }
}
