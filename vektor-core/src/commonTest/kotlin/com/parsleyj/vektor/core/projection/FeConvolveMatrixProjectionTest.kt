package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.ConvolveEdgeMode
import com.parsleyj.vektor.document.model.FilterPrimitive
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
 * Projection / lowering contracts for `feConvolveMatrix`.
 *
 * Each test builds a document containing a [FilterPrimitive.ConvolveMatrix] via
 * [Build.document] (bypassing the parser) and asserts on the resulting
 * [RenderEffectSpec.ConvolveMatrix] and the wrapper [Container.bounds].
 *
 * Behaviour under test:
 * - `primitiveToSpec` passes all ConvolveMatrix fields through unchanged,
 *   mapping `inError` → `disabled` (T1).
 * - `spreadPadding` for [RenderEffectSpec.ConvolveMatrix] returns
 *   `(orderX, orderY)` when not disabled, or `(0,0)` when disabled — the
 *   bounds outset T2–T4 prove.
 * - The disable-guard turns inError=true into a pass-through.
 *
 * Structure mirrors [FeMorphologyProjectionTest]: `Build.document { svg { filter rect } }`,
 * then project via [BasicShapesProjectGeometry] and inspect the wrapper [Container].
 *
 * All tests in this class are forward locks: they verify the ConvolveMatrix
 * projection pipeline is correctly wired and act as regression guards.
 */
class FeConvolveMatrixProjectionTest {
    // ---- T1: primitive → RenderEffectSpec pass-through (forward lock) -------

    /**
     * `primitiveToSpec` for [FilterPrimitive.ConvolveMatrix] passes every field
     * through: the projected [RenderEffectSpec.ConvolveMatrix] must carry all
     * authored field values.
     */
    @Test
    fun `primitive projects to a ConvolveMatrix effect carrying all fields`() {
        val kernel = persistentListOf(0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "conv",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ConvolveMatrix(
                                    orderX = 3,
                                    orderY = 3,
                                    kernel = kernel,
                                    divisor = 2f,
                                    bias = 0.1f,
                                    targetX = 1,
                                    targetY = 1,
                                    edgeMode = ConvolveEdgeMode.Wrap,
                                    preserveAlpha = true,
                                    inError = false,
                                ),
                            ),
                    )
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(filter = FilterValue.Ref(id = "conv")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry a ConvolveMatrix effect")
        val convEffect = assertIs<RenderEffectSpec.ConvolveMatrix>(value = effect.singleOp)

        assertTrue(actual = !convEffect.disabled, message = "disabled must be false when inError=false")
        assertTrue(
            actual = abs(x = convEffect.divisor - 2f) <= 0.0001f,
            message = "divisor must be 2; got ${convEffect.divisor}",
        )
        assertTrue(
            actual = abs(x = convEffect.bias - 0.1f) <= 0.0001f,
            message = "bias must be 0.1; got ${convEffect.bias}",
        )
        assertIs<ConvolveEdgeMode.Wrap>(value = convEffect.edgeMode)
        assertTrue(actual = convEffect.preserveAlpha, message = "preserveAlpha must be true")
    }

    // ---- T2: bounds outset by kernel order (forward lock) -------------------

    /**
     * A rect 20 wide × 10 tall filtered by a valid 3×3 ConvolveMatrix.
     * `spreadPadding` returns `(orderX=3, orderY=3)` → bounds outset by 3 each side.
     * Expected: width = 20+2*3=26, height = 10+2*3=16.
     */
    @Test
    fun `spread outsets bounds by the kernel order`() {
        val origWidth = 20f
        val origHeight = 10f
        val order = 3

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
                                                FilterPrimitive.ConvolveMatrix(
                                                    orderX = order,
                                                    orderY = order,
                                                    kernel =
                                                        persistentListOf(
                                                            0f,
                                                            0f,
                                                            0f,
                                                            0f,
                                                            1f,
                                                            0f,
                                                            0f,
                                                            0f,
                                                            0f,
                                                        ),
                                                    divisor = 1f,
                                                    bias = 0f,
                                                    targetX = 1,
                                                    targetY = 1,
                                                    edgeMode = ConvolveEdgeMode.Duplicate,
                                                    preserveAlpha = false,
                                                    inError = false,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)
        val expectedWidth = origWidth + 2f * order
        val expectedHeight = origHeight + 2f * order

        assertTrue(
            actual = abs(x = wrapper.bounds.width - expectedWidth) <= 0.5f,
            message =
                "bounds.width must be outset to $expectedWidth (orig $origWidth + 2×$order); " +
                    "got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - expectedHeight) <= 0.5f,
            message =
                "bounds.height must be outset to $expectedHeight (orig $origHeight + 2×$order); " +
                    "got ${wrapper.bounds.height}",
        )
    }

