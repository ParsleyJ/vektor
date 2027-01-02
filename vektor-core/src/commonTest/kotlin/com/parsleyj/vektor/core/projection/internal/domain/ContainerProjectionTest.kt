package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.ShapeRadius
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Direct unit contracts for [ContainerProjection.container], driven
 * with hand-built [PathLike] children — the recursion that would normally
 * produce them belongs to the projector, not this collaborator
 * (see the class KDoc on [ContainerProjection]) — and a
 * test-built [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope].
 *
 * Covers bounds/opacity/blend/isolation assembly, the Hidden-prune contract
 * shared with [ClipProjection]/[MaskProjection], and the filter-outset rule:
 * [effect] outsets [com.parsleyj.vektor.scene.projection.Container.bounds]
 * while clip/mask still resolve against the un-outset child bounds.
 */
class ContainerProjectionTest {
    // ---- container-assembly ------------------------------------------------------

    @Test
    fun `container bounds are the union of mapped child bounds`() {
        val children =
            listOf(
                stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f)),
                stubPathLike(
                    bounds = Rect(x = 0f, y = 0f, width = 20f, height = 5f),
                    ctm = Affine.translate(tx = 5f, ty = 5f),
                ),
            )
        val node = Build.g(children = persistentListOf())
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result =
            ContainerProjection
                .container(
                    node = node,
                    children = children,
                    scope = scope,
                ).let(block = ::assertNotNull)

        // child 1 maps to (0,0,10,10); child 2 maps to (5,5,20,5) -> union (0,0,25,10).
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 25f, height = 10f), actual = result.bounds)
    }

    @Test
    fun `container inherits opacity and blend mode and isolation from the resolved style`() {
        val style =
            Style(
                opacity = 0.4f,
                mixBlendMode = BlendMode.Multiply,
                isolation = Isolation.ISOLATE,
            )
        val children = listOf(element = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f)))
        val node = Build.g(children = persistentListOf(), style = style)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result =
            ContainerProjection
                .container(
                    node = node,
                    children = children,
                    scope = scope,
                ).let(block = ::assertNotNull)

        assertEquals(expected = 0.4f, actual = result.opacity)
        assertEquals(expected = BlendMode.Multiply, actual = result.blendMode)
        assertEquals(expected = true, actual = result.isolated)
    }

    @Test
    fun `only the root svg container carries a non-null viewportRect matching its own viewBox`() {
        val viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)
        val svgNode = Build.svg(viewBox = viewBox, children = persistentListOf())
        val docForSvg = Build.document(root = svgNode)
        val svgScope = projectionTestScope(doc = docForSvg)

        val svgResult =
            ContainerProjection
                .container(
                    node = svgNode,
                    children = emptyList(),
                    scope = svgScope,
                ).let(block = ::assertNotNull)
        assertEquals(
            expected = viewBox,
            actual = svgResult.viewportRect,
            message = "the root <svg> carries its own viewBox as viewportRect",
        )

        val gNode = Build.g(children = persistentListOf())
        val docForG = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(gNode)))
        val gScope = projectionTestScope(doc = docForG)

        val gResult =
            ContainerProjection
                .container(
                    node = gNode,
                    children = emptyList(),
                    scope = gScope,
                ).let(block = ::assertNotNull)
        assertNull(actual = gResult.viewportRect, message = "a <g> establishes no viewport")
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
        val style = Style(clipPath = ClipPathValue.Ref(id = "c"))
        val node = Build.g(children = persistentListOf(), style = style)
        val scope = projectionTestScope(doc = doc)

        val result =
            ContainerProjection.container(
                node = node,
                children = listOf(element = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))),
                scope = scope,
            )

        assertNull(actual = result, message = "an empty clip-path region must prune the whole subtree")
    }

    @Test
    fun `an empty mask reference prunes the container to null`() {
        val maskNode = Build.mask(children = persistentListOf(), id = "m")
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(maskNode)))
        val style = Style(mask = MaskValue.Ref(id = "m"))
        val node = Build.g(children = persistentListOf(), style = style)
        val scope = projectionTestScope(doc = doc)

        val result =
            ContainerProjection.container(
                node = node,
                children = listOf(element = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))),
                scope = scope,
            )

        assertNull(actual = result, message = "an empty mask region must prune the whole subtree")
    }

    // ---- container-filter-outset -------------------------------------------------

    @Test
    fun `a Gaussian blur filter outsets the container bounds by 3 sigma`() {
        val style = Style(filter = FilterValue.Inline(primitives = persistentListOf(GAUSSIAN_BLUR_5)))
        val node = Build.g(children = persistentListOf(), style = style)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)
        val childBounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f)

        val result =
            ContainerProjection
                .container(
                    node = node,
                    children = listOf(element = stubPathLike(bounds = childBounds)),
                    scope = scope,
                ).let(block = ::assertNotNull)

        assertNotNull(actual = result.effect, message = "a resolved filter must be carried on the container")
        // 3 * stdDeviation(5) = 15 padding on every side.
        assertEquals(expected = Rect(x = -15f, y = -15f, width = 130f, height = 130f), actual = result.bounds)
    }

    @Test
    fun `clip still resolves against the un-outset child bounds when a filter is also present`() {
        val childBounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f)
        // circle(closest-side) against a 100x100 box centred at (50,50): radius 50.
        val clipShape =
            ClipPathValue.Shape(
                shape =
                    BasicShape.Circle(
                        radius = ShapeRadius.ClosestSide,
                        cx = Length(value = 50f, unit = LengthUnit.PERCENT),
                        cy = Length(value = 50f, unit = LengthUnit.PERCENT),
                    ),
                referenceBox = GeometryBox.BorderBox,
            )
        val style =
            Style(
                filter = FilterValue.Inline(primitives = persistentListOf(GAUSSIAN_BLUR_5)),
                clipPath = clipShape,
            )
        val node = Build.g(children = persistentListOf(), style = style)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result =
            ContainerProjection
                .container(
                    node = node,
                    children = listOf(element = stubPathLike(bounds = childBounds)),
                    scope = scope,
                ).let(block = ::assertNotNull)

        // The filter still outsets Container.bounds by 3*5=15 on every side...
        assertEquals(expected = Rect(x = -15f, y = -15f, width = 130f, height = 130f), actual = result.bounds)
        // ...but the clip geometry itself is centred/sized off the UN-outset
        // 100x100 child bounds (centre 50,50 radius 50), not the 130x130
        // outset bounds (which would centre at 50,50 with radius 65).
        val clipDef = result.clip.let(block = ::assertNotNull)
        val clipChild = clipDef.children.single()
        assertEquals(
            expected = ShapeGeometry.ellipsePath(cx = 50f, cy = 50f, rx = 50f, ry = 50f),
            actual = clipChild.path,
        )
    }
}

/** A single [GAUSSIAN_BLUR_5] outsets bounds by 3*5=15 on every side (no `primitiveUnits=objectBoundingBox` scaling). */
private val GAUSSIAN_BLUR_5 = FilterPrimitive.GaussianBlur(stdDeviation = 5f)

/** A minimal [PathLike] whose geometry is the rectangle [bounds]. */
private fun stubPathLike(
    bounds: Rect,
    ctm: Affine = Affine.identity(),
): PathLike =
    PathLike(
        nodeId = NodeId.mint(),
        ctm = ctm,
        path = ShapeGeometry.sharpRectPath(x = bounds.x, y = bounds.y, w = bounds.width, h = bounds.height),
        fill = ResolvedPaint.None,
        fillRule = FillRule.NonZero,
        stroke = null,
        bounds = bounds,
    )
