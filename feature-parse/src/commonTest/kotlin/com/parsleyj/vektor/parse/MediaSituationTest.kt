package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.MediaSituation
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SourceLoc
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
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
            val file = drawing(sheet = ".a{fill:#f00}@media (prefers-color-scheme: dark){.a{fill:#0f0}}")

            assertEquals(expected = TestColors.RED, actual = fillOf(result = VektorParser.parse(xml = file)))
            assertEquals(
                expected = TestColors.RED,
                actual = fillOf(result = VektorParser.parse(xml = file, css = CssPolicy.Inline)),
            )
            assertEquals(
                expected = TestColors.RED,
                actual = fillOf(result = parse(file = file, situation = MediaSituation())),
            )
            assertEquals(
                expected = TestColors.GREEN,
                actual = fillOf(result = parse(file = file, situation = MediaSituation(isDark = true))),
            )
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
                val own =
                    parse(
                        file =
                            drawing(
                                sheet = "@media (width: 400px) and (height: 300px){.a{fill:#f00}}$other",
                                root = root,
                            ),
                        situation = MediaSituation(),
                    )
                assertEquals(expected = TestColors.RED, actual = fillOf(result = own), message = root)
                val given =
                    parse(
                        file =
                            drawing(
                                sheet = "@media (width: 9px) and (height: 300px){.a{fill:#f00}}$other",
                                root = root,
                            ),
                        situation = MediaSituation(width = 9f),
                    )
                assertEquals(expected = TestColors.RED, actual = fillOf(result = given), message = root)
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
                val result =
                    parse(
                        file = drawing(sheet = "@media $conditions{.a{fill:#f00}}$other", root = root),
                        situation = MediaSituation(),
                    )
                assertEquals(expected = TestColors.RED, actual = fillOf(result = result), message = root)
            }
        }

    @Test
    fun `a size that neither the file nor the app gives can't be checked`() =
        runTest {
            for (root in listOf("", """width="100%" height="100%"""", """viewBox="0 0 -1 -1"""")) {
                for (condition in listOf(
                    "(min-width: 0)",
                    "(max-height: 9px)",
                    "(orientation: portrait)",
                    "not (width: 1px)",
                )) {
                    val file = drawing(sheet = "@media $condition{.a{fill:#f00}}", root = root)
                    assertEquals(
                        expected = null,
                        actual = fillOf(result = parse(file = file, situation = MediaSituation())),
                        message = "$root $condition",
                    )
                    assertEquals(
                        expected = listOf(element = skippedRule(condition = condition)),
                        actual = messagesOf(result = parse(file = file, situation = MediaSituation())),
                        message = "$root $condition",
                    )
                    assertEquals(
                        expected = emptyList(),
                        actual =
                            messagesOf(
                                result = parse(file = file, situation = MediaSituation(width = 1f, height = 1f)),
                            ),
                        message = "$root $condition",
                    )
                }
                assertEquals(
                    expected = TestColors.RED,
                    actual =
                        fillOf(
                            result =
                                parse(
                                    file = drawing(sheet = "@media screen{.a{fill:#f00}}", root = root),
                                    situation = MediaSituation(),
                                ),
                        ),
                    message = root,
                )
            }
            val halfKnown =
                drawing(
                    sheet = "@media (width: 4px){.a{fill:#f00}}@media (height: 4px){.a{fill:#0f0}}",
                    root = """width="4"""",
                )
            assertEquals(
                expected = TestColors.RED,
                actual = fillOf(result = parse(file = halfKnown, situation = MediaSituation())),
            )
            assertEquals(
                expected = listOf(element = skippedRule(condition = "(height: 4px)")),
                actual = messagesOf(result = parse(file = halfKnown, situation = MediaSituation())),
            )
        }

    @Test
    fun `a condition that can't be checked is reported once for its rule`() =
        runTest {
            val rule = "@media (min-resolution: 2dppx){.a{fill:#f00}rect{stroke:#f00}}"
            val shapes = """<rect class="a"/>""".repeat(n = 3)
            val stop = """<linearGradient><stop class="a"/></linearGradient>"""
            // The stop needs the rules that follow it, so this file is read twice.
            for (before in listOf("", stop)) {
                val file = "<svg>$before\n <style>$rule$rule</style>$shapes</svg>"
                val issues = parse(file = file, situation = MediaSituation()).issues
                assertEquals(
                    expected =
                        List(size = 2) {
                            skippedRule(condition = "(min-resolution: 2dppx)")
                        },
                    actual = issues.map { it.message },
                )
                assertEquals(expected = setOf(element = Severity.Warning), actual = issues.map { it.severity }.toSet())
                assertEquals(
                    expected =
                        setOf<SourceLoc?>(
                            element = SourceLoc(line = 2, column = 2),
                        ),
                    actual =
                        issues
                            .map {
                                it.source
                            }.toSet(),
                )
            }
            val sheet = """<svg><style media="(min-resolution: 2dppx)">$rule.a{fill:#f00}</style>$shapes</svg>"""
            assertEquals(
                expected =
                    listOf(
                        element = "could not check media=\"(min-resolution: 2dppx)\"; skipping the style sheet",
                    ),
                actual = messagesOf(result = parse(file = sheet, situation = MediaSituation())),
            )
        }

    @Test
    fun `a file that is read twice is checked against one size`() =
        runTest {
            val sheet = "svg{font-size:32px}@media (width: 160px){.a{fill:#f00}}@media (width: 320px){.a{fill:#0f0}}"
            val stop = "<linearGradient><stop/></linearGradient>"
            val result =
                parse(
                    file = """<svg width="10em" height="10em">$stop<style>$sheet</style><rect class="a"/></svg>""",
                    situation = MediaSituation(),
                )
            assertEquals(expected = TestColors.RED, actual = fillOf(result = result))
        }

    @Test
    fun `conditions inside each other must all be true`() =
        runTest {
            val rule = ".a{fill:#f00}"
            assertRed(sheet = "@media screen{@media (min-width: 400px){$rule}}")
            assertRed(sheet = "@media print{.a{fill:#0f0}@media screen{.a{fill:#0f0}}}$rule")
            assertRed(sheet = "$rule@media screen{@media print{.a{fill:#0f0}}@media (max-width: 1px){.a{fill:#0f0}}}")
            // Nothing in a block that doesn't apply is checked.
            assertRed(sheet = "$rule@media print{@media (min-resolution: 2dppx){.a{fill:#0f0}}}")
            assertRed(sheet = "$rule@supports (fill: red){@media print{.a{fill:#0f0}}}")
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
                assertRed(sheet = ".a{fill:#f00}$start$rule")
            }
            // The rules of other blocks count, whatever stands before them.
            for (start in listOf("@media-x print", "@supports (max-width: 1px)", "@layer print", "@medi/**/a print")) {
                assertRed(sheet = ".a{fill:#0f0}$start{.a{fill:#f00}}")
            }
        }

    @Test
    fun `a comment separates words only in a condition`() =
        runTest {
            assertRed(sheet = "rect/**/.a{fill:#f00}")
            assertRed(sheet = "@import 'a'/**/;rect/**/.a{fill:#f00}")
            assertRed(sheet = "@media/**/screen/**/{rect/**/.a{fill:#f00}}")
        }

    @Test
    fun `a comment inside a value separates numbers and words`() =
        runTest {
            assertRed(sheet = "rect{fill:rgb(255/**/0/* a *//* b */0)}")
            assertRed(sheet = "rect{fill:rgb(255,/**/0/**/,0)}")
            for (sheet in listOf("rect{fill:#f00;fill:gr/**/een}", "rect{fill:/**/#f00/**/;fi/**/ll:green}")) {
                assertEquals(
                    expected = TestColors.RED,
                    actual = fillOf(result = parse(file = drawing(sheet = sheet), situation = MediaSituation())),
                    message = sheet,
                )
            }
        }

    @Test
    fun `a message quotes a condition in part and no embedded data`() =
        runTest {
            val long = "(min-resolution: 2dppx) and (x: ${"y".repeat(n = 100)})"
            assertEquals(
                expected =
                    listOf(
                        element = "could not check \"@media (min-resolution: 2dppx) and (x: ${"y".repeat(
                            n = 21,
                        )}… (140 characters)\"; skipping its rules",
                    ),
                actual =
                    messagesOf(
                        result = parse(file = drawing(sheet = "@media $long{}"), situation = MediaSituation()),
                    ),
            )
            val condition = "(x: url(data:image/png;base64,PRIVATE))"
            val sheets =
                listOf(
                    "<style>@media $condition{}</style>",
                    "<style media=\"$condition\"/>",
                    "<style>.b{cursor:data:image/png,x}@media (PRIVATE){}</style>",
                )
            for (sheet in sheets) {
                val messages = messagesOf(result = parse(file = "<svg>$sheet</svg>", situation = MediaSituation()))
                assertTrue(
                    actual = messages.any { it.startsWith(prefix = "could not check ") },
                    message = "$sheet: $messages",
                )
                assertTrue(actual = messages.none { "PRIVATE" in it }, message = "$sheet: $messages")
            }
        }

    @Test
    fun `without CSS a style element is unsupported whatever its media attribute says`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><style media="print">.a{fill:#f00}</style><rect class="a"/></svg>""",
                    css = CssPolicy.None,
                )
            assertEquals(expected = null, actual = fillOf(result = result))
            assertEquals(
                expected = listOf(element = "skipping unsupported element <style>"),
                actual = messagesOf(result = result),
            )
        }

    @Test
    fun `policies are equal when they check against the same situation`() {
        assertNotEquals(illegal = CssPolicy.None, actual = CssPolicy.Inline)
        assertEquals(expected = CssPolicy.Inline, actual = CssPolicy.Inline(media = MediaSituation()))
        assertEquals(
            expected = CssPolicy.Inline(media = MediaSituation(isDark = true)),
            actual = CssPolicy.Inline(media = MediaSituation(isDark = true)),
        )
        assertNotEquals(illegal = CssPolicy.Inline, actual = CssPolicy.Inline(media = MediaSituation(isDark = true)))
    }

    @Test
    fun `a size is zero or more`() {
        assertEquals(expected = Float.POSITIVE_INFINITY, actual = MediaSituation(width = Float.POSITIVE_INFINITY).width)
        for (size in listOf(-1f, Float.NaN)) {
            assertFailsWith<IllegalArgumentException> { MediaSituation(width = size) }
            assertFailsWith<IllegalArgumentException> { MediaSituation(height = size) }
        }
    }

    private suspend fun assertRed(sheet: String) {
        val result = parse(file = drawing(sheet = sheet), situation = MediaSituation())
        assertEquals(expected = TestColors.RED, actual = fillOf(result = result), message = sheet)
        assertEquals(expected = emptyList(), actual = messagesOf(result = result), message = sheet)
    }

    private suspend fun parse(
        file: String,
        situation: MediaSituation,
    ): ParseResult = VektorParser.parse(xml = file, css = CssPolicy.Inline(media = situation))

    private fun drawing(
        sheet: String,
        root: String = """width="400" height="300"""",
    ): String = """<svg $root><style>$sheet</style><rect class="a"/></svg>"""

    private fun fillOf(result: ParseResult): Color? =
        assertIs<SvgRect>(
            value =
                result.doc.root.children
                    .last(),
        ).style.fill
            ?.let { paint -> assertIs<Paint.Solid>(value = paint).color }

    private fun messagesOf(result: ParseResult): List<String> = result.issues.map { it.message }

    private fun skippedRule(condition: String): String = "could not check \"@media $condition\"; skipping its rules"
}
