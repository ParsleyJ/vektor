package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection / LUT-lowering contracts for `feComponentTransfer`.
 *
 * Each test constructs a [FilterPrimitive.ComponentTransfer] with one
 * non-Identity channel and asserts key entries of the resulting 256-entry LUT
 * produced by `lutFor`.
 *
 * Fixture idiom mirrors [FeColorMatrixProjectionTest]: [Build.document] →
 * project via [BasicShapesProjectGeometry] → unwrap [RenderEffectSpec.ComponentTransfer].
 */
class FeComponentTransferProjectionTest {
    // ---- T1: Identity lowers to ramp (FORWARD LOCK) -------------------------

    /**
     * FORWARD LOCK — Identity lowers to [identityLut]; acts as a regression
     * guard.
     */
    @Test
    fun `identity lowers to a ramp LUT`() {
        val lut = resolveTableR(fn = TransferFunction.Identity)
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertEquals(expected = 0, actual = lut[0], message = "identity lut[0] must be 0")
        assertEquals(expected = 128, actual = lut[128], message = "identity lut[128] must be 128")
        assertEquals(expected = 255, actual = lut[255], message = "identity lut[255] must be 255")
    }

    // ---- T2: Linear slope=0.5 intercept=0.25 --------------------------------

    /**
     * C' = 0.5·C + 0.25, clamped to [0,1].
     * lut[0]  = round((0.5·0   + 0.25)·255) = round(63.75) = 64
     * lut[255]= round((0.5·1   + 0.25)·255) = round(191.25) = 191
     * @covers SVG11.15.11.02
     */
    @Test
    fun `linear slope half intercept quarter lowers correctly`() {
        val lut = resolveTableR(fn = TransferFunction.Linear(slope = 0.5f, intercept = 0.25f))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertLutEntry(expected = 64, actual = lut[0], message = "lut[0] for slope=0.5 intercept=0.25 must be ≈64")
        assertLutEntry(
            expected = 191,
            actual = lut[255],
            message = "lut[255] for slope=0.5 intercept=0.25 must be ≈191",
        )
    }

    // ---- T3: Gamma amplitude=2 exponent=1 offset=0.5 clamps high ------------

    /**
     * C' = 2·C^1 + 0.5 = 2·C + 0.5, clamped to [0,1].
     * lut[0]  = round(clamp(2·0 + 0.5, 0,1)·255) = round(0.5·255) = round(127.5) = 128
     * lut[255]= round(clamp(2·1 + 0.5, 0,1)·255) = round(1.0·255)  = 255  (clamped from 2.5)
     */
    @Test
    fun `gamma amplitude two exponent one offset half clamps high`() {
        val lut = resolveTableR(fn = TransferFunction.Gamma(amplitude = 2f, exponent = 1f, offset = 0.5f))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertLutEntry(expected = 128, actual = lut[0], message = "lut[0] for gamma(2,1,0.5) must be ≈128")
        assertEquals(expected = 255, actual = lut[255], message = "lut[255] for gamma(2,1,0.5) must clamp to 255")
    }

    /** 0·C^-1 is 0 at every C, also at C=0 where C^-1 is infinite: only the offset is left. */
    @Test
    fun `gamma amplitude zero with a negative exponent leaves the offset`() {
        val lut = resolveTableR(fn = TransferFunction.Gamma(amplitude = 0f, exponent = -1f, offset = 0.2f))
        assertEquals(expected = List(size = 256) { 51 }, actual = lut)
    }

    // ---- T4: Table [1, 1, 0, 0] piecewise-linear inversion -----------------

