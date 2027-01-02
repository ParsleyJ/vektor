package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.internal.domain.linePainters
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.scene.projection.ResolvedTextDecoration
import com.parsleyj.vektor.scene.projection.TextLinePaint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.paintsOnly
import com.parsleyj.vektor.document.style.internal.domain.resolved

private val NO_BOX: Rect = Rect(x = 0f, y = 0f, width = 0f, height = 0f)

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
    internal val viewportMemo: ViewportLookup = ViewportMemo(doc = doc),
    boxOfText: (() -> Rect)? = null,
) {
    private val box: Lazy<Rect>? = boxOfText?.let { lazy(mode = LazyThreadSafetyMode.NONE, initializer = it) }

    /** By the paints alone: runs that are painted alike share one tile and one warning. */
    private val referring = mutableMapOf<Style, TextLinePaint>()

    internal fun of(style: Style): TextLinePaint {
        val resolved = style.resolved()
        return when {
            mode == ProjectionMode.ClipSilhouette -> SILHOUETTE_TEXT_PAINT

            !isReference(
                paint = resolved.fill,
            ) && !isReference(paint = resolved.stroke) -> project(style = style, bounds = NO_BOX)

            box == null -> TextLinePaint(fill = ResolvedPaint.None, stroke = null)

            else -> style.paintsOnly().let { referring.getOrPut(key = it) { project(style = it, bounds = box.value) } }
        }
    }

    /** The lines along a run with [style], each with the paints of the element that declares it. */
    internal fun lines(style: Style): ResolvedTextDecoration {
        if (mode == ProjectionMode.ClipSilhouette) {
            return ResolvedTextDecoration.NONE
        }
        val lines = style.textDecoration ?: return ResolvedTextDecoration.NONE
        val painters = lines.linePainters()
        return ResolvedTextDecoration(
            underline = lineOf(isDrawn = lines.underline, painter = painters?.underline, style = style),
            overline = lineOf(isDrawn = lines.overline, painter = painters?.overline, style = style),
            lineThrough = lineOf(isDrawn = lines.lineThrough, painter = painters?.lineThrough, style = style),
        )
    }

    private fun lineOf(
        isDrawn: Boolean,
        painter: Style?,
        style: Style,
    ): TextLinePaint? =
        if (isDrawn) {
            // vector-effect applies to the text, not to the elements around it.
            of(style = painter?.copy(vectorEffect = style.vectorEffect) ?: style)
        } else {
            null
        }

    private fun project(
        style: Style,
        bounds: Rect,
    ): TextLinePaint =
        TextLinePaint(
            fill =
                PaintProjection.projectFill(
                    style = style,
                    doc = doc,
                    bounds = bounds,
                    onIssue = onIssue,
                    visited = visited,
                    viewportMemo = viewportMemo,
                ),
            stroke =
                PaintProjection.projectStroke(
                    style = style,
                    doc = doc,
                    bounds = bounds,
                    onIssue = onIssue,
                    visited = visited,
                    parentCtm = parentCtm,
                    viewportMemo = viewportMemo,
                ),
        )
}

private val SILHOUETTE_TEXT_PAINT = TextLinePaint(fill = SILHOUETTE_FILL, stroke = null)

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
