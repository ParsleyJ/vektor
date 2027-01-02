package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPathData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Grammar coverage for `parseSvgPathData` — the SVG `d=` attribute.
 *
 * Output commands are absolute: relative variants are converted at
 * parse time, `H`/`V` lower to [PathCommand.LineTo], `S`/`T` lower to
 * [PathCommand.CubicTo]/[PathCommand.QuadTo] with the spec's
 * control-point reflection, and `A` keeps [PathCommand.ArcTo] with
 * `xAxisRotation` converted to RADIANS.
 *
 * Error policy under test: **valid prefix** (SVG spec §9.5.4 — render
 * up to but not including the first errored command), signalled via
 * `complete = false`. This deliberately differs from the
 * whole-attribute `transform` policy.
 */
class PathDataParserTest {
    @Test
    fun `M moves absolutely`() {
        assertEquals(
            expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 10f, y = 20f)),
            actual = commands(d = "M 10 20"),
        )
    }

    // ---- M / m (and implicit lineto continuation) -------------------------

    /** @covers SVG11.8.3.2.03 */
    @Test
    fun `m moves relative to the current point`() {
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 10f, y = 20f), PathCommand.MoveTo(x = 15f, y = 27f)),
            actual = commands(d = "M 10 20 m 5 7"),
        )
    }

    /** @covers SVG11.8.3.2.04 */
    @Test
    fun `extra coordinate pairs after M are implicit absolute linetos`() {
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 10f),
                ),
            actual = commands(d = "M 0 0 10 0 10 10"),
        )
    }

    /** @covers SVG11.8.3.2.05, SVG11.8.3.2.06, SVG11.8.3.2.07 */
    @Test
    fun `extra coordinate pairs after m are implicit relative linetos`() {
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 5f, y = 5f),
                    PathCommand.LineTo(x = 15f, y = 5f),
                    PathCommand.LineTo(x = 15f, y = 15f),
                ),
            actual = commands(d = "m 5 5 10 0 0 10"),
        )
    }

    /** @covers SVG11.8.3.4.01 */
    @Test
    fun `L draws absolute lines`() {
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 20f)),
            actual = commands(d = "M 0 0 L 10 20"),
        )
    }

    // ---- L / l / H / h / V / v --------------------------------------------

    /** @covers SVG11.8.3.1.03 */
    @Test
    fun `l draws relative lines`() {
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 5f, y = 5f), PathCommand.LineTo(x = 15f, y = 25f)),
            actual = commands(d = "M 5 5 l 10 20"),
        )
    }

    /** @covers SVG11.8.3.4.02 */
    @Test
    fun `H and h lower to horizontal LineTo`() {
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 5f, y = 7f),
                    PathCommand.LineTo(x = 20f, y = 7f),
                    PathCommand.LineTo(x = 30f, y = 7f),
                ),
            actual = commands(d = "M 5 7 H 20 h 10"),
        )
    }

    /** @covers SVG11.8.3.4.03 */
    @Test
    fun `V and v lower to vertical LineTo`() {
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 5f, y = 7f),
                    PathCommand.LineTo(x = 5f, y = 20f),
                    PathCommand.LineTo(x = 5f, y = 30f),
                ),
            actual = commands(d = "M 5 7 V 20 v 10"),
        )
    }

    @Test
    fun `repeated H arguments repeat the command implicitly`() {
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 20f, y = 0f),
                ),
            actual = commands(d = "M 0 0 H 10 20"),
        )
    }

    @Test
    fun `C draws an absolute cubic`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.CubicTo(x1 = 1f, y1 = 2f, x2 = 3f, y2 = 4f, x = 5f, y = 6f),
                ),
            actual = commands(d = "M 0 0 C 1 2 3 4 5 6"),
        )
    }

    // ---- C / c / S / s ------------------------------------------------------

    @Test
    fun `c draws a relative cubic`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 10f, y = 10f),
                    PathCommand.CubicTo(x1 = 11f, y1 = 12f, x2 = 13f, y2 = 14f, x = 15f, y = 16f),
                ),
            actual = commands(d = "M 10 10 c 1 2 3 4 5 6"),
        )
    }

    /** @covers SVG11.8.3.6.01 */
    @Test
    fun `S reflects the previous cubic control point`() {
        // Prev cubic second control (3,4); endpoint (5,6) → reflection (7,8).
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.CubicTo(x1 = 1f, y1 = 2f, x2 = 3f, y2 = 4f, x = 5f, y = 6f),
                    PathCommand.CubicTo(x1 = 7f, y1 = 8f, x2 = 9f, y2 = 10f, x = 11f, y = 12f),
                ),
            actual = commands(d = "M 0 0 C 1 2 3 4 5 6 S 9 10 11 12"),
        )
    }

    /** @covers SVG11.8.3.6.02 */
    @Test
    fun `S without a preceding cubic uses the current point as first control`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 5f, y = 6f),
                    PathCommand.CubicTo(x1 = 5f, y1 = 6f, x2 = 9f, y2 = 10f, x = 11f, y = 12f),
                ),
            actual = commands(d = "M 5 6 S 9 10 11 12"),
        )
    }

    @Test
    fun `s reflects relative`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.CubicTo(x1 = 1f, y1 = 2f, x2 = 3f, y2 = 4f, x = 5f, y = 6f),
                    // reflection (7,8); relative controls/end offset from (5,6).
                    PathCommand.CubicTo(x1 = 7f, y1 = 8f, x2 = 6f, y2 = 8f, x = 10f, y = 12f),
                ),
            actual = commands(d = "M 0 0 C 1 2 3 4 5 6 s 1 2 5 6"),
        )
    }

    @Test
    fun `Q draws an absolute quadratic`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.QuadTo(x1 = 1f, y1 = 2f, x = 3f, y = 4f),
                ),
            actual = commands(d = "M 0 0 Q 1 2 3 4"),
        )
    }

    // ---- Q / q / T / t ------------------------------------------------------

    @Test
    fun `q draws a relative quadratic`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 10f, y = 10f),
                    PathCommand.QuadTo(x1 = 11f, y1 = 12f, x = 13f, y = 14f),
                ),
            actual = commands(d = "M 10 10 q 1 2 3 4"),
        )
    }

    /** @covers SVG11.8.3.7.01 */
    @Test
    fun `T reflects the previous quadratic control point`() {
        // Prev quad control (1,2); endpoint (3,4) → reflection (5,6).
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.QuadTo(x1 = 1f, y1 = 2f, x = 3f, y = 4f),
                    PathCommand.QuadTo(x1 = 5f, y1 = 6f, x = 7f, y = 8f),
                ),
            actual = commands(d = "M 0 0 Q 1 2 3 4 T 7 8"),
        )
    }

    /** @covers SVG11.8.3.7.02 */
    @Test
    fun `T without a preceding quadratic uses the current point as control`() {
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 5f, y = 6f),
                    PathCommand.QuadTo(x1 = 5f, y1 = 6f, x = 7f, y = 8f),
                ),
            actual = commands(d = "M 5 6 T 7 8"),
        )
    }

    @Test
    fun `t chains reflections through consecutive quadratics`() {
        // First T after Q reflects (1,2)→(5,6); second t reflects (5,6)
        // about (7,8) → (9,10), endpoint relative to (7,8).
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.QuadTo(x1 = 1f, y1 = 2f, x = 3f, y = 4f),
                    PathCommand.QuadTo(x1 = 5f, y1 = 6f, x = 7f, y = 8f),
                    PathCommand.QuadTo(x1 = 9f, y1 = 10f, x = 11f, y = 12f),
                ),
            actual = commands(d = "M 0 0 Q 1 2 3 4 T 7 8 t 4 4"),
        )
    }

    @Test
    fun `S after a quadratic does not reflect quad control`() {
        // Reflection only chains within the same curve family.
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.QuadTo(x1 = 1f, y1 = 2f, x = 3f, y = 4f),
                    PathCommand.CubicTo(x1 = 3f, y1 = 4f, x2 = 9f, y2 = 10f, x = 11f, y = 12f),
                ),
            actual = commands(d = "M 0 0 Q 1 2 3 4 S 9 10 11 12"),
        )
    }

    @Test
    fun `A keeps ArcTo with rotation converted to radians`() {
        val cmds = commands(d = "M 0 0 A 25 15 30 1 0 50 0")
        val arc = assertIs<PathCommand.ArcTo>(value = cmds[1])
        assertEquals(expected = 25f, actual = arc.rx)
        assertEquals(expected = 15f, actual = arc.ry)
        assertTrue(
            actual = abs(x = arc.xAxisRotation - (30f / 180f * PI.toFloat())) <= 1e-6f,
            message = "xAxisRotation must be radians; got ${arc.xAxisRotation}",
        )
        assertTrue(actual = arc.largeArc)
        assertFalse(actual = arc.sweep)
        assertEquals(expected = 50f, actual = arc.x)
        assertEquals(expected = 0f, actual = arc.y)
    }

    // ---- A / a ----------------------------------------------------------------

    @Test
    fun `a resolves the endpoint relative to the current point`() {
        val cmds = commands(d = "M 10 20 a 5 5 0 0 1 15 25")
        val arc = assertIs<PathCommand.ArcTo>(value = cmds[1])
        assertEquals(expected = 25f, actual = arc.x)
        assertEquals(expected = 45f, actual = arc.y)
        assertFalse(actual = arc.largeArc)
        assertTrue(actual = arc.sweep)
    }

    @Test
    fun `packed arc flags parse as single digits`() {
        // "1140 20" = largeArc=1, sweep=1, x=40, y=20 — flags are single
        // chars and need no separators (resvg no-commawsp-* fixtures).
        val cmds = commands(d = "M 0 0 A 5 5 0 1140 20")
        val arc = assertIs<PathCommand.ArcTo>(value = cmds[1])
        assertTrue(actual = arc.largeArc)
        assertTrue(actual = arc.sweep)
        assertEquals(expected = 40f, actual = arc.x)
        assertEquals(expected = 20f, actual = arc.y)
    }

    @Test
    fun `arc flag values other than 0 or 1 stop the parse at the arc`() {
        val parsed = parseSvgPathData(raw = "M 0 0 L 5 5 A 5 5 0 2 0 40 20")
        assertFalse(actual = parsed.complete)
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 5f, y = 5f)),
            actual = parsed.data.commands,
            message = "valid prefix up to the bad arc must survive",
        )
    }

    /** @covers SVG11.8.3.3.02, SVG11.8.3.3.03 */
    @Test
    fun `Z closes and resets the current point to the subpath start`() {
        // The l after Z is relative to the subpath START (0,0), not (10,10).
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 10f),
                    PathCommand.Close,
                    PathCommand.LineTo(x = 3f, y = 4f),
                ),
            actual = commands(d = "M 0 0 L 10 0 L 10 10 Z l 3 4"),
        )
    }

    // ---- Z / z -------------------------------------------------------------------

    /** @covers SVG11.8.3.3.04 */
    @Test
    fun `z is identical to Z`() {
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 1f, y = 1f),
                    PathCommand.Close,
                ),
            actual = commands(d = "M 0 0 L 1 1 z"),
        )
    }

    /** @covers SVG11.8.3.1.02 */
    @Test
    fun `commands and numbers need no separators`() {
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            actual = commands(d = "M0,0L10,0"),
        )
    }

    // ---- number formats ------------------------------------------------------------

    @Test
    fun `negative numbers pack against the previous number`() {
        assertEquals(
            expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 10f, y = -20f)),
            actual = commands(d = "M10-20"),
        )
    }

    /** @covers SVG11.8.3.1.01 */
    @Test
    fun `double-dot decimals split into two numbers`() {
        // "1.5.5" = 1.5 then 0.5 (a second dot starts a new number).
        assertEquals(
            expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 1.5f, y = 0.5f)),
            actual = commands(d = "M1.5.5"),
        )
    }

    @Test
    fun `scientific notation parses`() {
        assertEquals(
            expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 10f, y = 0.25f)),
            actual = commands(d = "M 1e1 2.5e-1"),
        )
    }

    @Test
    fun `empty and blank d parse to an empty complete path`() {
        assertTrue(actual = parseSvgPathData(raw = "").let { it.complete && it.data.commands.isEmpty() })
        assertTrue(actual = parseSvgPathData(raw = "   ").let { it.complete && it.data.commands.isEmpty() })
    }

    // ---- error recovery (valid prefix per spec) -----------------------------------

    /** @covers SVG11.8.3.2.01 */
    @Test
    fun `path not starting with a moveto yields an empty incomplete path`() {
        val parsed = parseSvgPathData(raw = "L 10 10")
        assertFalse(actual = parsed.complete)
        assertEquals(expected = 0, actual = parsed.data.commands.size)
    }

    /** @covers SVG11.F.2.01 */
    @Test
    fun `invalid token stops at the last whole command`() {
        val parsed = parseSvgPathData(raw = "M 0 0 L 10 0 L oops 5")
        assertFalse(actual = parsed.complete)
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            actual = parsed.data.commands,
        )
    }

    @Test
    fun `missing coordinate stops at the last whole command`() {
        val parsed = parseSvgPathData(raw = "M 0 0 L 10")
        assertFalse(actual = parsed.complete)
        assertEquals(
            expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 0f, y = 0f)),
            actual = parsed.data.commands,
        )
    }

    @Test
    fun `unknown command letter stops the parse`() {
        val parsed = parseSvgPathData(raw = "M 0 0 L 5 5 X 1 2")
        assertFalse(actual = parsed.complete)
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 5f, y = 5f)),
            actual = parsed.data.commands,
        )
    }

    @Test
    fun `coordinates after Z without a command letter are an error`() {
        val parsed = parseSvgPathData(raw = "M 0 0 L 5 5 Z 1 2")
        assertFalse(actual = parsed.complete)
        assertEquals(
            expected =
                listOf(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 5f, y = 5f),
                    PathCommand.Close,
                ),
            actual = parsed.data.commands,
        )
    }

    @Test
    fun `leading whitespace before the first command is skipped`() {
        // skipWsp at scan start (distinct from the empty/blank atEnd case):
        // the cursor must advance past leading wsp before the first-moveto check.
        assertEquals(
            expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 10f, y = 20f)),
            actual = commands(d = "   \t\n M 10 20"),
        )
    }

    // ---- CharCursor-base characterization pins -----------------------
    //
    // These lock the shared-cursor primitives (skipWsp / atEnd / single-comma
    // skipCommaWsp).

    @Test
    fun `trailing whitespace after the last command stays complete`() {
        // skipCommaWsp -> skipWsp -> atEnd at the top of the loop must consume
        // trailing wsp and report a complete parse, not a dangling error.
        val parsed = parseSvgPathData(raw = "M 0 0 L 10 0   \t\n ")
        assertTrue(actual = parsed.complete, message = "trailing whitespace must not break the parse")
        assertEquals(
            expected = listOf<PathCommand>(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            actual = parsed.data.commands,
        )
    }

    @Test
    fun `a single comma is accepted as a coordinate separator everywhere`() {
        // The path skipCommaWsp swallows AT MOST one comma; a single comma
        // between every coordinate (and surrounded by wsp) is tolerated.
        assertEquals(
            expected =
                listOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                ),
            actual = commands(d = "M 0 , 0 L 10 , 0"),
        )
    }

    @Test
    fun `a leading comma before the first coordinate stops the parse`() {
        // After the M letter, skipWsp does NOT eat a comma, so readNumber sees
        // ',' and fails — valid-prefix recovery with nothing emitted yet.
        val parsed = parseSvgPathData(raw = "M , 0 0")
        assertFalse(actual = parsed.complete)
        assertEquals(expected = 0, actual = parsed.data.commands.size)
    }

    @Test
    fun `a doubled comma between coordinates stops the parse at the valid prefix`() {
        // skipCommaWsp swallows only ONE comma; the second comma is left for
        // readNumber, which fails the y read and falls into the ordinary
        // valid-prefix path — here the MoveTo never completes.
        val parsed = parseSvgPathData(raw = "M 0 ,, 0")
        assertFalse(actual = parsed.complete)
        assertEquals(expected = 0, actual = parsed.data.commands.size)
    }

    private fun commands(d: String): List<PathCommand> {
        val parsed = parseSvgPathData(raw = d)
        assertTrue(actual = parsed.complete, message = "expected a complete parse for: $d")
        return parsed.data.commands
    }
}
