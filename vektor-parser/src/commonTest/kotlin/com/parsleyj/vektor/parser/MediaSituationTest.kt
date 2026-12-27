package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SourceLoc
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Which situation media conditions are checked against, and what is reported about those that can't be checked. */
class MediaSituationTest {
    @Test
    fun `one file read twice gives a light and a dark drawing`() =
        runTest {
            val file = drawing(".a{fill:#f00}@media (prefers-color-scheme: dark){.a{fill:#0f0}}")

            assertEquals(TestColors.RED, fillOf(VektorParser.parse(file)))
            assertEquals(TestColors.RED, fillOf(VektorParser.parse(file, css = CssPolicy.Inline)))
            assertEquals(TestColors.RED, fillOf(parse(file, MediaSituation())))
            assertEquals(TestColors.GREEN, fillOf(parse(file, MediaSituation(isDark = true))))
        }

    @Test
    fun `the size is that of the drawing unless the app gives one`() =
        runTest {
            val roots =
                listOf(
                    """width="400" height="300"""",
                    """viewBox="7 7 400 300"""",
                    """width="400" height="300" viewBox="0 0 10 90"""",
                    // One of the two, with the aspect of the viewBox.
                    """width="400" viewBox="0 0 800 600"""",
                    """height="300" viewBox="0 0 800 600"""",
                    // A percentage or a negative size isn't one.
                    """width="100%" height="50%" viewBox="0 0 400 300"""",
                    """width="400" height="50%" viewBox="0 0 800 600"""",
                    """width="-1" height="-1" viewBox="0 0 400 300"""",
                    """width="300pt" height="225pt"""",
                    """width="25em" height="18.75em"""",
                    """width="20em" height="15em" font-size="20"""",
                    """width="20em" height="15em" style="font-size:20px"""",
                )
            for (root in roots) {
                val other = "@media (min-width: 400.1px), (min-height: 300.1px){.a{fill:#0f0}}"
                val own = parse(drawing("@media (width: 400px) and (height: 300px){.a{fill:#f00}}$other", root), MediaSituation())
                assertEquals(TestColors.RED, fillOf(own), root)
                val given = parse(drawing("@media (width: 9px) and (height: 300px){.a{fill:#f00}}$other", root), MediaSituation(width = 9f))
                assertEquals(TestColors.RED, fillOf(given), root)
            }
        }

    @Test
    fun `the rounding of a unit does not decide a condition`() =
        runTest {
            for (inches in 1..40) {
                val root = """width="${inches * 254 / 10}.${inches * 254 % 10}mm" height="1""""
                val px = inches * 96
                val conditions = "(min-width: ${px}px) and (max-width: ${px}px) and (width: ${inches}in)"
                val other = "@media (min-width: $px.1px), (max-width: ${px - 1}.9px){.a{fill:#0f0}}"
                val result = parse(drawing("@media $conditions{.a{fill:#f00}}$other", root), MediaSituation())
                assertEquals(TestColors.RED, fillOf(result), root)
            }
        }

