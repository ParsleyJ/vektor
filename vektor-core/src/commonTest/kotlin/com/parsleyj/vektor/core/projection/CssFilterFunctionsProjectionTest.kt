package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import com.parsleyj.vektor.build.document

/**
 * Projection contracts for CSS `filter` shorthand functions.
 *
 * [FilterProjection.project] lowers each primitive in
 * [FilterValue.Inline.primitives] through [primitiveToSpec]. These tests
 * confirm the PROJECTION end-to-end using directly-built
 * [FilterValue.Inline] documents, exercising that the layer correctly
 * converts inline primitives to the expected [RenderEffectSpec] variant —
 * single-primitive shorthands one node at a time, and multi-function
 * shorthands as the full default-chained graph.
 *
 * Note: we build documents with `FilterValue.Inline` set directly on the
 * style, bypassing the parser — this isolates the projection behaviour.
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
     * This is a forward regression lock: [FilterProjection.project] handles
     * [FilterValue.Inline] for Matrix-type, and must keep doing so.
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
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.ColorMatrix(
                                                    type = ColorMatrixType.Matrix(values = grayMatrix),
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                value = rootContainer.children.single(),
                message = "inline-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry an effect for inline filter")
        assertIs<RenderEffectSpec.ColorMatrix>(
            value = effect.singleOp,
            message = "inline grayscale (Matrix type) must produce a ColorMatrix effect",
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
                                        primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                value = rootContainer.children.single(),
                message = "inline-filtered rect must project to a wrapping Container",
            )
        val effect =
            assertNotNull(actual = wrapper.effect, message = "wrapper must carry an effect for inline GaussianBlur")
        val blur =
            assertIs<RenderEffectSpec.Blur>(value = effect.singleOp, message = "inline blur must produce a Blur effect")
        val diff = kotlin.math.abs(x = 3f - blur.radius)
        assertTrue(value = diff <= 0.001f, message = "Blur radius must equal stdDeviation=3; got ${blur.radius}")
    }

    // ---- inline multi-function → full chain with default wiring

    /**
     * A two-primitive Inline (grayscale then blur) must project to a TWO-node
     * [FilterGraphSpec] with default chaining: node 0 (ColorMatrix) reads
     * SourceGraphic, node 1 (Blur) reads node 0's output, and node 1 is the
     * graph output. Replaces the earlier first-primitive-only contract.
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
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.ColorMatrix(
                                                    type = ColorMatrixType.Matrix(values = grayMatrix),
                                                ),
                                                FilterPrimitive.GaussianBlur(stdDeviation = 5f),
                                            ),
                                    ),
                            ),
                    )
                }
            }
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                value = rootContainer.children.single(),
                message = "inline-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry an effect")
        assertEquals(
            expected = 2,
            actual = effect.nodes.size,
            message = "a two-function inline filter must lower to a two-node graph",
        )
        assertIs<RenderEffectSpec.ColorMatrix>(value = effect.nodes[0].op, message = "node 0 must be the ColorMatrix")
        assertIs<RenderEffectSpec.Blur>(value = effect.nodes[1].op, message = "node 1 must be the Blur")
        assertEquals(
            expected = FilterInputSpec.SourceGraphic,
            actual = effect.nodes[0].inputs.single(),
            message = "node 0 must read SourceGraphic (default first-primitive input)",
        )
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = effect.nodes[1].inputs.single(),
            message = "node 1 must chain from node 0 (default unset-in wiring)",
        )
    }

    // ---- url reference → resolves via document index (forward lock) ---------

    /**
     * A `FilterValue.Ref` must continue to resolve via the document's filter
     * index — confirming that the filter-function changes do not break the existing
     * `url(#id)` path.
     *
     * Forward regression lock: this is already covered by [FilterProjectionTest]
     * and is included here to guard the filter-function migration boundary.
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
                        style = Style(filter = FilterValue.Ref(id = "ref")),
                    )
                }
            }
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapper =
            assertIs<Container>(
                value = rootContainer.children.single(),
                message = "url-ref-filtered rect must project to a wrapping Container",
            )
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry an effect from the url ref")
        assertIs<RenderEffectSpec.Blur>(
            value = effect.singleOp,
            message = "url(#ref) still resolves to a Blur via document index",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun assertTrue(
    value: Boolean,
    message: String,
) {
    kotlin.test.assertTrue(actual = value, message = message)
}

/** Convenience: project [doc] with no viewport cull. */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: com.parsleyj.vektor.document.model.SvgDocument,
    onIssue: com.parsleyj.vektor.document.IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)