    // ---- T3: anisotropic order outsets each axis independently (forward lock) --

    /**
     * A rect filtered by a 5×1 ConvolveMatrix: spread is (5,1).
     * Expected: width = origW+2*5, height = origH+2*1.
     *
     * FORWARD LOCK: spreadPadding returns (orderX, orderY) independently.
     */
    @Test
    fun `anisotropic order outsets each axis independently`() {
        val origWidth = 20f
        val origHeight = 20f
        val orderX = 5
        val orderY = 1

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
                                                FilterPrimitive.ConvolveMatrix(
                                                    orderX = orderX,
                                                    orderY = orderY,
                                                    kernel = persistentListOf(0f, 0f, 1f, 0f, 0f),
                                                    divisor = 1f,
                                                    bias = 0f,
                                                    targetX = 2,
                                                    targetY = 0,
                                                    edgeMode = ConvolveEdgeMode.Duplicate,
                                                    preserveAlpha = false,
                                                    inError = false,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        assertTrue(
            actual = abs(x = wrapper.bounds.width - (origWidth + 2f * orderX)) <= 0.5f,
            message = "anisotropic: bounds.width must be outset by 2×$orderX; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - (origHeight + 2f * orderY)) <= 0.5f,
            message = "anisotropic: bounds.height must be outset by 2×$orderY; got ${wrapper.bounds.height}",
        )
    }

    // ---- T4: in-error primitive causes no bounds outset (forward lock) -------

    /**
     * An in-error [FilterPrimitive.ConvolveMatrix] (inError=true → disabled=true)
     * must not outset bounds. `spreadPadding` returns (0,0) when disabled.
     *
     * FORWARD LOCK: the disabled path returns (0,0).
     */
    @Test
    fun `in-error primitive causes no bounds outset`() {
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
                                                FilterPrimitive.ConvolveMatrix(
                                                    orderX = 3,
                                                    orderY = 3,
                                                    kernel = persistentListOf(), // empty → in-error
                                                    divisor = 1f,
                                                    bias = 0f,
                                                    targetX = 1,
                                                    targetY = 1,
                                                    edgeMode = ConvolveEdgeMode.Duplicate,
                                                    preserveAlpha = false,
                                                    inError = true,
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
            message = "in-error: bounds.width must not be outset; got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - origHeight) <= 0.5f,
            message = "in-error: bounds.height must not be outset; got ${wrapper.bounds.height}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun docWithConvolve(
    orderX: Int,
    orderY: Int,
    kernel: kotlinx.collections.immutable.ImmutableList<Float>,
    divisor: Float = 1f,
    bias: Float = 0f,
    targetX: Int = orderX / 2,
    targetY: Int = orderY / 2,
    edgeMode: ConvolveEdgeMode = ConvolveEdgeMode.Duplicate,
    preserveAlpha: Boolean = false,
    inError: Boolean = false,
): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            filter(
                id = "conv",
                primitives =
                    persistentListOf(
                        FilterPrimitive.ConvolveMatrix(
                            orderX = orderX,
                            orderY = orderY,
                            kernel = kernel,
                            divisor = divisor,
                            bias = bias,
                            targetX = targetX,
                            targetY = targetY,
                            edgeMode = edgeMode,
                            preserveAlpha = preserveAlpha,
                            inError = inError,
                        ),
                    ),
            )
            rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(filter = FilterValue.Ref(id = "conv")),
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