    /**
     * type=table, values=[1, 1, 0, 0] (n=4 values, n-1=3 segments over [0,1]).
     *
     * Segment boundaries: 0, 1/3, 2/3, 1.
     * - C=0 → segment 0, interp(1,1,0) = 1 → lut[0] = 255.
     * - C=1 → pinned to last value v[3] = 0 → lut[255] = 0.
     * - C=0.5 → in segment 1 (1/3..2/3): localT = (0.5−1/3)/(1/3) = 0.5;
     *   output = interp(v[1]=1, v[2]=0, 0.5) = 0.5 → lut[127 or 128] ≈ 128.
     */
    @Test
    fun `table one one zero zero interpolates piecewise linear`() {
        val values = persistentListOf(1f, 1f, 0f, 0f)
        val lut = resolveTableR(fn = TransferFunction.Table(values = values))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertEquals(
            expected = 255,
            actual = lut[0],
            message = "table[1,1,0,0]: lut[0] must be 255 (first segment starts at v[0]=1)",
        )
        assertEquals(
            expected = 0,
            actual = lut[255],
            message = "table[1,1,0,0]: lut[255] must be 0 (C=1 pins to last value v[3]=0)",
        )
        // Mid-range: lut at index ~128 should be near 128 (≈0.5 output).
        val midValue = lut[128]
        assertTrue(
            actual = midValue in 100..155,
            message = "table[1,1,0,0]: lut[128] must be near 128 (midpoint interpolation); got $midValue",
        )
    }

    // ---- T5: Discrete [1, 1, 0, 0] step function ----------------------------

    /**
     * type=discrete, values=[1, 1, 0, 0] (n=4 bins, each 1/4 of [0,1]).
     * C' = v[floor(C·n)] clamped, C=1 → v[n-1].
     *
     * - C=0   → floor(0·4)=0 → v[0]=1 → lut[0]=255.
     * - C=1   → v[3]=0 → lut[255]=0.
     * - C=0.1 → floor(0.1·4)=floor(0.4)=0 → v[0]=1 → lut[25 or so]=255.
     * - C=0.6 → floor(0.6·4)=floor(2.4)=2 → v[2]=0 → lut[153 or so]=0.
     */
    @Test
    fun `discrete one one zero zero steps`() {
        val values = persistentListOf(1f, 1f, 0f, 0f)
        val lut = resolveTableR(fn = TransferFunction.Discrete(values = values))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertEquals(
            expected = 255,
            actual = lut[0],
            message = "discrete[1,1,0,0]: lut[0] must be 255 (bin 0 → v[0]=1)",
        )
        assertEquals(
            expected = 0,
            actual = lut[255],
            message = "discrete[1,1,0,0]: lut[255] must be 0 (C=1 → v[n-1]=0)",
        )
        // C=0.1 → bin 0 → 255
        assertEquals(
            expected = 255,
            actual = lut[25],
            message = "discrete[1,1,0,0]: lut[25] (C≈0.098) must be 255 (bin 0)",
        )
        // C=0.6 → bin 2 → v[2]=0 → 0
        assertEquals(
            expected = 0,
            actual = lut[153],
            message = "discrete[1,1,0,0]: lut[153] (C≈0.6) must be 0 (bin 2 → v[2]=0)",
        )
    }

    // ---- T6: Table with extreme values clamps to 0 and 255 ------------------

    /**
     * tableValues="9999999 -9999999": first entry is huge (clamps to 255),
     * last entry is huge negative (clamps to 0). n=2 values, one segment.
     */
    @Test
    fun `table with large values clamps to zero and 255`() {
        val values = persistentListOf(9_999_999f, -9_999_999f)
        val lut = resolveTableR(fn = TransferFunction.Table(values = values))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertEquals(expected = 255, actual = lut[0], message = "table[huge,huge-neg]: lut[0] must clamp to 255")
        assertEquals(expected = 0, actual = lut[255], message = "table[huge,huge-neg]: lut[255] must clamp to 0")
        // All intermediate entries must also be within [0,255].
        val outOfRange = lut.indexOfFirst { it < 0 || it > 255 }
        assertEquals(expected = -1, actual = outOfRange, message = "all LUT entries must be clamped to [0,255]")
    }

    @Test
    fun `a table of equal values gives one level`() {
        val lut = resolveTableR(fn = TransferFunction.Table(values = persistentListOf(0.1f, 0.1f)))
        assertEquals(expected = setOf(element = 26), actual = lut.toSet())
    }

    // ---- T7: Empty table lowers to identity ramp (FORWARD LOCK) -------------

    /**
     * n=0 entries: SVG spec says n<2 table is identity.
     * FORWARD LOCK — lowers to identityLut.
     * @covers SVG11.15.11.03
     */
    @Test
    fun `empty table lowers to identity ramp`() {
        val lut = resolveTableR(fn = TransferFunction.Table(values = persistentListOf()))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertEquals(expected = 0, actual = lut[0], message = "empty table: lut[0] must be 0 (identity)")
        assertEquals(expected = 128, actual = lut[128], message = "empty table: lut[128] must be 128 (identity)")
        assertEquals(expected = 255, actual = lut[255], message = "empty table: lut[255] must be 255 (identity)")
    }

