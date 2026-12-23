package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.ShapeRadius
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Direct unit contracts for [ContainerProjection.container], driven
 * with hand-built [PathLike] children — the recursion that would normally
 * produce them belongs to the projector, not this collaborator
 * (see the class KDoc on [ContainerProjection]) — and a
 * test-built [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope].
 *
 * Covers bounds/opacity/blend/isolation assembly, the Hidden-prune contract
 * shared with [ClipProjection]/[MaskProjection], and the filter-outset rule:
 * [effect] outsets [com.parsleyj.vektor.core.projection.Container.bounds]
 * while clip/mask still resolve against the un-outset child bounds.
 */
class ContainerProjectionTest {
    // ---- container-assembly ------------------------------------------------------

    @Test
    fun `container bounds are the union of mapped child bounds`() {
        val children =
            listOf(
                stubPathLike(bounds = Rect(0f, 0f, 10f, 10f)),
                stubPathLike(bounds = Rect(0f, 0f, 20f, 5f), ctm = Affine.translate(5f, 5f)),
            )
        val node = Build.g(children = persistentListOf())
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ContainerProjection.container(node, children, scope).let(::assertNotNull)

        // child 1 maps to (0,0,10,10); child 2 maps to (5,5,20,5) -> union (0,0,25,10).
        assertEquals(Rect(0f, 0f, 25f, 10f), result.bounds)
    }

    @Test
    fun `container inherits opacity and blend mode and isolation from the resolved style`() {
        val style =
            Style(
                opacity = 0.4f,
                mixBlendMode = BlendMode.Multiply,
                isolation = Isolation.ISOLATE,
            )
        val children = listOf(stubPathLike(bounds = Rect(0f, 0f, 10f, 10f)))
        val node = Build.g(children = persistentListOf(), style = style)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ContainerProjection.container(node, children, scope).let(::assertNotNull)

        assertEquals(0.4f, result.opacity)
        assertEquals(BlendMode.Multiply, result.blendMode)
        assertEquals(expected = true, actual = result.isolated)
    }

    @Test
    fun `only the root svg container carries a non-null viewportRect matching its own viewBox`() {
        val viewBox = Rect(0f, 0f, 200f, 100f)
        val svgNode = Build.svg(viewBox = viewBox, children = persistentListOf())
        val docForSvg = Build.document(svgNode)
        val svgScope = projectionTestScope(docForSvg)

        val svgResult = ContainerProjection.container(svgNode, emptyList(), svgScope).let(::assertNotNull)
        assertEquals(viewBox, svgResult.viewportRect, "the root <svg> carries its own viewBox as viewportRect")

        val gNode = Build.g(children = persistentListOf())
        val docForG = Build.document(Build.svg(viewBox = null, children = persistentListOf(gNode)))
        val gScope = projectionTestScope(docForG)

        val gResult = ContainerProjection.container(gNode, emptyList(), gScope).let(::assertNotNull)
        assertNull(gResult.viewportRect, "a <g> establishes no viewport")
    }

    // ---- container-hidden-prune --------------------------------------------------

    @Test
    fun `an empty clip-path reference prunes the container to null`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") { /* no children -> Hidden */ }
                }
            }
        val style = Style(clipPath = ClipPathValue.Ref("c"))
        val node = Build.g(children = persistentListOf(), style = style)
        val scope = projectionTestScope(doc)

        val result = ContainerProjection.container(node, listOf(stubPathLike(Rect(0f, 0f, 10f, 10f))), scope)

        assertNull(result, "an empty clip-path region must prune the whole subtree")
    }

    @Test
    fun `an empty mask reference prunes the container to null`() {
        val maskNode = Build.mask(children = persistentListOf(), id = "m")
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(maskNode)))
        val style = Style(mask = MaskValue.Ref("m"))
        val node = Build.g(children = persistentListOf(), style = style)
        val scope = projectionTestScope(doc)

        val result = ContainerProjection.container(node, listOf(stubPathLike(Rect(0f, 0f, 10f, 10f))), scope)

        assertNull(result, "an empty mask region must prune the whole subtree")
    }

    // ---- container-filter-outset -------------------------------------------------

    @Test
    fun `a Gaussian blur filter outsets the container bounds by 3 sigma`() {
        val style = Style(filter = FilterValue.Inline(persistentListOf(GAUSSIAN_BLUR_5)))
        val node = Build.g(children = persistentListOf(), style = style)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)
        val childBounds = Rect(0f, 0f, 100f, 100f)

        val result = ContainerProjection.container(node, listOf(stubPathLike(childBounds)), scope).let(::assertNotNull)

        assertNotNull(result.effect, "a resolved filter must be carried on the container")
        // 3 * stdDeviation(5) = 15 padding on every side.
        assertEquals(Rect(-15f, -15f, 130f, 130f), result.bounds)
    }

    @Test
    fun `clip still resolves against the un-outset child bounds when a filter is also present`() {
        val childBounds = Rect(0f, 0f, 100f, 100f)
        // circle(closest-side) against a 100x100 box centred at (50,50): radius 50.
        val clipShape =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(50f, LengthUnit.PERCENT),
                        cy = Length(50f, LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val style =
            Style(
                filter = FilterValue.Inline(persistentListOf(GAUSSIAN_BLUR_5)),
                clipPath = clipShape,
            )
        val node = Build.g(children = persistentListOf(), style = style)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ContainerProjection.container(node, listOf(stubPathLike(childBounds)), scope).let(::assertNotNull)

        // The filter still outsets Container.bounds by 3*5=15 on every side...
        assertEquals(Rect(-15f, -15f, 130f, 130f), result.bounds)
        // ...but the clip geometry itself is centred/sized off the UN-outset
        // 100x100 child bounds (centre 50,50 radius 50), not the 130x130
        // outset bounds (which would centre at 50,50 with radius 65).
        val clipDef = result.clip.let(::assertNotNull)
        val clipChild = clipDef.children.single()
        assertEquals(ShapeGeometry.ellipsePath(cx = 50f, cy = 50f, rx = 50f, ry = 50f), clipChild.path)
    }
}

/** A single [GAUSSIAN_BLUR_5] outsets bounds by 3*5=15 on every side (no `primitiveUnits=objectBoundingBox` scaling). */
private val GAUSSIAN_BLUR_5 = FilterPrimitive.GaussianBlur(stdDeviation = 5f)

/** A minimal [PathLike] stub carrying only the [bounds]/[ctm] fields [ContainerProjection] reads. */
private fun stubPathLike(
    bounds: Rect,
    ctm: Affine = Affine.identity(),
): PathLike =
    PathLike(
        nodeId = NodeId.mint(),
        ctm = ctm,
        path = trivialSquarePath(),
        fill = ResolvedPaint.None,
        fillRule = FillRule.NonZero,
        stroke = null,
        bounds = bounds,
    )

private fun trivialSquarePath(): PathData =
    PathData(
        persistentListOf(
            PathCommand.MoveTo(0f, 0f),
            PathCommand.LineTo(1f, 0f),
            PathCommand.LineTo(1f, 1f),
            PathCommand.LineTo(0f, 1f),
            PathCommand.Close,
        ),
    )
