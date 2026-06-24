package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feFlood>` (issue #202, FLT-5).
 *
 * The stub in `parseFeFlood` ALWAYS returns
 * `Flood(Color.Resolved(0,0,0,1), 1f)` regardless of authored
 * attributes, so every test that asserts a non-default flood-color or a
 * non-default flood-opacity FAILS until GREEN is implemented.
 *
 * "Forward lock" tests (marked in comments) exercise paths the stub already
 * handles correctly — they PASS now and act as regression guards.
 *
 * Structure mirrors [FeMorphologyParseTest]: `parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Flood] values.
 */
class FeFloodParseTest {
    // ---- Helper ---------------------------------------------------------------

    private suspend fun parseSingleFlood(svg: String): FilterPrimitive.Flood {
        val result = parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.Flood>(filter.primitives.single())
    }

    // ---- Default: no attributes → opaque black (forward lock) ----------------

    /**
     * `<feFlood/>` with no attributes must default to
     * [Color.Resolved](0,0,0,1) and opacity 1.
     *
     * FORWARD LOCK: stub always returns opaque black, which is exactly the
     * correct SVG default (§15.12 lacuna). Passes at scaffold and acts as
     * a regression guard that the default is never changed.
     */
    @Test
    fun `feFlood with no attributes defaults to opaque black`() =
        runTest {
            val f = parseSingleFlood("""<svg><filter id="f"><feFlood/></filter></svg>""")
            assertEquals(
                Color.Resolved(0f, 0f, 0f, 1f),
                f.floodColor,
                "default flood-color must be opaque black",
            )
            assertFloatEq(1f, f.floodOpacity, "default flood-opacity must be 1")
        }

    // ---- Named color (RED — stub always black) --------------------------------

