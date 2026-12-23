package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.path.PathCommand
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
        assertEquals(listOf<PathCommand>(PathCommand.MoveTo(10f, 20f)), commands("M 10 20"))
    }

    // ---- M / m (and implicit lineto continuation) -------------------------

    /** @covers SVG11.8.3.2.03 */
    @Test
    fun `m moves relative to the current point`() {
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(10f, 20f), PathCommand.MoveTo(15f, 27f)),
            commands("M 10 20 m 5 7"),
        )
    }

    /** @covers SVG11.8.3.2.04 */
    @Test
    fun `extra coordinate pairs after M are implicit absolute linetos`() {
        assertEquals(
            listOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
            ),
            commands("M 0 0 10 0 10 10"),
        )
    }

    /** @covers SVG11.8.3.2.05, SVG11.8.3.2.06, SVG11.8.3.2.07 */
    @Test
    fun `extra coordinate pairs after m are implicit relative linetos`() {
        assertEquals(
            listOf(
                PathCommand.MoveTo(5f, 5f),
                PathCommand.LineTo(15f, 5f),
                PathCommand.LineTo(15f, 15f),
            ),
            commands("m 5 5 10 0 0 10"),
        )
    }

    /** @covers SVG11.8.3.4.01 */
    @Test
    fun `L draws absolute lines`() {
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 20f)),
            commands("M 0 0 L 10 20"),
        )
    }

    // ---- L / l / H / h / V / v --------------------------------------------

    /** @covers SVG11.8.3.1.03 */
    @Test
    fun `l draws relative lines`() {
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(5f, 5f), PathCommand.LineTo(15f, 25f)),
            commands("M 5 5 l 10 20"),
        )
    }

    /** @covers SVG11.8.3.4.02 */
    @Test
    fun `H and h lower to horizontal LineTo`() {
        assertEquals(
            listOf(
                PathCommand.MoveTo(5f, 7f),
                PathCommand.LineTo(20f, 7f),
                PathCommand.LineTo(30f, 7f),
            ),
            commands("M 5 7 H 20 h 10"),
        )
    }

    /** @covers SVG11.8.3.4.03 */
    @Test
    fun `V and v lower to vertical LineTo`() {
        assertEquals(
            listOf(
                PathCommand.MoveTo(5f, 7f),
                PathCommand.LineTo(5f, 20f),
                PathCommand.LineTo(5f, 30f),
            ),
            commands("M 5 7 V 20 v 10"),
        )
    }

    @Test
    fun `repeated H arguments repeat the command implicitly`() {
        assertEquals(
            listOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(20f, 0f),
            ),
            commands("M 0 0 H 10 20"),
        )
    }

    @Test
    fun `C draws an absolute cubic`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.CubicTo(1f, 2f, 3f, 4f, 5f, 6f),
            ),
            commands("M 0 0 C 1 2 3 4 5 6"),
        )
    }

    // ---- C / c / S / s ------------------------------------------------------

    @Test
    fun `c draws a relative cubic`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(10f, 10f),
                PathCommand.CubicTo(11f, 12f, 13f, 14f, 15f, 16f),
            ),
            commands("M 10 10 c 1 2 3 4 5 6"),
        )
    }

    /** @covers SVG11.8.3.6.01 */
    @Test
    fun `S reflects the previous cubic control point`() {
        // Prev cubic second control (3,4); endpoint (5,6) → reflection (7,8).
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.CubicTo(1f, 2f, 3f, 4f, 5f, 6f),
                PathCommand.CubicTo(7f, 8f, 9f, 10f, 11f, 12f),
            ),
            commands("M 0 0 C 1 2 3 4 5 6 S 9 10 11 12"),
        )
    }

    /** @covers SVG11.8.3.6.02 */
    @Test
    fun `S without a preceding cubic uses the current point as first control`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(5f, 6f),
                PathCommand.CubicTo(5f, 6f, 9f, 10f, 11f, 12f),
            ),
            commands("M 5 6 S 9 10 11 12"),
        )
    }

    @Test
    fun `s reflects relative`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.CubicTo(1f, 2f, 3f, 4f, 5f, 6f),
                // reflection (7,8); relative controls/end offset from (5,6).
                PathCommand.CubicTo(7f, 8f, 6f, 8f, 10f, 12f),
            ),
            commands("M 0 0 C 1 2 3 4 5 6 s 1 2 5 6"),
        )
    }

    @Test
    fun `Q draws an absolute quadratic`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.QuadTo(1f, 2f, 3f, 4f),
            ),
            commands("M 0 0 Q 1 2 3 4"),
        )
    }

    // ---- Q / q / T / t ------------------------------------------------------

    @Test
    fun `q draws a relative quadratic`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(10f, 10f),
                PathCommand.QuadTo(11f, 12f, 13f, 14f),
            ),
            commands("M 10 10 q 1 2 3 4"),
        )
    }

    /** @covers SVG11.8.3.7.01 */
    @Test
    fun `T reflects the previous quadratic control point`() {
        // Prev quad control (1,2); endpoint (3,4) → reflection (5,6).
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.QuadTo(1f, 2f, 3f, 4f),
                PathCommand.QuadTo(5f, 6f, 7f, 8f),
            ),
            commands("M 0 0 Q 1 2 3 4 T 7 8"),
        )
    }

    /** @covers SVG11.8.3.7.02 */
    @Test
    fun `T without a preceding quadratic uses the current point as control`() {
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(5f, 6f),
                PathCommand.QuadTo(5f, 6f, 7f, 8f),
            ),
            commands("M 5 6 T 7 8"),
        )
    }

    @Test
    fun `t chains reflections through consecutive quadratics`() {
        // First T after Q reflects (1,2)→(5,6); second t reflects (5,6)
        // about (7,8) → (9,10), endpoint relative to (7,8).
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.QuadTo(1f, 2f, 3f, 4f),
                PathCommand.QuadTo(5f, 6f, 7f, 8f),
                PathCommand.QuadTo(9f, 10f, 11f, 12f),
            ),
            commands("M 0 0 Q 1 2 3 4 T 7 8 t 4 4"),
        )
    }

    @Test
    fun `S after a quadratic does not reflect quad control`() {
        // Reflection only chains within the same curve family.
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.QuadTo(1f, 2f, 3f, 4f),
                PathCommand.CubicTo(3f, 4f, 9f, 10f, 11f, 12f),
            ),
            commands("M 0 0 Q 1 2 3 4 S 9 10 11 12"),
        )
    }

    @Test
    fun `A keeps ArcTo with rotation converted to radians`() {
        val cmds = commands("M 0 0 A 25 15 30 1 0 50 0")
        val arc = assertIs<PathCommand.ArcTo>(cmds[1])
        assertEquals(25f, arc.rx)
        assertEquals(15f, arc.ry)
        assertTrue(
            abs(arc.xAxisRotation - (30f / 180f * PI.toFloat())) <= 1e-6f,
            "xAxisRotation must be radians; got ${arc.xAxisRotation}",
        )
        assertTrue(arc.largeArc)
        assertFalse(arc.sweep)
        assertEquals(50f, arc.x)
        assertEquals(0f, arc.y)
    }

    // ---- A / a ----------------------------------------------------------------

    @Test
    fun `a resolves the endpoint relative to the current point`() {
        val cmds = commands("M 10 20 a 5 5 0 0 1 15 25")
        val arc = assertIs<PathCommand.ArcTo>(cmds[1])
        assertEquals(25f, arc.x)
        assertEquals(45f, arc.y)
        assertFalse(arc.largeArc)
        assertTrue(arc.sweep)
    }

    @Test
    fun `packed arc flags parse as single digits`() {
        // "1140 20" = largeArc=1, sweep=1, x=40, y=20 — flags are single
        // chars and need no separators (resvg no-commawsp-* fixtures).
        val cmds = commands("M 0 0 A 5 5 0 1140 20")
        val arc = assertIs<PathCommand.ArcTo>(cmds[1])
        assertTrue(arc.largeArc)
        assertTrue(arc.sweep)
        assertEquals(40f, arc.x)
        assertEquals(20f, arc.y)
    }

    @Test
    fun `arc flag values other than 0 or 1 stop the parse at the arc`() {
        val parsed = parseSvgPathData("M 0 0 L 5 5 A 5 5 0 2 0 40 20")
        assertFalse(parsed.complete)
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(5f, 5f)),
            parsed.data.commands,
            "valid prefix up to the bad arc must survive",
        )
    }

    /** @covers SVG11.8.3.3.02, SVG11.8.3.3.03 */
    @Test
    fun `Z closes and resets the current point to the subpath start`() {
        // The l after Z is relative to the subpath START (0,0), not (10,10).
        assertEquals(
            listOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
                PathCommand.Close,
                PathCommand.LineTo(3f, 4f),
            ),
            commands("M 0 0 L 10 0 L 10 10 Z l 3 4"),
        )
    }

    // ---- Z / z -------------------------------------------------------------------

    /** @covers SVG11.8.3.3.04 */
    @Test
    fun `z is identical to Z`() {
        assertEquals(
            listOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(1f, 1f), PathCommand.Close),
            commands("M 0 0 L 1 1 z"),
        )
    }

    /** @covers SVG11.8.3.1.02 */
    @Test
    fun `commands and numbers need no separators`() {
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)),
            commands("M0,0L10,0"),
        )
    }

    // ---- number formats ------------------------------------------------------------

    @Test
    fun `negative numbers pack against the previous number`() {
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(10f, -20f)),
            commands("M10-20"),
        )
    }

    /** @covers SVG11.8.3.1.01 */
    @Test
    fun `double-dot decimals split into two numbers`() {
        // "1.5.5" = 1.5 then 0.5 (a second dot starts a new number).
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(1.5f, 0.5f)),
            commands("M1.5.5"),
        )
    }

    @Test
    fun `scientific notation parses`() {
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(10f, 0.25f)),
            commands("M 1e1 2.5e-1"),
        )
    }

    @Test
    fun `empty and blank d parse to an empty complete path`() {
        assertTrue(parseSvgPathData("").let { it.complete && it.data.commands.isEmpty() })
        assertTrue(parseSvgPathData("   ").let { it.complete && it.data.commands.isEmpty() })
    }

    // ---- error recovery (valid prefix per spec) -----------------------------------

    /** @covers SVG11.8.3.2.01 */
    @Test
    fun `path not starting with a moveto yields an empty incomplete path`() {
        val parsed = parseSvgPathData("L 10 10")
        assertFalse(parsed.complete)
        assertEquals(0, parsed.data.commands.size)
    }

    /** @covers SVG11.F.2.01 */
    @Test
    fun `invalid token stops at the last whole command`() {
        val parsed = parseSvgPathData("M 0 0 L 10 0 L oops 5")
        assertFalse(parsed.complete)
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)),
            parsed.data.commands,
        )
    }

    @Test
    fun `missing coordinate stops at the last whole command`() {
        val parsed = parseSvgPathData("M 0 0 L 10")
        assertFalse(parsed.complete)
        assertEquals(listOf<PathCommand>(PathCommand.MoveTo(0f, 0f)), parsed.data.commands)
    }

    @Test
    fun `unknown command letter stops the parse`() {
        val parsed = parseSvgPathData("M 0 0 L 5 5 X 1 2")
        assertFalse(parsed.complete)
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(5f, 5f)),
            parsed.data.commands,
        )
    }

    @Test
    fun `coordinates after Z without a command letter are an error`() {
        val parsed = parseSvgPathData("M 0 0 L 5 5 Z 1 2")
        assertFalse(parsed.complete)
        assertEquals(
            listOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(5f, 5f), PathCommand.Close),
            parsed.data.commands,
        )
    }

    @Test
    fun `leading whitespace before the first command is skipped`() {
        // skipWsp at scan start (distinct from the empty/blank atEnd case):
        // the cursor must advance past leading wsp before the first-moveto check.
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(10f, 20f)),
            commands("   \t\n M 10 20"),
        )
    }

    // ---- CharCursor-base characterization pins -----------------------
    //
    // These lock the shared-cursor primitives (skipWsp / atEnd / single-comma
    // skipCommaWsp) and the path-side fork of the comma policy across the
    // behaviour-preserving extraction of CharCursor. They must stay green.

    @Test
    fun `trailing whitespace after the last command stays complete`() {
        // skipCommaWsp -> skipWsp -> atEnd at the top of the loop must consume
        // trailing wsp and report a complete parse, not a dangling error.
        val parsed = parseSvgPathData("M 0 0 L 10 0   \t\n ")
        assertTrue(parsed.complete, "trailing whitespace must not break the parse")
        assertEquals(
            listOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)),
            parsed.data.commands,
        )
    }

    @Test
    fun `a single comma is accepted as a coordinate separator everywhere`() {
        // The path skipCommaWsp swallows AT MOST one comma; a single comma
        // between every coordinate (and surrounded by wsp) is tolerated.
        assertEquals(
            listOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            ),
            commands("M 0 , 0 L 10 , 0"),
        )
    }

    @Test
    fun `a leading comma before the first coordinate stops the parse`() {
        // After the M letter, skipWsp does NOT eat a comma, so readNumber sees
        // ',' and fails — valid-prefix recovery with nothing emitted yet.
        val parsed = parseSvgPathData("M , 0 0")
        assertFalse(parsed.complete)
        assertEquals(0, parsed.data.commands.size)
    }

    @Test
    fun `a doubled comma between coordinates stops the parse at the valid prefix`() {
        // The path fork swallows only ONE comma; the second comma is left for
        // readNumber, which fails the y read. Unlike the transform fork (which
        // signals a distinct doubled-comma error), the path side falls into the
        // ordinary valid-prefix path — here the MoveTo never completes.
        val parsed = parseSvgPathData("M 0 ,, 0")
        assertFalse(parsed.complete)
        assertEquals(0, parsed.data.commands.size)
    }

    private fun commands(d: String): List<PathCommand> {
        val parsed = parseSvgPathData(d)
        assertTrue(parsed.complete, "expected a complete parse for: $d")
        return parsed.data.commands
    }
}
