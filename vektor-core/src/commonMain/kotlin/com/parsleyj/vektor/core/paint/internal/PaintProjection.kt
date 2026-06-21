package com.parsleyj.vektor.core.paint.internal

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.paint.resolvePaintServer
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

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
     */
    fun resolveStroke(
        style: Style,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
        visited: Set<String>,
    ): ResolvedStroke? {
        val resolved = style.resolved()
        val strokePaint = resolved.stroke
        when (strokePaint) {
            Paint.None -> return null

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
        return ResolvedStroke(
            paint = resolvedPaint,
            width = width,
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
                resolvePaintServer(
                    doc = doc,
                    refId = paint.id,
                    bounds = bounds,
                    alpha = alpha,
                    currentColor = resolveColorForCurrentColor(resolved),
                    onIssue = onIssue,
                    visited = visited,
                )
            }

            Paint.CurrentColor -> {
                val base = resolveColorForCurrentColor(resolved)
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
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
