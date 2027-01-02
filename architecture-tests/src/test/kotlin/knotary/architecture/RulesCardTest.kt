package knotary.architecture

import knotary.buildlogic.rules.Lane
import knotary.buildlogic.rules.cardLimits
import knotary.buildlogic.rules.cardWithinLineLimit
import knotary.buildlogic.rules.expectedRuleFiles
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import knotary.buildlogic.rules.renderCard
import knotary.buildlogic.rules.staleRuleFiles
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RulesCardTest {
    @Test
    fun `TS-03 GV-02 adoption and writer guidance name the generated card`() {
        val root = locateRepoRoot()
        assumeKnotaryRepository(root = root)
        val paths =
            listOf(
                "skills/knotary/SKILL.md",
                "architecture-tests/build.gradle.kts",
                "build-logic/src/shared/kotlin/knotary/buildlogic/rules/WriteRules.kt",
            )
        for (path in paths) {
            assertTrue(actual = "generated/rules-card.md" in File(root, path).readText(), message = path)
        }
    }

    @Test
    fun `TS-03 GV-02 missing card reaches the staleness check`() {
        val script = File(locateRepoRoot(), "architecture-tests/build.gradle.kts").readText()
        val testTask = script.substringAfter(delimiter = "tasks.test {").substringBefore(delimiter = "\n}")
        assertTrue(
            actual = "inputs.file" !in testTask,
            message = "Gradle must not reject a missing card before the test",
        )
        assertTrue(actual = "dependsOn(\"detektRules\")" in testTask)
    }

    @Test
    fun `TS-03 FV-06 lane table commands use the lane definitions`() {
        val source =
            File(
                locateRepoRoot(),
                "build-logic/src/shared/kotlin/knotary/buildlogic/rules/Verification.kt",
            ).readText()
        val table = source.substringAfter(delimiter = "heading = \"Check Lanes").substringBefore(delimiter = "rules =")
        for (lane in Lane.entries) {
            val reference = "\${Lane.${lane.name}.command}"
            assertTrue(actual = reference in table, message = "${lane.name} table command must use $reference")
        }
        val rows =
            knotaryRules
                .getValue(key = "core")
                .flatMap { it.sections }
                .first { it.heading == "Check Lanes (`FV-06`)" }
                .table
                ?.rows
                .orEmpty()
        assertEquals(expected = emptySet(), actual = wrongLaneCommands(rows = rows))
        val changed =
            rows.map { row ->
                if (row.first() ==
                    "`module`"
                ) {
                    row.toMutableList().apply { set(index = 2, element = "`changed`") }
                } else {
                    row
                }
            }
        assertEquals(expected = setOf(element = Lane.Module), actual = wrongLaneCommands(rows = changed))
    }

    @Test
    fun `TS-03 GV-02 agent guidance must name the rules card`() {
        assertTrue(actual = !namesRulesCard(text = "Read the rules."))
        assertTrue(actual = namesRulesCard(text = "Start with generated/rules-card.md."))
        assertTrue(actual = namesRulesCard(text = File(locateRepoRoot(), "AGENTS.md").readText()))
    }

    @Test
    fun `TS-03 GV-02 a stale rules card is reported and a fresh card passes`(
        @TempDir dir: File,
    ) {
        val expected =
            expectedRuleFiles(knotary = emptyMap(), project = emptyList(), hasPacks = false, limits = emptyList())
        val card = "generated/rules-card.md"
        assertTrue(actual = card in expected, message = "GV-02: the registry must generate the rules card")
        for (entry in expected) {
            File(dir, entry.key).apply { parentFile.mkdirs() }.writeText(text = entry.value)
        }
        assertEquals(expected = emptyList(), actual = staleRuleFiles(root = dir, expected = expected))
        File(dir, card).appendText(text = "stale\n")
        assertEquals(expected = listOf(element = card), actual = staleRuleFiles(root = dir, expected = expected))
    }

    @Test
    fun `GV-02 the committed card covers every checked rule exactly once`() {
        val project = projectRules(loader = javaClass.classLoader)
        val rules = (knotaryRules.values.flatten() + project).flatMap { it.sections }.flatMap { it.rules }
        val checked = rules.filter { it.check != "Review" }.map { it.id }.toSet()
        val card = File(locateRepoRoot(), "generated/rules-card.md").readText()
        assertEquals(expected = emptySet(), actual = badCoverage(card = card, ids = checked))
    }

    @Test
    fun `GV-02 a card includes project rules but no absent pack`() {
        val project =
            knotaryRules.getValue(key = "core").first().copy(name = "own", title = "Project")
        val card =
            expectedRuleFiles(
                knotary = emptyMap(),
                project = listOf(element = project),
                hasPacks = false,
                limits = emptyList(),
            ).getValue(key = "generated/rules-card.md")
        val id =
            project.sections
                .flatMap { it.rules }
                .first { it.check != "Review" }
                .id
        assertTrue(actual = id in card)
        assertTrue(actual = "pack-kmp.md" !in card)
    }

    @Test
    fun `TS-03 GV-02 coverage accepts punctuation in project titles`() {
        val first = fixtureId(number = "01")
        val second = fixtureId(number = "02")
        assertEquals(
            expected = emptySet(),
            actual =
                badCoverage(
                    card = "own.md: $first Secrets — at rest; $second Keys\n",
                    ids = setOf(first, second),
                ),
        )
    }

    @Test
    fun `TS-03 GV-02 checked rule coverage rejects missing and repeated IDs`() {
        val first = fixtureId(number = "01")
        val second = fixtureId(number = "02")
        val ids = setOf(first, second)
        val clean = "$first First — fix\none.md: $second Second\n"
        assertEquals(expected = emptySet(), actual = badCoverage(card = clean, ids = ids))
        assertEquals(
            expected = setOf(first, second),
            actual = badCoverage(card = "one.md: $first A; $first A\n", ids = ids),
        )
    }

    @Test
    fun `TS-03 GV-02 the rules card line limit rejects an oversized card`() {
        assertTrue(actual = cardWithinLineLimit(card = List(size = 60) { "line" }.joinToString(separator = "\n")))
        assertTrue(actual = !cardWithinLineLimit(card = List(size = 61) { "line" }.joinToString(separator = "\n")))
        val card = File(locateRepoRoot(), "generated/rules-card.md")
        assertTrue(actual = card.isFile && cardWithinLineLimit(card = card.readText()))
    }

    @Test
    fun `TS-03 FV-06 the card lists every lane command`() {
        val card = renderCard(files = emptyList(), limits = emptyList())
        for (lane in Lane.entries) {
            assertTrue(actual = "${lane.name.lowercase()}: `${lane.command}`" in card)
        }
    }

    @Test
    fun `TS-03 K-18 generated and committed cards include active LongMethod limits`() {
        val root = locateRepoRoot()
        val limits = File(root, knotary.buildlogic.rules.DETEKT_RULES_PATH).readLines()
        val cards =
            listOf(
                renderCard(files = emptyList(), limits = limits),
                File(root, "generated/rules-card.md").readText(),
            )
        for (card in cards) {
            assertTrue(
                actual =
                    card.lines().any {
                        it.startsWith(prefix = "Size and complexity:") &&
                            "LongMethod allowedLines=" in it
                    },
                message = "K-18: missing LongMethod limit",
            )
        }
    }

    @Test
    fun `TS-03 K-18 card limits come from active detekt rules`() {
        val active = listOf("complexity LongMethod K-18 allowedLines=60", "style MagicNumber K-07")
        assertEquals(expected = listOf(element = "LongMethod allowedLines=60"), actual = cardLimits(lines = active))
        assertEquals(expected = emptyList(), actual = cardLimits(lines = listOf(element = "style MagicNumber K-07")))
    }

    @Test
    fun `TS-03 GV-02 frequent checked rules have fixes before the file index`() {
        val card = renderCard(files = knotaryRules.values.flatten(), limits = emptyList())
        val lines = card.lines()
        val magic = lines.indexOfFirst { it.startsWith(prefix = "K-07 ") }
        val named = lines.indexOfFirst { it.startsWith(prefix = "K-03 ") }
        val braces = lines.indexOfFirst { it.startsWith(prefix = "K-10 ") }
        assertTrue(actual = magic >= 0 && named > magic && braces > named, message = card)
        for (id in listOf("K-07", "K-03", "K-10")) {
            assertEquals(expected = 1, actual = Regex(pattern = """\b$id\b""").findAll(input = card).count())
        }
    }
}

private fun namesRulesCard(text: String): Boolean = "generated/rules-card.md" in text

private fun wrongLaneCommands(rows: List<List<String>>): Set<Lane> =
    Lane.entries
        .filter { lane ->
            rows.none { row -> row.firstOrNull() == "`${lane.name.lowercase()}`" && "`${lane.command}`" in row[2] }
        }.toSet()

private fun badCoverage(
    card: String,
    ids: Set<String>,
): Set<String> {
    val entries =
        card.lines().filter { ".md: " in it || " — " in it }.flatMap { line ->
            val index = Regex(pattern = """^[^ :]+\.md: """).find(input = line)
            val entries =
                if (index != null) {
                    line.substring(startIndex = index.range.last + 1)
                } else {
                    line.substringBefore(delimiter = " — ")
                }
            entries.split("; ").map { it.substringBefore(delimiter = " ") }
        }
    return ids.filter { id -> entries.count { it == id } != 1 }.toSet()
}
