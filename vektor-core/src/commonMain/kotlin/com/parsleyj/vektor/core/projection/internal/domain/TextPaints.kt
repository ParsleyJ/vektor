package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.projection.ResolvedTextDecoration
import com.parsleyj.vektor.core.projection.TextLinePaint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.paintsOnly
import com.parsleyj.vektor.core.style.internal.domain.resolved

private val NO_BOX: Rect = Rect(0f, 0f, 0f, 0f)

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
    private val mode: ProjectionMode = ProjectionMode.Rendered,
    internal val viewportMemo: ViewportLookup = ViewportMemo(doc),
    boxOfText: (() -> Rect)? = null,
) {
    private val box: Lazy<Rect>? = boxOfText?.let { lazy(LazyThreadSafetyMode.NONE, it) }

    /** By the paints alone: runs that are painted alike share one tile and one warning. */
    private val referring = mutableMapOf<Style, TextLinePaint>()

    internal fun of(style: Style): TextLinePaint {
        val resolved = style.resolved()
        return when {
            mode == ProjectionMode.ClipSilhouette -> SILHOUETTE_TEXT_PAINT
            !isReference(resolved.fill) && !isReference(resolved.stroke) -> project(style, NO_BOX)
            box == null -> TextLinePaint(ResolvedPaint.None, stroke = null)
            else -> style.paintsOnly().let { referring.getOrPut(it) { project(it, box.value) } }
        }
    }

    /** The lines along a run with [style], each with the paints of the element that declares it. */
    internal fun lines(style: Style): ResolvedTextDecoration {
        if (mode == ProjectionMode.ClipSilhouette) {
            return ResolvedTextDecoration.NONE
        }
        val lines = style.textDecoration ?: return ResolvedTextDecoration.NONE
        val painters = lines.painters
        return ResolvedTextDecoration(
            underline = lineOf(lines.underline, painters?.underline, style),
            overline = lineOf(lines.overline, painters?.overline, style),
            lineThrough = lineOf(lines.lineThrough, painters?.lineThrough, style),
        )
    }

    private fun lineOf(
        isDrawn: Boolean,
        painter: Style?,
        style: Style,
    ): TextLinePaint? =
        if (isDrawn) {
            // vector-effect applies to the text, not to the elements around it.
            of(painter?.copy(vectorEffect = style.vectorEffect) ?: style)
        } else {
            null
        }

    private fun project(
        style: Style,
        bounds: Rect,
    ): TextLinePaint =
        TextLinePaint(
            fill = PaintProjection.projectFill(style, doc, bounds, onIssue, visited, viewportMemo),
            stroke = PaintProjection.projectStroke(style, doc, bounds, onIssue, visited, parentCtm, viewportMemo),
        )
}

private val SILHOUETTE_TEXT_PAINT = TextLinePaint(SILHOUETTE_FILL, stroke = null)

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
