package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.resolved

private val NO_BOX: Rect = Rect(0f, 0f, 0f, 0f)

/** What fills and outlines one run of text. */
internal data class RunPaint(
    val fill: ResolvedPaint,
    val stroke: ResolvedStroke?,
)

/**
 * Resolves the paints of the runs of one `<text>`, the way shapes resolve theirs.
 *
 * A gradient or pattern in bounding-box units spans the whole `<text>`, also when only a `<tspan>`
 * refers to it. That box follows from the runs themselves, so it is computed when the first run
 * needs it. Without one, a run that refers to a gradient or pattern has no paint: enough to measure
 * the runs.
 */
internal class TextPaints(
    private val doc: SvgDocument,
    private val onIssue: IssueSink,
    private val visited: Set<String> = emptySet(),
    private val parentCtm: Affine = Affine.identity(),
    boxOfText: (() -> Rect)? = null,
) {
    private val box: Lazy<Rect>? = boxOfText?.let { lazy(LazyThreadSafetyMode.NONE, it) }

    /** By the paints alone: runs that are painted alike share one tile and one warning. */
    private val referring = mutableMapOf<Style, RunPaint>()

    internal fun of(style: Style): RunPaint {
        val resolved = style.resolved()
        return when {
            !isReference(resolved.fill) && !isReference(resolved.stroke) -> project(style, NO_BOX)
            box == null -> RunPaint(ResolvedPaint.None, stroke = null)
            else -> style.paintsOnly().let { referring.getOrPut(it) { project(it, box.value) } }
        }
    }

    private fun project(
        style: Style,
        bounds: Rect,
    ): RunPaint =
        RunPaint(
            fill = PaintProjection.projectFill(style, doc, bounds, onIssue, visited),
            stroke = PaintProjection.projectStroke(style, doc, bounds, onIssue, visited, parentCtm),
        )
}

/** What fills and outlines a text with this style, without the rest. */
internal fun Style.paintsOnly(): Style =
    Style(
        fill = fill,
        fillOpacity = fillOpacity,
        color = color,
        stroke = stroke,
        strokeOpacity = strokeOpacity,
        strokeWidth = strokeWidth,
        strokeLineCap = strokeLineCap,
        strokeLineJoin = strokeLineJoin,
        strokeMiterLimit = strokeMiterLimit,
        strokeDashArray = strokeDashArray,
        strokeDashOffset = strokeDashOffset,
        vectorEffect = vectorEffect,
    )

private fun isReference(paint: Paint): Boolean =
    when (paint) {
        is Paint.Ref -> true

        Paint.None,
        is Paint.Solid,
        Paint.CurrentColor,
        Paint.ContextFill,
        Paint.ContextStroke,
        -> false
    }
