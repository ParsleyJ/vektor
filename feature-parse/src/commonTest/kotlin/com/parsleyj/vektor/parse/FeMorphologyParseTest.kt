package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Parser coverage for `<feMorphology>`.
 *
 * Structure mirrors [FeOffsetParseTest]: `VektorParser.parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Morphology] values.
 */
class FeMorphologyParseTest {
    // ---- Helpers --------------------------------------------------------

    /**
     * `<feMorphology radius="5"/>` — a single value must set both rx and ry to 5.
     */
    @Test
    fun `feMorphology with one radius sets rx and ry equal`() =
        runTest {
            val m =
                parseSingleMorphology(
                    svg = """<svg><filter id="f"><feMorphology radius="5"/></filter></svg>""",
                )
            assertCloseTo(expected = 5f, actual = m.radiusX, message = "radiusX must be 5 for radius=\"5\"")
            assertCloseTo(expected = 5f, actual = m.radiusY, message = "radiusY must be 5 for radius=\"5\"")
        }

    // ---- Single-value radius sets both axes ----------------------------------

    /**
     * `<feMorphology radius="10 1"/>` — two values must set rx=10, ry=1.
     */
    @Test
    fun `feMorphology with two radii sets rx and ry independently`() =
        runTest {
            val m =
                parseSingleMorphology(
                    svg = """<svg><filter id="f"><feMorphology radius="10 1"/></filter></svg>""",
                )
            assertCloseTo(expected = 10f, actual = m.radiusX, message = "radiusX must be 10 for radius=\"10 1\"")
            assertCloseTo(expected = 1f, actual = m.radiusY, message = "radiusY must be 1 for radius=\"10 1\"")
        }

    // ---- Two-value radius sets axes independently ----------------------------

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
                    svg = """<svg><filter id="f"><feMorphology/></filter></svg>""",
                )
            assertIs<MorphologyOperator.Erode>(value = m.operator)
        }

    // ---- operator default erode -----------------------------------------------

    /**
     * `<feMorphology operator="dilate"/>` must parse to [MorphologyOperator.Dilate].
     */
    @Test
    fun `feMorphology parses operator dilate`() =
        runTest {
            val m =
                parseSingleMorphology(
                    svg = """<svg><filter id="f"><feMorphology operator="dilate"/></filter></svg>""",
                )
            assertIs<MorphologyOperator.Dilate>(value = m.operator)
        }

    // ---- operator dilate ----------------------------------------------------

    /**
     * An unknown `operator` keyword must degrade to [MorphologyOperator.Erode]
     * (SVG §15.20 lacuna).
     */
    @Test
    fun `feMorphology unknown operator falls back to erode`() =
        runTest {
            val m =
                parseSingleMorphology(
                    svg = """<svg><filter id="f"><feMorphology operator="bogus"/></filter></svg>""",
                )
            assertIs<MorphologyOperator.Erode>(value = m.operator)
        }

    // ---- unknown operator → erode -------------------------------------------

    /**
     * `<feMorphology/>` with no `radius` attribute must default to (0, 0) per
     * SVG §15.20 lacuna.
     */
    @Test
    fun `feMorphology absent radius defaults to zero`() =
        runTest {
            val m =
                parseSingleMorphology(
                    svg = """<svg><filter id="f"><feMorphology/></filter></svg>""",
                )
            assertCloseTo(expected = 0f, actual = m.radiusX, message = "absent radius must default to radiusX=0")
            assertCloseTo(expected = 0f, actual = m.radiusY, message = "absent radius must default to radiusY=0")
        }

    // ---- absent radius → 0 --------------------------------------------------

    /**
     * `<feMorphology radius=""/>` — an empty string is unparseable and must
     * default to (0, 0).
     */
    @Test
    fun `feMorphology empty radius string defaults to zero`() =
        runTest {
            val m =
                parseSingleMorphology(
                    svg = """<svg><filter id="f"><feMorphology radius=""/></filter></svg>""",
                )
            assertCloseTo(expected = 0f, actual = m.radiusX, message = "empty radius must default to radiusX=0")
            assertCloseTo(expected = 0f, actual = m.radiusY, message = "empty radius must default to radiusY=0")
        }

    // ---- empty radius string → 0 --------------------------------------------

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
                    svg = """<svg><filter id="f"><feMorphology radius="-5"/></filter></svg>""",
                )
            assertCloseTo(
                expected = -5f,
                actual = m.radiusX,
                message = "negative radius must be preserved as radiusX=-5",
            )
            assertCloseTo(
                expected = -5f,
                actual = m.radiusY,
                message = "negative radius must be preserved as radiusY=-5",
            )
        }

    // ---- negative radius is preserved raw -----------------------------------

    /**
     * `<feMorphology radius="10 20 30"/>` — three values are too many; SVG §15.20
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
                    svg = """<svg><filter id="f"><feMorphology radius="10 20 30"/></filter></svg>""",
                )
            assertCloseTo(expected = 0f, actual = m.radiusX, message = "3-value radius must disable (radiusX=0)")
            assertCloseTo(expected = 0f, actual = m.radiusY, message = "3-value radius must disable (radiusY=0)")
        }

    // ---- too many radius values → disable (0, 0) ----------------------------

    private suspend fun parseSingleMorphology(svg: String): FilterPrimitive.Morphology {
        val result = VektorParser.parse(xml = svg)
        val filter =
            assertIs<SvgFilter>(
                value =
                    result.doc.root.children
                        .single(),
            )
        return assertIs<FilterPrimitive.Morphology>(value = filter.primitives.single())
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------
