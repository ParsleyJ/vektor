package knotary.buildlogic

import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryModeAliasesTest {
    @BeforeEach
    fun requiresLibraryPack() {
        assumeLibraryPack()
    }

    @Test
    fun `published lib cannot reexport an unpublished feature`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:lib-draw published")
        val modules =
            listOf(":lib-draw", ":feature-draw").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":lib-draw",
                toPath = ":feature-draw",
                configuration = "api",
                isApi = true,
                isTest = false,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "KM-03:") })
        val published = declarations.lines + ModuleDeclaration(path = ":feature-draw", isPublished = true)
        val both = ModuleDeclarations(lines = published)
        val validModules = modules.map { SupermoduleClassifier.classify(path = it.path, declarations = both) }
        val validReport =
            SupermoduleGraphValidator.validate(
                modules = validModules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = both,
            )
        assertEquals(expected = emptyList(), actual = validReport.violations)
    }

    @Test
    fun `library tiers cannot be assigned to unrelated module names`() {
        val declarations =
            ModuleDeclarations.parse(text = ": mode=library\n:ordinary tier=sample\n:other tier=lib")
        val modules =
            listOf(":ordinary", ":other").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = 2, actual = report.violations.count { it.startsWith(prefix = "SM-01:") })
    }
}
