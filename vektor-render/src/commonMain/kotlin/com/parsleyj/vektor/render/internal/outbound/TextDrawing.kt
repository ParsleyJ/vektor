package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.WritingMode
import com.parsleyj.vektor.render.internal.domain.HALF_TURN_DEGREES
import kotlin.math.PI
import androidx.compose.ui.graphics.Color as ComposeColor

/** Rotation that sets vertical text upright along its column, in degrees. */
private const val VERTICAL_TEXT_ANGLE: Float = 90f

/** Overline thickness is the first baseline divided by this, so it scales with the font size. */
private const val OVERLINE_THICKNESS_DIVISOR: Float = 12f

/** Overline offset above the baseline, as a fraction of the first baseline. */
private const val OVERLINE_OFFSET_FACTOR: Float = 0.3f

// Text DRAWING: the draw-side consumers of the pure layout
// pass — extracted from ComposeCanvasRenderer so shape/compositing code and
// text code live apart. Layout stays pure ([layoutText], [layoutVerticalText],
// [placeGlyphsOnPath]); this file only turns placed runs/glyphs into
// drawText calls.

/**
 * Draw a [TextLike] through [textMeasurer] (no measurer → nothing
 * drawn; the caller surfaced the issue). Draw-ONLY: the pen model,
 * anchor chunking and baseline are resolved by the pure [layoutText],
 * which this consumes.
 *
 * Element opacity multiplies into each run's fill alpha rather
 * than paying an offscreen layer (runs of one text element do not
 * meaningfully overlap) — the single place that fold lives. SVG's
 * `y` is the BASELINE, so each run's top-left is the placed
 * `penY − firstBaseline`; a `null` fill run is laid out but not
 * painted (the skip is a draw concern).
 *
 * Called from [ComposeCanvasRenderer]'s node dispatch — the only
 * text-drawing entry point of the render walk.
 */
