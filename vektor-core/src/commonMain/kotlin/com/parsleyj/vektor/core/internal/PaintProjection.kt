package com.parsleyj.vektor.core.internal

import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.ResolvedPaint
import com.parsleyj.vektor.core.ResolvedStroke
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgInitialValues
import com.parsleyj.vektor.core.resolvePaintServer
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
     * have been rewritten by [com.parsleyj.vektor.core.InheritingCascadeStyle]
     * before projection; if encountered here it is resolved defensively via
     * [style.color] (or INITIAL black) — not surfaced as an error.
     */
    fun resolveFill(
        style: Style,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
    ): ResolvedPaint = resolvePaint(style.fill ?: SvgInitialValues.FILL, style, resolvedFillAlpha(style), doc, bounds, onIssue)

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
    ): ResolvedStroke? {
        val strokePaint = style.stroke ?: SvgInitialValues.STROKE
        when (strokePaint) {
            Paint.None -> return null

            is Paint.Solid,
            is Paint.Ref,
            Paint.CurrentColor,
            -> Unit
        }
        val width = style.strokeWidth ?: SvgInitialValues.STROKE_WIDTH
        if (width <= 0f) return null
        val alpha = resolvedStrokeAlpha(style)
        val resolvedPaint = resolvePaint(strokePaint, style, alpha, doc, bounds, onIssue)
        // A stroke whose paint reference resolves to nothing paints
        // nothing — same as Paint.None.
        if (resolvedPaint == ResolvedPaint.None) return null
        val rawDash = style.strokeDashArray ?: SvgInitialValues.STROKE_DASH_ARRAY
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
            lineCap = style.strokeLineCap ?: SvgInitialValues.STROKE_LINE_CAP,
            lineJoin = style.strokeLineJoin ?: SvgInitialValues.STROKE_LINE_JOIN,
            miterLimit = style.strokeMiterLimit ?: SvgInitialValues.STROKE_MITER_LIMIT,
            dashArray = normalizedDash,
            dashOffset = style.strokeDashOffset ?: SvgInitialValues.STROKE_DASH_OFFSET,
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
     * resolves using [style.color] (or INITIAL black).
     */
    private fun resolvePaint(
        paint: Paint,
        style: Style,
        alpha: Float,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
    ): ResolvedPaint =
        when (paint) {
            Paint.None -> {
                ResolvedPaint.None
            }

            is Paint.Solid -> {
                val base: Color.Resolved =
                    when (val c = paint.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> resolveColorForCurrentColor(style)
                    }
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
            }

            is Paint.Ref -> {
                resolvePaintServer(
                    doc = doc,
                    refId = paint.id,
                    bounds = bounds,
                    alpha = alpha,
                    currentColor = resolveColorForCurrentColor(style),
                    onIssue = onIssue,
                )
            }

            Paint.CurrentColor -> {
                val base = resolveColorForCurrentColor(style)
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
            }
        }

    /**
     * Resolve [Paint.CurrentColor] / [Color.CurrentColor] sentinels encountered
     * during projection (defensive path — the cascade should have resolved these).
     * Falls back to INITIAL black when [style.color] is null or still a sentinel.
     *
     * The single owner of this sentinel-resolution rule; [TextFlattening] reuses
     * it for text-fill resolution rather than duplicating the logic.
     */
    internal fun resolveColorForCurrentColor(style: Style): Color.Resolved =
        when (val c = style.color ?: SvgInitialValues.COLOR) {
            is Color.Resolved -> c
            Color.CurrentColor -> SvgInitialValues.COLOR
        }

    /**
     * Fill paint alpha: `fill-opacity` only (defaults to 1 when unset).
     * Element `opacity` is deliberately excluded — the caller folds it
     * in afterwards, or routes it to [com.parsleyj.vektor.core.PathLike.opacity]
     * per the hybrid rule.
     */
    private fun resolvedFillAlpha(style: Style): Float = style.fillOpacity ?: 1f

    /**
     * Stroke paint alpha: `stroke-opacity` only (defaults to 1 when
     * unset). Element `opacity` is handled by the caller, same as for fill.
     */
    private fun resolvedStrokeAlpha(style: Style): Float = style.strokeOpacity ?: 1f
}
