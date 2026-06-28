package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * Parser RED tests for `<textPath>` (TXT-8 #73).
 *
 * All five tests are RED at scaffold: [parseTextPath] is a `TODO()` stub,
 * so the dispatch arm that calls it throws [NotImplementedError] instead of
 * producing a [SvgTextRun.TextPath].
 *
 * GREEN wires the full attribute-read + child-run recursion in
 * [parseTextPath].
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
     *
     * RED: [parseTextPath] is a `TODO()` stub → [NotImplementedError] is thrown
     * during parsing, so [parse] either propagates the error or the resulting
     * [SvgText.runs] is empty and [assertIs] fails.
     */
    @Test
    fun `textPath with href and startOffset parses to a TextPath run`() =
        runTest {
            val result =
                parse("""<svg><text><textPath href="#p" startOffset="30">abc</textPath></text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                    "root child must be a <text>",
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    t.runs.single(),
                    "expected exactly one TextPath run; got ${t.runs}",
                )
            assertEquals("p", run.href, "leading '#' must be stripped from href")
            assertEquals(30f, run.startOffset.value, "startOffset value must be 30")
            assertEquals(
                LengthUnit.USER,
                run.startOffset.unit,
                "startOffset without '%' must be a user-unit Length",
            )
            val child =
                assertIs<SvgTextRun.Text>(
                    run.runs.single(),
                    "TextPath must contain exactly one Text run; got ${run.runs}",
                )
            assertEquals("abc", child.content, "child text content must be 'abc'")
        }

    // -------------------------------------------------------------------------
    // P2 — xlink:href accepted equivalently to href
    // -------------------------------------------------------------------------

    /**
     * `xlink:href="#p"` must be accepted as an alternative to `href="#p"` and
     * produce the same [SvgTextRun.TextPath.href] value.
     *
     * RED: [parseTextPath] is a `TODO()` stub.
     */
    @Test
    fun `textPath with xlink href is read as href`() =
        runTest {
            val result =
                parse(
                    """<svg xmlns:xlink="http://www.w3.org/1999/xlink">""" +
                        """<text><textPath xlink:href="#p">x</textPath></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    t.runs.single(),
                    "expected a TextPath run; got ${t.runs}",
                )
            assertEquals("p", run.href, "xlink:href must be stripped and captured as href")
        }

    // -------------------------------------------------------------------------
    // P3 — percentage startOffset
    // -------------------------------------------------------------------------

    /**
     * `startOffset="10%"` must parse to a [Length] with value `10f` and
     * unit [LengthUnit.PERCENT] (so `%` defers resolution against the
     * referenced path's total length to layout time).
     *
     * RED: [parseTextPath] is a `TODO()` stub.
     */
    @Test
    fun `textPath startOffset with percent parses to a PERCENT Length`() =
        runTest {
            val result =
                parse("""<svg><text><textPath href="#p" startOffset="10%">x</textPath></text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    t.runs.single(),
                    "expected a TextPath run; got ${t.runs}",
                )
            assertEquals(
                LengthUnit.PERCENT,
                run.startOffset.unit,
                "startOffset '10%' must parse to PERCENT unit",
            )
            assertEquals(10f, run.startOffset.value, "percentage value must be 10")
        }

    // -------------------------------------------------------------------------
    // P4 — no href parses to TextPath with empty href
    // -------------------------------------------------------------------------

    /**
     * A `<textPath>` with NO href attribute must still parse to a
     * [SvgTextRun.TextPath] with [SvgTextRun.TextPath.href] == `""`.
     * Resolution failure is handled in the projection stage, not here.
     *
     * RED: [parseTextPath] is a `TODO()` stub.
     */
    @Test
    fun `textPath with no href parses to a TextPath with empty href`() =
        runTest {
            val result = parse("""<svg><text><textPath>abc</textPath></text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    t.runs.single(),
                    "expected a TextPath run even without href; got ${t.runs}",
                )
            assertEquals("", run.href, "missing href must produce an empty href string")
        }

    // -------------------------------------------------------------------------
    // P5 — nested tspan inside textPath is captured in runs
    // -------------------------------------------------------------------------

    /**
     * A `<tspan>` nested inside a `<textPath>` must be captured as a
     * [SvgTextRun.Tspan] in [SvgTextRun.TextPath.runs], not silently dropped.
     *
     * RED: [parseTextPath] is a `TODO()` stub.
     */
    @Test
    fun `tspan nested inside textPath is captured in the TextPath runs`() =
        runTest {
            val result =
                parse(
                    """<svg><text><textPath href="#p"><tspan>hi</tspan></textPath></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.TextPath>(
                    t.runs.single(),
                    "expected a TextPath run; got ${t.runs}",
                )
            val child =
                assertIs<SvgTextRun.Tspan>(
                    run.runs.single(),
                    "nested tspan must be captured in TextPath.runs; got ${run.runs}",
                )
            val text =
                assertIs<SvgTextRun.Text>(
                    child.runs.single(),
                    "tspan must contain the 'hi' Text run; got ${child.runs}",
                )
            assertEquals("hi", text.content, "nested tspan text must be 'hi'")
        }
}
