package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.path.frameAtLength
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.TextAnchor
import kotlin.math.atan2

/** Value of a percentage of the path length: 100 percent is the whole path. */
private const val PERCENT_SCALE: Float = 100f

// TEXTPATH layout: per-glyph arc-length placement along a
// referenced path (`<textPath>`, ADR-0015). The straight-baseline pen walk
// lives in TextLayoutHorizontal.kt; vertical stacking in TextLayoutVertical.kt.

/**
 * One glyph placed along a `<textPath>`'s referenced path: where to draw it
 * (in SVG pen space, pre-CTM), how far to rotate it so its baseline is tangent
 * to the path, and the pre-measured Compose layout the draw step uses directly.
 *
 * Produced by [placeGlyphsOnPath] for a run carrying a
 * [ResolvedTextRun.textPath], distinct from the straight-baseline [PlacedRun]:
 * a path-laid run breaks into per-glyph placements because each glyph rides a
 * different point and tangent along the curve. The draw step rotates the glyph
 * by [angleRad] about [point] and offsets it vertically by
 * `layout.firstBaseline`.
 *
 * Carrying [layout] here avoids a redundant re-measure in the draw step:
 * [placeGlyphsOnPath] already measured every glyph to determine its advance
 * and baseline; the draw step consumes the same result rather than calling
 * `measure` a second time per glyph.
 *
 * @property point the glyph's anchor on the path, in SVG pen space (pre-CTM).
 * @property angleRad the path tangent angle at [point], radians, for the
 *   per-glyph rotation that keeps the baseline tangent to the curve.
 * @property glyph the single glyph (grapheme) to draw at [point].
 * @property layout the pre-measured Compose layout for [glyph]; [layout.size.width]
 *   is the horizontal advance used to centre the glyph on its mid-advance path
 *   point, and [layout.firstBaseline] is the vertical offset that puts the
 *   baseline on the path arc.
 */
internal data class PathPlacedGlyph(
    val point: Point,
    val angleRad: Float,
    val glyph: String,
    val layout: TextLayoutResult,
)

/**
 * Lay a `<textPath>` run's glyphs along its referenced path — PURE: no
 * DrawScope, no canvas, mirroring [layoutText], and like it called under
 * the renderer's text lock.
 *
 * Walks [run]'s content one grapheme at a time, advancing the along-path
 * distance by each glyph's measured width from [placement]'s start offset, and
 * samples the path frame (`PathData.frameAtLength`) at each step to
 * obtain the point and tangent. Glyphs whose advance midpoint falls outside
 * `[0, total]` are dropped (SVG §10.13.3). [measurer] supplies per-glyph
 * widths at [MEASURE_DENSITY].
 *
 * Text-anchor shift is applied once before the per-glyph walk: the full run
 * advance is measured, then [cursor0] = startOffset + anchorShift, where
 * anchorShift is `0` (START), `−width/2` (MIDDLE), or `−width` (END).
 */
internal fun placeGlyphsOnPath(
    run: ResolvedTextRun,
    placement: TextPathPlacement,
    measurer: TextMeasurer,
    fontResolver: FontResolver? = null,
): List<PathPlacedGlyph> {
    val total = placement.path.length()
    if (total <= 0f) {
        return emptyList()
    }
    val rawOffset =
        when (placement.startOffset.unit) {
            LengthUnit.PERCENT -> {
                placement.startOffset.value / PERCENT_SCALE * total
            }

            else -> {
                placement.startOffset.resolve(
                    LengthContext(
                        viewportRefLength = total,
                        fontSize = run.style.fontSize,
                    ),
                )
            }
        }

    // Measure the full run width to compute the text-anchor shift once.
    val style = run.style.toComposeTextStyle(fontResolver)
    val fullLayout =
        measurer.measure(
            text = run.style.toComposeAnnotatedString(run.content),
            style = style,
            softWrap = false,
            density = MEASURE_DENSITY,
            layoutDirection = directionToLayout(run.style.direction),
        )
    val runWidth = fullLayout.size.width.toFloat()
    val anchorShift =
        when (run.style.textAnchor) {
            TextAnchor.START -> 0f
            TextAnchor.MIDDLE -> -runWidth / 2f
            TextAnchor.END -> -runWidth
        }
    val pathTransform = placement.pathTransform

    val walker = GlyphWalker(rawOffset + anchorShift)
    for (i in run.content.indices) {
        val glyph = run.content[i].toString()
        val glyphLayout =
            measurer.measure(
                text = AnnotatedString(glyph),
                style = style,
                softWrap = false,
                density = MEASURE_DENSITY,
                layoutDirection = directionToLayout(run.style.direction),
            )
        val adv = glyphLayout.size.width.toFloat()
        val cursorMid = walker.cursor + adv / 2f
        if (cursorMid >= 0f && cursorMid <= total) {
            val t = cursorMid / total
            val frame = placement.path.frameAtLength(t)
            val localPoint = frame.point
            val worldPoint = pathTransform.apply(localPoint)
            val angleRad = atan2(frame.tangent.y, frame.tangent.x)
            walker.emit(
                PathPlacedGlyph(
                    point = worldPoint,
                    angleRad = angleRad,
                    glyph = glyph,
                    layout = glyphLayout,
                ),
            )
        }
        walker.advance(adv)
    }
    return walker.result()
}

/**
 * Per-iteration accumulator for [placeGlyphsOnPath]: tracks the running
 * along-path cursor and collects the emitted [PathPlacedGlyph]s.
 *
 * Exists to confine per-glyph mutation to private members rather than
 * closed-over `var`s — matching the no-closure-over-mutable-var house rule
 * (mirrors `PenAccumulator` in `TextLayoutHorizontal.kt` and
 * `BoundsAccumulator`).
 */
private class GlyphWalker(
    startCursor: Float,
) {
    var cursor: Float = startCursor
        private set
    private val glyphs = mutableListOf<PathPlacedGlyph>()

    /** Advance the cursor by [adv] user units (one glyph's measured advance). */
    fun advance(adv: Float) {
        cursor += adv
    }

    /** Append [glyph] to the result list. */
    fun emit(glyph: PathPlacedGlyph) {
        glyphs += glyph
    }

    /** Return the collected glyphs as an immutable snapshot. */
    fun result(): List<PathPlacedGlyph> = glyphs.toList()
}