    // ---- T8: Single-entry table lowers to a constant ------------------------

    /**
     * n=1 entry: SVG spec says single-entry table = constant function returning v[0].
     * tableValues="1" → all output is 1 → lut[i] = 255 for all i.
     */
    @Test
    fun `single table value lowers to a constant`() {
        val lut = resolveTableR(fn = TransferFunction.Table(values = persistentListOf(1f)))
        assertEquals(expected = 256, actual = lut.size, message = "LUT must have exactly 256 entries")
        assertEquals(expected = 255, actual = lut[0], message = "single-entry table(1): lut[0] must be 255")
        assertEquals(expected = 255, actual = lut[128], message = "single-entry table(1): lut[128] must be 255")
        assertEquals(expected = 255, actual = lut[255], message = "single-entry table(1): lut[255] must be 255")
    }

    // ---- T9: outset bounds is zero for ComponentTransfer --------------------

    /**
     * [FilterPrimitive.ComponentTransfer] is a per-pixel op: no geometric spread.
     * The [Container.bounds] for a filtered element must equal the unfiltered bounds.
     *
     * FORWARD LOCK — the outset-bounds code path returns Pair(0,0) for
     * ComponentTransfer; acts as a regression guard.
     */
    @Test
    fun `componentTransfer produces zero spread padding`() {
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
                                                FilterPrimitive.ComponentTransfer(
                                                    r = TransferFunction.Identity,
                                                    g = TransferFunction.Identity,
                                                    b = TransferFunction.Identity,
                                                    a = TransferFunction.Identity,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }
        val pg = BasicShapesProjectGeometry()
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapper = assertIs<Container>(value = rootContainer.children.single())
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry a ComponentTransfer effect")
        assertIs<RenderEffectSpec.ComponentTransfer>(value = effect.singleOp)
        // Rect x=5, y=5, w=20, h=10 → wrapper bounds must stay 20×10 (no outset).
        assertTrue(
            actual = abs(x = wrapper.bounds.width - 20f) <= 0.5f,
            message = "bounds.width must not be outset for ComponentTransfer; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - 10f) <= 0.5f,
            message = "bounds.height must not be outset for ComponentTransfer; got ${wrapper.bounds.height}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

/** Build a minimal document with a single-channel ComponentTransfer, project it, return the R LUT. */
private fun resolveTableR(fn: TransferFunction): ImmutableList<Int> =
    resolveEffect(
        primitive =
            FilterPrimitive.ComponentTransfer(
                r = fn,
                g = TransferFunction.Identity,
                b = TransferFunction.Identity,
                a = TransferFunction.Identity,
            ),
    ).tableR

private fun resolveEffect(primitive: FilterPrimitive.ComponentTransfer): RenderEffectSpec.ComponentTransfer {
    val doc = docWithComponentTransfer(primitive = primitive)
    val pg = BasicShapesProjectGeometry()
    val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
    val wrapper =
        assertIs<Container>(
            value = rootContainer.children.single(),
            message = "filtered rect must project to a wrapping Container",
        )
    val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry an effect")
    return assertIs<RenderEffectSpec.ComponentTransfer>(value = effect.singleOp)
}

private fun docWithComponentTransfer(primitive: FilterPrimitive.ComponentTransfer): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            filter(
                id = "ct",
                primitives = persistentListOf(primitive),
            )
            rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(filter = FilterValue.Ref(id = "ct")),
            )
        }
    }

private fun assertLutEntry(
    expected: Int,
    actual: Int,
    message: String? = null,
) {
    assertTrue(
        actual = abs(n = expected - actual) <= 1,
        message =
            (message?.let { "$it: " } ?: "") +
                "expected LUT entry $actual ≈ $expected (tolerance ±1)",
    )
}

/** Convenience: project [doc] using [BasicShapesProjectGeometry] with no viewport. */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: SvgDocument,
    onIssue: com.parsleyj.vektor.document.IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)
