package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.Rect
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
// place that turns a declared pivot plus the viewport reference box into the
// effective node CTM. Depends on nothing but geometry, style and nodes — every
// projection collaborator that builds a Renderable calls into it.

/**
 * Returns the effective CTM for a node, wrapping [nodeTransform] about the
 * pivot declared in [style]'s `transform-origin`, resolved against [viewBox].
 *
 * **Behaviour:**
 * - `style.transformOrigin == null` (initial value): returns [nodeTransform]
 *   unchanged — no allocation, no viewBox lookup.
 * - Non-null origin + [viewBox] present: returns `T(ox,oy) · nodeTransform · T(−ox,−oy)`
 *   where `(ox,oy)` is the pivot resolved against the root `<svg>` viewBox via
 *   [resolveAxis].
 * - Non-null origin but [viewBox] `null` (no viewBox on the root `<svg>`):
 *   falls back to [nodeTransform] unchanged (reference box unavailable).
 *
 * **Gotcha — the null fast-path is load-bearing.** `pivotedCtm` is called at
 * every leaf and container site; the `null` fast-path is what guarantees an
 * element without a `transform-origin` keeps its node transform bit-for-bit
 * (no re-composition, no float drift). Do not remove or weaken this guard.
 *
 * **Gotcha — viewBox, not element bbox.** The pivot resolves against the root
 * viewBox (SVG2 `transform-box: view-box` default), not the element's own
 * bounding box. An element bbox model was implemented first and proven wrong
 * by resvg fixtures; see ADR-0006 Decision 2.
 *
 * The translation components are constructed directly (not via three matrix
 * multiplications) to preserve numerical accuracy when pivot coordinates are
 * large relative to the residual transform terms.
 */
internal fun pivotedCtm(
    style: Style,
    nodeTransform: Affine,
    viewBox: Rect?,
): Affine {
    val origin: TransformOrigin = style.transformOrigin ?: return nodeTransform
    // SVG2 view-box reference: pivot resolves against the root <svg> viewBox.
    // If no viewBox is declared the reference box is unavailable; fall back
    // to no-op rather than crashing (all in-scope fixtures declare viewBox).
    val box: Rect = viewBox ?: return nodeTransform
    val fontSize = style.resolved().fontSize
    val ox = resolveAxis(origin.x, box.x, box.width, fontSize)
    val oy = resolveAxis(origin.y, box.y, box.height, fontSize)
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

/** The transform that the renderable of [node] carries, with its `transform-origin`. */
internal fun ctmOf(
    node: SvgNode,
    rootViewBox: Rect?,
): Affine =
    if (node is SvgStylable) {
        pivotedCtm(node.style, node.transform, rootViewBox)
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
 * This node with the `transform-origin` folded into the transform, for code that puts another transform
 * around it: the origin is a point inside that other transform.
 */
internal fun SvgNode.withFoldedOrigin(viewBox: Rect?): SvgNode =
    if (this is SvgStylable && style.transformOrigin != null) {
        withStyle(style.withoutTransformOrigin()).withTransform(pivotedCtm(style, transform, viewBox))
    } else {
        this
    }

/**
 * Resolve one [OriginComponent] axis to a concrete user-space coordinate
 * against the SVG viewport viewBox.
 *
 * - [OriginComponent.Percent]: `viewBoxMin + fraction * viewBoxExtent`
 * - [OriginComponent.Len]: `viewBoxMin + length.resolve(ctx)` where `ctx`
 *   uses [viewBoxExtent] as the viewport reference length (percentage-lengths
 *   inside a [OriginComponent.Len] also resolve relative to the viewBox;
 *   physical units are unaffected) and [fontSize] as the font-relative
 *   reference, so `em`/`ex` pivot lengths resolve against the element's
 *   cascaded font-size.
 */
private fun resolveAxis(
    component: OriginComponent,
    viewBoxMin: Float,
    viewBoxExtent: Float,
    fontSize: Float,
): Float =
    when (component) {
        is OriginComponent.Percent -> {
            viewBoxMin + component.fraction * viewBoxExtent
        }

        is OriginComponent.Len -> {
            val lengthCtx = LengthContext(viewportRefLength = viewBoxExtent, fontSize = fontSize)
            viewBoxMin + component.length.resolve(lengthCtx)
        }
    }
