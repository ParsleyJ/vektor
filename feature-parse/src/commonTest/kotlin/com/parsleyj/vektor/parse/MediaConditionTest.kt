package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.MediaSituation
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a media condition says, by [Media Queries 4](https://www.w3.org/TR/mediaqueries-4/), in an `@media` rule and in a `media` attribute. */
class MediaConditionTest {
    @Test
    fun `an at-rule applies when its condition is true`() =
        runTest {
            assertEquals(
                expected = emptyList(),
                actual =
                    wrongRows { condition ->
                        "<style>@media $condition{.a{fill:red}}</style>"
                    },
            )
        }

    @Test
    fun `a style element applies when the condition in its media attribute is true`() =
        runTest {
            assertEquals(
                expected = emptyList(),
                actual =
                    wrongRows { condition ->
                        """<style media="$condition">.a{fill:red}</style>"""
                    },
            )
        }

    @Test
    fun `the end of a media attribute closes its parentheses`() =
        runTest {
            assertEquals(
                expected = Answer.Yes,
                actual =
                    answerOf(
                        style = """<style media="(min-width: 400px">.a{fill:red}</style>""",
                        situation = MediaSituation(),
                    ),
            )
            assertEquals(
                expected = Answer.No,
                actual =
                    answerOf(
                        style = """<style media="screen and (min-width: 401px">.a{fill:red}</style>""",
                        situation = MediaSituation(),
                    ),
            )
        }

    /** The conditions of [TABLE] that a [style] element made from them answers in another way, with that answer. */
    private suspend fun wrongRows(style: (condition: String) -> String): List<String> =
        TABLE.flatMap { rows ->
            rows.conditions.mapNotNull { condition ->
                val answer =
                    answerOf(
                        style =
                            style(
                                condition
                                    .replace(
                                        oldValue = "<",
                                        newValue = "&lt;",
                                    ).replace(oldValue = ">", newValue = "&gt;"),
                            ),
                        situation = rows.situation,
                    )
                if (answer == rows.answer) {
                    null
                } else {
                    "'$condition' in ${rows.situation}: $answer, not ${rows.answer}"
                }
            }
        }

    private suspend fun answerOf(
        style: String,
        situation: MediaSituation,
    ): Answer {
        val drawing = """<svg width="400" height="300">$style<rect class="a"/></svg>"""
        val result = VektorParser.parse(xml = drawing, css = CssPolicy.Inline(media = situation))
        val rect =
            result.doc.root.children
                .filterIsInstance<SvgRect>()
                .single()
        val applies = rect.style.fill == Paint.Solid(color = TestColors.RED)
        return when (result.issues.map { it.severity } to applies) {
            emptyList<Severity>() to true -> Answer.Yes
            emptyList<Severity>() to false -> Answer.No
            listOf(element = Severity.Warning) to false -> Answer.Unchecked
            else -> Answer.Other
        }
    }

    private enum class Answer {
        Yes,
        No,

        /** The condition can't be checked: the rules don't apply, and one warning says so. */
        Unchecked,

        /** None of these, which is always wrong. */
        Other,
    }

    private class Rows(
        val situation: MediaSituation,
        val answer: Answer,
        vararg val conditions: String,
    )

    private companion object {
        /** All conditions are about a drawing of 400 by 300. */
        val TABLE: List<Rows> =
            listOf(
                Rows(
                    situation = MediaSituation(),
                    answer = Answer.Yes,
                    // No condition, media types, `not` and `only`.
                    "",
                    "  ",
                    "all",
                    "screen",
                    "SCREEN",
                    "only screen",
                    "not print",
                    "not tv",
                    "not no-such-type",
                    "Not Print",
                    // One true entry of a list is enough.
                    "print, screen",
                    "tv,(min-width: 400px)",
                    "(min-resolution: 2dppx), screen",
                    "screen, (min-resolution: 2dppx)",
                    ", screen",
                    "((, ;)), screen",
                    // Width and height, in every unit. One inch is 96, one em 16.
                    "(min-width: 400px)",
                    "(max-width: 400px)",
                    "(width: 400px)",
                    "(width: 25em)",
                    "(width: 300pt)",
                    "(width: 25pc)",
                    "(min-width: 4in)",
                    "(max-width: 4.2in)",
                    "(min-width: 10cm)",
                    "(max-width: 11cm)",
                    "(min-width: 105mm)",
                    "(max-width: 106mm)",
                    "(min-width: 0)",
                    "(min-width: -1px)",
                    "(min-height: 300px)",
                    "(max-height: 300px)",
                    "(height: 300px)",
                    "(orientation: landscape)",
                    "(prefers-color-scheme: light)",
                    // Combined.
                    "screen and (min-width: 400px)",
                    "screen and (min-width: 100px) and (max-width: 500px)",
                    "(min-width: 100px) and (max-width: 500px)",
                    "(min-width: 100px)and (max-width: 500px)",
                    "not print and (min-width: 100px)",
                    "not screen and (min-width: 500px)",
                    "not (prefers-color-scheme: dark)",
                    "screen and not (orientation: portrait)",
                    // False and unknown is false, so its negation is true.
                    "not print and (min-resolution: 2dppx)",
                    // Case, white space and comments.
                    "( MIN-WIDTH : 400PX )",
                    "\n\tonly\nscreen\n and\t(\nmin-width\n:\n400px\n)\n",
                    "/**/screen/**/and/**/(/**/min-width/**/:/**/400px/**/)/**/",
                    "/* print, */ screen /* and (min-width: 500px) */",
                ),
                Rows(
                    situation = MediaSituation(),
                    answer = Answer.No,
                    "print",
                    "PRINT",
                    "only print",
                    "not all",
                    "not screen",
                    "tv",
                    "handheld",
                    "speech",
                    "no-such-type",
                    "print, tv",
                    "(min-width: 401px)",
                    "(max-width: 399px)",
                    "(width: 399px)",
                    "(width: -400px)",
                    "(max-width: 0)",
                    "(max-width: -1px)",
                    "(min-width: 25.1em)",
                    "(max-width: 299pt)",
                    "(min-height: 301px)",
                    "(max-height: 299px)",
                    "(height: 400px)",
                    "(orientation: portrait)",
                    "(prefers-color-scheme: dark)",
                    "screen and (min-width: 500px)",
                    "print and (min-width: 100px)",
                    "(min-width: 100px) and (max-width: 200px)",
                    "not screen and (min-width: 100px)",
                    "not (min-width: 100px)",
                    "screen and not (min-width: 100px)",
                    // False whatever the resolution is.
                    "print and (min-resolution: 2dppx)",
                    "(min-width: 500px) and (min-resolution: 2dppx)",
                ),
                Rows(
                    situation = MediaSituation(),
                    answer = Answer.Unchecked,
                    // Features and values that aren't read, also behind `not`.
                    "(min-resolution: 2dppx)",
                    "not (min-resolution: 2dppx)",
                    "screen and (min-resolution: 2dppx)",
                    "not screen and (min-resolution: 2dppx)",
                    "print, (min-resolution: 2dppx)",
                    "(width >= 100px)",
                    "(100px <= width <= 500px)",
                    "(width)",
                    "(min-width)",
                    "(min-width:)",
                    "(min-width: 100)",
                    "(min-width: 100 px)",
                    "(min-width: 50%)",
                    "(min-width: 6ex)",
                    "(min-width: 6rem)",
                    "(min-width: calc(1px + 1px))",
                    "(min-width: 100px: 1)",
                    "(orientation: square)",
                    "(prefers-color-scheme: no-preference)",
                    "((min-width: 100px))",
                    "()",
                    // Not a condition by the grammar.
                    "(min-width: 100px) or (min-width: 200px)",
                    "screen and(min-width: 100px)",
                    "not(min-width: 500px)",
                    "screen and",
                    "and",
                    "or",
                    "not",
                    "only",
                    "layer",
                    "not not screen",
                    "only (min-width: 100px)",
                    "not (min-width: 500px) and (min-height: 100px)",
                    "(min-width: 100px) and not (min-height: 500px)",
                    "screen and (min-width: 100px) and not (min-height: 500px)",
                    "(min-width: 100px) (min-height: 100px)",
                    "(min-width: 100px) and screen",
                    "screen (min-width: 100px)",
                    "screen and print",
                    "screen print",
                    "scr/**/een",
                    "(min-/**/width: 100px)",
                    "3d",
                    "screen)",
                    "'screen'",
                    "print,",
                ),
                Rows(
                    situation = MediaSituation(isPrint = true),
                    answer = Answer.Yes,
                    "print",
                    "all",
                    "not screen",
                    "only print and (orientation: landscape)",
                    "(prefers-color-scheme: light)",
                ),
                Rows(
                    situation = MediaSituation(isPrint = true),
                    answer = Answer.No,
                    "screen",
                    "not print",
                    "tv",
                    "print and (min-width: 401px)",
                ),
                Rows(
                    situation = MediaSituation(isDark = true),
                    answer = Answer.Yes,
                    "(prefers-color-scheme: dark)",
                    "(Prefers-Color-Scheme: DARK)",
                    "screen and (prefers-color-scheme: dark)",
                    "not (prefers-color-scheme: light)",
                ),
                Rows(
                    situation = MediaSituation(isDark = true),
                    answer = Answer.No,
                    "(prefers-color-scheme: light)",
                    "print and (prefers-color-scheme: dark)",
                ),
                Rows(
                    situation = MediaSituation(width = 600f),
                    answer = Answer.Yes,
                    "(min-width: 600px)",
                    "(width: 600px) and (height: 300px)",
                    "(orientation: landscape)",
                ),
                Rows(
                    situation = MediaSituation(width = 600f),
                    answer = Answer.No,
                    "(width: 400px)",
                    "(max-width: 599px)",
                ),
                Rows(
                    situation = MediaSituation(width = 300f),
                    answer = Answer.Yes,
                    "(orientation: portrait)",
                    "(max-width: 300px)",
                ),
                Rows(situation = MediaSituation(width = 300f), answer = Answer.No, "(orientation: landscape)"),
                Rows(
                    situation = MediaSituation(height = 900f),
                    answer = Answer.Yes,
                    "(orientation: portrait)",
                    "(width: 400px) and (height: 900px)",
                ),
                Rows(
                    situation = MediaSituation(width = 0f, height = 0f),
                    answer = Answer.Yes,
                    "(max-width: 0)",
                    "(orientation: portrait)",
                ),
                Rows(situation = MediaSituation(width = 0f, height = 0f), answer = Answer.No, "(min-width: 1px)"),
            )
    }
}
