package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.core.style.resolved

/**
 * Fraction of the declaring element's `font-size` used as the magnitude of
 * `sub`/`super` baseline shifts (≈ 1/3 em). Values were chosen by SSIM
 * comparison against the reference renderer and should only be changed if
 * SSIM targets are re-evaluated. `sub` applies the fraction as a negative
 * (downward) offset; `super` applies it as a positive (upward) offset.
 */
private const val SUB_FRACTION = 0.333f
private const val SUPER_FRACTION = 0.333f

/**
 * Resolve a [BaselineShift] to an upward-positive user-unit scalar using
 * [fontSize] as the declaring element's computed font size.
 *
 * Resolution rules:
 * - [BaselineShift.Baseline] → `0f`. Does NOT reset any accumulated shift
 *   from ancestor elements — it contributes nothing, positive or negative.
 * - [BaselineShift.Length] → the stored user-unit value directly.
 * - [BaselineShift.Percentage] → `fraction × fontSize`.
 * - [BaselineShift.Sub] → `−[SUB_FRACTION] × fontSize` (downward, ≈ −1/3 em).
 * - [BaselineShift.Super] → `+[SUPER_FRACTION] × fontSize` (upward, ≈ +1/3 em).
 */
private fun resolveBaselineShift(
    shift: BaselineShift,
    fontSize: Float,
): Float =
    when (shift) {
        is BaselineShift.Baseline -> 0f
        is BaselineShift.Length -> shift.userUnits
        is BaselineShift.Percentage -> shift.fraction * fontSize
        is BaselineShift.Sub -> -SUB_FRACTION * fontSize
        is BaselineShift.Super -> SUPER_FRACTION * fontSize
    }

/**
 * Tspan-tree flattening and the glyph-less bounds estimate. A stateless
 * collaborator of `BasicShapesProjectGeometry` (the projection-stage contract
 * owner): pure of [com.parsleyj.vektor.core.model.SvgDocument] context and of clip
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
    ): List<ResolvedTextRun> = mutableListOf<ResolvedTextRun>().also { flattenRuns(runs, rootStyle, PenCarry(), accumulatedShift = 0f, it) }

    /**
     * A deliberately GENEROUS glyph-less estimate of a [TextLike]'s extent
     * (`2·width × 4·maxFont`, anchored). Core cannot measure (R5); used only
     * where some box is structurally required: container bounds unions and the
     * group-alpha saveLayer rect, where an overestimate is safe and an
     * underestimate clips glyphs.
     */
    fun estimatedBounds(
        anchor: Point,
        runs: List<ResolvedTextRun>,
    ): Rect {
        var maxFont = 0f
        var width = 0f
        for (run in runs) {
            maxFont = maxOf(maxFont, run.style.fontSize)
            width += run.content.length * run.style.fontSize + kotlin.math.abs(run.dx)
        }
        return Rect(
            anchor.x - width,
            anchor.y - 2f * maxFont,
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

    /**
     * Walk the tspan tree, accumulating `baseline-shift` across nested tspans
     * and emitting [ResolvedTextRun]s into [out].
     *
     * [accumulatedShift] is the sum of all ancestor tspan shifts (upward-positive
     * user units) passed down from [flatten]. For each [SvgTextRun.Tspan],
     * its OWN [BaselineShift] is resolved against ITS OWN computed `fontSize`
     * and ADDED onto [accumulatedShift] before recursing — this is cumulative
     * accumulation, not replacement. A tspan with no `baseline-shift` set
     * (own shift is `null`) contributes `0`; the parent's accumulated shift
     * still propagates through to its descendants. Each [SvgTextRun.Text] node
     * carries the full running total as [ResolvedTextRun.baselineShift].
     *
     * **Gotcha:** [BaselineShift.Baseline] contributes `0` and does NOT reset
     * the accumulated shift — an explicit `baseline-shift="baseline"` on a
     * nested tspan still inherits its parent's accumulated shift.
     *
     * **Gotcha:** accumulation starts at `0f` at the `<text>` root (seeded
     * in [flatten]) and the root element's own `baseline-shift` is NOT folded
     * in — so a `baseline-shift` authored directly on `<text>` shifts NO run
     * (including the text element's own direct-child text). v1 honors
     * `baseline-shift` only on `<tspan>`, matching the reference renderer; the
     * accumulated total grows purely from the tspans descended into.
     */
    private fun flattenRuns(
        runs: List<SvgTextRun>,
        parentStyle: Style,
        carry: PenCarry,
        accumulatedShift: Float,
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
                            baselineShift = accumulatedShift,
                            style = resolvedTextStyle(parentStyle),
                        )
                    carry.x = null
                    carry.y = null
                    carry.dx = 0f
                    carry.dy = 0f
                }

                is SvgTextRun.Tspan -> {
                    if (run.style.display == Display.None) continue
                    if (run.x != null) carry.x = run.x
                    if (run.y != null) carry.y = run.y
                    carry.dx += run.dx
                    carry.dy += run.dy
                    val childStyle = foldRunStyle(parentStyle, run.style)
                    // Resolve this tspan's own baseline-shift against its own
                    // resolved fontSize (not the parent's). A null own shift
                    // contributes 0 (baseline adds nothing, does not reset).
                    val ownShift = run.style.baselineShift
                    val ownFontSize = childStyle.fontSize ?: parentStyle.fontSize ?: SvgInitialValues.FONT_SIZE
                    val ownResolved = if (ownShift != null) resolveBaselineShift(ownShift, ownFontSize) else 0f
                    flattenRuns(run.runs, childStyle, carry, accumulatedShift + ownResolved, out)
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
            textDecoration = own.textDecoration ?: parent.textDecoration,
            letterSpacing = own.letterSpacing ?: parent.letterSpacing,
            wordSpacing = own.wordSpacing ?: parent.wordSpacing,
            visibility = own.visibility ?: parent.visibility,
            // direction IS inherited: own wins, else the parent run's value propagates.
            direction = own.direction ?: parent.direction,
            // unicode-bidi is NOT inherited: own value only (null = NORMAL via initial).
            unicodeBidi = own.unicodeBidi,
        )

    /**
     * Lower a run context [Style] to the no-nulls [ResolvedTextStyle].
     * Paint-server fills on text are best-effort OUT of v1 scope: a
     * [Paint.Ref] run is not painted (null fill).
     */
    private fun resolvedTextStyle(style: Style): ResolvedTextStyle {
        val resolved = style.resolved()
        val base: Color.Resolved? =
            when (val p = resolved.fill) {
                Paint.None -> {
                    null
                }

                is Paint.Solid -> {
                    when (val c = p.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> PaintProjection.resolveColorForCurrentColor(resolved)
                    }
                }

                Paint.CurrentColor -> {
                    PaintProjection.resolveColorForCurrentColor(resolved)
                }

                is Paint.Ref -> {
                    null
                }
            }
        return ResolvedTextStyle(
            fontFamily = resolved.fontFamily,
            fontSize = resolved.fontSize,
            fontWeight = resolved.fontWeight,
            fontStyle = resolved.fontStyle,
            textAnchor = resolved.textAnchor,
            textDecoration = resolved.textDecoration,
            letterSpacing = resolved.letterSpacing,
            wordSpacing = resolved.wordSpacing,
            direction = resolved.direction,
            unicodeBidi = resolved.unicodeBidi,
            fill = base?.let { it.copy(a = it.a * resolved.fillOpacity) },
            visible = resolved.visibility == Visibility.Visible,
        )
    }
}
