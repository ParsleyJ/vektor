package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Projection / lowering contracts for `feMorphology` (issue #203, FLT-6).
 *
 * Each test builds a document containing a [FilterPrimitive.Morphology] via
 * [Build.document] (bypassing the parser stub), projects it, and asserts on
 * the resulting [RenderEffectSpec.Morphology] and the wrapper [Container.bounds].
 *
 * What's stubbed vs real:
 * - `primitiveToSpec` is REAL: correctly converts [FilterPrimitive.Morphology]
 *   to [RenderEffectSpec.Morphology] — so T1 (effect values) is a FORWARD LOCK.
 * - `spreadPadding` for [RenderEffectSpec.Morphology] is STUBBED to return (0, 0) —
 *   so T2/T3/T4 (bounds outset) FAIL until GREEN.
 *
 * Fixture idiom mirrors [FeOffsetProjectionTest]: `Build.document { svg { filter rect } }`,
 * then project via [BasicShapesProjectGeometry] and inspect the wrapper [Container].
 */
class FeMorphologyProjectionTest {
    // ---- T1: primitive → RenderEffectSpec pass-through (forward lock) -------

    /**
     * `primitiveToSpec` for [FilterPrimitive.Morphology] is already real, so the
     * effect on the wrapper Container must carry `operator=Dilate`, `rx=12`, `ry=8`.
     *
     * FORWARD LOCK: this passes against the current code and acts as a
     * regression guard that operator and radii are threaded through projection.
     */
    @Test
    fun `feMorphology primitive projects to a Morphology effect carrying operator and radii`() {
        val doc = docWithMorphology(operator = MorphologyOperator.Dilate, rx = 12f, ry = 8f)
        val wrapper = resolveWrapper(doc)
        val effect = assertNotNull(wrapper.effect, "wrapper must carry a Morphology effect")
        val morphEffect = assertIs<RenderEffectSpec.Morphology>(effect.singleOp)
        assertIs<MorphologyOperator.Dilate>(
            morphEffect.operator,
            "effect.operator must be Dilate",
        )
        assertTrue(
            abs(morphEffect.rx - 12f) <= 0.0001f,
            "effect.rx must be 12; got ${morphEffect.rx}",
        )
        assertTrue(
            abs(morphEffect.ry - 8f) <= 0.0001f,
            "effect.ry must be 8; got ${morphEffect.ry}",
        )
    }

    // ---- T2: dilate outsets bounds by the kernel radius (RED) ---------------

    /**
     * A rect 20 wide × 10 tall filtered by `feMorphology(Dilate, rx=12, ry=8)`.
     *
     * Dilate grows content by [rx] each side in X and [ry] each side in Y, so
     * the wrapper bounds must be outset: width += 2*12, height += 2*8.
     *
     * RED: stub `spreadPadding` returns (0, 0) → bounds unchanged → assertions fail.
     */
    @Test
    fun `feMorphology dilate outsets bounds by the kernel radius`() {
        val origWidth = 20f
        val origHeight = 10f
        val rx = 12f
        val ry = 8f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "dilate",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Dilate,
                                    radiusX = rx,
                                    radiusY = ry,
                                ),
                            ),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style = Style(filter = FilterValue.Ref("dilate")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        val expectedWidth = origWidth + 2f * rx
        val expectedHeight = origHeight + 2f * ry

        assertTrue(
            abs(wrapper.bounds.width - expectedWidth) <= 0.5f,
            "bounds.width must be outset to $expectedWidth (orig $origWidth + 2×$rx); " +
                "got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - expectedHeight) <= 0.5f,
            "bounds.height must be outset to $expectedHeight (orig $origHeight + 2×$ry); " +
                "got ${wrapper.bounds.height}",
        )
    }

    // ---- T3: erode also outsets bounds by the kernel radius (RED) ------------

    /**
     * A rect filtered by `feMorphology(Erode, rx=10, ry=10)`.
     *
     * Erode shrinks content inward, but the content still bleeds into the
     * kernel region during the rasterization saveLayer, so the layer bounds
     * must still be outset by (rx, ry) on every side to avoid clipping.
     *
     * RED: stub returns (0, 0) → bounds unchanged → assertions fail.
     */
    @Test
    fun `feMorphology erode outsets bounds by the kernel radius`() {
        val origWidth = 40f
        val origHeight = 30f
        val radius = 10f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "erode",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Erode,
                                    radiusX = radius,
                                    radiusY = radius,
                                ),
                            ),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style = Style(filter = FilterValue.Ref("erode")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        val expectedWidth = origWidth + 2f * radius
        val expectedHeight = origHeight + 2f * radius

        assertTrue(
            abs(wrapper.bounds.width - expectedWidth) <= 0.5f,
            "erode: bounds.width must be outset to $expectedWidth; got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - expectedHeight) <= 0.5f,
            "erode: bounds.height must be outset to $expectedHeight; got ${wrapper.bounds.height}",
        )
    }

    // ---- T4: anisotropic radii outset each axis independently (RED) ----------

    /**
     * A rect filtered by `feMorphology(Dilate, rx=10, ry=2)`.
     *
     * Each axis must be outset by its own radius independently.
     *
     * RED: stub returns (0, 0) → both assertions fail.
     */
    @Test
    fun `feMorphology anisotropic radii outset each axis independently`() {
        val origWidth = 20f
        val origHeight = 20f
        val rx = 10f
        val ry = 2f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "aniso",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Dilate,
                                    radiusX = rx,
                                    radiusY = ry,
                                ),
                            ),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style = Style(filter = FilterValue.Ref("aniso")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        assertTrue(
            abs(wrapper.bounds.width - (origWidth + 2f * rx)) <= 0.5f,
            "anisotropic: bounds.width must be outset by 2×$rx; got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - (origHeight + 2f * ry)) <= 0.5f,
            "anisotropic: bounds.height must be outset by 2×$ry; got ${wrapper.bounds.height}",
        )
    }

    // ---- T5: zero radius causes no bounds outset (forward lock) -------------

    /**
     * `feMorphology(Dilate, rx=0, ry=0)` — zero radius means no-op at render
     * (the disable-guard passes the source through), and no outset is needed.
     *
     * FORWARD LOCK: stub already returns (0, 0) padding for Morphology, which
     * happens to be the correct behaviour for the zero-radius case.
     */
    @Test
    fun `feMorphology with zero radius causes no bounds outset`() {
        val origWidth = 20f
        val origHeight = 10f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "zero-morph",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Dilate,
                                    radiusX = 0f,
                                    radiusY = 0f,
                                ),
                            ),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style = Style(filter = FilterValue.Ref("zero-morph")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        assertTrue(
            abs(wrapper.bounds.width - origWidth) <= 0.5f,
            "zero-radius: bounds.width must not be outset; got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - origHeight) <= 0.5f,
            "zero-radius: bounds.height must not be outset; got ${wrapper.bounds.height}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun docWithMorphology(
    operator: MorphologyOperator,
    rx: Float,
    ry: Float,
): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            filter(
                id = "morph",
                primitives =
                    persistentListOf(
                        FilterPrimitive.Morphology(
                            operator = operator,
                            radiusX = rx,
                            radiusY = ry,
                        ),
                    ),
            )
            rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(filter = FilterValue.Ref("morph")),
            )
        }
    }

/** Project [doc] and return the wrapper [Container] that carries the effect. */
private fun resolveWrapper(doc: SvgDocument): Container {
    val pg = BasicShapesProjectGeometry()
    val rootContainer =
        assertIs<Container>(
            pg(doc, { false }, NoopIssueSink).single(),
            "root must project to a Container",
        )
    return assertIs<Container>(
        rootContainer.children.single(),
        "filtered rect must project to a wrapping Container",
    )
}

/** Convenience: project [doc] using [BasicShapesProjectGeometry] with no viewport. */
private operator fun BasicShapesProjectGeometry.invoke(
    doc: SvgDocument,
    isSlot: (SvgNode) -> Boolean,
    onIssue: com.parsleyj.vektor.core.IssueSink,
): List<Renderable> = this(doc, isSlot, null, onIssue)
