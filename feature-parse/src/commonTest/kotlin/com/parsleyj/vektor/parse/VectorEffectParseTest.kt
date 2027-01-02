package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Tests for `vector-effect` presentation attribute and
 * `non-scaling-stroke` projection behavior.
 *
 * T4 (guard): the coercer [parseSvgVectorEffect] maps the keywords.
 *
 * T5: the `vector-effect` presentation attribute and its `style=""` form
 * parse identically, verified through the public `VektorParser.parse()` API.
 *
 * T6: `non-scaling-stroke` under `scale(4)` must halve the projected
 * `ResolvedStroke.width` from 2 to 0.5 (authored 2 ÷ scale 4).
 *
 * T7 (control/guard): `vector-effect="none"` keeps width=2 under scale(4) —
 * the scale-division is gated on `NonScalingStroke`.
 */
class VectorEffectParseTest {
    // -------------------------------------------------------------------------
    // T4 — coercer guard
    // -------------------------------------------------------------------------

    /**
     * [parseSvgVectorEffect] correctly maps the keywords.
     * This test calls the internal coercer indirectly through a parse round-trip
     * so it stays on the public-API surface and exercises the registration wiring.
     *
     * A regression lock that catches any future renaming of the keywords.
     */
    @Test
    fun `vector-effect non-scaling-stroke parses to NonScalingStroke on a rect`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" vector-effect="non-scaling-stroke"/></svg>""",
                )
            val rect =
                result.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.document.model.SvgRect
                    ?: fail(message = "expected SvgRect")
            assertEquals(
                expected = VectorEffect.NonScalingStroke,
                actual = rect.style.vectorEffect,
                message = "vector-effect=non-scaling-stroke must parse to VectorEffect.NonScalingStroke",
            )
        }

    @Test
    fun `vector-effect none parses to None`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect width="10" height="10" vector-effect="none"/></svg>""")
            val rect =
                result.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.document.model.SvgRect
                    ?: fail(message = "expected SvgRect")
            assertEquals(
                expected = VectorEffect.None,
                actual = rect.style.vectorEffect,
                message = "vector-effect=none must parse to VectorEffect.None",
            )
        }

    @Test
    fun `unknown vector-effect keyword leaves the property unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" vector-effect="non-rotation"/></svg>""",
                )
            val rect =
                result.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.document.model.SvgRect
                    ?: fail(message = "expected SvgRect")
            assertNull(
                actual = rect.style.vectorEffect,
                message = "unsupported vector-effect keyword must leave the field null (unset)",
            )
        }

    // -------------------------------------------------------------------------
    // T5 — style="" round-trip (wiring check)
    // -------------------------------------------------------------------------

    /**
     * `style="vector-effect:non-scaling-stroke"` must produce the same parsed value
     * as the presentation-attribute form. This exercises the CSS-style-property path
     * in [StyleAttributeReader]; included as a regression lock.
     */
    @Test
    fun `vector-effect in style attribute is parsed identically to presentation attribute`() =
        runTest {
            val presentationResult =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" vector-effect="non-scaling-stroke"/></svg>""",
                )
            val styleResult =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="vector-effect:non-scaling-stroke"/></svg>""",
                )
            val presentationRect =
                presentationResult.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.document.model.SvgRect
                    ?: fail(message = "expected SvgRect for presentation-attribute doc")
            val styleRect =
                styleResult.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.document.model.SvgRect
                    ?: fail(message = "expected SvgRect for style-attribute doc")
            assertEquals(
                expected = presentationRect.style.vectorEffect,
                actual = styleRect.style.vectorEffect,
                message = "vector-effect parsed via style= must equal the presentation-attribute form",
            )
        }

    // -------------------------------------------------------------------------
    // T6 — non-scaling-stroke divides projected stroke width by accumulated scale
    // -------------------------------------------------------------------------

    /**
     * A `<rect stroke-width="2" vector-effect="non-scaling-stroke">` inside a
     * `<g transform="scale(4)">` must project to a [PathLike] whose
     * `stroke.width == 0.5` (authored 2 ÷ scale 4 = 0.5).
     *
     * When the renderer later applies `scale(4)` via the CTM the stroke renders
     * at 0.5 × 4 = 2 px — the authored device size.
     */
    @Test
    fun `non-scaling-stroke under scale 4 projects stroke width divided by scale`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<g transform="scale(4)">""" +
                            """<rect x="2" y="2" width="10" height="10" """ +
                            """stroke="red" stroke-width="2" vector-effect="non-scaling-stroke"/>""" +
                            """</g>""" +
                            """</svg>""",
                )
            val leaf = extractScaledRectLeaf(tree = ProjectAssembly.pipeline().renderTree(document = result.doc))
            val stroke = leaf.stroke.let(block = ::assertNotNull)
            assertEquals(
                expected = 0.5f,
                actual = stroke.width,
                message = "non-scaling-stroke under scale(4): projected width must be authored(2) / scale(4) = 0.5",
            )
        }

    // -------------------------------------------------------------------------
    // T7 — vector-effect=none keeps stroke width unchanged (control / guard)
    // -------------------------------------------------------------------------

    /**
     * The same geometry with `vector-effect="none"` must project to `stroke.width == 2`
     * unchanged. This guards the scale-division from applying when the author did NOT
     * request non-scaling behavior.
     *
     * This test is the control for T6: the scale-division is gated on
     * [VectorEffect.NonScalingStroke]. Included here so both directions are visible
     * in the same suite.
     */
    @Test
    fun `vector-effect none under scale 4 keeps authored stroke width unchanged`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<g transform="scale(4)">""" +
                            """<rect x="2" y="2" width="10" height="10" """ +
                            """stroke="red" stroke-width="2" vector-effect="none"/>""" +
                            """</g>""" +
                            """</svg>""",
                )
            val leaf = extractScaledRectLeaf(tree = ProjectAssembly.pipeline().renderTree(document = result.doc))
            val stroke = leaf.stroke.let(block = ::assertNotNull)
            assertEquals(
                expected = 2f,
                actual = stroke.width,
                message = "vector-effect=none under scale(4): projected width must stay at authored 2",
            )
        }
}

// ---------------------------------------------------------------------------
// File-level helpers
// ---------------------------------------------------------------------------

/**
 * Navigate the render tree produced by the scale(4) fixture:
 * svgRoot (Container) → gWrapper (Container) → leaf (PathLike).
 */
private fun extractScaledRectLeaf(tree: List<Renderable>): PathLike {
    val svgRoot = extractContainer(node = tree.single(), label = "svg root")
    val gWrapper = extractContainer(node = svgRoot.children.single(), label = "g wrapper")
    return extractPathLikeVe(node = gWrapper.children.single(), label = "rect leaf")
}

private fun extractContainer(
    node: Renderable,
    label: String,
): Container =
    when (node) {
        is Container -> node

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected Container for $label, got ${node::class.simpleName}")
    }

private fun extractPathLikeVe(
    node: Renderable,
    label: String,
): PathLike =
    when (node) {
        is PathLike -> node

        is Container,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected PathLike for $label, got ${node::class.simpleName}")
    }