    @Test
    fun `a size that neither the file nor the app gives can't be checked`() =
        runTest {
            for (root in listOf("", """width="100%" height="100%"""", """viewBox="0 0 -1 -1"""")) {
                for (condition in listOf("(min-width: 0)", "(max-height: 9px)", "(orientation: portrait)", "not (width: 1px)")) {
                    val file = drawing("@media $condition{.a{fill:#f00}}", root)
                    assertEquals(null, fillOf(parse(file, MediaSituation())), "$root $condition")
                    assertEquals(listOf(skippedRule(condition)), messagesOf(parse(file, MediaSituation())), "$root $condition")
                    assertEquals(emptyList(), messagesOf(parse(file, MediaSituation(width = 1f, height = 1f))), "$root $condition")
                }
                assertEquals(TestColors.RED, fillOf(parse(drawing("@media screen{.a{fill:#f00}}", root), MediaSituation())), root)
            }
            val halfKnown = drawing("@media (width: 4px){.a{fill:#f00}}@media (height: 4px){.a{fill:#0f0}}", """width="4"""")
            assertEquals(TestColors.RED, fillOf(parse(halfKnown, MediaSituation())))
            assertEquals(listOf(skippedRule("(height: 4px)")), messagesOf(parse(halfKnown, MediaSituation())))
        }

    @Test
    fun `a condition that can't be checked is reported once for its rule`() =
        runTest {
            val rule = "@media (min-resolution: 2dppx){.a{fill:#f00}rect{stroke:#f00}}"
            val shapes = """<rect class="a"/>""".repeat(3)
            val stop = """<linearGradient><stop class="a"/></linearGradient>"""
            // The stop needs the rules that follow it, so this file is read twice.
            for (before in listOf("", stop)) {
                val file = "<svg>$before\n <style>$rule$rule</style>$shapes</svg>"
                val issues = parse(file, MediaSituation()).issues
                assertEquals(List(2) { skippedRule("(min-resolution: 2dppx)") }, issues.map { it.message })
                assertEquals(setOf(Severity.Warning), issues.map { it.severity }.toSet())
                assertEquals(setOf<SourceLoc?>(SourceLoc(line = 2, column = 2)), issues.map { it.source }.toSet())
            }
            val sheet = """<svg><style media="(min-resolution: 2dppx)">$rule.a{fill:#f00}</style>$shapes</svg>"""
            assertEquals(
                listOf("could not check media=\"(min-resolution: 2dppx)\"; skipping the style sheet"),
                messagesOf(parse(sheet, MediaSituation())),
            )
        }

    @Test
    fun `a file that is read twice is checked against one size`() =
        runTest {
            val sheet = "svg{font-size:32px}@media (width: 160px){.a{fill:#f00}}@media (width: 320px){.a{fill:#0f0}}"
            val stop = "<linearGradient><stop/></linearGradient>"
            val result = parse("""<svg width="10em" height="10em">$stop<style>$sheet</style><rect class="a"/></svg>""", MediaSituation())
            assertEquals(TestColors.RED, fillOf(result))
        }

    @Test
    fun `conditions inside each other must all be true`() =
        runTest {
            val rule = ".a{fill:#f00}"
            assertRed("@media screen{@media (min-width: 400px){$rule}}")
            assertRed("@media print{.a{fill:#0f0}@media screen{.a{fill:#0f0}}}$rule")
            assertRed("$rule@media screen{@media print{.a{fill:#0f0}}@media (max-width: 1px){.a{fill:#0f0}}}")
            // Nothing in a block that doesn't apply is checked.
            assertRed("$rule@media print{@media (min-resolution: 2dppx){.a{fill:#0f0}}}")
            assertRed("$rule@supports (fill: red){@media print{.a{fill:#0f0}}}")
        }

    @Test
    fun `the name of the at-rule ends where a name ends`() =
        runTest {
            val rule = "{.a{fill:#0f0}}.a{stroke:#0f0}"
            for (start in listOf(
                "@MEDIA print",
                "@Media/**/print",
                "@media/**/(max-width:1px)",
                "@media(max-width:1px)",
                "@media\nprint",
            )) {
                assertRed(".a{fill:#f00}$start$rule")
            }
            // The rules of other blocks count, whatever stands before them.
            for (start in listOf("@media-x print", "@supports (max-width: 1px)", "@layer print", "@medi/**/a print")) {
                assertRed(".a{fill:#0f0}$start{.a{fill:#f00}}")
            }
        }

    @Test
    fun `a comment separates words only in a condition`() =
        runTest {
            assertRed("rect/**/.a{fill:#f00}")
            assertRed("@import 'a'/**/;rect/**/.a{fill:#f00}")
            assertRed("@media/**/screen/**/{rect/**/.a{fill:#f00}}")
        }

    @Test
    fun `a comment inside a value separates numbers and words`() =
        runTest {
            assertRed("rect{fill:rgb(255/**/0/* a *//* b */0)}")
            assertRed("rect{fill:rgb(255,/**/0/**/,0)}")
            for (sheet in listOf("rect{fill:#f00;fill:gr/**/een}", "rect{fill:/**/#f00/**/;fi/**/ll:green}")) {
                assertEquals(TestColors.RED, fillOf(parse(drawing(sheet), MediaSituation())), sheet)
            }
        }

    @Test
    fun `a message quotes a condition in part and no embedded data`() =
        runTest {
            val long = "(min-resolution: 2dppx) and (x: ${"y".repeat(100)})"
            assertEquals(
                listOf(
                    "could not check \"@media (min-resolution: 2dppx) and (x: ${"y".repeat(21)}… (140 characters)\"; skipping its rules",
                ),
                messagesOf(parse(drawing("@media $long{}"), MediaSituation())),
            )
            val condition = "(x: url(data:image/png;base64,PRIVATE))"
            val sheets =
                listOf(
                    "<style>@media $condition{}</style>",
                    "<style media=\"$condition\"/>",
                    "<style>.b{cursor:data:image/png,x}@media (PRIVATE){}</style>",
                )
            for (sheet in sheets) {
                val messages = messagesOf(parse("<svg>$sheet</svg>", MediaSituation()))
                assertTrue(messages.any { it.startsWith("could not check ") }, "$sheet: $messages")
                assertTrue(messages.none { "PRIVATE" in it }, "$sheet: $messages")
            }
        }

    @Test
    fun `without CSS a style element is unsupported whatever its media attribute says`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style media="print">.a{fill:#f00}</style><rect class="a"/></svg>""",
                    css = CssPolicy.None,
                )
            assertEquals(null, fillOf(result))
            assertEquals(listOf("skipping unsupported element <style>"), messagesOf(result))
        }

    @Test
    fun `policies are equal when they check against the same situation`() {
        assertNotEquals(CssPolicy.None, CssPolicy.Inline)
        assertEquals(CssPolicy.Inline, CssPolicy.Inline(media = MediaSituation()))
        assertEquals(CssPolicy.Inline(MediaSituation(isDark = true)), CssPolicy.Inline(MediaSituation(isDark = true)))
        assertNotEquals(CssPolicy.Inline, CssPolicy.Inline(MediaSituation(isDark = true)))
    }

    @Test
    fun `a size is zero or more`() {
        assertEquals(Float.POSITIVE_INFINITY, MediaSituation(width = Float.POSITIVE_INFINITY).width)
        for (size in listOf(-1f, Float.NaN)) {
            assertFailsWith<IllegalArgumentException> { MediaSituation(width = size) }
            assertFailsWith<IllegalArgumentException> { MediaSituation(height = size) }
        }
    }

    private suspend fun assertRed(sheet: String) {
        val result = parse(drawing(sheet), MediaSituation())
        assertEquals(TestColors.RED, fillOf(result), sheet)
        assertEquals(emptyList(), messagesOf(result), sheet)
    }

    private suspend fun parse(
        file: String,
        situation: MediaSituation,
    ): ParseResult = VektorParser.parse(file, css = CssPolicy.Inline(media = situation))

    private fun drawing(
        sheet: String,
        root: String = """width="400" height="300"""",
    ): String = """<svg $root><style>$sheet</style><rect class="a"/></svg>"""

    private fun fillOf(result: ParseResult): Color? =
        assertIs<SvgRect>(
            result.doc.root.children
                .last(),
        ).style.fill
            ?.let { paint -> assertIs<Paint.Solid>(paint).color }

    private fun messagesOf(result: ParseResult): List<String> = result.issues.map { it.message }

    private fun skippedRule(condition: String): String = "could not check \"@media $condition\"; skipping its rules"
}
