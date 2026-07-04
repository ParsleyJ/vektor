package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.FilterValue
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Projection / lowering contracts for `feOffset` (issue #199, FLT-4).
 *
 * Each test builds a document containing a [FilterPrimitive.Offset] via
 * [Build.document] (bypassing the parser stub), projects it, and asserts
 * on the resulting [RenderEffectSpec.Offset] and the wrapper [Container.bounds].
 *
 * What's stubbed vs real:
 * - `primitiveToSpec` is REAL: correctly converts `FilterPrimitive.Offset(dx, dy)`
 *   to `RenderEffectSpec.Offset(dx, dy)` — so T1 (effect values) is a FORWARD LOCK.
 * - `spreadPadding` for `RenderEffectSpec.Offset` is STUBBED to return (0, 0) —
 *   so T2/T3 (bounds outset) FAIL until GREEN.
 *
 * Fixture idiom mirrors [FeColorMatrixProjectionTest]: `Build.document { svg { filter rect } }`,
 * then project via [BasicShapesProjectGeometry] and inspect the wrapper [Container].
 */
class FeOffsetProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    // ---- T1: primitive → RenderEffectSpec pass-through (forward lock) -------

    /**
     * `primitiveToSpec` for [FilterPrimitive.Offset] is already real, so the
     * effect on the wrapper Container must carry `dx=20, dy=40`.
     *
     * FORWARD LOCK: this passes against the current code and acts as a
     * regression guard that the values are threaded correctly through projection.
     */
    @Test
    fun `feOffset primitive projects to an Offset effect carrying dx and dy`() {
        val doc = docWithOffset(dx = 20f, dy = 40f)
        val wrapper = resolveWrapper(doc)
        val effect = assertNotNull(wrapper.effect, "wrapper must carry an Offset effect")
        val offsetEffect = assertIs<RenderEffectSpec.Offset>(effect.singleOp)
        assertTrue(
            abs(offsetEffect.dx - 20f) <= 0.0001f,
            "effect.dx must be 20; got ${offsetEffect.dx}",
        )
        assertTrue(
            abs(offsetEffect.dy - 40f) <= 0.0001f,
            "effect.dy must be 40; got ${offsetEffect.dy}",
        )
    }

    // ---- T2: positive offset expands bounds symmetrically (RED) -------------

    /**
     * A rect 20 wide × 10 tall filtered by `feOffset(dx=30, dy=40)`.
     *
     * The shifted content bleeds `abs(dx)=30` past each X edge and `abs(dy)=40`
     * past each Y edge, so the wrapper bounds must grow by 2×30 in width and
     * 2×40 in height.
     *
     * RED: stub `spreadPadding` returns (0, 0) → bounds unchanged → assertions fail.
     */
    @Test
    fun `feOffset filtered leaf outsets bounds by the offset`() {
        val origWidth = 20f
        val origHeight = 10f
        val dx = 30f
        val dy = 40f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "shift",
                        primitives = persistentListOf(FilterPrimitive.Offset(dx = dx, dy = dy)),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            com.parsleyj.vektor.core.style
                                .Style(filter = FilterValue.Ref("shift")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        val expectedWidth = origWidth + 2f * abs(dx)
        val expectedHeight = origHeight + 2f * abs(dy)

        assertTrue(
            abs(wrapper.bounds.width - expectedWidth) <= 0.5f,
            "bounds.width must be outset to $expectedWidth (orig $origWidth + 2×${abs(dx)}); " +
                "got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - expectedHeight) <= 0.5f,
            "bounds.height must be outset to $expectedHeight (orig $origHeight + 2×${abs(dy)}); " +
                "got ${wrapper.bounds.height}",
        )
    }

    // ---- T3: negative offset still expands bounds symmetrically (RED) ------

    /**
     * `feOffset(dx=-30, dy=0)`: a negative dx must still outset by `abs(dx)=30`
     * in both X directions so the shifted content on the negative side isn't clipped.
     *
     * RED: stub returns (0, 0) → bounds unchanged → width assertion fails.
     */
    @Test
    fun `feOffset with negative offset still expands bounds symmetrically`() {
        val origWidth = 20f
        val origHeight = 10f
        val dx = -30f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "neg-shift",
                        primitives = persistentListOf(FilterPrimitive.Offset(dx = dx, dy = 0f)),
                    )
                    rect(
                        x = 100f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            com.parsleyj.vektor.core.style
                                .Style(filter = FilterValue.Ref("neg-shift")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        val expectedWidth = origWidth + 2f * abs(dx)
        assertTrue(
            abs(wrapper.bounds.width - expectedWidth) <= 0.5f,
            "bounds.width must be outset to $expectedWidth for dx=$dx; " +
                "got ${wrapper.bounds.width}",
        )
        // Height unchanged (dy=0 → no outset in Y).
        assertTrue(
            abs(wrapper.bounds.height - origHeight) <= 0.5f,
            "bounds.height must remain $origHeight for dy=0; got ${wrapper.bounds.height}",
        )
    }

    // ---- T4: zero offset does not outset bounds (forward lock) --------------

    /**
     * `feOffset(dx=0, dy=0)`: no shift → no outset → bounds equal the rect.
     *
     * FORWARD LOCK: stub already returns (0, 0) padding for Offset, which
     * happens to be the correct behaviour for the zero case.
     */
    @Test
    fun `feOffset with zero offset does not outset bounds`() {
        val origWidth = 20f
        val origHeight = 10f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "zero-shift",
                        primitives = persistentListOf(FilterPrimitive.Offset(dx = 0f, dy = 0f)),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            com.parsleyj.vektor.core.style
                                .Style(filter = FilterValue.Ref("zero-shift")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        assertTrue(
            abs(wrapper.bounds.width - origWidth) <= 0.5f,
            "bounds.width must not be outset for zero dx; got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - origHeight) <= 0.5f,
            "bounds.height must not be outset for zero dy; got ${wrapper.bounds.height}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun docWithOffset(
    dx: Float,
    dy: Float,
): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            filter(
                id = "off",
                primitives = persistentListOf(FilterPrimitive.Offset(dx = dx, dy = dy)),
            )
            rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style =
                    com.parsleyj.vektor.core.style
                        .Style(filter = FilterValue.Ref("off")),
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
