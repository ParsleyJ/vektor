package knotary.architecture

import knotary.buildlogic.rules.Lane
import knotary.buildlogic.rules.ProjectRules
import knotary.buildlogic.rules.Rule
import knotary.buildlogic.rules.RuleFile
import knotary.buildlogic.rules.Section
import knotary.buildlogic.rules.expectedRuleFiles
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.prefixCollisions
import knotary.buildlogic.rules.projectRules
import knotary.buildlogic.rules.ruleIds
import knotary.buildlogic.rules.staleRuleFiles
import knotary.buildlogic.rules.unlistedPrefixes
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RulebookIntegrityTest {
    private val repoRoot: File = locateRepoRoot()

    @Test
    fun `cookbook conventions are examples rather than registered rules`() {
        val ids =
            knotaryRules.values
                .flatten()
                .flatMap(transform = ::ruleIds)
                .toSet()
        assertTrue(actual = "ST-01" in ids)
        assertTrue(actual = setOf("CB-01", "CB-02", "UI-04").intersect(other = ids).isEmpty())
    }

    @Test
    fun `GV-02 every file in claude rules is routed in AGENTS md and written by the registry`() {
        val rulesDir = File(repoRoot, ".claude/rules")
        val ruleFiles =
            rulesDir
                .listFiles { f -> f.isFile && f.extension == "md" }
                .orEmpty()
                .sortedBy { it.name }
        assertTrue(actual = ruleFiles.isNotEmpty(), message = "FV-04: Expected non-empty .claude/rules directory")

        val agentsText = File(repoRoot, "AGENTS.md").readText()
        val missing = ruleFiles.map { it.name }.filterNot { ".claude/rules/$it" in agentsText }
        assertTrue(
            actual = missing.isEmpty(),
            message = "GV-02: Every rule file in .claude/rules/ must be routed in AGENTS.md. Missing: $missing",
        )
        val expected =
            expectedRuleFiles(
                knotary = knotaryRules,
                project = projectRules(loader = loader),
                hasPacks = File(repoRoot, "packs").isDirectory,
                limits = File(repoRoot, knotary.buildlogic.rules.DETEKT_RULES_PATH).readLines(),
            )
        assertEquals(
            expected = emptyList(),
            actual = staleRuleFiles(root = repoRoot, expected = expected),
            message = "GV-02: these rule files differ from what the registry writes; run ./gradlew writeRules",
        )
    }

    @Test
    fun `TS-03 GV-02 staleness check flags a changed, a missing and an extra rule file and passes fresh ones`(
        @TempDir dir: File,
    ) {
        val expected =
            expectedRuleFiles(
                knotary = mapOf(pair = "core" to listOf(element = ruleFileWith(name = "alpha", id = "AA-01"))),
                project = listOf(element = ruleFileWith(name = "beta", id = "PU-01")),
                hasPacks = true,
                limits = emptyList(),
            )
        for (entry in expected) {
            File(dir, entry.key).apply { parentFile.mkdirs() }.writeText(text = entry.value)
        }
        assertEquals(expected = emptyList(), actual = staleRuleFiles(root = dir, expected = expected))

        File(dir, ".claude/rules/alpha.md").appendText(text = "- edited by hand\n")
        File(dir, "packs/core/rules/alpha.md").delete()
        File(dir, ".claude/rules/notes.md").writeText(text = "# Notes\n")
        assertEquals(
            expected = listOf(".claude/rules/alpha.md", ".claude/rules/notes.md", "packs/core/rules/alpha.md"),
            actual = staleRuleFiles(root = dir, expected = expected),
        )
    }

    @Test
    fun `TS-03 GV-02 a project rule takes a prefix that Knotary does not use, also one of a pack left out`() {
        assertEquals(
            expected = emptyList(),
            actual = prefixCollisions(project = projectRules(loader = loader)),
            message = "GV-02: these project rules take a prefix of Knotary's; give them one of their own",
        )
        assertEquals(
            expected = listOf("SM-90", "UI-10"),
            actual =
                prefixCollisions(
                    project =
                        listOf(
                            ruleFileWith(name = "own", id = "SM-90"),
                            ruleFileWith(name = "screens", id = "UI-10"),
                        ),
                ),
        )
        assertEquals(
            expected = emptyList(),
            actual = prefixCollisions(project = listOf(element = ruleFileWith(name = "own", id = "PU-01"))),
        )
    }

    @Test
    fun `TS-03 GV-02 the list of Knotary's prefixes holds every prefix of the registry`() {
        assertEquals(
            expected = emptySet(),
            actual = unlistedPrefixes(knotary = knotaryRules.values.flatten()),
            message = "GV-02: add these prefixes to knotaryPrefixes",
        )
        assertEquals(
            expected = setOf(element = "ZZ"),
            actual = unlistedPrefixes(knotary = listOf(element = ruleFileWith(name = "new", id = "ZZ-01"))),
        )
    }

    @Test
    fun `TS-03 GV-02 two project rule files with the same name fail and different names pass`() {
        val security = ruleFileWith(name = "security", id = "PU-01")
        assertFailsWith<IllegalArgumentException> {
            expectedRuleFiles(
                knotary = emptyMap(),
                project = listOf(security, ruleFileWith(name = "security", id = "PU-02")),
                hasPacks = false,
                limits = emptyList(),
            )
        }
        assertEquals(
            expected =
                setOf(
                    ".claude/rules/project-security.md",
                    ".claude/rules/project-storage.md",
                    "generated/rules-card.md",
                ),
            actual =
                expectedRuleFiles(
                    knotary = emptyMap(),
                    project = listOf(security, ruleFileWith(name = "storage", id = "PU-02")),
                    hasPacks = false,
                    limits = emptyList(),
                ).keys,
        )
    }

    @Test
    fun `TS-03 GV-02 a rule ID that stands twice in Knotary's registry or also among project rules fails`() {
        val core = mapOf(pair = "core" to listOf(element = ruleFileWith(name = "alpha", id = "AA-01")))
        assertFailsWith<IllegalArgumentException> {
            expectedRuleFiles(
                knotary = core + ("kmp" to listOf(element = ruleFileWith(name = "beta", id = "AA-01"))),
                project = emptyList(),
                hasPacks = true,
                limits = emptyList(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            expectedRuleFiles(
                knotary = core,
                project = listOf(element = ruleFileWith(name = "own", id = "AA-01")),
                hasPacks = true,
                limits = emptyList(),
            )
        }
        assertEquals(
            expected =
                setOf(
                    ".claude/rules/alpha.md",
                    ".claude/rules/beta.md",
                    ".claude/rules/project-own.md",
                    "generated/rules-card.md",
                ),
            actual =
                expectedRuleFiles(
                    knotary = core + ("kmp" to listOf(element = ruleFileWith(name = "beta", id = "AA-02"))),
                    project = listOf(element = ruleFileWith(name = "own", id = "PU-01")),
                    hasPacks = false,
                    limits = emptyList(),
                ).keys,
        )
    }

    @Test
    fun `FV-04 every rule ID cited in architecture tests, build logic and Detekt's reasons exists in the registry`() {
        val definedIds =
            (knotaryRules.values.flatten() + projectRules(loader = loader)).flatMap(transform = ::ruleIds).toSet()
        assertTrue(
            actual = definedIds.size >= 30,
            message = "FV-04: Too few rule IDs found in the registry (${definedIds.size})",
        )

        val codeFiles =
            kotlinFiles(dirs = listOf("architecture-tests/src", "build-logic/src", "build-logic/convention/src"))
        val files = codeFiles + File(repoRoot, "config/detekt/detekt.yml")
        val unknown = unknownCitations(root = repoRoot, files = files, known = definedIds)
        val msg = "FV-04: Cited rule IDs missing from the registry:\n" + unknown.joinToString(separator = "\n")
        assertTrue(actual = unknown.isEmpty(), message = msg)
    }

    @Test
    fun `FV-04 a rule whose check names Konsist, build-logic or Detekt is cited by a check`() {
        // FV-04 has its one assertNone in DeclaredModulesTest; a label is fixed, never counted in KnownEntries.kt
        assertEquals(
            expected = emptyList(),
            actual =
                uncitedLabels(
                    files = knotaryRules.values.flatten() + projectRules(loader = loader),
                    cited = citations(files = checks()).map { it.id }.toSet(),
                ).map { "${it.path}: ${it.what}" },
            message =
                "FV-04: A rule whose check names Konsist, build-logic or Detekt is cited by one, " +
                    "or its check is 'Review' (see .claude/rules/04-verification.md)",
        )
    }

    @Test
    fun `TS-03 FV-04 names a cited rule ID that the registry doesn't hold`(
        @TempDir dir: File,
    ) {
        val missing = "CT-40"
        val config = File(dir, "detekt.yml").apply { writeText(text = "reason: '$missing: x'\nreason: 'K-03: y'\n") }

        assertEquals(
            expected = listOf(element = "detekt.yml: cites unknown rule ID 'CT-40'"),
            actual = unknownCitations(root = dir, files = listOf(element = config), known = setOf(element = "K-03")),
        )
    }

    @Test
    fun `TS-03 FV-04 flags a check that names a tool when nothing cites its rule`(
        @TempDir dir: File,
    ) {
        val (message, constant, test) = listOf("PU-01", "PU-02", "PU-03")
        val code = "val a = \"$message: x\"\nval b = \"$constant\"\nfun `$test passes`() = Unit\n"
        val check = File(dir, "Check.kt").apply { writeText(text = code) }
        val rules =
            listOf(
                ruleFileWith(name = "cited", id = message, check = "Konsist."),
                ruleFileWith(name = "constant", id = constant, check = "Detekt."),
                ruleFileWith(name = "named", id = test, check = "`build-logic` + Konsist."),
                ruleFileWith(name = "lies", id = "PU-04", check = "`build-logic`."),
                ruleFileWith(name = "reviewed", id = "PU-05", check = "Review"),
            )

        val cited = citations(files = listOf(element = check)).map { it.id }.toSet()

        assertEquals(
            expected = listOf(element = "PU-04"),
            actual = uncitedLabels(files = rules, cited = cited).map { it.path },
        )
    }

    @Test
    fun `FV-04 states both directions`() {
        val rule =
            knotaryRules.values
                .flatten()
                .flatMap { it.sections }
                .flatMap { it.rules }
                .single { it.id == "FV-04" }

        assertTrue(
            actual = rule.statement.any { "is cited by at least one check" in it },
            message = "${rule.statement}",
        )
        assertTrue(actual = "cited by at least one check" in rule.fix, message = rule.fix)
    }

    @Test
    fun `TS-03 FV-04 a comment cites nothing`(
        @TempDir dir: File,
    ) {
        val check = File(dir, "Check.kt").apply { writeText(text = "/** `PU-06` */\n// \"PU-07\"\nval a = 1\n") }
        val rules =
            listOf(
                ruleFileWith(name = "kdoc", id = "PU-06", check = "Konsist."),
                ruleFileWith(name = "line", id = "PU-07", check = "Konsist."),
            )

        assertEquals(
            expected = listOf("PU-06", "PU-07"),
            actual =
                uncitedLabels(
                    files = rules,
                    cited = citations(files = listOf(element = check)).map { it.id }.toSet(),
                ).map { it.path },
        )
    }

    @Test
    fun `TS-03 FV-04 a switched-off Detekt rule cites nothing`(
        @TempDir dir: File,
    ) {
        val config = File(dir, "detekt.yml").apply { writeText(text = SWITCHED_OFF) }
        val rules =
            listOf(
                ruleFileWith(name = "off", id = "PU-08", check = "Detekt."),
                ruleFileWith(name = "on", id = "PU-09", check = "Detekt."),
                ruleFileWith(name = "set-off", id = "PU-12", check = "Detekt."),
            )

        assertEquals(
            expected = listOf("PU-08", "PU-12"),
            actual =
                uncitedLabels(
                    files = rules,
                    cited = citations(files = listOf(element = config)).map { it.id }.toSet(),
                ).map { it.path },
        )
    }

    @Test
    fun `FV-04 its own fixtures cite nothing`() {
        val fixtureId = "LP-99"
        val rules = listOf(element = ruleFileWith(name = "fixture", id = fixtureId, check = "Konsist."))
        assertTrue(actual = fixtureId.substringBefore(delimiter = '-') in knotary.buildlogic.rules.knotaryPrefixes)

        assertEquals(
            expected = listOf(element = fixtureId),
            actual =
                uncitedLabels(
                    files = rules,
                    cited = citations(files = checks()).map { it.id }.toSet(),
                ).map { it.path },
        )
    }

    @Test
    fun `TS-03 FV-04 a check borrowed from a cited rule is honest`(
        @TempDir dir: File,
    ) {
        val check = File(dir, "Check.kt").apply { writeText(text = "val a = \"PU-01: x\"\n") }
        val rules =
            listOf(
                ruleFileWith(name = "borrows", id = "PU-10", check = "`build-logic` as `PU-01`."),
                ruleFileWith(name = "borrows-nothing", id = "PU-11", check = "`build-logic` as `PU-09`."),
                ruleFileWith(
                    name = "borrows-half",
                    id = "PU-13",
                    check = "`build-logic` as `PU-01` + Konsist as `PU-09`.",
                ),
            )

        assertEquals(
            expected = listOf("PU-11", "PU-13"),
            actual =
                uncitedLabels(
                    files = rules,
                    cited = citations(files = listOf(element = check)).map { it.id }.toSet(),
                ).map { it.path },
        )
    }

    @Test
    fun `FV-06 a rule that only a reviewer checks is in the Repo lane`() {
        assertEquals(
            expected = emptyList(),
            actual = reviewedOutsideRepo(files = knotaryRules.values.flatten() + projectRules(loader = loader)),
            message = "FV-06: a review comes before merging, in the Repo lane (see .claude/rules/04-verification.md)",
        )
    }

    @Test
    fun `TS-03 FV-06 flags a rule that only a reviewer checks in an earlier lane`() {
        val rules =
            listOf(
                ruleFileWith(name = "early", id = "PU-14", check = "license review + PR Review.", lane = Lane.Module),
                ruleFileWith(name = "repo", id = "PU-15", check = "Review", lane = Lane.Repo),
                ruleFileWith(name = "tested", id = "PU-16", check = "unit tests + PR Review.", lane = Lane.Module),
            )

        assertEquals(expected = listOf(element = "PU-14"), actual = reviewedOutsideRepo(files = rules))
    }

    @Test
    fun `TS-03 GV-02 packs folder marks Knotary's repository`(
        @TempDir root: File,
    ) {
        assertTrue(actual = !isKnotaryRepository(root = root))
        File(root, "packs").mkdirs()
        assertTrue(actual = isKnotaryRepository(root = root))
    }

    @Test
    fun `GV-02 every rule of a pack stands in packs README md`() {
        assumeKnotaryRepository(root = repoRoot)
        val readme = File(repoRoot, "packs/README.md").readText()
        val ids =
            knotaryRules
                .filterKeys { it != "core" }
                .values
                .flatten()
                .flatMap(transform = ::ruleIds)

        assertTrue(actual = ids.isNotEmpty(), message = "FV-04: no rule of an optional pack in the registry")
        assertEquals(expected = emptyList(), actual = ids.filterNot { "`$it`" in readme }, message = "packs/README.md")
    }

    /** What FV-04 counts as a check: the enforcers' code and Detekt's config, without this test's fixtures. */
    internal fun checks(): List<File> =
        kotlinFiles(
            dirs = listOf("architecture-tests/src/test", "build-logic/src/main", "build-logic/convention/src/main"),
        ) +
            File(repoRoot, "config/detekt/detekt.yml")

    /** The Kotlin files under [dirs], but not this test, whose fixtures cite nothing. */
    private fun kotlinFiles(dirs: List<String>): List<File> =
        dirs
            .map { File(repoRoot, it) }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
            .filterNot { it.relativeTo(base = repoRoot).path == OWN }

    /** What [files] cite as `"ID: ` in Kotlin or `'ID: ` in a Detekt reason, and [known] doesn't hold. */
    private fun unknownCitations(
        root: File,
        files: List<File>,
        known: Set<String>,
    ): List<String> =
        citations(files = files)
            .filter { it.inMessage && it.id !in known }
            .map { "${it.file.relativeTo(base = root).path}: cites unknown rule ID '${it.id}'" }

    /** Every rule ID that [files] quote at the start of a string or a test's name, outside comments and rules off. */
    internal fun citations(files: List<File>): List<Citation> =
        files.flatMap { file ->
            CITED
                .findAll(input = cites(file = file))
                .map { Citation(file = file, id = it.groupValues[1], inMessage = it.groupValues[2].isNotEmpty()) }
                .toList()
        }

    /** The part of [file] that can cite: Kotlin without its comments, Detekt's config without what is off. */
    private fun cites(file: File): String =
        when (file.extension) {
            "yml" -> switchedOn(yaml = file.readText())
            else -> Blank.strip(source = file.readText(), keepStrings = true, keepNames = true)
        }

    /** [yaml] without the lines of each rule or rule set that has `active: false`. */
    private fun switchedOn(yaml: String): String {
        val lines = yaml.lines()
        val off =
            listOf(0, 2)
                .flatMap { depth ->
                    val isOff = Regex(pattern = "^ {${depth + 2}}active:\\s*false\\b")
                    lines.indices
                        .filter { KEY.matches(input = lines[it]) && indentOf(line = lines[it]) == depth }
                        .map { head -> head until blockEnd(lines = lines, head = head, depth = depth) }
                        .filter { block -> block.any { isOff.containsMatchIn(input = lines[it]) } }
                        .flatten()
                }.toSet()
        return lines.filterIndexed { i, _ -> i !in off }.joinToString(separator = "\n")
    }

    /** The line behind the block of the key at [head], which ends at the next key no deeper than [depth]. */
    private fun blockEnd(
        lines: List<String>,
        head: Int,
        depth: Int,
    ): Int =
        (head + 1 until lines.size).firstOrNull {
            KEY.matches(
                input = lines[it],
            ) && indentOf(line = lines[it]) <= depth
        }
            ?: lines.size

    private fun indentOf(line: String): Int = line.length - line.trimStart().length

    /** Whether a check cites [rule], or cites every rule that its check borrows ("`build-logic` as `SM-06`."). */
    private fun isCited(
        rule: Rule,
        cited: Set<String>,
    ): Boolean {
        val borrowed = BORROWED.findAll(input = rule.check).map { it.groupValues[1] }.toList()
        return rule.id in cited || (borrowed.isNotEmpty() && borrowed.all { it in cited })
    }

    /** The rules of [files] whose check names Konsist, `build-logic` or Detekt, while no check cites them. */
    private fun uncitedLabels(
        files: List<RuleFile>,
        cited: Set<String>,
    ): List<Offence> =
        files
            .flatMap { it.sections }
            .flatMap { it.rules }
            .filter { TOOL.containsMatchIn(input = it.check) && !isCited(rule = it, cited = cited) }
            .map {
                Offence(
                    path = it.id,
                    what = "its check names a tool, but no check cites ${it.id} or each rule it borrows: '${it.check}'",
                )
            }

    /** The rules of [files] that only a reviewer checks ("Review", "license review + PR Review.") outside `Repo`. */
    private fun reviewedOutsideRepo(files: List<RuleFile>): List<String> =
        files
            .flatMap { it.sections }
            .flatMap { it.rules }
            .filter { rule ->
                rule.lane != Lane.Repo &&
                    rule.check
                        .removeSuffix(suffix = ".")
                        .split(" + ")
                        .all { it.endsWith(suffix = "review", ignoreCase = true) }
            }.map { it.id }

    /** A quoted rule ID; [inMessage] when `: ` follows it, as at the start of an enforcer's message. */
    internal data class Citation(
        val file: File,
        val id: String,
        val inMessage: Boolean,
    )

    private companion object {
        val CITED: Regex = Regex(pattern = """["'`]([A-Z]{1,4}-\d{2})\b(: )?""")
        val TOOL: Regex = Regex(pattern = """\b(Konsist|build-logic|Detekt)\b""")
        val BORROWED: Regex = Regex(pattern = """\bas\s+`([A-Z]{1,4}-\d{2})`""")
        val KEY: Regex = Regex(pattern = """^\s*[\w/-]+:.*""")
        const val OWN: String = "architecture-tests/src/test/kotlin/knotary/architecture/RulebookIntegrityTest.kt"
        val SWITCHED_OFF: String =
            """
            style:
              active: true
              ForbiddenImport:
                active: false
                forbiddenImports:
                  - value: 'kotlin.reflect.*'
                    reason: 'PU-08: x'
              ForbiddenMethodCall:
                active: true
                methods:
                  - value: 'kotlin.io.println'
                    reason: 'PU-09: y'
            off:
              active: false
              Rule:
                active: true
                reason: 'PU-12: z'
            """.trimIndent()
    }
}

/** A project's rules as `:convention` declares them, found through a services file in the test above. */
class FixtureProjectRules : ProjectRules {
    override val files: List<RuleFile> = listOf(element = ruleFileWith(name = "fixture", id = "LP-9999"))
}

private val loader: ClassLoader = RulebookIntegrityTest::class.java.classLoader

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

internal fun locateRepoRoot(): File {
    var dir: File? = File(System.getProperty("user.dir")).absoluteFile
    while (dir != null) {
        if (File(dir, ".claude/rules").isDirectory && File(dir, "AGENTS.md").isFile) {
            return dir
        }
        dir = dir.parentFile
    }
    error(message = "Could not locate repository root containing .claude/rules and AGENTS.md")
}
