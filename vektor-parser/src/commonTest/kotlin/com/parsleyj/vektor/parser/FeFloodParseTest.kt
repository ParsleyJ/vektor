package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feFlood>`.
 *
 * Structure mirrors [FeMorphologyParseTest]: `VektorParser.parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Flood] values.
 */
class FeFloodParseTest {
    // ---- Helper ---------------------------------------------------------------

    /**
     * `<feFlood/>` with no attributes must default to
     * [Color.Resolved](0,0,0,1) and opacity 1 — the SVG default (§15.16 lacuna).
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
            assertCloseTo(1f, f.floodOpacity, message = "default flood-opacity must be 1")
        }

    // ---- Default: no attributes → opaque black -------------------------------

    /**
     * `<feFlood flood-color="seagreen"/>` must parse to the CSS named color
     * `seagreen` = rgb(46,139,87) ≈ (0.1804, 0.5451, 0.3412, 1.0).
     */
    @Test
    fun `feFlood reads a named flood-color`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="seagreen"/></filter></svg>""",
                )
            val color = assertIs<Color.Resolved>(f.floodColor)
            // seagreen = rgb(46,139,87) → channels are clearly non-zero
            assertTrue(
                color.g > 0.4f,
                "seagreen: green channel must be ~0.545; got ${color.g}",
            )
            assertTrue(
                color.b > 0.2f,
                "seagreen: blue channel must be ~0.341; got ${color.b}",
            )
            assertTrue(
                color.r > 0.05f,
                "seagreen: red channel must be ~0.180; got ${color.r}",
            )
            assertCloseTo(1f, color.a, message = "seagreen: alpha must be 1 (fully opaque)")
        }

    // ---- Named color ------------------------------------------------------------

    /**
     * `<feFlood flood-color="#008000"/>` must parse to
     * r=0, g=128/255≈0.502, b=0, a=1.
     */
    @Test
    fun `feFlood reads a hex flood-color`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="#008000"/></filter></svg>""",
                )
            val color = assertIs<Color.Resolved>(f.floodColor)
            // #008000 → g = 0x80 / 255 ≈ 0.502
            assertTrue(
                color.g > 0.45f,
                "hex #008000: green channel must be ~0.502; got ${color.g}",
            )
            assertCloseTo(0f, color.r, message = "hex #008000: red must be 0")
            assertCloseTo(0f, color.b, message = "hex #008000: blue must be 0")
            assertCloseTo(1f, color.a, message = "hex #008000: alpha must be 1")
        }

    // ---- Hex color -------------------------------------------------------------

    /**
     * `<feFlood flood-color="hsla(120,100%,25%,0.5)"/>` must parse to
     * the color (r=0, g=0.5, b=0) with alpha=0.5.
     */
    @Test
    fun `feFlood reads an hsla flood-color with baked alpha`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-color="hsla(120,100%,25%,0.5)"/></filter></svg>""",
                )
            val color = assertIs<Color.Resolved>(f.floodColor)
            // hsl(120°,100%,25%) = (0, 0.5, 0); alpha baked in = 0.5
            assertTrue(
                color.g > 0.4f,
                "hsla: green channel must be ~0.5; got ${color.g}",
            )
            assertCloseTo(0f, color.r, message = "hsla: red must be 0")
            assertCloseTo(0f, color.b, message = "hsla: blue must be 0")
            assertCloseTo(
                0.5f,
                color.a,
                epsilon = 0.02f,
                message = "hsla: alpha must be ~0.5 (baked into flood-color)",
            )
        }

    // ---- HSLA color with baked alpha -------------------------------------------

    /** Without a `color` on the primitive or its filter, the elements around the filter decide: see the cascade. */
    @Test
    fun `feFlood keeps currentColor for the cascade`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg color="red"><filter id="f"><feFlood flood-color="currentColor"/></filter></svg>""",
                )
            assertEquals(Color.CurrentColor, f.floodColor)
        }

    // ---- currentColor --------------------------------------------------------

    /**
     * `<feFlood flood-opacity="0.5"/>` must parse to floodOpacity=0.5.
     */
    @Test
    fun `feFlood reads decimal flood-opacity`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-opacity="0.5"/></filter></svg>""",
                )
            assertCloseTo(0.5f, f.floodOpacity, message = "flood-opacity=\"0.5\" must parse to 0.5f")
        }

    // ---- Decimal flood-opacity -------------------------------------------------

    /**
     * `<feFlood flood-opacity="50%"/>` must parse to floodOpacity=0.5.
     */
    @Test
    fun `feFlood reads percentage flood-opacity`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-opacity="50%"/></filter></svg>""",
                )
            assertCloseTo(0.5f, f.floodOpacity, message = "flood-opacity=\"50%\" must parse to 0.5f")
        }

    // ---- Percentage flood-opacity ---------------------------------------------

    /**
     * `<feFlood flood-opacity="1.5"/>` with no color override must clamp to 1.0.
     */
    @Test
    fun `feFlood clamps flood-opacity above one`() =
        runTest {
            val f =
                parseSingleFlood(
                    """<svg><filter id="f"><feFlood flood-opacity="1.5"/></filter></svg>""",
                )
            assertCloseTo(1f, f.floodOpacity, message = "flood-opacity=\"1.5\" must clamp to 1.0")
        }

    // ---- flood-opacity > 1 is clamped ---------------------------------------

    /**
     * `<feFlood/>` with no `flood-opacity` attribute must default to 1.
     */
    @Test
    fun `feFlood defaults flood-opacity to one when absent`() =
        runTest {
            val f = parseSingleFlood("""<svg><filter id="f"><feFlood/></filter></svg>""")
            assertCloseTo(1f, f.floodOpacity, message = "absent flood-opacity must default to 1f")
        }

    // ---- Absent flood-opacity → 1 -------------------------------------------

    private suspend fun parseSingleFlood(svg: String): FilterPrimitive.Flood {
        val result = VektorParser.parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.Flood>(filter.primitives.single())
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------
