package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * Parser tests for `<textPath>`.
 *
 * Verifies that [parseTextPath] correctly reads `href` / `xlink:href`,
 * `startOffset` (user units and percentages), and recursively captures
 * child runs (`<tspan>`, text nodes).
 */
class TextPathParseTest {
    // -------------------------------------------------------------------------
    // P1 — basic href capture (leading '#' stripped)
    // -------------------------------------------------------------------------

    /**
     * A `<textPath href="#p" startOffset="30">abc</textPath>` inside a
     * `<text>` must produce exactly one [SvgTextRun.TextPath] with:
     * - [SvgTextRun.TextPath.href] == `"p"` (leading `#` stripped, mirroring
     *   [SvgTextRun.Tref]),
     * - [SvgTextRun.TextPath.startOffset] value == `30f` in user units, and
     * - its [SvgTextRun.TextPath.runs] containing exactly one [SvgTextRun.Text]
     *   with content `"abc"`.
     */
    @Test
    fun `textPath with href and startOffset parses to a TextPath run`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text><textPath href="#p" startOffset="30">abc</textPath></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be a <text>",
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    value = t.runs.single(),
                    message = "expected exactly one TextPath run; got ${t.runs}",
                )
            assertEquals(expected = "p", actual = run.href, message = "leading '#' must be stripped from href")
            assertEquals(expected = 30f, actual = run.startOffset.value, message = "startOffset value must be 30")
            assertEquals(
                expected = LengthUnit.USER,
                actual = run.startOffset.unit,
                message = "startOffset without '%' must be a user-unit Length",
            )
            val child =
                assertIs<SvgTextRun.Text>(
                    value = run.runs.single(),
                    message = "TextPath must contain exactly one Text run; got ${run.runs}",
                )
            assertEquals(expected = "abc", actual = child.content, message = "child text content must be 'abc'")
        }

    // -------------------------------------------------------------------------
    // P2 — xlink:href accepted equivalently to href
    // -------------------------------------------------------------------------

    /**
     * `xlink:href="#p"` must be accepted as an alternative to `href="#p"` and
     * produce the same [SvgTextRun.TextPath.href] value.
     */
    @Test
    fun `textPath with xlink href is read as href`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg xmlns:xlink="http://www.w3.org/1999/xlink">""" +
                            """<text><textPath xlink:href="#p">x</textPath></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    value = t.runs.single(),
                    message = "expected a TextPath run; got ${t.runs}",
                )
            assertEquals(
                expected = "p",
                actual = run.href,
                message = "xlink:href must be stripped and captured as href",
            )
        }

    // -------------------------------------------------------------------------
    // P3 — percentage startOffset
    // -------------------------------------------------------------------------

    /**
     * `startOffset="10%"` must parse to a [Length] with value `10f` and
     * unit [LengthUnit.PERCENT] (so `%` defers resolution against the
     * referenced path's total length to layout time).
     */
    @Test
    fun `textPath startOffset with percent parses to a PERCENT Length`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text><textPath href="#p" startOffset="10%">x</textPath></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    value = t.runs.single(),
                    message = "expected a TextPath run; got ${t.runs}",
                )
            assertEquals(
                expected = LengthUnit.PERCENT,
                actual = run.startOffset.unit,
                message = "startOffset '10%' must parse to PERCENT unit",
            )
            assertEquals(expected = 10f, actual = run.startOffset.value, message = "percentage value must be 10")
        }

    // -------------------------------------------------------------------------
    // P4 — no href parses to TextPath with empty href
    // -------------------------------------------------------------------------

    /**
     * A `<textPath>` with NO href attribute must still parse to a
     * [SvgTextRun.TextPath] with [SvgTextRun.TextPath.href] == `""`.
     * Resolution failure is handled in the projection stage, not here.
     */
    @Test
    fun `textPath with no href parses to a TextPath with empty href`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text><textPath>abc</textPath></text></svg>""")
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    value = t.runs.single(),
                    message = "expected a TextPath run even without href; got ${t.runs}",
                )
            assertEquals(expected = "", actual = run.href, message = "missing href must produce an empty href string")
        }

    // -------------------------------------------------------------------------
    // P5 — nested tspan inside textPath is captured in runs
    // -------------------------------------------------------------------------

    /**
     * A `<tspan>` nested inside a `<textPath>` must be captured as a
     * [SvgTextRun.Tspan] in [SvgTextRun.TextPath.runs], not silently dropped.
     */
    @Test
    fun `tspan nested inside textPath is captured in the TextPath runs`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text><textPath href="#p"><tspan>hi</tspan></textPath></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    value = t.runs.single(),
                    message = "expected a TextPath run; got ${t.runs}",
                )
            val child =
                assertIs<SvgTextRun.Tspan>(
                    value = run.runs.single(),
                    message = "nested tspan must be captured in TextPath.runs; got ${run.runs}",
                )
            val text =
                assertIs<SvgTextRun.Text>(
                    value = child.runs.single(),
                    message = "tspan must contain the 'hi' Text run; got ${child.runs}",
                )
            assertEquals(expected = "hi", actual = text.content, message = "nested tspan text must be 'hi'")
        }
}
