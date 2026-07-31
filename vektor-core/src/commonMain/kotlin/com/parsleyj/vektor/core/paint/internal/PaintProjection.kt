package com.parsleyj.vektor.core.paint.internal

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.paint.resolvePaintFallback
import com.parsleyj.vektor.core.paint.resolvePaintServer
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.VectorEffect
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.sqrt

/**
 * Fill/stroke paint resolution and alpha scaling. A stateless collaborator of
 * `BasicShapesProjectGeometry` (the projection-stage contract owner) that
 * depends only on the [SvgDocument] (for paint-server id lookups via the
 * top-level `resolvePaintServer`) and the [IssueSink] — never on the slot gate.
 */
internal object PaintProjection {
    /**
     * Returns the [ResolvedPaint] for this element's fill.
     *
     * Falls back to [Style.INITIAL] when `style.fill` is null (cascade
     * not yet applied). [Paint.None] maps to [ResolvedPaint.None].
     * [Paint.Solid] and [Paint.Ref] carry the composed fill alpha
     * ([resolvedFillAlpha]) premultiplied into [Color.Resolved.a] or
     * [ResolvedPaint.Ref.alpha] respectively. [Paint.CurrentColor] should
     * have been rewritten by [com.parsleyj.vektor.core.style.InheritingCascadeStyle]
     * before projection; if encountered here it is resolved defensively via
     * [style.color] (or INITIAL black) — not surfaced as an error.
     */
    fun resolveFill(
        style: Style,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
        visited: Set<String>,
    ): ResolvedPaint {
        val resolved = style.resolved()
        return resolvePaint(resolved.fill, resolved, resolvedFillAlpha(resolved), doc, bounds, onIssue, visited)
    }

    /**
     * Returns the [ResolvedStroke] for this element, or `null` when the
     * element is not stroked.
     *
     * Returns `null` when stroke width is `<= 0` or the stroke paint
     * resolves to [Paint.None]. Otherwise returns a [ResolvedStroke]
     * whose paint carries the composed stroke alpha ([resolvedStrokeAlpha])
     * premultiplied in, and whose [ResolvedStroke.dashArray] is normalized
     * per the [ResolvedStroke] contract (odd list doubled; any negative
     * element or all-zero list → empty, meaning solid stroke).
     *
     * When [VectorEffect.NonScalingStroke] is active, the resolved
     * [ResolvedStroke.width] is divided by the accumulated CTM uniform
     * scale factor (`√|det(parentCtm)|`) so that the renderer's CTM
     * re-scales it back to the authored device-pixel width. This is a
     * UNIFORM-SCALE approximation: non-uniform scale (scaleX ≠ scaleY)
     * uses `√(|det|)` as the single representative scale factor, which
     * is exact for the common `scale(k)` case and a geometric mean for
     * non-uniform scales.
     *
     * @param parentCtm accumulated CTM at this node's parent (the product
     *   of all ancestor transforms). Used only for
     *   [VectorEffect.NonScalingStroke] width adjustment; identity leaves
     *   width unchanged.
     */
    fun resolveStroke(
        style: Style,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
        visited: Set<String>,
        parentCtm: Affine = Affine.identity(),
    ): ResolvedStroke? {
        val resolved = style.resolved()
        val strokePaint = resolved.stroke
        when (strokePaint) {
            // Un-substituted context paints have no referencing context here —
            // the SVG 2 fallback is no paint, same as `none` (issue #186).
            Paint.None,
            Paint.ContextFill,
            Paint.ContextStroke,
            -> return null

            is Paint.Solid,
            is Paint.Ref,
            Paint.CurrentColor,
            -> Unit
        }
        val width = resolved.strokeWidth
        if (width <= 0f) return null
        val alpha = resolvedStrokeAlpha(resolved)
        val resolvedPaint = resolvePaint(strokePaint, resolved, alpha, doc, bounds, onIssue, visited)
        // A stroke whose paint reference resolves to nothing paints
        // nothing — same as Paint.None.
        if (resolvedPaint == ResolvedPaint.None) return null
        val rawDash = resolved.strokeDashArray
        // Odd-length → doubled (SVG spec); then any negative → empty; all-zero → empty.
        val evenDash = if (rawDash.size % 2 == 1) (rawDash + rawDash).toPersistentList() else rawDash
        val normalizedDash =
            when {
                evenDash.any { it < 0f } -> persistentListOf()
                evenDash.isNotEmpty() && evenDash.all { it == 0f } -> persistentListOf()
                else -> evenDash
            }
        val effectiveWidth = nonScalingStrokeWidth(resolved.vectorEffect, width, parentCtm)
        return ResolvedStroke(
            paint = resolvedPaint,
            width = effectiveWidth,
            lineCap = resolved.strokeLineCap,
            lineJoin = resolved.strokeLineJoin,
            miterLimit = resolved.strokeMiterLimit,
            dashArray = normalizedDash,
            dashOffset = resolved.strokeDashOffset,
        )
    }

    /** Multiply [factor] into [paint]'s alpha channel; no-op for `>= 1`. */
    fun scaleAlpha(
        paint: ResolvedPaint,
        factor: Float,
    ): ResolvedPaint =
        when {
            factor >= 1f -> {
                paint
            }

            else -> {
                when (paint) {
                    ResolvedPaint.None -> paint
                    is ResolvedPaint.Solid -> ResolvedPaint.Solid(paint.color.copy(a = paint.color.a * factor))
                    is ResolvedPaint.Linear -> paint.copy(alpha = paint.alpha * factor)
                    is ResolvedPaint.Radial -> paint.copy(alpha = paint.alpha * factor)
                    is ResolvedPaint.Pattern -> paint.copy(alpha = paint.alpha * factor)
                }
            }
        }

