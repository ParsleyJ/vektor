package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * Specification for `Renderable.withCtm(Affine)` —
 * an abstract member on the sealed contract that returns a shallow structural
 * copy with the CTM field replaced and every other field preserved.
 *
 * Each per-variant test (tests 1–5) constructs a variant with a known CTM
 * and a distinct set of field values, calls `withCtm(newCtm)`, and asserts:
 *   - `result.ctm == newCtm`
 *   - every other field is `==` the original (for [Container], the
 *     [Container.children] list is reference-equal — `assertSame`)
 *
 * The final test (test 6) exercises `withCtm` through a plain
 * `List<Renderable>` reference, mirroring the `tree.map { it.withCtm(…) }`
 * call that [com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas] will use. An exhaustive `when (r)` with no
 * `else` in the loop body pins that every sealed variant is covered.
 *
 * Integration regression net: [ToCanvasTest] already pins the
 * fit-compose order (`fit * ctm`), multi-root fan-out, child-reference
 * preservation, identity fit, empty tree, and the default `VektorPipeline.toCanvas`
 * plumbing. The [com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas] reduction to `tree.map { it.withCtm(…) }`
 * is covered there; this file covers the new `withCtm` member directly.
 */
class RenderableWithCtmTest {
    // ---- shared test fixtures --------------------------------------------------

