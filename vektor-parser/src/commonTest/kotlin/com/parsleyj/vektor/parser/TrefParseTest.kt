package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Parser RED tests for `<tref xlink:href="#id">` (TXT-13 #210).
 *
 * All four tests are RED at scaffold: the parser's [parseTextRuns] falls
 * through `<tref>` to its unknown-element skip (records an Info issue and
 * emits no run), so `runs` never contains a [SvgTextRun.Tref].
 *
 * GREEN wires a `"tref" -> parseTref(ctx)` arm in [parseTextRuns].
 */
class TrefParseTest {
    // -------------------------------------------------------------------------
    // T1 — basic href capture
    // -------------------------------------------------------------------------

    /**
     * A `<tref xlink:href="#t"/>` inside a `<text>` must produce exactly one
     * [SvgTextRun.Tref] with [SvgTextRun.Tref.href] == `"t"` (leading `#` stripped).
     *
     * RED: parser skips `<tref>` entirely → [SvgText.runs] is empty →
     * `assertIs<SvgTextRun.Tref>` fails on the missing run.
     */
    @Test
    fun `tref inside text parses to a Tref run with the href captured`() =
        runTest {
            val result = parse("""<svg><text><tref xlink:href="#t"/></text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.Tref>(
                    t.runs.single(),
                    "expected a single Tref run; got ${t.runs}",
                )
            assertEquals("t", run.href, "leading '#' must be stripped from href")
        }

    // -------------------------------------------------------------------------
    // T2 — own pen controls and style attributes
    // -------------------------------------------------------------------------

    /**
     * `x`, `dx`, and presentation attributes (e.g. `fill`) on the `<tref>` itself
     * must land on the resulting [SvgTextRun.Tref]'s pen fields and [SvgTextRun.Tref.style].
     *
     * RED: same cause — no Tref run is produced.
     */
    @Test
    fun `tref reads its own x and dx and style attributes`() =
        runTest {
            val result =
                parse(
                    """<svg><text><tref x="33" dx="2" fill="black" xlink:href="#t"/></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.Tref>(
                    t.runs.single(),
                    "expected a single Tref run; got ${t.runs}",
                )
            assertEquals(33f, run.x, "x attribute must be parsed")
            assertEquals(2f, run.dx, "dx attribute must be parsed")
            // fill="black" → Paint.Solid with the black colour; any non-null,
            // non-None paint value confirms the attribute landed.
            val fill = run.style.fill
            assertIs<Paint.Solid>(fill, "fill='black' must produce a Paint.Solid on the tref style")
        }

    // -------------------------------------------------------------------------
    // T3 — non-prefixed href attribute
    // -------------------------------------------------------------------------

    /**
     * The plain `href` attribute (without `xlink:` prefix) must also be read.
     * The same [SvgTextRun.Tref.href] stripping applies.
     *
     * RED: no Tref run is produced at scaffold.
     */
    @Test
    fun `tref with href attribute without xlink prefix is read`() =
        runTest {
            val result = parse("""<svg><text><tref href="#t"/></text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val run =
                assertIs<SvgTextRun.Tref>(
                    t.runs.single(),
                    "expected a single Tref run from plain href; got ${t.runs}",
                )
            assertEquals("t", run.href, "plain href must work without xlink prefix")
        }

    // -------------------------------------------------------------------------
    // T4 — child elements of <tref> do NOT leak into runs
    // -------------------------------------------------------------------------

    /**
     * `<tref>` is an SVG-1.1 deprecated element with no recognized children.
     * Any child nodes (e.g. `<title>`) must NOT be promoted into the run list.
     * The result is exactly ONE [SvgTextRun.Tref]; the title is silently consumed.
     *
     * RED: at scaffold the parser skips `<tref>` → zero runs → `single()` throws
     * on the empty list, or assertIs fails.
     */
    @Test
    fun `tref children are not parsed as content`() =
        runTest {
            val result =
                parse(
                    """<svg><text><tref xlink:href="#t"><title>x</title></tref></text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                1,
                t.runs.size,
                "exactly one run (the Tref itself); child <title> must not leak into runs",
            )
            assertIs<SvgTextRun.Tref>(
                t.runs.single(),
                "the single run must be a Tref; got ${t.runs}",
            )
        }
}
