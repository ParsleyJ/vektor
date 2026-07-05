package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feMorphology>` (issue #203, FLT-6).
 *
 * The stub in `parseFeMorphology` always returns
 * `Morphology(Erode, radiusX=0f, radiusY=0f)` regardless of authored
 * attributes, so every test that asserts on a non-zero radius or on
 * `operator=Dilate` fails until GREEN is implemented.
 *
 * "Forward lock" tests (marked in comments) exercise paths that the stub
 * already handles correctly — they PASS now and act as regression guards.
 *
 * Structure mirrors [FeOffsetParseTest]: `parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Morphology] values.
 */
class FeMorphologyParseTest {
    // ---- Helpers --------------------------------------------------------

    private suspend fun parseSingleMorphology(svg: String): FilterPrimitive.Morphology {
        val result = parse(svg)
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
     *
     * RED: stub returns (0, 0) so asserting 5f/5f fails.
     */
    @Test
    fun `feMorphology with one radius sets rx and ry equal`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="5"/></filter></svg>""",
                )
            assertFloatEq(5f, m.radiusX, "radiusX must be 5 for radius=\"5\"")
            assertFloatEq(5f, m.radiusY, "radiusY must be 5 for radius=\"5\"")
        }

    // ---- Two-value radius sets axes independently ----------------------------

    /**
     * `<feMorphology radius="10 1"/>` — two values must set rx=10, ry=1.
     *
     * RED: stub returns (0, 0) so asserting 10f/1f fails.
     */
    @Test
    fun `feMorphology with two radii sets rx and ry independently`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="10 1"/></filter></svg>""",
                )
            assertFloatEq(10f, m.radiusX, "radiusX must be 10 for radius=\"10 1\"")
            assertFloatEq(1f, m.radiusY, "radiusY must be 1 for radius=\"10 1\"")
        }

    // ---- operator default erode (forward lock) --------------------------------

    /**
     * `<feMorphology/>` with no `operator` attribute must default to [MorphologyOperator.Erode].
     *
     * FORWARD LOCK: stub already returns Erode.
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
     *
     * RED: stub always returns Erode, so asserting Dilate fails.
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

    // ---- unknown operator → erode (forward lock) ----------------------------

    /**
     * An unknown `operator` keyword must degrade to [MorphologyOperator.Erode]
     * (SVG §15.21 lacuna).
     *
     * FORWARD LOCK: stub already returns Erode, which happens to be correct here.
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

    // ---- absent radius → 0 (forward lock) -----------------------------------

    /**
     * `<feMorphology/>` with no `radius` attribute must default to (0, 0) per
     * SVG §15.21 lacuna.
     *
     * FORWARD LOCK: stub already returns (0, 0).
     */
    @Test
    fun `feMorphology absent radius defaults to zero`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology/></filter></svg>""",
                )
            assertFloatEq(0f, m.radiusX, "absent radius must default to radiusX=0")
            assertFloatEq(0f, m.radiusY, "absent radius must default to radiusY=0")
        }

    // ---- empty radius string → 0 (forward lock) -----------------------------

    /**
     * `<feMorphology radius=""/>` — an empty string is unparseable and must
     * default to (0, 0).
     *
     * FORWARD LOCK: stub returns (0, 0) regardless, which is correct here.
     */
    @Test
    fun `feMorphology empty radius string defaults to zero`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius=""/></filter></svg>""",
                )
            assertFloatEq(0f, m.radiusX, "empty radius must default to radiusX=0")
            assertFloatEq(0f, m.radiusY, "empty radius must default to radiusY=0")
        }

    // ---- negative radius is preserved raw -----------------------------------

    /**
     * `<feMorphology radius="-5"/>` — the parser must preserve the raw negative
     * value (-5, -5). The disable-guard (rx ≤ 0 || ry ≤ 0 → pass-through) lives
     * in the renderer, not in the parser.
     *
     * RED: stub returns (0, 0), so asserting −5f/−5f fails.
     */
    @Test
    fun `feMorphology negative radius is preserved`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="-5"/></filter></svg>""",
                )
            assertFloatEq(-5f, m.radiusX, "negative radius must be preserved as radiusX=-5")
            assertFloatEq(-5f, m.radiusY, "negative radius must be preserved as radiusY=-5")
        }

    // ---- too many radius values → disable (0, 0) (forward lock at stub) -----

    /**
     * `<feMorphology radius="10 20 30"/>` — three values are too many; SVG §15.21
     * says only one or two numbers are valid. Per the plan the parser disables the
     * primitive by returning (0, 0), which matches the stub value.
     *
     * FORWARD LOCK: stub already returns (0, 0). The intended GREEN behaviour is
     * also (0, 0) for a 3-value radius, so this test acts as a GREEN regression
     * guard once the real parser is in place.
     *
     * NOTE: if resvg turns out to accept the first two values rather than disabling,
     * this assertion should be revisited during GREEN and the test renamed/updated.
     */
    @Test
    fun `feMorphology with too many radius values disables`() =
        runTest {
            val m =
                parseSingleMorphology(
                    """<svg><filter id="f"><feMorphology radius="10 20 30"/></filter></svg>""",
                )
            assertFloatEq(0f, m.radiusX, "3-value radius must disable (radiusX=0)")
            assertFloatEq(0f, m.radiusY, "3-value radius must disable (radiusY=0)")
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
