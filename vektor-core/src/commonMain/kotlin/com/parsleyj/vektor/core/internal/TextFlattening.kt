package com.parsleyj.vektor.core.internal

import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.ResolvedTextRun
import com.parsleyj.vektor.core.ResolvedTextStyle
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgInitialValues
import com.parsleyj.vektor.core.SvgTextRun
import com.parsleyj.vektor.core.TextLike

/**
 * Tspan-tree flattening and the glyph-less bounds estimate. A stateless
 * collaborator of `BasicShapesProjectGeometry` (the projection-stage contract
 * owner): pure of [com.parsleyj.vektor.core.SvgDocument] context and of clip
 * (text *clip* stays in the dispatcher).
 */
internal object TextFlattening {
    /**
     * Flatten the tspan tree [runs] (under the element's cascaded [rootStyle])
     * into ordered [ResolvedTextRun]s — each carrying the pen controls of its
     * tspan chain (absolute x/y reset, accumulated dx/dy applied to the chain's
     * FIRST text run) and a fully-folded style (tspan layers replace unset
     * fields over the parent style). Empty text runs are dropped.
     */
    fun flatten(
        runs: List<SvgTextRun>,
        rootStyle: Style,
    ): List<ResolvedTextRun> = mutableListOf<ResolvedTextRun>().also { flattenRuns(runs, rootStyle, PenCarry(), it) }

    /**
     * A deliberately GENEROUS glyph-less estimate of a [TextLike]'s extent
     * (`2·width × 4·maxFont`, anchored). Core cannot measure (R5); used only
     * where some box is structurally required: container bounds unions and the
     * group-alpha saveLayer rect, where an overestimate is safe and an
     * underestimate clips glyphs.
     */
    fun estimatedBounds(text: TextLike): Rect {
        var maxFont = 0f
        var width = 0f
        for (run in text.runs) {
            maxFont = maxOf(maxFont, run.style.fontSize)
            width += run.content.length * run.style.fontSize + kotlin.math.abs(run.dx)
        }
        return Rect(
            text.anchor.x - width,
            text.anchor.y - 2f * maxFont,
            2f * width,
            4f * maxFont,
        )
    }

    /**
     * Pen controls pending for the NEXT emitted text run: a tspan's x/y/dx/dy
     * attach to the first character inside it, so the walk carries them until a
     * non-empty [SvgTextRun.Text] consumes them.
     */
    private class PenCarry(
        var x: Float? = null,
        var y: Float? = null,
        var dx: Float = 0f,
        var dy: Float = 0f,
    )

    private fun flattenRuns(
        runs: List<SvgTextRun>,
        parentStyle: Style,
        carry: PenCarry,
        out: MutableList<ResolvedTextRun>,
    ) {
        for (run in runs) {
            when (run) {
                is SvgTextRun.Text -> {
                    if (run.content.isEmpty()) continue
                    out +=
                        ResolvedTextRun(
                            content = run.content,
                            x = carry.x,
                            y = carry.y,
                            dx = carry.dx,
                            dy = carry.dy,
                            style = resolvedTextStyle(parentStyle),
                        )
                    carry.x = null
                    carry.y = null
                    carry.dx = 0f
                    carry.dy = 0f
                }

                is SvgTextRun.Tspan -> {
                    if (run.x != null) carry.x = run.x
                    if (run.y != null) carry.y = run.y
                    carry.dx += run.dx
                    carry.dy += run.dy
                    flattenRuns(run.runs, foldRunStyle(parentStyle, run.style), carry, out)
                }
            }
        }
    }

    /**
     * Layer a tspan's own style over the parent run context — replacement per
     * field, restricted to the properties a text run renders with. The tspan's
     * own `opacity` folds into fill alpha via [resolvedTextStyle]'s fillOpacity
     * product upstream of it.
     */
    private fun foldRunStyle(
        parent: Style,
        own: Style,
    ): Style =
        Style(
            fill = own.fill ?: parent.fill,
            color = own.color ?: parent.color,
            fillOpacity = own.fillOpacity ?: parent.fillOpacity,
            fontFamily = own.fontFamily ?: parent.fontFamily,
            fontSize = own.fontSize ?: parent.fontSize,
            fontWeight = own.fontWeight ?: parent.fontWeight,
            fontStyle = own.fontStyle ?: parent.fontStyle,
            textAnchor = own.textAnchor ?: parent.textAnchor,
        )

    /**
     * Lower a run context [Style] to the no-nulls [ResolvedTextStyle].
     * Paint-server fills on text are best-effort OUT of v1 scope: a
     * [Paint.Ref] run is not painted (null fill).
     */
    private fun resolvedTextStyle(style: Style): ResolvedTextStyle {
        val base: Color.Resolved? =
            when (val p = style.fill ?: SvgInitialValues.FILL) {
                Paint.None -> {
                    null
                }

                is Paint.Solid -> {
                    when (val c = p.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> PaintProjection.resolveColorForCurrentColor(style)
                    }
                }

                Paint.CurrentColor -> {
                    PaintProjection.resolveColorForCurrentColor(style)
                }

                is Paint.Ref -> {
                    null
                }
            }
        return ResolvedTextStyle(
            fontFamily = style.fontFamily,
            fontSize = style.fontSize ?: SvgInitialValues.FONT_SIZE,
            fontWeight = style.fontWeight ?: SvgInitialValues.FONT_WEIGHT,
            fontStyle = style.fontStyle ?: SvgInitialValues.FONT_STYLE,
            textAnchor = style.textAnchor ?: SvgInitialValues.TEXT_ANCHOR,
            fill = base?.let { it.copy(a = it.a * (style.fillOpacity ?: 1f)) },
        )
    }
}
