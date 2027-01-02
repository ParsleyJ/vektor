package knotary.architecture

import knotary.buildlogic.rules.Lane
import knotary.buildlogic.rules.Rule
import knotary.buildlogic.rules.RuleFile
import knotary.buildlogic.rules.Section
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * TS-03: every rule whose check names a mechanism (Konsist, `build-logic`, Detekt, `:architecture-tests`,
 * `gate.sh`, `explicitApi`) has at least one planted test whose name starts with `TS-03 ` and names the rule ID.
 */
class Ts03CoverageTest {
    private val repoRoot: File = locateRepoRoot()

    @Test
    fun `TS-03 TS-03 every rule a mechanism checks has a planted case that names it`() {
        val missing =
            missingPlantedCases(
                rules = knotaryRules.values.flatten() + projectRules(loader = loader),
                planted = plantedIds(files = testFiles()),
            )
        assertEquals(
            expected = emptyList(),
            actual = missing,
            message =
                "TS-03: every rule whose check names a mechanism needs a test named `TS-03 <ID> …` " +
                    "in architecture-tests/src/test or build-logic/src/test; missing: $missing",
        )
    }

    @Test
    fun `TS-03 TS-03 flags a checked rule with no planted case and passes one that has it`(
        @TempDir dir: File,
    ) {
        val checked = fixtureId(number = "01")
        val planted = fixtureId(number = "02")
        val gated = fixtureId(number = "03")
        val reviewed = fixtureId(number = "04")
        val rules =
            listOf(
                ruleFileWith(name = "checked", id = checked, check = "Konsist."),
                ruleFileWith(name = "planted", id = planted, check = "Detekt."),
                ruleFileWith(name = "gated", id = gated, check = "`./gate.sh`."),
                ruleFileWith(name = "reviewed", id = reviewed, check = "Review"),
            )
        val tests =
            File(dir, "Tests.kt").apply {
                writeText(
                    text =
                        "class T {\n" +
                            "    @Test\n" +
                            "    fun `TS-03 $planted $gated catches it`() = Unit\n" +
                            "    @Test\n" +
                            "    fun `TS-03 $planted catches it again`() = Unit\n" +
                            "}\n",
                )
            }
        assertEquals(
            expected = listOf(element = checked),
            actual = missingPlantedCases(rules = rules, planted = plantedIds(files = listOf(element = tests))),
        )
    }

    @Test
    fun `TS-03 TS-03 a name inside a string or a comment plants nothing`(
        @TempDir dir: File,
    ) {
        val checked = fixtureId(number = "05")
        val hidden = fixtureId(number = "06")
        val rules = listOf(element = ruleFileWith(name = "checked", id = checked, check = "Konsist."))
        val tests =
            File(dir, "Tests.kt").apply {
                writeText(
                    text =
                        "val lie = \"fun `TS-03 $checked catches it`()\"\n" +
                            "// fun `TS-03 $checked catches it`()\n" +
                            "class T {\n" +
                            "    @Test\n" +
                            "    fun `TS-03 $hidden catches it`() = Unit\n" +
                            "}\n",
                )
            }
        assertEquals(
            expected = listOf(element = checked),
            actual = missingPlantedCases(rules = rules, planted = plantedIds(files = listOf(element = tests))),
        )
    }

    /** The Kotlin files of the two test source sets whose test names count as planted cases. */
    private fun testFiles(): List<File> =
        listOf("architecture-tests/src/test", "build-logic/src/test")
            .map { File(repoRoot, it) }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }

    /**
     * The rule IDs that a test name carries: every test whose name starts with `TS-03 `, and every ID
     * in what follows that token. Strings and comments are blanked, so a fixture inside one plants nothing.
     */
    private fun plantedIds(files: List<File>): Set<String> =
        files
            .flatMap { file ->
                TEST_NAME
                    .findAll(input = Blank.strip(source = file.readText(), keepNames = true))
                    .map { it.groupValues[1] }
                    .toList()
            }.flatMap { name -> ID.findAll(input = name).map { it.groupValues[1] }.toList() }
            .toSet()

    /** The IDs of the rules a mechanism checks that no planted test name carries. */
    private fun missingPlantedCases(
        rules: List<RuleFile>,
        planted: Set<String>,
    ): List<String> =
        rules
            .flatMap { it.sections }
            .flatMap { it.rules }
            .filter { mechanismChecked(check = it.check) && it.id !in planted }
            .map { it.id }
            .sorted()

    /** Whether [check] names a mechanism that a planted test can make fail. */
    private fun mechanismChecked(check: String): Boolean =
        TOOL.containsMatchIn(input = check) ||
            ":architecture-tests" in check ||
            "gate.sh" in check ||
            "explicitApi" in check

    private companion object {
        val TOOL: Regex = Regex(pattern = """\b(Konsist|build-logic|Detekt)\b""")
        val TEST_NAME: Regex = Regex(pattern = "`TS-03 ([^`]+)`")
        val ID: Regex = Regex(pattern = """\b([A-Z]+-\d+)\b""")
    }
}

private val loader: ClassLoader = Ts03CoverageTest::class.java.classLoader

private fun ruleFileWith(
    name: String,
    id: String,
    check: String = "Review",
    lane: Lane = Lane.Repo,
): RuleFile =
    RuleFile(
        name = name,
        title = "Fixture",
        sections =
            listOf(
                element =
                    Section(
                        rules =
                            listOf(
                                element =
                                    Rule(
                                        id = id,
                                        title = "Fixture rule",
                                        statement = listOf(element = "Do the thing."),
                                        why = "It helps.",
                                        check = check,
                                        lane = lane,
                                        fix = "Do it.",
                                    ),
                            ),
                    ),
            ),
    )