    private val emptyPath = PathData(persistentListOf())
    private val blackFill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f))
    private val redFill = ResolvedPaint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
    private val unitBox = Rect(0f, 0f, 1f, 1f)
    private val otherBox = Rect(2f, 3f, 5f, 7f)

    private val originalCtm = Affine.translate(10f, 20f)
    private val newCtm = Affine.scale(3f, 3f)

    // ---- PathLike --------------------------------------------------------------

    @Test
    fun `PathLike withCtm returns a copy with the new ctm and all other fields preserved`() {
        val original =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = originalCtm,
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
                opacity = 0.7f,
                clip = null,
            )

        val result: Renderable = original.withCtm(newCtm)

        // Narrow without `if (result is PathLike)` or `as?`.
        when (result) {
            is PathLike -> {
                assertEquals(newCtm, result.ctm, "ctm must be replaced")
                // Simplest field-by-field assertion: structural equality with only ctm changed.
                assertEquals(original.copy(ctm = newCtm), result, "all fields except ctm must be preserved")
            }

            is Container,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                fail("withCtm on PathLike must return PathLike, got ${result::class.simpleName}")
            }
        }
    }

    // ---- Container -------------------------------------------------------------

    @Test
    fun `Container withCtm returns a copy with new ctm and reference-equal children`() {
        val child =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(1f, 2f),
                path = emptyPath,
                fill = redFill,
                fillRule = FillRule.EvenOdd,
                stroke = null,
                bounds = otherBox,
            )
        val original =
            Container(
                nodeId = NodeId.mint(),
                ctm = originalCtm,
                children = persistentListOf(child),
                bounds = unitBox,
                opacity = 0.5f,
                clip = null,
            )

        val result: Renderable = original.withCtm(newCtm)

        when (result) {
            is Container -> {
                assertEquals(newCtm, result.ctm, "ctm must be replaced")
                assertEquals(original.bounds, result.bounds, "bounds must be preserved")
                assertEquals(original.opacity, result.opacity, "opacity must be preserved")
                assertEquals(original.clip, result.clip, "clip must be preserved")
                // Reference equality is load-bearing: withCtm must not rebuild the children list.
                assertSame(original.children, result.children, "children ImmutableList must be the same instance")
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                fail("withCtm on Container must return Container, got ${result::class.simpleName}")
            }
        }
    }

    // ---- ImageLike -------------------------------------------------------------

    @Test
    fun `ImageLike withCtm returns a copy with the new ctm and all other fields preserved`() {
        val dst = Rect(5f, 10f, 100f, 80f)
        val original =
            ImageLike(
                nodeId = NodeId.mint(),
                ctm = originalCtm,
                source = ImageRef.Unresolved("about:blank"),
                dst = dst,
                fit = PreserveAspectRatio.DEFAULT,
                opacity = 0.8f,
                clip = null,
            )

        val result: Renderable = original.withCtm(newCtm)

        when (result) {
            is ImageLike -> {
                assertEquals(newCtm, result.ctm, "ctm must be replaced")
                assertEquals(original.copy(ctm = newCtm), result, "all fields except ctm must be preserved")
            }

            is PathLike,
            is Container,
            is TextLike,
            is SlotMarker,
            -> {
                fail("withCtm on ImageLike must return ImageLike, got ${result::class.simpleName}")
            }
        }
    }

    // ---- TextLike --------------------------------------------------------------

    @Test
    fun `TextLike withCtm returns a copy with the new ctm and all other fields preserved`() {
        val textBounds = Rect(-5f, -20f, 80f, 30f)
        val run =
            ResolvedTextRun(
                content = "hello",
                style =
                    ResolvedTextStyle(
                        fontFamily = "sans-serif",
                        fontSize = 14f,
                        fontWeight = 400,
                        fontStyle = FontStyle.NORMAL,
                        textAnchor = TextAnchor.START,
                        fill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
                    ),
            )
        val original =
            TextLike(
                nodeId = NodeId.mint(),
                ctm = originalCtm,
                anchor = Point(10f, 30f),
                runs = persistentListOf(run),
                textAnchor = TextAnchor.MIDDLE,
                localBounds = textBounds,
                opacity = 1f,
                clip = null,
            )

        val result: Renderable = original.withCtm(newCtm)

        when (result) {
            is TextLike -> {
                assertEquals(newCtm, result.ctm, "ctm must be replaced")
                assertEquals(original.copy(ctm = newCtm), result, "all fields except ctm must be preserved")
            }

            is PathLike,
            is Container,
            is ImageLike,
            is SlotMarker,
            -> {
                fail("withCtm on TextLike must return TextLike, got ${result::class.simpleName}")
            }
        }
    }

    // ---- SlotMarker ------------------------------------------------------------

    @Test
    fun `SlotMarker withCtm returns a copy with the new ctm and all other fields preserved`() {
        val node =
            SvgCircle(
                nodeId = NodeId.mint(),
                cx = 5f,
                cy = 5f,
                r = 4f,
            )
        val original =
            SlotMarker(
                nodeId = NodeId.mint(),
                ctm = originalCtm,
                bounds = unitBox,
                node = node,
                underlyingKind = SlotUnderlyingKind.Geometry,
            )

        val result: Renderable = original.withCtm(newCtm)

        when (result) {
            is SlotMarker -> {
                assertEquals(newCtm, result.ctm, "ctm must be replaced")
                assertEquals(original.copy(ctm = newCtm), result, "all fields except ctm must be preserved")
            }

            is PathLike,
            is Container,
            is ImageLike,
            is TextLike,
            -> {
                fail("withCtm on SlotMarker must return SlotMarker, got ${result::class.simpleName}")
            }
        }
    }

    // ---- Interface-level dispatch (mirrors RootFitToCanvas.invoke) -------------

    @Test
    fun `withCtm is reachable through the Renderable interface and preserves runtime type`() {
        // Build all five variants with a known ctm.
        val containerChild =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
            )
        val slotNode =
            SvgCircle(
                nodeId = NodeId.mint(),
                cx = 0f,
                cy = 0f,
                r = 1f,
            )
        val textBounds = Rect(-38f, -8f, 96f, 96f)

        val variants: List<Renderable> =
            listOf(
                PathLike(
                    nodeId = NodeId.mint(),
                    ctm = originalCtm,
                    path = emptyPath,
                    fill = blackFill,
                    fillRule = FillRule.NonZero,
                    stroke = null,
                    bounds = unitBox,
                ),
                Container(
                    nodeId = NodeId.mint(),
                    ctm = originalCtm,
                    children = persistentListOf(containerChild),
                    bounds = unitBox,
                ),
                ImageLike(
                    nodeId = NodeId.mint(),
                    ctm = originalCtm,
                    source = ImageRef.Unresolved("about:blank"),
                    dst = otherBox,
                ),
                TextLike(
                    nodeId = NodeId.mint(),
                    ctm = originalCtm,
                    anchor = Point(0f, 0f),
                    runs = persistentListOf(),
                    textAnchor = TextAnchor.START,
                    localBounds = textBounds,
                ),
                SlotMarker(
                    nodeId = NodeId.mint(),
                    ctm = originalCtm,
                    bounds = unitBox,
                    node = slotNode,
                    underlyingKind = SlotUnderlyingKind.Text,
                ),
            )

        // Mirror tree.map { it.withCtm(fit * it.ctm) } from RootFitToCanvas.
        val fit = Affine.scale(2f, 2f)
        val results: List<Renderable> = variants.map { it.withCtm(fit * it.ctm) }

        assertEquals(variants.size, results.size, "result list must have same size as input")

        for (i in variants.indices) {
            val r = variants[i]
            val result = results[i]

            val expectedCtm = fit * r.ctm
            assertEquals(expectedCtm, result.ctm, "result[$i].ctm must equal fit * original.ctm")

            // Exhaustive when — no else — so adding a new sealed variant breaks here at compile time.
            when (r) {
                is PathLike -> {
                    when (result) {
                        is PathLike -> Unit

                        // runtime type preserved
                        is Container,
                        is ImageLike,
                        is TextLike,
                        is SlotMarker,
                        -> fail("withCtm on PathLike at index $i returned ${result::class.simpleName}")
                    }
                }

                is Container -> {
                    when (result) {
                        is Container -> Unit

                        // runtime type preserved
                        is PathLike,
                        is ImageLike,
                        is TextLike,
                        is SlotMarker,
                        -> fail("withCtm on Container at index $i returned ${result::class.simpleName}")
                    }
                }

                is ImageLike -> {
                    when (result) {
                        is ImageLike -> Unit

                        // runtime type preserved
                        is PathLike,
                        is Container,
                        is TextLike,
                        is SlotMarker,
                        -> fail("withCtm on ImageLike at index $i returned ${result::class.simpleName}")
                    }
                }

                is TextLike -> {
                    when (result) {
                        is TextLike -> Unit

                        // runtime type preserved
                        is PathLike,
                        is Container,
                        is ImageLike,
                        is SlotMarker,
                        -> fail("withCtm on TextLike at index $i returned ${result::class.simpleName}")
                    }
                }

                is SlotMarker -> {
                    when (result) {
                        is SlotMarker -> Unit

                        // runtime type preserved
                        is PathLike,
                        is Container,
                        is ImageLike,
                        is TextLike,
                        -> fail("withCtm on SlotMarker at index $i returned ${result::class.simpleName}")
                    }
                }
            }
        }
    }
}