internal fun drawTextNode(
    scope: DrawScope,
    node: TextLike,
    textMeasurer: TextMeasurer?,
    fontResolver: FontResolver?,
    paths: PathTranslator,
) {
    val measurer = textMeasurer ?: return
    // Vertical writing modes take a dedicated per-glyph
    // stacking path; the horizontal pen walk below is untouched.
    if (node.writingMode != WritingMode.HORIZONTAL_TB) {
        drawVerticalTextNode(scope, node, measurer, fontResolver, paths)
        return
    }
    val layout = layoutText(node, measurer, fontResolver)
    scope.applyCtm(node.ctm) {
        withClip(node.clip, paths) {
            for (chunk in layout.chunks) {
                for (placed in chunk.runs) {
                    if (!placed.run.style.visible) {
                        continue
                    }
                    val fill = placed.run.style.fill ?: continue
                    val runColor = ComposeColor(fill.r, fill.g, fill.b, fill.a * node.opacity)
                    val placement = placed.run.textPath
                    if (placement != null) {
                        drawPathRun(placed.run, placement, runColor, measurer, fontResolver)
                    } else {
                        val runStartX = placed.penX + chunk.anchorShift
                        val runEndX =
                            runStartX +
                                placed.layout.size.width
                                    .toFloat() * placed.scaleX
                        // Per-character rotate spins the glyph about
                        // its pen point (the baseline start), leaving the pen
                        // advance untouched per SVG 1.1 §10.5; a spacingAndGlyphs
                        // textLength scale squeezes/stretches the
                        // glyph horizontally about the same pivot. Plain runs
                        // take the fast path (no transform save/restore cost).
                        val rotation = placed.run.rotate
                        val rotates = rotation != null && rotation != 0f
                        if (rotates || placed.scaleX != 1f) {
                            withTransform(
                                transformBlock = {
                                    val pivot = Offset(runStartX, placed.penY)
                                    if (rotates && rotation != null) {
                                        rotate(degrees = rotation, pivot = pivot)
                                    }
                                    if (placed.scaleX != 1f) {
                                        scale(scaleX = placed.scaleX, scaleY = 1f, pivot = pivot)
                                    }
                                },
                            ) {
                                drawText(
                                    textLayoutResult = placed.layout,
                                    color = runColor,
                                    topLeft =
                                        Offset(
                                            runStartX,
                                            placed.penY - placed.layout.firstBaseline,
                                        ),
                                )
                            }
                        } else {
                            drawText(
                                textLayoutResult = placed.layout,
                                color = runColor,
                                topLeft =
                                    Offset(
                                        runStartX,
                                        placed.penY - placed.layout.firstBaseline,
                                    ),
                            )
                        }
                        if (placed.run.style.textDecoration.overline) {
                            drawOverline(
                                startX = runStartX,
                                endX = runEndX,
                                baselineY = placed.penY,
                                firstBaseline = placed.layout.firstBaseline,
                                color = runColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Draw a vertical-writing-mode [TextLike]: glyphs come
 * pre-stacked from [layoutVerticalText]. Upright (CJK-class) glyphs
 * draw centred on the column with their em box starting at the pen;
 * rotated (Latin-class) glyphs turn 90° clockwise about the pen point
 * so their baseline runs down the column. A per-character `rotate`
 * composes on top.
 */
private fun drawVerticalTextNode(
    scope: DrawScope,
    node: TextLike,
    measurer: TextMeasurer,
    fontResolver: FontResolver?,
    paths: PathTranslator,
) {
    val chunks = layoutVerticalText(node, measurer, fontResolver)
    scope.applyCtm(node.ctm) {
        withClip(node.clip, paths) {
            for (chunk in chunks) {
                for (g in chunk.glyphs) {
                    if (!g.run.style.visible) {
                        continue
                    }
                    val fill = g.run.style.fill ?: continue
                    val color = ComposeColor(fill.r, fill.g, fill.b, fill.a * node.opacity)
                    val y = g.y + chunk.anchorShift
                    val extraRotate = g.run.rotate ?: 0f
                    val w =
                        g.layout.size.width
                            .toFloat()
                    if (g.upright) {
                        // Column-centred, em box top at the pen.
                        if (extraRotate != 0f) {
                            withTransform(
                                transformBlock = { rotate(degrees = extraRotate, pivot = Offset(g.x, y + g.run.style.fontSize / 2f)) },
                            ) {
                                drawText(textLayoutResult = g.layout, color = color, topLeft = Offset(g.x - w / 2f, y))
                            }
                        } else {
                            drawText(textLayoutResult = g.layout, color = color, topLeft = Offset(g.x - w / 2f, y))
                        }
                    } else {
                        // Rotate 90° clockwise about the pen point: the glyph's
                        // horizontal baseline run becomes a downward column run.
                        // Drawing at topLeft.y = pen − height/2 puts the glyph's
                        // CENTRAL baseline on the column line (vertical text
                        // anchors the central baseline, SVG §10.7.3) — ink
                        // straddles the column instead of hanging off one side.
                        val h =
                            g.layout.size.height
                                .toFloat()
                        withTransform(
                            transformBlock = { rotate(degrees = VERTICAL_TEXT_ANGLE + extraRotate, pivot = Offset(g.x, y)) },
                        ) {
                            drawText(
                                textLayoutResult = g.layout,
                                color = color,
                                topLeft = Offset(g.x, y - h / 2f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Draw a single `<textPath>` run: each glyph is translated to its
 * arc-length position, rotated so its baseline is tangent to the curve,
 * and vertically offset so its baseline sits on the path arc. Glyphs
 * already outside `[0, total]` are absent from the input list and are
 * not drawn. The per-glyph [PathPlacedGlyph.layout] carries the
 * pre-measured advance and baseline used here; no additional measurement
 * is performed.
 */
private fun DrawScope.drawPathRun(
    run: ResolvedTextRun,
    placement: TextPathPlacement,
    runColor: ComposeColor,
    measurer: TextMeasurer,
    fontResolver: FontResolver?,
) {
    val glyphs = placeGlyphsOnPath(run, placement, measurer, fontResolver)
    for (pg in glyphs) {
        val glyphAdv =
            pg.layout.size.width
                .toFloat()
        withTransform(
            transformBlock = {
                translate(pg.point.x, pg.point.y)
                rotate(degrees = pg.angleRad * (HALF_TURN_DEGREES / PI.toFloat()), pivot = Offset.Zero)
                // Centre glyph horizontally on the mid-advance point and
                // put the baseline on the path arc.
                translate(-glyphAdv / 2f, -pg.layout.firstBaseline)
            },
        ) {
            drawText(
                textLayoutResult = pg.layout,
                color = runColor,
                topLeft = Offset.Zero,
            )
        }
    }
}

/**
 * Draw a horizontal overline rule from [startX] to [endX], colored by [color].
 *
 * Overline is not a Compose `TextDecoration` variant and must be drawn
 * manually by the renderer after each run's `drawText` call. The line is
 * placed above the layout-box top edge, derived from [firstBaseline] (the
 * distance from the layout-box top to the SVG baseline):
 *
 *   `y = baselineY - firstBaseline - firstBaseline * 0.3f`
 *
 * Stroke width is `firstBaseline / 12`, floored at 1 px — proportional to
 * font size.
 *
 * **Gotcha — fill only:** [color] is the run's resolved fill colour. No
 * stroke paint and no independent decoration colour are applied (known limitation;
 * mirrors [com.parsleyj.vektor.core.style.TextDecoration]'s documented paint
 * constraint).
 *
 * @param startX run-start x in node-local pen space (after anchor shift).
 * @param endX run-end x in node-local pen space.
 * @param baselineY SVG baseline y for the run.
 * @param firstBaseline layout-box top-to-baseline distance from [TextLayoutResult][androidx.compose.ui.text.TextLayoutResult].
 * @param color resolved run fill colour (opacity already folded in by the caller).
 */
private fun DrawScope.drawOverline(
    startX: Float,
    endX: Float,
    baselineY: Float,
    firstBaseline: Float,
    color: ComposeColor,
) {
    val strokeWidth = (firstBaseline / OVERLINE_THICKNESS_DIVISOR).coerceAtLeast(1f)
    val lineY = baselineY - firstBaseline - firstBaseline * OVERLINE_OFFSET_FACTOR
    drawLine(
        color = color,
        start = Offset(startX, lineY),
        end = Offset(endX, lineY),
        strokeWidth = strokeWidth,
    )
}
