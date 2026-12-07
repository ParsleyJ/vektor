package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Parser coverage for `<feMorphology>` (issue #203, FLT-6).
 *
 * Structure mirrors [FeOffsetParseTest]: `VektorParser.parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Morphology] values.
 */
class FeMorphologyParseTest {
    // ---- Helpers --------------------------------------------------------

    private suspend fun parseSingleMorphology(svg: String): FilterPrimitive.Morphology {
        val result = VektorParser.parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.Morphology>(filter.primitives.single())
    }

    // ---- Single-value radius sets both axes ----------------------------------

    /**
     * `<feMorphology radius="5"/>` — a single value must set both rx and ry to 5.
     */
    @Test
    fun `feMorphology with one radius sets rx and ry equal`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="5"/></filter></svg>""",
                )
            assertCloseTo(5f, m.radiusX, message = "radiusX must be 5 for radius=\"5\"")
            assertCloseTo(5f, m.radiusY, message = "radiusY must be 5 for radius=\"5\"")
        }

    // ---- Two-value radius sets axes independently ----------------------------

    /**
     * `<feMorphology radius="10 1"/>` — two values must set rx=10, ry=1.
     */
    @Test
    fun `feMorphology with two radii sets rx and ry independently`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="10 1"/></filter></svg>""",
                )
            assertCloseTo(10f, m.radiusX, message = "radiusX must be 10 for radius=\"10 1\"")
            assertCloseTo(1f, m.radiusY, message = "radiusY must be 1 for radius=\"10 1\"")
        }

    // ---- operator default erode -----------------------------------------------

    /**
     * `<feMorphology/>` with no `operator` attribute must default to [MorphologyOperator.Erode].
     *
     * @covers SVG11.15.20.01
     */
    @Test
    fun `feMorphology defaults operator to erode when absent`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology/></filter></svg>""",
                )
            assertIs<MorphologyOperator.Erode>(m.operator)
        }

    // ---- operator dilate ----------------------------------------------------

    /**
     * `<feMorphology operator="dilate"/>` must parse to [MorphologyOperator.Dilate].
     */
    @Test
    fun `feMorphology parses operator dilate`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology operator="dilate"/></filter></svg>""",
                )
            assertIs<MorphologyOperator.Dilate>(m.operator)
        }

    // ---- unknown operator → erode -------------------------------------------

    /**
     * An unknown `operator` keyword must degrade to [MorphologyOperator.Erode]
     * (SVG §15.21 lacuna).
     */
    @Test
    fun `feMorphology unknown operator falls back to erode`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology operator="bogus"/></filter></svg>""",
                )
            assertIs<MorphologyOperator.Erode>(m.operator)
        }

    // ---- absent radius → 0 --------------------------------------------------

    /**
     * `<feMorphology/>` with no `radius` attribute must default to (0, 0) per
     * SVG §15.21 lacuna.
     */
    @Test
    fun `feMorphology absent radius defaults to zero`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology/></filter></svg>""",
                )
            assertCloseTo(0f, m.radiusX, message = "absent radius must default to radiusX=0")
            assertCloseTo(0f, m.radiusY, message = "absent radius must default to radiusY=0")
        }

    // ---- empty radius string → 0 --------------------------------------------

    /**
     * `<feMorphology radius=""/>` — an empty string is unparseable and must
     * default to (0, 0).
     */
    @Test
    fun `feMorphology empty radius string defaults to zero`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius=""/></filter></svg>""",
                )
            assertCloseTo(0f, m.radiusX, message = "empty radius must default to radiusX=0")
            assertCloseTo(0f, m.radiusY, message = "empty radius must default to radiusY=0")
        }

    // ---- negative radius is preserved raw -----------------------------------

    /**
     * `<feMorphology radius="-5"/>` — the parser must preserve the raw negative
     * value (-5, -5). The disable-guard (rx ≤ 0 || ry ≤ 0 → pass-through) lives
     * in the renderer, not in the parser.
     */
    @Test
    fun `feMorphology negative radius is preserved`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="-5"/></filter></svg>""",
                )
            assertCloseTo(-5f, m.radiusX, message = "negative radius must be preserved as radiusX=-5")
            assertCloseTo(-5f, m.radiusY, message = "negative radius must be preserved as radiusY=-5")
        }

    // ---- too many radius values → disable (0, 0) ----------------------------

    /**
     * `<feMorphology radius="10 20 30"/>` — three values are too many; SVG §15.21
     * says only one or two numbers are valid. Per the plan the parser disables the
     * primitive by returning (0, 0).
     *
     * NOTE: if resvg turns out to accept the first two values rather than disabling,
     * this assertion should be revisited and the test renamed/updated.
     */
    @Test
    fun `feMorphology with too many radius values disables`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="10 20 30"/></filter></svg>""",
                )
            assertCloseTo(0f, m.radiusX, message = "3-value radius must disable (radiusX=0)")
            assertCloseTo(0f, m.radiusY, message = "3-value radius must disable (radiusY=0)")
        }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------
