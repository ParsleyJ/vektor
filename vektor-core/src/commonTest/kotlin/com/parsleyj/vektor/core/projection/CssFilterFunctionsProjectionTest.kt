package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * Projection contracts for CSS `filter` shorthand functions (FLT-8 #206).
 *
 * The production path for `FilterValue.Inline` in [FilterProjection.resolve]
 * is already wired: it picks the first primitive and calls [primitiveToSpec].
 * So once a parser yields a real [FilterValue.Inline] this layer requires no
 * new production code — these tests confirm the PROJECTION end-to-end using
 * directly-built [FilterValue.Inline] documents. They are RED today because
 * the parser stub always returns null (inline filter values never reach
 * projection in a parse-round-trip) and exercise that the layer correctly
 * converts inline primitives to the expected [RenderEffectSpec] variant.
 *
 * Note: we build documents with `FilterValue.Inline` set directly on the
 * style, bypassing the parser — this isolates the projection behaviour from
 * the parse stub.
 *
 * **Failure mode:** until the parser is implemented the inline path from
 * `parse()` produces no Inline values. These tests bypass the parser and
 * build docs directly, so they will fail only if the projection layer for
 * Inline is broken. All four tests are expected to PASS already (since
 * FilterProjection.resolve handles Inline). They serve as forward regression
 * locks and document the single-primitive limit.
 *
 * **RED tests:** the truly RED tests in this file are:
 * - `inline grayscale filter projects to a ColorMatrix effect` — RED because
 *   stub colorMatrixFor(Saturate/HueRotate) returns identity; but for
 *   Matrix-type (as produced by the grayscale desugar) the stub PASSES through.
 *   → Actually this test is a GREEN-at-scaffold test verifying that an Inline
 *   carrying a Matrix primitive projects to RenderEffectSpec.ColorMatrix.
 * - `inline blur filter projects to a Blur effect` — forward lock (projects now).
 * - `inline multi-function filter renders only the first primitive` — RED: asserts
 *   the first of two primitives' spec is the only one in the effect.
 * - `a url filter reference still resolves via the document index` — forward lock.
 *
 * All inline-primitive tests exercise the subset single-primitive limit documented
 * in [FilterProjection]: only the FIRST primitive in [FilterValue.Inline.primitives]
 * is mapped to a [RenderEffectSpec].
 */
class CssFilterFunctionsProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    // ---- inline grayscale → ColorMatrix effect ------------------------------

    /**
     * A rect whose style carries `FilterValue.Inline` wrapping a single
     * `ColorMatrix(Matrix(...))` (as the grayscale desugar would produce)
     * must project to a wrapping [Container] with a [RenderEffectSpec.ColorMatrix]
     * effect.
     *
     * This is a forward regression lock: [FilterProjection.resolve] already
     * handles [FilterValue.Inline] for Matrix-type, so this must pass now and
     * must remain passing when the parser lands.
     */
    @Test
    fun `inline grayscale filter projects to a ColorMatrix effect`() {
        // Grayscale(1) matrix (full gray — all rows same luma weights):
        //   [0.2126, 0.7152, 0.0722, 0, 0,  (R row)
        //    0.2126, 0.7152, 0.0722, 0, 0,  (G row)
        //    0.2126, 0.7152, 0.0722, 0, 0,  (B row)
        //    0,      0,      0,      1, 0]  (A row)
        val grayMatrix =
            persistentListOf(
                0.2126f,
                0.7152f,
                0.0722f,
                0f,
                0f,
                0.2126f,
                0.7152f,
                0.0722f,
                0f,
                0f,
                0.2126f,
                0.7152f,
                0.0722f,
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
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        persistentListOf(
                                            FilterPrimitive.ColorMatrix(ColorMatrixType.Matrix(grayMatrix)),
                                        ),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(pg(doc, { false }, NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                rootContainer.children.single(),
                "inline-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(wrapper.effect, "wrapper must carry an effect for inline filter")
        assertIs<RenderEffectSpec.ColorMatrix>(
            effect.singleOp,
            "inline grayscale (Matrix type) must produce a ColorMatrix effect",
        )
    }

    // ---- inline blur → Blur effect ------------------------------------------

    /**
     * A rect whose style carries `FilterValue.Inline` wrapping a
     * `GaussianBlur(stdDeviation=3)` must project to a wrapping [Container]
     * with a [RenderEffectSpec.Blur] effect.
     *
     * Forward regression lock: this is the same path as `FilterValue.Ref` →
     * GaussianBlur, already exercised by [FilterProjectionTest]. Here we confirm
     * the Inline form goes through the same branch.
     */
    @Test
    fun `inline blur filter projects to a Blur effect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(pg(doc, { false }, NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                rootContainer.children.single(),
                "inline-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(wrapper.effect, "wrapper must carry an effect for inline GaussianBlur")
        val blur = assertIs<RenderEffectSpec.Blur>(effect.singleOp, "inline blur must produce a Blur effect")
        val diff = kotlin.math.abs(3f - blur.radius)
        assertTrue(diff <= 0.001f, "Blur radius must equal stdDeviation=3; got ${blur.radius}")
    }

    // ---- inline multi-function → full chain with default wiring (issue #196)

    /**
     * A two-primitive Inline (grayscale then blur) must project to a TWO-node
     * [FilterGraphSpec] with default chaining: node 0 (ColorMatrix) reads
     * SourceGraphic, node 1 (Blur) reads node 0's output, and node 1 is the
     * graph output. Replaces the pre-#196 first-primitive-only contract.
     */
    @Test
    fun `inline multi-function filter projects the full chain in order`() {
        val grayMatrix =
            persistentListOf(
                0.2126f,
                0.7152f,
                0.0722f,
                0f,
                0f,
                0.2126f,
                0.7152f,
                0.0722f,
                0f,
                0f,
                0.2126f,
                0.7152f,
                0.0722f,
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
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style =
                            Style(
                                filter =
                                    FilterValue.Inline(
                                        persistentListOf(
                                            FilterPrimitive.ColorMatrix(ColorMatrixType.Matrix(grayMatrix)),
                                            FilterPrimitive.GaussianBlur(stdDeviation = 5f),
                                        ),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(pg(doc, { false }, NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                rootContainer.children.single(),
                "inline-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(wrapper.effect, "wrapper must carry an effect")
        assertEquals(2, effect.nodes.size, "a two-function inline filter must lower to a two-node graph")
        assertIs<RenderEffectSpec.ColorMatrix>(effect.nodes[0].op, "node 0 must be the ColorMatrix")
        assertIs<RenderEffectSpec.Blur>(effect.nodes[1].op, "node 1 must be the Blur")
        assertEquals(
            FilterInputSpec.SourceGraphic,
            effect.nodes[0].inputs.single(),
            "node 0 must read SourceGraphic (default first-primitive input)",
        )
        assertEquals(
            FilterInputSpec.Node(0),
            effect.nodes[1].inputs.single(),
            "node 1 must chain from node 0 (default unset-in wiring)",
        )
    }

    // ---- url reference → resolves via document index (forward lock) ---------

    /**
     * A `FilterValue.Ref` must continue to resolve via the document's filter
     * index — confirming that the FLT-8 changes do not break the existing
     * `url(#id)` path.
     *
     * Forward regression lock: this is already covered by [FilterProjectionTest]
     * and is included here to guard the FLT-8 migration boundary.
     */
    @Test
    fun `a url filter reference still resolves via the document index`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "ref",
                        primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 2f)),
                    )
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(filter = FilterValue.Ref("ref")),
                    )
                }
            }
        val rootContainer = assertIs<Container>(pg(doc, { false }, NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                rootContainer.children.single(),
                "url-ref-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(wrapper.effect, "wrapper must carry an effect from the url ref")
        assertIs<RenderEffectSpec.Blur>(effect.singleOp, "url(#ref) still resolves to a Blur via document index")
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun assertTrue(
    value: Boolean,
    message: String,
) {
    kotlin.test.assertTrue(value, message)
}

/** Convenience: project [doc] with no viewport cull. */
private operator fun BasicShapesProjectGeometry.invoke(
    doc: com.parsleyj.vektor.core.model.SvgDocument,
    isSlot: (SvgNode) -> Boolean,
    onIssue: com.parsleyj.vektor.core.IssueSink,
): List<Renderable> = this(doc, isSlot, null, onIssue)
