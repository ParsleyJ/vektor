package knotary.architecture

import knotary.buildlogic.rules.Rule
import knotary.buildlogic.rules.knotaryRules
import kotlin.test.Test
import kotlin.test.assertTrue

/** `GV-03` and `GV-02`: the registry states the checks and the allowlist that the tests prove. */
class GeneratedFilesRuleTest {
    private val rules: List<Rule> =
        knotaryRules.values.flatten().flatMap { file -> file.sections.flatMap { section -> section.rules } }

    @Test
    fun `TS-03 GV-03 names each check, NOTICE and the data-only requirements`() {
        val rule = rules.single { gv -> gv.id == "GV-03" }
        val statement = rule.statement.joinToString(separator = "\n")
        assertChecks(rule = rule)
        assertDataOnly(statement = statement)
        assertListedGeneratedFiles(rule = rule, statement = statement)
    }

    @Test
    fun `TS-03 GV-02 states the tracked Markdown allowlist and FV-06 puts it in the repo lane`() {
        val gv02 = rules.single { rule -> rule.id == "GV-02" }
        val statement = gv02.statement.joinToString(separator = "\n")
        for (allowed in listOf(
            "root `README.md`",
            "`CLAUDE.md`",
            "`AGENTS.md`",
            "`skills/*/SKILL.md`",
            "`.claude/skills/*/SKILL.md`",
            "`.md`, `.markdown`, `.mdx`, `.adoc` or `.rst`",
        )) {
            assertTrue(actual = allowed in statement, message = "GV-02 doesn't name $allowed: $statement")
        }
        assertTrue(actual = "`GV-02`" in gv02.check && "`GV-02`" in gv02.fix, message = gv02.check)
        val fv06 =
            knotaryRules.values
                .flatten()
                .flatMap { file -> file.sections }
                .single { section -> section.rules.any { rule -> rule.id == "FV-06" } }
        val table = fv06.table ?: error(message = "FV-06 has no table")
        val repo = table.rows.single { row -> row.first() == "`repo`" }.joinToString(separator = " ")
        assertTrue(actual = "`GV-02` tracked-Markdown ban" in repo, message = repo)
    }

    private fun assertChecks(rule: Rule) {
        val written = "`WrittenFilesTest`: every file in the writers' one list matches what its writer renders now."
        assertTrue(actual = written in rule.check, message = rule.check)
        assertTrue(
            actual = "`GeneratedFilesTest` (Konsist and `git ls-files`)" in rule.check,
            message = rule.check,
        )
        assertTrue(
            actual = "writer-listed Markdown with a valid generator header" in rule.check,
            message = rule.check,
        )
        assertTrue(actual = "`NOTICE`" in rule.check, message = rule.check)
        assertTrue(actual = "config/knotary/generated-files.txt" in rule.check, message = rule.check)
    }

    private fun assertDataOnly(statement: String) {
        assertNamed(
            names =
                listOf(
                    "A data-only Kotlin file is no exception: the writers' list is required",
                    "separatelyCheckedFiles",
                    "`NOTICE`",
                    "`./gradlew verifyLicenses`",
                    "`\$` followed by a letter, `_`, a backtick or `{`",
                    "`null`",
                    "`+1`",
                    "`.5f`",
                    "a raw string may end in a quote",
                    "`emptyList()`",
                    "`listOf<Int>(1)`",
                    "`uintArrayOf(1u)`",
                    "trailing comma",
                    "supertypes take no arguments and no `by`",
                ),
            text = statement,
            what = "GV-03 statement",
        )
    }

    private fun assertListedGeneratedFiles(
        rule: Rule,
        statement: String,
    ) {
        assertNamed(
            names =
                listOf(
                    "config/knotary/generated-files.txt",
                    "one `<file> <script>` per line",
                    "repo-relative, `#` comments and blank lines allowed",
                    "a listed file counts as being in the writers' list",
                    "does not name exactly that script",
                    "a listed Kotlin file must still be data-only in a `generated/` folder",
                    "no regeneration, no hash, no check against hand edits",
                    "Without the list file nothing changes",
                    "`tools/knotary-diff.sh` does not report it",
                ),
            text = statement,
            what = "GV-03 statement",
        )
        assertTrue(actual = "config/knotary/generated-files.txt" in rule.check, message = rule.check)
    }

    private fun assertNamed(
        names: List<String>,
        text: String,
        what: String,
    ) {
        for (name in names) {
            assertTrue(actual = name in text, message = "$what doesn't name $name: $text")
        }
    }
}
