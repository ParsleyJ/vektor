package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.VectorEffect
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * RED tests for issue #226 — `vector-effect` presentation attribute and
 * `non-scaling-stroke` projection behavior.
 *
 * T4 (guard): the coercer [parseSvgVectorEffect] is already implemented,
 * so it passes at scaffold.
 *
 * T5 RED: the `vector-effect` presentation attribute is wired, but this
 * test verifies the parse round-trip via the public `parse()` API; passes
 * once parse wiring is confirmed real (wiring is in place, so T5 may pass
 * at scaffold — included as a regression lock).
 *
 * T6 RED: `non-scaling-stroke` under `scale(4)` must halve the projected
 * `ResolvedStroke.width` from 2 to 0.5 (authored 2 ÷ scale 4). The scaffold
 * does not consult `vectorEffect` in projection → `stroke.width` is still 2
 * → the assertion `width == 0.5` fails.
 *
 * T7 (control/guard): `vector-effect="none"` keeps width=2 under scale(4).
 * This passes once the T6 implementation path exists and the scale-division
 * is gated on `NonScalingStroke`. Include as a regression lock alongside T6.
 */
class VectorEffectParseTest {
    // -------------------------------------------------------------------------
    // T4 — coercer guard (GREEN at scaffold — coercer is already real)
    // -------------------------------------------------------------------------

    /**
     * [parseSvgVectorEffect] correctly maps the v1 keywords.
     * This test calls the internal coercer indirectly through a parse round-trip
     * so it stays on the public-API surface and exercises the registration wiring.
     *
     * GREEN AT SCAFFOLD: the coercer is fully implemented — included as a
     * regression lock to catch any future renaming of the keywords.
     */
    @Test
    fun `vector-effect non-scaling-stroke parses to NonScalingStroke on a rect`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" vector-effect="non-scaling-stroke"/></svg>""",
                )
            val rect =
                result.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.core.model.SvgRect
                    ?: fail("expected SvgRect")
            assertEquals(
                VectorEffect.NonScalingStroke,
                rect.style.vectorEffect,
                "vector-effect=non-scaling-stroke must parse to VectorEffect.NonScalingStroke",
            )
        }

    @Test
    fun `vector-effect none parses to None`() =
        runTest {
            val result =
                parse("""<svg><rect width="10" height="10" vector-effect="none"/></svg>""")
            val rect =
                result.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.core.model.SvgRect
                    ?: fail("expected SvgRect")
            assertEquals(
                VectorEffect.None,
                rect.style.vectorEffect,
                "vector-effect=none must parse to VectorEffect.None",
            )
        }

    @Test
    fun `unknown vector-effect keyword leaves the property unset`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" vector-effect="non-rotation"/></svg>""",
                )
            val rect =
                result.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.core.model.SvgRect
                    ?: fail("expected SvgRect")
            assertNull(
                rect.style.vectorEffect,
                "unsupported vector-effect keyword must leave the field null (unset)",
            )
        }

    // -------------------------------------------------------------------------
    // T5 — style="" round-trip (wiring check — likely GREEN at scaffold)
    // -------------------------------------------------------------------------

    /**
     * `style="vector-effect:non-scaling-stroke"` must produce the same parsed value
     * as the presentation-attribute form. This exercises the CSS-style-property path
     * in [StyleAttributeReader] and is expected to pass at scaffold because the
     * wiring is already in place.
     *
     * GREEN AT SCAFFOLD: included as a regression lock.
     */
    @Test
    fun `vector-effect in style attribute is parsed identically to presentation attribute`() =
        runTest {
            val presentationResult =
                parse(
                    """<svg><rect width="10" height="10" vector-effect="non-scaling-stroke"/></svg>""",
                )
            val styleResult =
                parse(
                    """<svg><rect width="10" height="10" style="vector-effect:non-scaling-stroke"/></svg>""",
                )
            val presentationRect =
                presentationResult.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.core.model.SvgRect
                    ?: fail("expected SvgRect for presentation-attribute doc")
            val styleRect =
                styleResult.doc.root.children
                    .single() as?
                    com.parsleyj.vektor.core.model.SvgRect
                    ?: fail("expected SvgRect for style-attribute doc")
            assertEquals(
                presentationRect.style.vectorEffect,
                styleRect.style.vectorEffect,
                "vector-effect parsed via style= must equal the presentation-attribute form",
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
     *
     * RED at scaffold: [resolveStroke] ignores [VectorEffect] and returns `width=2`.
     */
    @Test
    fun `non-scaling-stroke under scale 4 projects stroke width divided by scale`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<g transform="scale(4)">""" +
                        """<rect x="2" y="2" width="10" height="10" """ +
                        """stroke="red" stroke-width="2" vector-effect="non-scaling-stroke"/>""" +
                        """</g>""" +
                        """</svg>""",
                )
            val leaf = extractScaledRectLeaf(result.doc.renderTree())
            val stroke = leaf.stroke.let(::assertNotNull)
            assertEquals(
                0.5f,
                stroke.width,
                "non-scaling-stroke under scale(4): projected width must be authored(2) / scale(4) = 0.5",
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
     * This test is a control for T6: it is expected to pass once T6's path exists and
     * the scale-division is gated on [VectorEffect.NonScalingStroke]. Included here so
     * both directions are visible in the same suite.
     */
    @Test
    fun `vector-effect none under scale 4 keeps authored stroke width unchanged`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<g transform="scale(4)">""" +
                        """<rect x="2" y="2" width="10" height="10" """ +
                        """stroke="red" stroke-width="2" vector-effect="none"/>""" +
                        """</g>""" +
                        """</svg>""",
                )
            val leaf = extractScaledRectLeaf(result.doc.renderTree())
            val stroke = leaf.stroke.let(::assertNotNull)
            assertEquals(
                2f,
                stroke.width,
                "vector-effect=none under scale(4): projected width must stay at authored 2",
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
    val svgRoot = extractContainer(tree.single(), "svg root")
    val gWrapper = extractContainer(svgRoot.children.single(), "g wrapper")
    return extractPathLikeVe(gWrapper.children.single(), "rect leaf")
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
        -> fail("expected Container for $label, got ${node::class.simpleName}")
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
        -> fail("expected PathLike for $label, got ${node::class.simpleName}")
    }
