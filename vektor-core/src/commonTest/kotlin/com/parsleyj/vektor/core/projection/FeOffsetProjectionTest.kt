package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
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
 * Projection / lowering contracts for `feOffset`.
 *
 * Each test builds a document containing a [FilterPrimitive.Offset] via
 * [Build.document] (bypassing the parser), projects it, and asserts
 * on the resulting [RenderEffectSpec.Offset] and the wrapper [Container.bounds].
 *
 * - `primitiveToSpec` converts `FilterPrimitive.Offset(dx, dy)` to
 *   `RenderEffectSpec.Offset(dx, dy)` — T1 (effect values).
 * - `spreadPadding` for `RenderEffectSpec.Offset` outsets the wrapper bounds
 *   by `abs(dx)`/`abs(dy)` on each side — T2/T3 (bounds outset).
 *
 * Fixture idiom mirrors [FeColorMatrixProjectionTest]: `Build.document { svg { filter rect } }`,
 * then project via [BasicShapesProjectGeometry] and inspect the wrapper [Container].
 */
class FeOffsetProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    // ---- T1: primitive → RenderEffectSpec pass-through (forward lock) -------

    /**
     * The effect on the wrapper Container must carry `dx=20, dy=40`.
     *
     * FORWARD LOCK: regression guard that the values are threaded correctly
     * through projection.
     */
    @Test
    fun `feOffset primitive projects to an Offset effect carrying dx and dy`() {
        val doc = docWithOffset(dx = 20f, dy = 40f)
        val wrapper = resolveWrapper(doc = doc)
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry an Offset effect")
        val offsetEffect = assertIs<RenderEffectSpec.Offset>(value = effect.singleOp)
        assertTrue(
            actual = abs(x = offsetEffect.dx - 20f) <= 0.0001f,
            message = "effect.dx must be 20; got ${offsetEffect.dx}",
        )
        assertTrue(
            actual = abs(x = offsetEffect.dy - 40f) <= 0.0001f,
            message = "effect.dy must be 40; got ${offsetEffect.dy}",
        )
    }

    // ---- T2: positive offset expands bounds symmetrically -------------------

    /**
     * A rect 20 wide × 10 tall filtered by `feOffset(dx=30, dy=40)`.
     *
     * The shifted content bleeds `abs(dx)=30` past each X edge and `abs(dy)=40`
     * past each Y edge, so the wrapper bounds must grow by 2×30 in width and
     * 2×40 in height.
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
                    rect(
                        x = 5f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            com.parsleyj.vektor.document.style
                                .Style(
                                    filter =
                                        FilterValue.Inline(
                                            primitives = persistentListOf(FilterPrimitive.Offset(dx = dx, dy = dy)),
                                        ),
                                ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        val expectedWidth = origWidth + 2f * abs(x = dx)
        val expectedHeight = origHeight + 2f * abs(x = dy)

        assertTrue(
            actual = abs(x = wrapper.bounds.width - expectedWidth) <= 0.5f,
            message =
                "bounds.width must be outset to $expectedWidth (orig $origWidth + 2×${abs(x = dx)}); " +
                    "got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - expectedHeight) <= 0.5f,
            message =
                "bounds.height must be outset to $expectedHeight (orig $origHeight + 2×${abs(x = dy)}); " +
                    "got ${wrapper.bounds.height}",
        )
    }

    // ---- T3: negative offset still expands bounds symmetrically ------------

    /**
     * `feOffset(dx=-30, dy=0)`: a negative dx must still outset by `abs(dx)=30`
     * in both X directions so the shifted content on the negative side isn't clipped.
     */
    @Test
    fun `feOffset with negative offset still expands bounds symmetrically`() {
        val origWidth = 20f
        val origHeight = 10f
        val dx = -30f

        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 100f,
                        y = 5f,
                        width = origWidth,
                        height = origHeight,
                        style =
                            com.parsleyj.vektor.document.style
                                .Style(
                                    filter =
                                        FilterValue.Inline(
                                            primitives = persistentListOf(FilterPrimitive.Offset(dx = dx, dy = 0f)),
                                        ),
                                ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        val expectedWidth = origWidth + 2f * abs(x = dx)
        assertTrue(
            actual = abs(x = wrapper.bounds.width - expectedWidth) <= 0.5f,
            message =
                "bounds.width must be outset to $expectedWidth for dx=$dx; " +
                    "got ${wrapper.bounds.width}",
        )
        // Height unchanged (dy=0 → no outset in Y).
        assertTrue(
            actual = abs(x = wrapper.bounds.height - origHeight) <= 0.5f,
            message = "bounds.height must remain $origHeight for dy=0; got ${wrapper.bounds.height}",
        )
    }

    // ---- T4: zero offset does not outset bounds (forward lock) --------------

    /**
     * `feOffset(dx=0, dy=0)`: no shift → no outset → bounds equal the rect.
     *
     * FORWARD LOCK: zero offset yields (0, 0) padding for Offset, so the
     * bounds are left unchanged.
     */
    @Test
    fun `feOffset with zero offset does not outset bounds`() {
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
                            com.parsleyj.vektor.document.style
                                .Style(
                                    filter =
                                        FilterValue.Inline(
                                            primitives = persistentListOf(FilterPrimitive.Offset(dx = 0f, dy = 0f)),
                                        ),
                                ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        assertTrue(
            actual = abs(x = wrapper.bounds.width - origWidth) <= 0.5f,
            message = "bounds.width must not be outset for zero dx; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - origHeight) <= 0.5f,
            message = "bounds.height must not be outset for zero dy; got ${wrapper.bounds.height}",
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
                    com.parsleyj.vektor.document.style
                        .Style(filter = FilterValue.Ref(id = "off")),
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
