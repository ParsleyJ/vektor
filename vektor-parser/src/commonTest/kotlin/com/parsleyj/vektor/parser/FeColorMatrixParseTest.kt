package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feColorMatrix>` (issue #197, FLT-2).
 *
 * The stub in [parseFeColorMatrix] always returns identity `type="matrix"`
 * regardless of the `type` and `values` attributes, so every test that
 * asserts on the *parsed type variant* fails until GREEN is implemented.
 *
 * "Forward lock" tests (marked in comments) exercise the identity fall-back
 * path that the stub already handles correctly — they will PASS against the
 * current code and act as regression guards.
 *
 * Structure mirrors [FilterParseTest]: `parse(svg)` → assert `result.doc`
 * shape + the parsed [ColorMatrixType] variant.
 */
class FeColorMatrixParseTest {
    // ---- Helpers --------------------------------------------------------

    private suspend fun parseSingleColorMatrix(svg: String): FilterPrimitive.ColorMatrix {
        val result = parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
    }

    // ---- type=matrix (20 values) ----------------------------------------

    @Test
    fun `feColorMatrix type matrix parses 20 values into Matrix`() =
        runTest {
            val values20 = "0 0 0 0 1  0 0 0 0 0  0 0 0 0 0  0 0 0 1 0"
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="matrix" values="$values20"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val matrixType =
                assertIs<ColorMatrixType.Matrix>(
                    cm.type,
                    "type=matrix must parse to ColorMatrixType.Matrix",
                )
            assertEquals(20, matrixType.values.size, "matrix must hold exactly 20 floats")
            // First row: R→R=0, R→G=0, R→B=0, R→A=0, R→bias=1
            assertEquals(0f, matrixType.values[0], "values[0] (Rr) must be 0f")
            assertEquals(1f, matrixType.values[4], "values[4] (Rbias) must be 1f (maps any R to 1)")
            assertEquals(1f, matrixType.values[18], "values[18] (Aa) must be 1f")
        }

    @Test
    fun `feColorMatrix type matrix with too few values falls back to identity`() =
        runTest {
            // Only 10 values — fewer than the required 20. FORWARD LOCK: stub already
            // returns identity, so this passes now and guards the fall-back behavior.
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="matrix" values="1 0 0 0 0  0 1 0 0 0"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(cm.type)
            assertIsIdentityMatrix(matrixType)
        }

    @Test
    fun `feColorMatrix type matrix with too many values falls back to identity`() =
        runTest {
            // 21 values — more than the required 20. FORWARD LOCK: same as above.
            val extras = "1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0  99"
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="matrix" values="$extras"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(cm.type)
            assertIsIdentityMatrix(matrixType)
        }

    @Test
    fun `feColorMatrix type matrix without values falls back to identity`() =
        runTest {
            // No `values` attribute at all with type=matrix. FORWARD LOCK.
            val result =
                parse("""<svg><filter id="f"><feColorMatrix type="matrix"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(cm.type)
            assertIsIdentityMatrix(matrixType)
        }

    // ---- type=saturate ---------------------------------------------------

    @Test
    fun `feColorMatrix type saturate parses single scalar`() =
        runTest {
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="saturate" values="0.5"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val sat =
                assertIs<ColorMatrixType.Saturate>(
                    cm.type,
                    "type=saturate must parse to ColorMatrixType.Saturate",
                )
            assertEquals(0.5f, sat.s, absoluteTolerance = 0.0001f, message = "saturate s must be 0.5")
        }

    /** @covers SVG11.15.10.05 */
    @Test
    fun `feColorMatrix type saturate without coefficient defaults to one`() =
        runTest {
            // No `values` attribute → default saturate=1 (identity). RED: stub returns
            // Matrix, not Saturate, so assertIs<ColorMatrixType.Saturate> fails.
            val result =
                parse("""<svg><filter id="f"><feColorMatrix type="saturate"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val sat =
                assertIs<ColorMatrixType.Saturate>(
                    cm.type,
                    "type=saturate with no values must parse to ColorMatrixType.Saturate(s=1)",
                )
            assertEquals(1f, sat.s, absoluteTolerance = 0.0001f, message = "default saturate s must be 1")
        }

    // ---- type=hueRotate ---------------------------------------------------

    @Test
    fun `feColorMatrix type hueRotate parses degrees`() =
        runTest {
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="hueRotate" values="90"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val hr =
                assertIs<ColorMatrixType.HueRotate>(
                    cm.type,
                    "type=hueRotate must parse to ColorMatrixType.HueRotate",
                )
            assertEquals(90f, hr.degrees, absoluteTolerance = 0.0001f, message = "hueRotate degrees must be 90")
        }

    @Test
    fun `feColorMatrix type hueRotate without angle defaults to zero`() =
        runTest {
            // No `values` attribute → default degrees=0 (identity hue). RED: stub
            // returns Matrix, not HueRotate.
            val result =
                parse("""<svg><filter id="f"><feColorMatrix type="hueRotate"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val hr =
                assertIs<ColorMatrixType.HueRotate>(
                    cm.type,
                    "type=hueRotate with no values must parse to ColorMatrixType.HueRotate(degrees=0)",
                )
            assertEquals(0f, hr.degrees, absoluteTolerance = 0.0001f, message = "default hueRotate degrees must be 0")
        }

    // ---- type=luminanceToAlpha -------------------------------------------

    @Test
    fun `feColorMatrix type luminanceToAlpha parses with no values`() =
        runTest {
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="luminanceToAlpha"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            assertIs<ColorMatrixType.LuminanceToAlpha>(
                cm.type,
                "type=luminanceToAlpha must parse to ColorMatrixType.LuminanceToAlpha",
            )
        }

    // ---- defaults and unknown type ----------------------------------------

    /** @covers SVG11.15.10.01 */
    @Test
    fun `feColorMatrix without type attribute defaults to matrix`() =
        runTest {
            // No `type` attribute → SVG spec defaults to `matrix`. The stub already
            // returns identity Matrix, so this PASSES as a forward lock; it becomes a
            // meaningful regression guard once GREEN parses the `values` attribute.
            val values20 = "1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0"
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix values="$values20"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            assertIs<ColorMatrixType.Matrix>(
                cm.type,
                "absent type attribute must default to ColorMatrixType.Matrix",
            )
        }

    @Test
    fun `feColorMatrix with invalid type falls back to identity matrix`() =
        runTest {
            // Unknown `type` string → fall back to identity `type=matrix`. FORWARD LOCK:
            // the stub already returns identity Matrix, so this passes now.
            val result =
                parse(
                    """<svg><filter id="f">
                    <feColorMatrix type="bogusType" values="1 2 3"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    result.doc.root.children
                        .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(cm.type)
            assertIsIdentityMatrix(matrixType)
        }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private val IDENTITY_MATRIX_20 =
    listOf(
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
    )

private fun assertIsIdentityMatrix(matrixType: ColorMatrixType.Matrix) {
    assertEquals(20, matrixType.values.size, "identity fall-back must have 20 coefficients")
    IDENTITY_MATRIX_20.forEachIndexed { i, expected ->
        assertEquals(
            expected,
            matrixType.values[i],
            absoluteTolerance = 0.0001f,
            message = "identity matrix values[$i] must be $expected",
        )
    }
}

private fun assertEquals(
    expected: Float,
    actual: Float,
    absoluteTolerance: Float,
    message: String? = null,
) {
    val diff = kotlin.math.abs(expected - actual)
    assertTrue(
        diff <= absoluteTolerance,
        message ?: "expected $actual to be within $absoluteTolerance of $expected (diff=$diff)",
    )
}
