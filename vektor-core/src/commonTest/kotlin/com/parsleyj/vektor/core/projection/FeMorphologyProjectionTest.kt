package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection / lowering contracts for `feMorphology`.
 *
 * Each test builds a document containing a [FilterPrimitive.Morphology] via
 * [Build.document] (bypassing the parser), projects it, and asserts on
 * the resulting [RenderEffectSpec.Morphology] and the wrapper [Container.bounds].
 *
 * - `primitiveToSpec` converts [FilterPrimitive.Morphology] to
 *   [RenderEffectSpec.Morphology], threading operator and radii — T1.
 * - `spreadPadding` for [RenderEffectSpec.Morphology] outsets the wrapper
 *   bounds by the kernel radius on each axis — T2/T3/T4.
 *
 * Fixture idiom mirrors [FeOffsetProjectionTest]: `Build.document { svg { filter rect } }`,
 * then project via [BasicShapesProjectGeometry] and inspect the wrapper [Container].
 */
class FeMorphologyProjectionTest {
    @Test
    fun `huge finite morphology radii are bounded before device scaling`() {
        val wrapper =
            resolveWrapper(doc = docWithMorphology(operator = MorphologyOperator.Erode, rx = 3e38f, ry = 3e38f))
        val effect = assertIs<RenderEffectSpec.Morphology>(value = assertNotNull(actual = wrapper.effect).singleOp)
        assertTrue(actual = effect.rx <= 1e18f)
        assertTrue(actual = effect.ry <= 1e18f)
    }

    // ---- T1: primitive → RenderEffectSpec pass-through (forward lock) -------

    /**
     * The effect on the wrapper Container must carry `operator=Dilate`,
     * `rx=12`, `ry=8`.
     *
     * FORWARD LOCK: regression guard that operator and radii are threaded
     * through projection.
     */
    @Test
    fun `feMorphology primitive projects to a Morphology effect carrying operator and radii`() {
        val doc = docWithMorphology(operator = MorphologyOperator.Dilate, rx = 12f, ry = 8f)
        val wrapper = resolveWrapper(doc = doc)
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry a Morphology effect")
        val morphEffect = assertIs<RenderEffectSpec.Morphology>(value = effect.singleOp)
        assertIs<MorphologyOperator.Dilate>(
            value = morphEffect.operator,
            message = "effect.operator must be Dilate",
        )
        assertTrue(
            actual = abs(x = morphEffect.rx - 12f) <= 0.0001f,
            message = "effect.rx must be 12; got ${morphEffect.rx}",
        )
        assertTrue(
            actual = abs(x = morphEffect.ry - 8f) <= 0.0001f,
            message = "effect.ry must be 8; got ${morphEffect.ry}",
        )
    }

    // ---- T2: dilate outsets bounds by the kernel radius ---------------------

    /**
     * A rect 20 wide × 10 tall filtered by `feMorphology(Dilate, rx=12, ry=8)`.
     *
     * Dilate grows content by [rx] each side in X and [ry] each side in Y, so
     * the wrapper bounds must be outset: width += 2*12, height += 2*8.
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
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.Morphology(
                                                    operator = MorphologyOperator.Dilate,
                                                    radiusX = rx,
                                                    radiusY = ry,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        val expectedWidth = origWidth + 2f * rx
        val expectedHeight = origHeight + 2f * ry

        assertTrue(
            actual = abs(x = wrapper.bounds.width - expectedWidth) <= 0.5f,
            message =
                "bounds.width must be outset to $expectedWidth (orig $origWidth + 2×$rx); " +
                    "got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - expectedHeight) <= 0.5f,
            message =
                "bounds.height must be outset to $expectedHeight (orig $origHeight + 2×$ry); " +
                    "got ${wrapper.bounds.height}",
        )
    }

    // ---- T3: erode also outsets bounds by the kernel radius ------------------

    /**
     * A rect filtered by `feMorphology(Erode, rx=10, ry=10)`.
     *
     * Erode shrinks content inward, but the content still bleeds into the
     * kernel region during the rasterization saveLayer, so the layer bounds
     * must still be outset by (rx, ry) on every side to avoid clipping.
     */
    @Test
    fun `feMorphology erode outsets bounds by the kernel radius`() {
        val origWidth = 40f
        val origHeight = 30f
        val radius = 10f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.Morphology(
                                                    operator = MorphologyOperator.Erode,
                                                    radiusX = radius,
                                                    radiusY = radius,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        val expectedWidth = origWidth + 2f * radius
        val expectedHeight = origHeight + 2f * radius

        assertTrue(
            actual = abs(x = wrapper.bounds.width - expectedWidth) <= 0.5f,
            message = "erode: bounds.width must be outset to $expectedWidth; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - expectedHeight) <= 0.5f,
            message = "erode: bounds.height must be outset to $expectedHeight; got ${wrapper.bounds.height}",
        )
    }

    // ---- T4: anisotropic radii outset each axis independently ----------------

    /**
     * A rect filtered by `feMorphology(Dilate, rx=10, ry=2)`.
     *
     * Each axis must be outset by its own radius independently.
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
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.Morphology(
                                                    operator = MorphologyOperator.Dilate,
                                                    radiusX = rx,
                                                    radiusY = ry,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        assertTrue(
            actual = abs(x = wrapper.bounds.width - (origWidth + 2f * rx)) <= 0.5f,
            message = "anisotropic: bounds.width must be outset by 2×$rx; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - (origHeight + 2f * ry)) <= 0.5f,
            message = "anisotropic: bounds.height must be outset by 2×$ry; got ${wrapper.bounds.height}",
        )
    }

    // ---- T5: zero radius causes no bounds outset (forward lock) -------------

    /**
     * `feMorphology(Dilate, rx=0, ry=0)` — zero radius means no-op at render
     * (the disable-guard passes the source through), and no outset is needed.
     *
     * FORWARD LOCK: zero radius yields (0, 0) padding for Morphology, so the
     * bounds are left unchanged.
     */
    @Test
    fun `feMorphology with zero radius causes no bounds outset`() {
        val origWidth = 20f
        val origHeight = 10f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.Morphology(
                                                    operator = MorphologyOperator.Dilate,
                                                    radiusX = 0f,
                                                    radiusY = 0f,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        assertTrue(
            actual = abs(x = wrapper.bounds.width - origWidth) <= 0.5f,
            message = "zero-radius: bounds.width must not be outset; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - origHeight) <= 0.5f,
            message = "zero-radius: bounds.height must not be outset; got ${wrapper.bounds.height}",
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
                style = Style(filter = FilterValue.Ref(id = "morph")),
            )
        }
    }

/** Project [doc] and return the wrapper [Container] that carries the effect. */
private fun resolveWrapper(doc: SvgDocument): Container {
    val pg = BasicShapesProjectGeometry()
    val rootContainer =
        assertIs<Container>(
            value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single(),
            message = "root must project to a Container",
        )
    return assertIs<Container>(
        value = rootContainer.children.single(),
        message = "filtered rect must project to a wrapping Container",
    )
}

/** Convenience: project [doc] using [BasicShapesProjectGeometry] with no viewport. */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: SvgDocument,
    onIssue: com.parsleyj.vektor.document.IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)