    /** Multiply [factor] into [stroke]'s paint alpha; no-op for `>= 1`. */
    fun scaleAlpha(
        stroke: ResolvedStroke,
        factor: Float,
    ): ResolvedStroke = if (factor >= 1f) stroke else stroke.copy(paint = scaleAlpha(stroke.paint, factor))

    /**
     * Resolves a [Paint] to a [ResolvedPaint], folding [alpha] into the color
     * channel or ref. [Paint.CurrentColor] is treated as a defensive fallback:
     * it should have been rewritten by the cascade, but if encountered here it
     * resolves using [resolved]'s `color` (defaulted to INITIAL black).
     */
    private fun resolvePaint(
        paint: Paint,
        resolved: ResolvedStyle,
        alpha: Float,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
        visited: Set<String>,
    ): ResolvedPaint =
        when (paint) {
            Paint.None -> {
                ResolvedPaint.None
            }

            is Paint.Solid -> {
                val base: Color.Resolved =
                    when (val c = paint.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> resolveColorForCurrentColor(resolved)
                    }
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
            }

            is Paint.Ref -> {
                val currentColor = resolveColorForCurrentColor(resolved)
                val server =
                    resolvePaintServer(
                        doc = doc,
                        refId = paint.id,
                        bounds = bounds,
                        alpha = alpha,
                        currentColor = currentColor,
                        onIssue = onIssue,
                        visited = visited,
                    )
                // SVG <paint> fallback: when the referenced server paints nothing
                // (missing id, non-invertible transform, no stops, …), fall back to
                // the `<color>`/`none` after `url(...)` (issue #127).
                if (server == ResolvedPaint.None && paint.fallback != null) {
                    resolvePaintFallback(paint.fallback, alpha, currentColor)
                } else {
                    server
                }
            }

            Paint.CurrentColor -> {
                val base = resolveColorForCurrentColor(resolved)
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
            }

            // Un-substituted context paints (no referencing shadow-tree
            // context reached this element): SVG 2 fallback is no paint
            // (issue #186). Marker expansion and use expansion substitute
            // these BEFORE paint resolution in the supported cases.
            Paint.ContextFill,
            Paint.ContextStroke,
            -> {
                ResolvedPaint.None
            }
        }

    /**
     * Resolve [Paint.CurrentColor] / [Color.CurrentColor] sentinels encountered
     * during projection (defensive path — the cascade should have resolved these).
     * Reads the [ResolvedStyle.color] view, which is already defaulted to INITIAL
     * black when unset; a still-`CurrentColor` sentinel collapses to the same black.
     *
     * The single owner of this sentinel-resolution rule; [TextFlattening] reuses
     * it for text-fill resolution rather than duplicating the logic.
     */
    internal fun resolveColorForCurrentColor(resolved: ResolvedStyle): Color.Resolved =
        when (val c = resolved.color) {
            is Color.Resolved -> c
            Color.CurrentColor -> SvgInitialValues.COLOR
        }

    /**
     * Fill paint alpha: `fill-opacity` only (defaults to 1 when unset).
     * Element `opacity` is deliberately excluded — the caller folds it
     * in afterwards, or routes it to [com.parsleyj.vektor.core.projection.PathLike.opacity]
     * per the hybrid rule.
     */
    private fun resolvedFillAlpha(resolved: ResolvedStyle): Float = resolved.fillOpacity

    /**
     * Stroke paint alpha: `stroke-opacity` only (defaults to 1 when
     * unset). Element `opacity` is handled by the caller, same as for fill.
     */
    private fun resolvedStrokeAlpha(resolved: ResolvedStyle): Float = resolved.strokeOpacity
}

/**
 * Adjust the authored [width] for `non-scaling-stroke` (issue #226).
 *
 * When [vectorEffect] is [VectorEffect.NonScalingStroke], divides [width] by the
 * uniform scale factor of [parentCtm] (`√|det|`). The renderer re-scales the width
 * by the same CTM so the stroke appears at the authored device-pixel width.
 *
 * **Uniform-scale approximation:** `√(|a·d − b·c|)` is exact for uniform
 * `scale(k)` transforms (the SVG `non-scaling-stroke` common case) and gives
 * the geometric mean for non-uniform scales (`scaleX ≠ scaleY`). This is the
 * documented approximation; anisotropic scale may produce a slight inaccuracy.
 *
 * A zero or near-zero scale (degenerate CTM) keeps [width] unchanged to avoid
 * division by zero.
 *
 * [VectorEffect.None] → [width] unchanged.
 *
 * A file-level `private fun` per house rules; no mutable closed-over state.
 */
private fun nonScalingStrokeWidth(
    vectorEffect: VectorEffect,
    width: Float,
    parentCtm: Affine,
): Float =
    when (vectorEffect) {
        VectorEffect.None -> {
            width
        }

        VectorEffect.NonScalingStroke -> {
            val det = parentCtm.a * parentCtm.d - parentCtm.b * parentCtm.c
            val scale = sqrt(kotlin.math.abs(det))
            if (scale <= 0f) width else width / scale
        }
    }
