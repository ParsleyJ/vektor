package knotary.architecture

import knotary.buildlogic.rules.judgmentCase
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KnownAndBlankTest {
    @Test
    fun `TS-03 GV-01 reviewer checks independence of every judge approval`() {
        val text = locateRepoRoot().resolve(relative = ".claude/rules/04-verification.md").readText()
        assertContains(charSequence = text, other = "reviewer checks every new judge approval")
    }

    @Test
    fun `TS-03 GV-01 module case includes configuration outside src`(
        @TempDir dir: File,
    ) {
        val module = File(dir, "shared-x")
        module.mkdirs()
        File(module, "build.gradle.kts").writeText(text = "plugins {}")
        val config = File(module, "settings.properties")
        config.writeText(text = "one")
        val before = judgmentCase(root = dir, rule = "K-06", place = ":shared-x")
        config.writeText(text = "two")
        assertFalse(actual = before == judgmentCase(root = dir, rule = "K-06", place = ":shared-x"))
    }

    @Test
    fun `TS-03 GV-01 module case excludes local outputs and ignored files`(
        @TempDir dir: File,
    ) {
        assertEquals(expected = 0, actual = ProcessBuilder("git", "init", "--quiet", dir.path).start().waitFor())
        val module = File(dir, "shared-x")
        module.mkdirs()
        File(module, "build.gradle.kts").writeText(text = "plugins {}")
        File(dir, ".gitignore").writeText(text = "*.local\n")
        val ignored = File(module, "secret.local")
        ignored.writeText(text = "one")
        val output = File(module, "build/output")
        output.parentFile.mkdirs()
        output.writeText(text = "one")
        val before = judgmentCase(root = dir, rule = "K-06", place = ":shared-x")
        ignored.writeText(text = "two")
        output.writeText(text = "two")
        assertEquals(expected = before, actual = judgmentCase(root = dir, rule = "K-06", place = ":shared-x"))
    }

    @Test
    fun `TS-03 GV-01 module build file cannot escape through a symlink`(
        @TempDir dir: File,
    ) {
        val module = File(dir, "shared-x")
        module.mkdirs()
        val outside = File(dir, "outside.gradle.kts")
        outside.writeText(text = "external")
        java.nio.file.Files
            .createSymbolicLink(File(module, "build.gradle.kts").toPath(), outside.toPath())
        assertFailsWith<IllegalArgumentException> {
            judgmentCase(root = dir, rule = "SM-07", place = ":shared-x")
        }
    }

    @Test
    fun `TS-03 GV-01 judge signatures require a trigger and an unchanged case`() {
        val place = "CLAUDE.md"
        val reason = "approved by judge:knotary-arch-decision-judge 2026-12-31 case:000000000000: finding"
        val ledger = Known(entries = mapOf(pair = place to Known.Entry(count = 1, why = reason)))
        val offence = listOf(element = Offence(path = place, what = "finding"))
        val stale =
            assertFailsWith<AssertionError> {
                ledger.assertNone(rule = "K-06: test", offences = offence, where = "test")
            }
        assertContains(charSequence = stale.message.orEmpty(), other = place)
        assertContains(charSequence = stale.message.orEmpty(), other = "judged again")
        val forbidden =
            assertFailsWith<AssertionError> {
                ledger.assertNone(rule = "K-02: test", offences = offence, where = "test")
            }
        assertContains(charSequence = forbidden.message.orEmpty(), other = "K-02")
    }

    @Test
    fun `GV-01 an unchanged judge case covers its exact finding`() {
        val place = "CLAUDE.md"
        val hash = judgmentCase(root = locateRepoRoot(), rule = "K-06", place = place)
        val reason = "approved by judge:knotary-arch-decision-judge 2026-12-31 case:$hash: finding"
        val ledger = Known(entries = mapOf(pair = place to Known.Entry(count = 1, why = reason)))
        ledger.assertNone(
            rule = "K-06: test",
            offences = listOf(element = Offence(path = place, what = "finding")),
            where = "test",
        )
    }

    @Test
    fun `TS-03 GV-01 an SM-06 or SM-07 module case feels only its build file`(
        @TempDir dir: File,
    ) {
        val module = File(dir, "shared-x")
        module.mkdirs()
        val build = File(module, "build.gradle.kts")
        build.writeText(text = "plugins { id(\"knotary.lint\") }\n")
        val source = File(module, "src/main/kotlin/A.kt")
        source.parentFile.mkdirs()
        source.writeText(text = "class A\n")
        for (rule in listOf("SM-06", "SM-07")) {
            val before = judgmentCase(root = dir, rule = rule, place = ":shared-x")
            source.writeText(text = "class A(val value: Int)\n// edited for $rule\n")
            assertEquals(
                expected = before,
                actual = judgmentCase(root = dir, rule = rule, place = ":shared-x"),
                message = "$rule: an ordinary code edit must not lapse the approval",
            )
            build.writeText(text = "plugins { id(\"knotary.lint\") }\n// edited for $rule\n")
            assertFalse(
                actual = before == judgmentCase(root = dir, rule = rule, place = ":shared-x"),
                message = "$rule: a build-file edit must change the case",
            )
        }
    }

    @Test
    fun `TS-03 GV-01 another rule's module case still feels a source edit`(
        @TempDir dir: File,
    ) {
        val module = File(dir, "shared-x")
        module.mkdirs()
        File(module, "build.gradle.kts").writeText(text = "plugins { id(\"knotary.lint\") }\n")
        val source = File(module, "src/main/kotlin/A.kt")
        source.parentFile.mkdirs()
        source.writeText(text = "class A\n")
        val before = judgmentCase(root = dir, rule = "K-06", place = ":shared-x")
        source.writeText(text = "class A(val value: Int)\n")
        assertFalse(
            actual = before == judgmentCase(root = dir, rule = "K-06", place = ":shared-x"),
            message = "a rule that is not SM-06 or SM-07 hashes the whole module",
        )
    }

    @Test
    fun `TS-03 FV-04 ledger offences end with the rule file`() {
        Known.NONE.assertNone(rule = "K-02: test", offences = emptyList(), where = "test")
        val failure =
            assertFailsWith<AssertionError> {
                Known.NONE.assertNone(
                    rule = "K-02: test",
                    offences = listOf(element = Offence(path = "a.kt", what = "offence")),
                    where = "test",
                )
            }
        assertTrue(actual = failure.message.orEmpty().endsWith(suffix = "→ .claude/rules/kotlin-contracts.md"))
    }

    @Test
    fun `Known passes on exact count and fails on higher, lower, zero, or unlisted offences`() {
        val known = Known(entries = mapOf(pair = "a.kt" to Known.Entry(count = 2, why = "legacy")))
        known.assertNone(
            rule = "K-02: test",
            offences = listOf(Offence(path = "a.kt", what = "1"), Offence(path = "a.kt", what = "2")),
            where = "test",
        )

        assertFailsWith<AssertionError> {
            known.assertNone(
                rule = "K-02: test",
                offences =
                    listOf(
                        Offence(path = "a.kt", what = "1"),
                        Offence(path = "a.kt", what = "2"),
                        Offence(path = "a.kt", what = "3"),
                    ),
                where = "test",
            )
        }
        assertFailsWith<AssertionError> {
            known.assertNone(
                rule = "K-02: test",
                offences = listOf(element = Offence(path = "a.kt", what = "1")),
                where = "test",
            )
        }
        assertFailsWith<AssertionError> {
            known.assertNone(
                rule = "K-02: test",
                offences = emptyList(),
                where = "test",
            )
        }
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(
                rule = "K-02: test",
                offences = listOf(element = Offence(path = "b.kt", what = "1")),
                where = "test",
            )
        }
    }

    @Test
    fun `a planned entry may count more than there is, until its code has come`() {
        val known = Known(entries = mapOf(pair = "a.kt" to Known.Entry(count = 2, why = "planned: sizes")))
        val offences = List(size = 3) { Offence(path = "a.kt", what = "$it") }
        for (found in 0..1) {
            known.assertNone(rule = "K-02: test", offences = offences.take(n = found), where = "test")
        }
        val all =
            assertFailsWith<AssertionError> {
                known.assertNone(rule = "K-02: test", offences = offences.take(n = 2), where = "test")
            }
        assertContains(charSequence = all.message.orEmpty(), other = "take 'planned: ' out")
        assertFailsWith<AssertionError> { known.assertNone(rule = "K-02: test", offences = offences, where = "test") }
    }

    @Test
    fun `GV-01 gate sh can read every entry`() {
        val files = locateRepoRoot().resolve(relative = "architecture-tests/src").walkTopDown()
        val source = files.first { it.name == "KnownEntries.kt" }.readText()
        assertTrue(
            actual = isWrittenOut(source = source, byRule = KnownEntries.byRule, approvers = KnownEntries.approvers),
            message = WRITE_OUT,
        )
    }

    @Test
    fun `TS-03 GV-01 a verdict that doesn't name its finding is refused, naming the finding`() {
        val offence = Offence(path = "a.kt", what = "K-06 nullable entry point 'Load.invoke'")
        val unnamed = Known(entries = mapOf(pair = "a.kt" to Known.Entry(count = 1, why = "old code")))
        val refusal =
            assertFailsWith<AssertionError> {
                unnamed.assertNone(rule = "K-06: test", offences = listOf(element = offence), where = "test")
            }
        assertContains(charSequence = refusal.message.orEmpty(), other = "Load.invoke")
        val named =
            Known(
                entries =
                    mapOf(
                        pair =
                            "a.kt" to Known.Entry(count = 1, why = "Load.invoke stays, approved by Test 2026-12-30"),
                    ),
            )
        named.assertNone(rule = "K-06: test", offences = listOf(element = offence), where = "test")
        val other = Known(entries = mapOf(pair = "a.kt" to Known.Entry(count = 1, why = "old code")))
        other.assertNone(rule = "K-02: test", offences = listOf(element = offence), where = "test")
    }

    @Test
    fun `TS-03 GV-01 the approver list is written out as names, or it is refused`() {
        val byRule =
            mapOf(pair = "GL-03" to Known(entries = mapOf(pair = "a/B.kt" to Known.Entry(count = 3, why = "x"))))
        val source =
            """
            package a
            public object KnownEntries {
                public val approvers: Set<String> = setOf(element = "ParsleyJ")
                public val byRule: Map<String, Known> = mapOf(pair = "GL-03" to Known(entries = mapOf(pair = "a/B.kt" to Known.Entry(count = 3, why = "x"))))
            }
            """.trimIndent()
        assertTrue(actual = isWrittenOut(source = source, byRule = byRule, approvers = setOf(element = "ParsleyJ")))
        assertFalse(
            actual = isWrittenOut(source = source, byRule = byRule, approvers = setOf(element = "Someone Else")),
        )
        assertFalse(
            actual =
                isWrittenOut(
                    source = source.replace(oldValue = "setOf(element = \"ParsleyJ\")", newValue = "NAMES"),
                    byRule = byRule,
                    approvers = setOf(element = "ParsleyJ"),
                ),
        )
    }

    /** `gate.sh` compares texts. An entry that it can't read would be an exception that nobody approved. */
    @Test
    fun `TS-03 GV-01 an entry is written out in full, or it is refused`() {
        val entries =
            mapOf("a/B.kt" to Known.Entry(count = 3, why = "x"), "a/C.kt" to Known.Entry(count = 1, why = "y"))
        val byRule = mapOf(pair = "GL-03" to Known(entries = entries))
        val source =
            """
            package a
            /** The list. */
            public object KnownEntries {
                public val byRule: Map<String, Known> =
                    mapOf(
                        pair = "GL-03" to Known(
                            entries = mapOf(
                                "a/B.kt" to Known.Entry(count = 3, why = "x"),
                                "a/C.kt" to Known.Entry(count = 1, why = "y"),
                            ),
                        ),
                    )
            }
            """.trimIndent()
        assertTrue(actual = isWrittenOut(source = source, byRule = byRule))
        for ((old, new) in listOf(
            "count = 3" to "count = 1 + 2",
            "count = 3" to "count = 0_3",
            "count = 3" to "count = THREE",
            "count = 3, why = \"x\"" to "3, \"x\"",
            "\"a/B.kt\" to" to "PATH to",
            "\"a/B.kt\"" to "\"a/\" + \"B.kt\"",
            "Known.Entry(count = 1, why = \"y\")" to "once",
            "\"a/B.kt\"" to "\"a/B.kt\" to Known.Entry(count = 9, why = \"x\"), \"a/B.kt\"",
            "public val" to "// \"a/D.kt\" to Known.Entry(count = 9, why = \"x\")\npublic val",
        )) {
            val written = source.replace(oldValue = old, newValue = new)
            assertFalse(actual = isWrittenOut(source = written, byRule = byRule), message = new)
        }
        val none = "package a\npublic object KnownEntries { public val byRule: Map<String, Known> = emptyMap() }\n"
        assertTrue(actual = isWrittenOut(source = none, byRule = emptyMap()))
    }

    @Test
    fun `every rule is counted under its own ID`() {
        val entry = "a.kt" to Known.Entry(count = 1, why = "legacy")
        val known = mapOf(pair = "FP-05" to Known(entries = mapOf(pair = entry)))
        val offences = listOf(element = Offence(path = "a.kt", what = "1"))
        val fp05 = ledgerFor(rule = "FP-05: test", known = known)
        fp05.assertNone(rule = "FP-05: test", offences = offences, where = "test")

        val fp03 = ledgerFor(rule = "FP-03: test", known = known)
        assertFailsWith<AssertionError> { fp03.assertNone(rule = "FP-03: test", offences = offences, where = "test") }
    }

    @Test
    fun `FV-04 every rule ID is checked on the real code once`() {
        val checks = locateRepoRoot().resolve(relative = "architecture-tests/src").walkTopDown().filter { it.isFile }
        val calls =
            checks
                .flatMap { file ->
                    REAL_CODE_CHECK
                        .findAll(input = Blank.strip(source = file.readText(), keepStrings = true))
                        .map { it.groups[1]?.value ?: "${file.name}: assertNone without rule = \"<ID>: …\" first" }
                }.toList()
        val twice =
            calls
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys
        assertEquals(
            expected = emptyList(),
            actual = calls.filter { ':' in it } + twice,
            message =
                "FV-04: a rule's ledger in KnownEntries.kt counts one list of offences, so each ID has one " +
                    "assertNone on the real code; join its checks into one, as LayerPlacementChecks.checkDi does",
        )
    }

    @Test
    fun `FV-04 the list has no rule without a check`() {
        val checks = locateRepoRoot().resolve(relative = "architecture-tests/src").walkTopDown().filter { it.isFile }
        val code = checks.joinToString(separator = "\n") { it.readText() }
        val unknown = KnownEntries.byRule.keys.filterNot { Regex(pattern = """rule =\s*"$it: """) in code }
        assertEquals(
            expected = emptyList(),
            actual = unknown,
            message = "FV-04: rules in KnownEntries that no check has",
        )
    }

    @Test
    fun `Blank strips line comments, nested block comments, strings, and raw strings preserving line numbers`() {
        val code =
            """
            val a = "!! not code /*"
            /* outer /* inner !! */ still comment */
            val b = ""${'"'}raw !! ""${'"'}""
            // line !! comment
            val `it's !!` = x!!
            """.trimIndent()
        val stripped = Blank.strip(source = code)
        assertEquals(expected = code.length, actual = stripped.length)
        assertEquals(expected = code.lines().size, actual = stripped.lines().size)
        assertFalse(actual = stripped.lines().take(n = 4).any { "!!" in it })
        assertTrue(actual = stripped.lines()[4].endsWith(suffix = " = x!!"), message = stripped)
        assertEquals(expected = 5, actual = Blank.lineOf(source = code, offset = stripped.indexOf(string = "!!")))
    }

    @Test
    fun `Blank keeps the code of string templates when asked and ends a string behind its templates`() {
        val code = "val a = \"tmp-\${read(\"}\")}\" + b // \${c()}"
        assertEquals(
            expected = "val a =      \${read(   )}  + b          ",
            actual = Blank.strip(source = code, keepTemplates = true),
        )
        assertEquals(
            expected = "val a = ${" ".repeat(n = 18)} + b ${" ".repeat(n = 9)}",
            actual = Blank.strip(source = code),
        )
        val raw = "val r = \"\"\"\${'\"'}\${x()}\"\"\" + y"
        assertEquals(
            expected = "val r =    \${   }\${x()}    + y",
            actual = Blank.strip(source = raw, keepTemplates = true),
        )
    }

    private companion object {
        const val WRITE_OUT =
            "GV-01: write every entry of KnownEntries.kt out, without constants or comments between them"

        /** A call of the top-level [assertNone], and the rule ID it names; a ledger's own calls have a receiver. */
        val REAL_CODE_CHECK =
            Regex(pattern = """(?<![\w.])(?<!fun )assertNone\((?:\s*rule\s*=\s*"([A-Z]{1,4}-\d{2}): )?""")
    }
}
