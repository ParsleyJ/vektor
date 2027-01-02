package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection / lowering contracts for `feColorMatrix`.
 *
 * Each test builds a document with a [FilterPrimitive.ColorMatrix] of the
 * appropriate [ColorMatrixType], projects it, and asserts the resulting
 * [RenderEffectSpec.ColorMatrix.matrix] carries the SVG-spec-correct 20-float
 * expansion.
 *
 * Fixture idiom mirrors [FilterProjectionTest]: `Build.document { svg { filter(...) rect(...) } }`,
 * then project via [BasicShapesProjectGeometry] and unwrap the [Container.effect].
 */
class FeColorMatrixProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    // ---- T1: Matrix pass-through ----------------------------------------

    @Test
    fun `feColorMatrix matrix lowers to the supplied 20 float matrix`() {
        // Matrix values pass through verbatim — this is a forward
        // regression lock.
        val custom20 =
            persistentListOf(
                0f,
                1f,
                0f,
                0f,
                0f, // R = G_src
                1f,
                0f,
                0f,
                0f,
                0f, // G = R_src
                0f,
                0f,
                1f,
                0f,
                0f, // B unchanged
                0f,
                0f,
                0f,
                1f,
                0f, // A unchanged
            )
        val doc = docWithColorMatrix(type = ColorMatrixType.Matrix(values = custom20))
        val matrix = resolveMatrix(doc = doc)
        assertEquals(expected = 20, actual = matrix.size, message = "lowered matrix must have exactly 20 floats")
        custom20.forEachIndexed { i, expected ->
            assertFloatEquals(expected = expected, actual = matrix[i], message = "matrix[$i]")
        }
    }

    // ---- T2: Saturate lowering ------------------------------------------

    /**
     * SVG saturate lowering formula (spec §15.10):
     *   R' = (0.213 + 0.787s)R + (0.715 - 0.715s)G + (0.072 - 0.072s)B
     *   G' = (0.213 - 0.213s)R + (0.715 + 0.285s)G + (0.072 - 0.072s)B
     *   B' = (0.213 - 0.213s)R + (0.715 - 0.715s)G + (0.072 + 0.928s)B
     *   A' = A
     * Row-major: indices [0..4]=R row, [5..9]=G row, [10..14]=B row, [15..19]=A row.
     * Each row has 5 coefficients: [Rr, Rg, Rb, Ra, Rbias].
     * @covers SVG11.15.10.02
     */
    @Test
    fun `feColorMatrix saturate lowers to the spec saturation matrix`() {
        val s = 0.5f
        val doc = docWithColorMatrix(type = ColorMatrixType.Saturate(s = s))
        val m = resolveMatrix(doc = doc)

        // R row (indices 0..4): Rr, Rg, Rb, Ra=0, Rbias=0
        assertFloatEquals(expected = 0.213f + 0.787f * s, actual = m[0], message = "m[0] (Rr)")
        assertFloatEquals(expected = 0.715f - 0.715f * s, actual = m[1], message = "m[1] (Rg)")
        assertFloatEquals(expected = 0.072f - 0.072f * s, actual = m[2], message = "m[2] (Rb)")
        assertFloatEquals(expected = 0f, actual = m[3], message = "m[3] (Ra) must be 0")
        assertFloatEquals(expected = 0f, actual = m[4], message = "m[4] (Rbias) must be 0")

        // G row (indices 5..9)
        assertFloatEquals(expected = 0.213f - 0.213f * s, actual = m[5], message = "m[5] (Gr)")
        assertFloatEquals(expected = 0.715f + 0.285f * s, actual = m[6], message = "m[6] (Gg)")
        assertFloatEquals(expected = 0.072f - 0.072f * s, actual = m[7], message = "m[7] (Gb)")

        // A row (indices 15..19): [0, 0, 0, 1, 0] — alpha pass-through
        assertFloatEquals(expected = 0f, actual = m[15], message = "m[15] (Ar) must be 0")
        assertFloatEquals(expected = 0f, actual = m[16], message = "m[16] (Ag) must be 0")
        assertFloatEquals(expected = 0f, actual = m[17], message = "m[17] (Ab) must be 0")
        assertFloatEquals(expected = 1f, actual = m[18], message = "m[18] (Aa) must be 1")
        assertFloatEquals(expected = 0f, actual = m[19], message = "m[19] (Abias) must be 0")
    }

    // ---- T3: HueRotate at 0 degrees (constant matrix) -------------------

    /**
     * SVG hueRotate at 0° (cos=1, sin=0): the spec's c0+c1 constant matrix.
     *
     * From the SVG spec §15.10 coefficient tables:
     *   a_ij = c0_ij + cos(0)·c1_ij + sin(0)·c2_ij = c0_ij + c1_ij
     *
     * R row: a_00 = 0.213 + 0.787 = 1.0, a_01 = 0.715 - 0.715 = 0, a_02 = 0.072 - 0.072 = 0
     * G row: a_10 = 0.213 - 0.213 = 0,   a_11 = 0.715 + 0.285 = 1, a_12 = 0.072 - 0.072 = 0
     * B row: a_20 = 0.213 - 0.213 = 0,   a_21 = 0.715 - 0.715 = 0, a_22 = 0.072 + 0.928 = 1
     * A row: [0, 0, 0, 1, 0]
     *
     * → this reduces to the identity matrix.
     */
    @Test
    fun `feColorMatrix hueRotate zero degrees lowers to the spec constant matrix`() {
        val doc = docWithColorMatrix(type = ColorMatrixType.HueRotate(degrees = 0f))
        val m = resolveMatrix(doc = doc)

        // At deg=0, the matrix should equal the identity.
        assertFloatEquals(expected = 1f, actual = m[0], message = "m[0] (Rr) at 0deg must be 1.0")
        assertFloatEquals(expected = 0f, actual = m[1], message = "m[1] (Rg) at 0deg must be 0")
        assertFloatEquals(expected = 0f, actual = m[2], message = "m[2] (Rb) at 0deg must be 0")
        assertFloatEquals(expected = 0f, actual = m[5], message = "m[5] (Gr) at 0deg must be 0")
        assertFloatEquals(expected = 1f, actual = m[6], message = "m[6] (Gg) at 0deg must be 1.0")
        assertFloatEquals(expected = 0f, actual = m[7], message = "m[7] (Gb) at 0deg must be 0")
        assertFloatEquals(expected = 0f, actual = m[10], message = "m[10] (Br) at 0deg must be 0")
        assertFloatEquals(expected = 0f, actual = m[11], message = "m[11] (Bg) at 0deg must be 0")
        assertFloatEquals(expected = 1f, actual = m[12], message = "m[12] (Bb) at 0deg must be 1.0")
        assertFloatEquals(expected = 1f, actual = m[18], message = "m[18] (Aa) must be 1")
        assertFloatEquals(expected = 0f, actual = m[3], message = "m[3] (Ra) must be 0")
    }

    // ---- T4: HueRotate at 90 degrees (hand-computed) --------------------

    /**
     * SVG hueRotate at 90°: θ = π/2, cos(θ) = 0, sin(θ) = 1.
     *
     * From the SVG spec §15.10 coefficient tables:
     *   a_ij = c0_ij + cos(θ)·c1_ij + sin(θ)·c2_ij = c0_ij + 0·c1_ij + 1·c2_ij = c0_ij + c2_ij
     *
     * The SVG spec c0, c1, c2 arrays (row R, G, B, cols Rr, Rg, Rb):
     *   c0 = [[0.213, 0.715, 0.072], [0.213, 0.715, 0.072], [0.213, 0.715, 0.072]]
     *   c1 = [[0.787,-0.715,-0.072], [-0.213, 0.285,-0.072], [-0.213,-0.715, 0.928]]
     *   c2 = [[-0.213,-0.715, 0.928], [0.143, 0.140,-0.283], [-0.787, 0.715, 0.072]]
     *
     * At cos=0, sin=1:
     *   R row: 0.213+(-0.213)=0.000, 0.715+(-0.715)=0.000, 0.072+0.928=1.000
     *   G row: 0.213+0.143=0.356,    0.715+0.140=0.855,    0.072+(-0.283)=-0.211
     *   B row: 0.213+(-0.787)=-0.574, 0.715+0.715=1.430,   0.072+0.072=0.144
     *
     * Bias and alpha cols remain 0 / 1 / 0.
     * @covers SVG11.15.10.03
     */
    @Test
    fun `feColorMatrix hueRotate ninety degrees lowers to spec coefficients`() {
        val deg = 90f
        val theta = deg * PI.toFloat() / 180f
        val c = cos(x = theta)
        val s = sin(x = theta)

        // Compute expected using the SVG spec tables inline.
        // c0, c1, c2 for each row (columns = Rr, Rg, Rb):
        val expectedRr = 0.213f + c * 0.787f + s * (-0.213f)
        val expectedRg = 0.715f + c * (-0.715f) + s * (-0.715f)
        val expectedRb = 0.072f + c * (-0.072f) + s * 0.928f

        val expectedGr = 0.213f + c * (-0.213f) + s * 0.143f
        val expectedGg = 0.715f + c * 0.285f + s * 0.140f
        val expectedGb = 0.072f + c * (-0.072f) + s * (-0.283f)

        val expectedBr = 0.213f + c * (-0.213f) + s * (-0.787f)
        val expectedBg = 0.715f + c * (-0.715f) + s * 0.715f
        val expectedBb = 0.072f + c * 0.928f + s * 0.072f

        val doc = docWithColorMatrix(type = ColorMatrixType.HueRotate(degrees = deg))
        val m = resolveMatrix(doc = doc)

        assertFloatEquals(expected = expectedRr, actual = m[0], eps = 0.002f, message = "m[0] (Rr) at 90deg")
        assertFloatEquals(expected = expectedRg, actual = m[1], eps = 0.002f, message = "m[1] (Rg) at 90deg")
        assertFloatEquals(expected = expectedRb, actual = m[2], eps = 0.002f, message = "m[2] (Rb) at 90deg")
        assertFloatEquals(expected = 0f, actual = m[3], message = "m[3] (Ra) must be 0")

        assertFloatEquals(expected = expectedGr, actual = m[5], eps = 0.002f, message = "m[5] (Gr) at 90deg")
        assertFloatEquals(expected = expectedGg, actual = m[6], eps = 0.002f, message = "m[6] (Gg) at 90deg")
        assertFloatEquals(expected = expectedGb, actual = m[7], eps = 0.002f, message = "m[7] (Gb) at 90deg")

        assertFloatEquals(expected = expectedBr, actual = m[10], eps = 0.002f, message = "m[10] (Br) at 90deg")
        assertFloatEquals(expected = expectedBg, actual = m[11], eps = 0.002f, message = "m[11] (Bg) at 90deg")
        assertFloatEquals(expected = expectedBb, actual = m[12], eps = 0.002f, message = "m[12] (Bb) at 90deg")

        // Alpha row: [0, 0, 0, 1, 0]
        assertFloatEquals(expected = 0f, actual = m[15], message = "m[15] (Ar) must be 0")
        assertFloatEquals(expected = 1f, actual = m[18], message = "m[18] (Aa) must be 1")
        assertFloatEquals(expected = 0f, actual = m[19], message = "m[19] (Abias) must be 0")
    }

    @Test
    fun `feColorMatrix hueRotate stays finite at any angle`() {
        for (degrees in listOf(3e38f, -3e38f)) {
            val m = resolveMatrix(doc = docWithColorMatrix(type = ColorMatrixType.HueRotate(degrees = degrees)))
            assertTrue(actual = m.all { it.isFinite() }, message = "$degrees: $m")
        }
        val turned = resolveMatrix(doc = docWithColorMatrix(type = ColorMatrixType.HueRotate(degrees = 450f)))
        assertEquals(
            expected = resolveMatrix(doc = docWithColorMatrix(type = ColorMatrixType.HueRotate(degrees = 90f))),
            actual = turned,
        )
    }

    // ---- T5: LuminanceToAlpha lowering ----------------------------------

    /**
     * SVG luminanceToAlpha matrix (spec §15.10):
     * [  0,      0,      0, 0, 0,
     *    0,      0,      0, 0, 0,
     *    0,      0,      0, 0, 0,
     *    0.2125, 0.7154, 0.0721, 0, 0 ]
     * @covers SVG11.15.10.04
     */
    @Test
    fun `feColorMatrix luminanceToAlpha lowers to luminance weights in the alpha row`() {
        val doc = docWithColorMatrix(type = ColorMatrixType.LuminanceToAlpha)
        val m = resolveMatrix(doc = doc)

        // RGB rows zeroed out.
        assertFloatEquals(expected = 0f, actual = m[0], message = "m[0] (Rr) must be 0")
        assertFloatEquals(expected = 0f, actual = m[6], message = "m[6] (Gg) must be 0")
        assertFloatEquals(expected = 0f, actual = m[12], message = "m[12] (Bb) must be 0")

        // Alpha row carries the luminance coefficients.
        assertFloatEquals(
            expected = 0.2125f,
            actual = m[15],
            eps = 0.0005f,
            message = "m[15] (Ar) luminance weight for R",
        )
        assertFloatEquals(
            expected = 0.7154f,
            actual = m[16],
            eps = 0.0005f,
            message = "m[16] (Ag) luminance weight for G",
        )
        assertFloatEquals(
            expected = 0.0721f,
            actual = m[17],
            eps = 0.0005f,
            message = "m[17] (Ab) luminance weight for B",
        )
        assertFloatEquals(expected = 0f, actual = m[18], message = "m[18] (Aa) must be 0 for luminanceToAlpha")
        assertFloatEquals(expected = 0f, actual = m[19], message = "m[19] (Abias) must be 0")
    }

    // ---- T6: outset bounds is zero for ColorMatrix ----------------------

    /**
     * [FilterPrimitive.ColorMatrix] is a per-pixel colour op: no geometric spread.
     * The [Container.bounds] for a filtered element must equal the unfiltered bounds
     * (i.e. `outsetBounds` returns the source rect unchanged).
     *
     * The outset-bounds code path returns Pair(0,0) for ColorMatrix; this test
     * locks that behavior as a regression guard.
     */
    @Test
    fun `feColorMatrix filtered leaf does not outset bounds`() {
        // A 20×10 rect at (5,5). With identity matrix the bounds should stay 20×10.
        val identityMatrix =
            persistentListOf(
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
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 5f,
                        y = 5f,
                        width = 20f,
                        height = 10f,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.ColorMatrix(
                                                    type = ColorMatrixType.Matrix(values = identityMatrix),
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapper = assertIs<Container>(value = rootContainer.children.single())
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry a ColorMatrix effect")
        assertIs<RenderEffectSpec.ColorMatrix>(value = effect.singleOp)
        // The wrapper bounds must equal the rect bounds (no outset for a colour op).
        // Rect x=5, y=5, w=20, h=10 → bounds.width=20, bounds.height=10.
        assertTrue(
            actual = abs(x = wrapper.bounds.width - 20f) <= 0.5f,
            message = "bounds.width must not be outset for ColorMatrix; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - 10f) <= 0.5f,
            message = "bounds.height must not be outset for ColorMatrix; got ${wrapper.bounds.height}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun docWithColorMatrix(type: ColorMatrixType): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            filter(
                id = "cm",
                primitives = persistentListOf(FilterPrimitive.ColorMatrix(type = type)),
            )
            rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(filter = FilterValue.Ref(id = "cm")),
            )
        }
    }

/** Project [doc] and unwrap the [RenderEffectSpec.ColorMatrix.matrix] from the wrapper Container. */
private fun resolveMatrix(doc: SvgDocument): kotlinx.collections.immutable.ImmutableList<Float> {
    val pg = BasicShapesProjectGeometry()
    val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
    val wrapper =
        assertIs<Container>(
            value = rootContainer.children.single(),
            message = "filtered rect must project to a wrapping Container",
        )
    val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry an effect")
    val colorMatrix = assertIs<RenderEffectSpec.ColorMatrix>(value = effect.singleOp)
    return colorMatrix.matrix
}

private fun assertFloatEquals(
    expected: Float,
    actual: Float,
    eps: Float = 0.0002f,
    message: String? = null,
) {
    val diff = abs(x = expected - actual)
    assertTrue(
        actual = diff <= eps,
        message =
            (message?.let { "$it: " } ?: "") +
                "expected $actual ≈ $expected (tolerance $eps, diff=$diff)",
    )
}

/** Convenience: project [doc] using [BasicShapesProjectGeometry] with no viewport. */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: com.parsleyj.vektor.document.model.SvgDocument,
    onIssue: com.parsleyj.vektor.document.IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)