    /**
     * `<feFlood flood-color="seagreen"/>` must parse to the CSS named color
     * `seagreen` = rgb(46,139,87) ≈ (0.1804, 0.5451, 0.3412, 1.0).
     *
     * RED: stub returns black (0,0,0,1), so both green and blue channel
     * assertions fail until the real color parser is wired.
     */
    @Test
    fun `feFlood reads a named flood-color`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="seagreen"/></filter></svg>""",
                )
            // seagreen = rgb(46,139,87) → channels are clearly non-zero
            assertTrue(
                f.floodColor.g > 0.4f,
                "seagreen: green channel must be ~0.545; got ${f.floodColor.g}",
            )
            assertTrue(
                f.floodColor.b > 0.2f,
                "seagreen: blue channel must be ~0.341; got ${f.floodColor.b}",
            )
            assertTrue(
                f.floodColor.r > 0.05f,
                "seagreen: red channel must be ~0.180; got ${f.floodColor.r}",
            )
            assertFloatEq(1f, f.floodColor.a, "seagreen: alpha must be 1 (fully opaque)")
        }

    // ---- Hex color (RED — stub always black) ---------------------------------

    /**
     * `<feFlood flood-color="#008000"/>` must parse to
     * r=0, g=128/255≈0.502, b=0, a=1.
     *
     * RED: stub returns (0,0,0,1) — green channel stays 0 — assertion fails.
     */
    @Test
    fun `feFlood reads a hex flood-color`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="#008000"/></filter></svg>""",
                )
            // #008000 → g = 0x80 / 255 ≈ 0.502
            assertTrue(
                f.floodColor.g > 0.45f,
                "hex #008000: green channel must be ~0.502; got ${f.floodColor.g}",
            )
            assertFloatEq(0f, f.floodColor.r, "hex #008000: red must be 0")
            assertFloatEq(0f, f.floodColor.b, "hex #008000: blue must be 0")
            assertFloatEq(1f, f.floodColor.a, "hex #008000: alpha must be 1")
        }

    // ---- HSLA color with baked alpha (RED — stub always black, opacity 1) ----

    /**
     * `<feFlood flood-color="hsla(120,100%,25%,0.5)"/>` must parse to
     * the color (r=0, g=0.5, b=0) with alpha=0.5.
     *
     * RED: stub returns (0,0,0,1) — green is 0 and alpha is 1 — both fail.
     */
    @Test
    fun `feFlood reads an hsla flood-color with baked alpha`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="hsla(120,100%,25%,0.5)"/></filter></svg>""",
                )
            // hsl(120°,100%,25%) = (0, 0.5, 0); alpha baked in = 0.5
            assertTrue(
                f.floodColor.g > 0.4f,
                "hsla: green channel must be ~0.5; got ${f.floodColor.g}",
            )
            assertFloatEq(0f, f.floodColor.r, "hsla: red must be 0")
            assertFloatEq(0f, f.floodColor.b, "hsla: blue must be 0")
            assertFloatEq(
                0.5f,
                f.floodColor.a,
                "hsla: alpha must be ~0.5 (baked into flood-color)",
                eps = 0.02f,
            )
        }

    // ---- currentColor → black (forward lock) ---------------------------------

    /**
     * `<feFlood flood-color="currentColor"/>` must fall back to opaque black
     * in v1 (no inherited color context — `resolveFloodColor` maps
     * [Color.CurrentColor] to [Color.Resolved](0,0,0,1)).
     *
     * FORWARD LOCK: stub returns black (correct v1 behavior). Passes at
     * scaffold and locks the documented v1 currentColor contract.
     */
    @Test
    fun `feFlood with currentColor falls back to black`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="currentColor"/></filter></svg>""",
                )
            assertEquals(
                Color.Resolved(0f, 0f, 0f, 1f),
                f.floodColor,
                "currentColor must fall back to opaque black in v1",
            )
        }

    // ---- Decimal flood-opacity (RED — stub always 1f) ------------------------

    /**
     * `<feFlood flood-opacity="0.5"/>` must parse to floodOpacity=0.5.
     *
     * RED: stub always returns 1f, so assertion fails.
     */
    @Test
    fun `feFlood reads decimal flood-opacity`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-opacity="0.5"/></filter></svg>""",
                )
            assertFloatEq(0.5f, f.floodOpacity, "flood-opacity=\"0.5\" must parse to 0.5f")
        }

    // ---- Percentage flood-opacity (RED — stub always 1f) --------------------

    /**
     * `<feFlood flood-opacity="50%"/>` must parse to floodOpacity=0.5.
     *
     * RED: stub always returns 1f, so assertion fails.
     */
    @Test
    fun `feFlood reads percentage flood-opacity`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-opacity="50%"/></filter></svg>""",
                )
            assertFloatEq(0.5f, f.floodOpacity, "flood-opacity=\"50%\" must parse to 0.5f")
        }

    // ---- flood-opacity > 1 is clamped (forward lock at stub) ----------------

    /**
     * `<feFlood flood-opacity="1.5"/>` with no color override must clamp to 1.0.
     *
     * FORWARD LOCK: stub always returns 1.0f, which is the correct clamped
     * value. Passes at scaffold and guards the clamping contract once GREEN
     * is in place.
     */
    @Test
    fun `feFlood clamps flood-opacity above one`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-opacity="1.5"/></filter></svg>""",
                )
            assertFloatEq(1f, f.floodOpacity, "flood-opacity=\"1.5\" must clamp to 1.0")
        }

    // ---- Absent flood-opacity → 1 (forward lock) ----------------------------

    /**
     * `<feFlood/>` with no `flood-opacity` attribute must default to 1.
     *
     * FORWARD LOCK: stub always returns 1f. Passes at scaffold.
     */
    @Test
    fun `feFlood defaults flood-opacity to one when absent`() =
        runTest {
            val f = parseSingleFlood("""<svg><filter id="f"><feFlood/></filter></svg>""")
            assertFloatEq(1f, f.floodOpacity, "absent flood-opacity must default to 1f")
        }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun assertFloatEq(
    expected: Float,
    actual: Float,
    message: String? = null,
    eps: Float = 0.0001f,
) {
    val diff = abs(expected - actual)
    assertTrue(
        diff <= eps,
        (message?.let { "$it: " } ?: "") +
            "expected $actual ≈ $expected (tolerance $eps, diff=$diff)",
    )
}
