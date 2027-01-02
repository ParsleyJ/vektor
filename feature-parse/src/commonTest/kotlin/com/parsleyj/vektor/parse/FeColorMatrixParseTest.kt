package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feColorMatrix>`.
 *
 * Structure mirrors [FilterParseTest]: `VektorParser.parse(svg)` → assert `result.doc`
 * shape + the parsed [ColorMatrixType] variant.
 */
class FeColorMatrixParseTest {
    // ---- Helpers --------------------------------------------------------

    @Test
    fun `feColorMatrix type matrix parses 20 values into Matrix`() =
        runTest {
            val values20 = "0 0 0 0 1  0 0 0 0 0  0 0 0 0 0  0 0 0 1 0"
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="matrix" values="$values20"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val matrixType =
                assertIs<ColorMatrixType.Matrix>(
                    value = cm.type,
                    message = "type=matrix must parse to ColorMatrixType.Matrix",
                )
            assertEquals(expected = 20, actual = matrixType.values.size, message = "matrix must hold exactly 20 floats")
            // First row: R→R=0, R→G=0, R→B=0, R→A=0, R→bias=1
            assertEquals(expected = 0f, actual = matrixType.values[0], message = "values[0] (Rr) must be 0f")
            assertEquals(
                expected = 1f,
                actual = matrixType.values[4],
                message = "values[4] (Rbias) must be 1f (maps any R to 1)",
            )
            assertEquals(expected = 1f, actual = matrixType.values[18], message = "values[18] (Aa) must be 1f")
        }

    // ---- type=matrix (20 values) ----------------------------------------

    @Test
    fun `feColorMatrix type matrix with too few values falls back to identity`() =
        runTest {
            // Only 10 values — fewer than the required 20; guards the fall-back behavior.
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="matrix" values="1 0 0 0 0  0 1 0 0 0"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            assertIsIdentityMatrix(matrixType = matrixType)
        }

    @Test
    fun `feColorMatrix type matrix with too many values falls back to identity`() =
        runTest {
            // 21 values — more than the required 20; same fall-back as above.
            val extras = "1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0  99"
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="matrix" values="$extras"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            assertIsIdentityMatrix(matrixType = matrixType)
        }

    @Test
    fun `feColorMatrix type matrix without values falls back to identity`() =
        runTest {
            // No `values` attribute at all with type=matrix.
            val result =
                VektorParser.parse(xml = """<svg><filter id="f"><feColorMatrix type="matrix"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            assertIsIdentityMatrix(matrixType = matrixType)
        }

    @Test
    fun `feColorMatrix type saturate parses single scalar`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="saturate" values="0.5"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val sat =
                assertIs<ColorMatrixType.Saturate>(
                    value = cm.type,
                    message = "type=saturate must parse to ColorMatrixType.Saturate",
                )
            assertEquals(
                expected = 0.5f,
                actual = sat.s,
                absoluteTolerance = 0.0001f,
                message = "saturate s must be 0.5",
            )
        }

    // ---- type=saturate ---------------------------------------------------

    /** @covers SVG11.15.10.05 */
    @Test
    fun `feColorMatrix type saturate without coefficient defaults to one`() =
        runTest {
            // No `values` attribute → default saturate=1 (identity).
            val result =
                VektorParser.parse(xml = """<svg><filter id="f"><feColorMatrix type="saturate"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val sat =
                assertIs<ColorMatrixType.Saturate>(
                    value = cm.type,
                    message = "type=saturate with no values must parse to ColorMatrixType.Saturate(s=1)",
                )
            assertEquals(
                expected = 1f,
                actual = sat.s,
                absoluteTolerance = 0.0001f,
                message = "default saturate s must be 1",
            )
        }

    @Test
    fun `feColorMatrix type hueRotate parses degrees`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="hueRotate" values="90"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val hr =
                assertIs<ColorMatrixType.HueRotate>(
                    value = cm.type,
                    message = "type=hueRotate must parse to ColorMatrixType.HueRotate",
                )
            assertEquals(
                expected = 90f,
                actual = hr.degrees,
                absoluteTolerance = 0.0001f,
                message = "hueRotate degrees must be 90",
            )
        }

    // ---- type=hueRotate ---------------------------------------------------

    @Test
    fun `feColorMatrix type hueRotate without angle defaults to zero`() =
        runTest {
            // No `values` attribute → default degrees=0 (identity hue).
            val result =
                VektorParser.parse(xml = """<svg><filter id="f"><feColorMatrix type="hueRotate"/></filter></svg>""")
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val hr =
                assertIs<ColorMatrixType.HueRotate>(
                    value = cm.type,
                    message = "type=hueRotate with no values must parse to ColorMatrixType.HueRotate(degrees=0)",
                )
            assertEquals(
                expected = 0f,
                actual = hr.degrees,
                absoluteTolerance = 0.0001f,
                message = "default hueRotate degrees must be 0",
            )
        }

    @Test
    fun `feColorMatrix type luminanceToAlpha parses with no values`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="luminanceToAlpha"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            assertIs<ColorMatrixType.LuminanceToAlpha>(
                value = cm.type,
                message = "type=luminanceToAlpha must parse to ColorMatrixType.LuminanceToAlpha",
            )
        }

    // ---- type=luminanceToAlpha -------------------------------------------

    /** @covers SVG11.15.10.01 */
    @Test
    fun `feColorMatrix without type attribute defaults to matrix`() =
        runTest {
            // No `type` attribute → SVG spec defaults to `matrix`.
            val values20 = "1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0"
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix values="$values20"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            assertIs<ColorMatrixType.Matrix>(
                value = cm.type,
                message = "absent type attribute must default to ColorMatrixType.Matrix",
            )
        }

    // ---- defaults and unknown type ----------------------------------------

    @Test
    fun `feColorMatrix with invalid type falls back to identity matrix`() =
        runTest {
            // Unknown `type` string → fall back to identity `type=matrix`.
            val result =
                VektorParser.parse(
                    xml = """<svg><filter id="f">
                    <feColorMatrix type="bogusType" values="1 2 3"/>
                </filter></svg>""",
                )
            val filter =
                assertIs<SvgFilter>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
            val matrixType = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            assertIsIdentityMatrix(matrixType = matrixType)
        }

    private suspend fun parseSingleColorMatrix(svg: String): FilterPrimitive.ColorMatrix {
        val result = VektorParser.parse(xml = svg)
        val filter =
            assertIs<SvgFilter>(
                value =
                    result.doc.root.children
                        .single(),
            )
        return assertIs<FilterPrimitive.ColorMatrix>(value = filter.primitives.single())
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
    assertEquals(
        expected = 20,
        actual = matrixType.values.size,
        message = "identity fall-back must have 20 coefficients",
    )
    IDENTITY_MATRIX_20.forEachIndexed { i, expected ->
        assertEquals(
            expected = expected,
            actual = matrixType.values[i],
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
    val diff = kotlin.math.abs(x = expected - actual)
    assertTrue(
        actual = diff <= absoluteTolerance,
        message = message ?: "expected $actual to be within $absoluteTolerance of $expected (diff=$diff)",
    )
}
