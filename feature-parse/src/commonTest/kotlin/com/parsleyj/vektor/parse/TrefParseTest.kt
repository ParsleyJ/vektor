package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Parser tests for `<tref xlink:href="#id">`.
 *
 * `<tref>` is handled by a `"tref" -> parseTref(ctx)` arm in [parseTextRuns],
 * which emits an [SvgTextRun.Tref] into the enclosing `<text>`'s `runs`.
 */
class TrefParseTest {
    // -------------------------------------------------------------------------
    // T1 — basic href capture
    // -------------------------------------------------------------------------

    /**
     * A `<tref xlink:href="#t"/>` inside a `<text>` must produce exactly one
     * [SvgTextRun.Tref] with [SvgTextRun.Tref.href] == `"t"` (leading `#` stripped).
     */
    @Test
    fun `tref inside text parses to a Tref run with the href captured`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text><tref xlink:href="#t"/></text></svg>""")
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.Tref>(
                    value = t.runs.single(),
                    message = "expected a single Tref run; got ${t.runs}",
                )
            assertEquals(expected = "t", actual = run.href, message = "leading '#' must be stripped from href")
        }

    // -------------------------------------------------------------------------
    // T2 — own pen controls and style attributes
    // -------------------------------------------------------------------------

    /**
     * `x`, `dx`, and presentation attributes (e.g. `fill`) on the `<tref>` itself
     * must land on the resulting [SvgTextRun.Tref]'s pen fields and [SvgTextRun.Tref.style].
     */
    @Test
    fun `tref reads its own x and dx and style attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text><tref x="33" dx="2" fill="black" xlink:href="#t"/></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.Tref>(
                    value = t.runs.single(),
                    message = "expected a single Tref run; got ${t.runs}",
                )
            assertEquals(expected = 33f, actual = run.x, message = "x attribute must be parsed")
            assertEquals(expected = 2f, actual = run.dx, message = "dx attribute must be parsed")
            // fill="black" → Paint.Solid with the black colour; any non-null,
            // non-None paint value confirms the attribute landed.
            val fill = run.style.fill
            assertIs<Paint.Solid>(value = fill, message = "fill='black' must produce a Paint.Solid on the tref style")
        }

    // -------------------------------------------------------------------------
    // T3 — non-prefixed href attribute
    // -------------------------------------------------------------------------

    /**
     * The plain `href` attribute (without `xlink:` prefix) must also be read.
     * The same [SvgTextRun.Tref.href] stripping applies.
     */
    @Test
    fun `tref with href attribute without xlink prefix is read`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text><tref href="#t"/></text></svg>""")
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val run =
                assertIs<SvgTextRun.Tref>(
                    value = t.runs.single(),
                    message = "expected a single Tref run from plain href; got ${t.runs}",
                )
            assertEquals(expected = "t", actual = run.href, message = "plain href must work without xlink prefix")
        }

    // -------------------------------------------------------------------------
    // T4 — child elements of <tref> do NOT leak into runs
    // -------------------------------------------------------------------------

    /**
     * `<tref>` is an SVG-1.1 deprecated element with no recognized children.
     * Any child nodes (e.g. `<title>`) must NOT be promoted into the run list.
     * The result is exactly ONE [SvgTextRun.Tref]; the title is silently consumed.
     */
    @Test
    fun `tref children are not parsed as content`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text><tref xlink:href="#t"><title>x</title></tref></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = 1,
                actual = t.runs.size,
                message = "exactly one run (the Tref itself); child <title> must not leak into runs",
            )
            assertIs<SvgTextRun.Tref>(
                value = t.runs.single(),
                message = "the single run must be a Tref; got ${t.runs}",
            )
        }
}
