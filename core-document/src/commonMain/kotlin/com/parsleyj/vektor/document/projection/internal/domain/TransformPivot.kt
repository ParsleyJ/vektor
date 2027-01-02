package com.parsleyj.vektor.document.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.model.internal.domain.withTransform
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.document.style.internal.domain.resolved
import com.parsleyj.vektor.document.InternalVektorApi

// `transform-origin` pivot math (split from ProjectGeometry.kt): the one
// place that turns a declared pivot plus the viewport around the element into
// the effective node CTM. Depends on nothing but geometry, style and nodes — every
// projection collaborator that builds a Renderable calls into it.

/**
 * Returns the effective CTM for a node, wrapping [nodeTransform] about the
 * pivot declared in [style]'s `transform-origin`: `T(ox,oy) · nodeTransform · T(−ox,−oy)`.
 *
 * Percentages of the pivot measure [viewport], the size of the viewport that
 * the element stands in ([ProjectionScope.viewport]). The reference box starts
 * at [corner]: the point 0,0 of the coordinates around the element, not the start of
 * the `viewBox`, except for the outermost `<svg>` ([ctmOf]). `em` and `ex` measure the font size of [style], so [style] is
 * the one after the cascade.
 *
 * Without an origin (the initial value), and when a percentage has no
 * [viewport] to measure, the result is [nodeTransform] unchanged.
 *
 * **Gotcha — the null fast-path is load-bearing.** `pivotedCtm` is called at
 * every leaf and container site; the `null` fast-path is what guarantees an
 * element without a `transform-origin` keeps its node transform bit-for-bit
 * (no re-composition, no float drift). Do not remove or weaken this guard.
 *
 * **Gotcha — viewport, not element bbox.** The pivot resolves against the
 * viewport (SVG2 `transform-box: view-box` default), not the element's own
 * bounding box. An element bbox model was implemented first and proven wrong
 * by resvg fixtures; see ADR-0006 Decision 2 and its amendments.
 *
 * The translation components are constructed directly (not via three matrix
 * multiplications) to preserve numerical accuracy when pivot coordinates are
 * large relative to the residual transform terms.
 */
@InternalVektorApi
public fun pivotedCtm(
    style: Style,
    nodeTransform: Affine,
    viewport: Size?,
    corner: Point = Point(x = 0f, y = 0f),
): Affine {
    val origin: TransformOrigin = style.transformOrigin ?: return nodeTransform
    val fontSize = style.resolved().fontSize
    val ox =
        corner.x +
            (resolveAxis(component = origin.x, extent = viewport?.width, fontSize = fontSize) ?: return nodeTransform)
    val oy =
        corner.y +
            (resolveAxis(component = origin.y, extent = viewport?.height, fontSize = fontSize) ?: return nodeTransform)
    val m = nodeTransform
    // Direct construction of T(ox,oy) * m * T(-ox,-oy).
    // e and f use a numerically stable ordering to avoid catastrophic
    // cancellation when ox or oy are large relative to the residual terms.
    return Affine(
        a = m.a,
        b = m.b,
        c = m.c,
        d = m.d,
        e = m.e + ((-oy * m.c + ox) + (-ox * m.a)),
        f = m.f + ((-ox * m.b + oy) + (-oy * m.d)),
    )
}

/**
 * The transform that the renderable of [node] carries, with its `transform-origin`, inside [viewport].
 *
 * The outermost `<svg>` is a box of the page, whose origin starts at its corner: where the `viewBox` starts.
 */
@InternalVektorApi
public fun ctmOf(
    node: SvgNode,
    viewport: Size?,
): Affine =
    when (node) {
        is SvgSvg -> {
            val corner = node.viewBox?.let { box -> Point(x = box.x, y = box.y) } ?: Point(x = 0f, y = 0f)
            pivotedCtm(style = node.style, nodeTransform = node.transform, viewport = viewport, corner = corner)
        }

        is SvgStylable -> {
            pivotedCtm(style = node.style, nodeTransform = node.transform, viewport = viewport)
        }

        is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView, is SvgTitle, is SvgDesc, is SvgMetadata -> {
            node.transform
        }
    }

/** This style without a `transform-origin`, for an element whose transform already includes it. */
@InternalVektorApi
public fun Style.withoutTransformOrigin(): Style =
    if (transformOrigin == null) {
        this
    } else {
        copy(transformOrigin = null)
    }

/**
 * This node, which stands in [viewport], with the `transform-origin` folded into the transform, for code
 * that puts another transform around it: the origin is a point inside that other transform.
 * [inheritedFontSize] is for a node that the cascade does not reach.
 */
@InternalVektorApi
public fun SvgNode.withFoldedOrigin(
    viewport: Size?,
    inheritedFontSize: Float? = null,
): SvgNode =
    if (this is SvgStylable && style.transformOrigin != null) {
        val sized = style.copy(fontSize = style.fontSize ?: inheritedFontSize)
        withStyle(
            style = style.withoutTransformOrigin(),
        ).withTransform(transform = pivotedCtm(style = sized, nodeTransform = transform, viewport = viewport))
    } else {
        this
    }

/**
 * Resolve one [OriginComponent] axis to a user-space coordinate, or `null` for a
 * percentage without a viewport to measure.
 *
 * @param extent the side of the viewport on this axis, or `null` when it is unknown.
 */
private fun resolveAxis(
    component: OriginComponent,
    extent: Float?,
    fontSize: Float,
): Float? =
    when (component) {
        is OriginComponent.Percent -> {
            extent?.let { component.fraction * it }
        }

        is OriginComponent.Len -> {
            if (extent == null && component.length.unit == LengthUnit.PERCENT) {
                null
            } else {
                component.length.resolve(ctx = LengthContext(viewportRefLength = extent ?: 0f, fontSize = fontSize))
            }
        }
    }
