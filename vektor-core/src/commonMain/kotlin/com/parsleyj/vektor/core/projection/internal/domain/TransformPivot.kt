package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.internal.domain.withStyle
import com.parsleyj.vektor.core.model.internal.domain.withTransform
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.core.style.internal.domain.resolved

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
 * at the point 0,0 of the coordinates around the element, not at the start of
 * the `viewBox`. `em` and `ex` measure the font size of [style], so [style] is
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
internal fun pivotedCtm(
    style: Style,
    nodeTransform: Affine,
    viewport: Size?,
): Affine {
    val origin: TransformOrigin = style.transformOrigin ?: return nodeTransform
    val fontSize = style.resolved().fontSize
    val ox = resolveAxis(origin.x, viewport?.width, fontSize) ?: return nodeTransform
    val oy = resolveAxis(origin.y, viewport?.height, fontSize) ?: return nodeTransform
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

/** The transform that the renderable of [node] carries, with its `transform-origin`, inside [viewport]. */
internal fun ctmOf(
    node: SvgNode,
    viewport: Size?,
): Affine =
    if (node is SvgStylable) {
        pivotedCtm(node.style, node.transform, viewport)
    } else {
        node.transform
    }

/** This style without a `transform-origin`, for an element whose transform already includes it. */
internal fun Style.withoutTransformOrigin(): Style =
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
internal fun SvgNode.withFoldedOrigin(
    viewport: Size?,
    inheritedFontSize: Float? = null,
): SvgNode =
    if (this is SvgStylable && style.transformOrigin != null) {
        val sized = style.copy(fontSize = style.fontSize ?: inheritedFontSize)
        withStyle(style.withoutTransformOrigin()).withTransform(pivotedCtm(sized, transform, viewport))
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
                component.length.resolve(LengthContext(viewportRefLength = extent ?: 0f, fontSize = fontSize))
            }
        }
    }
