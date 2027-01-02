package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.WritingMode
import com.parsleyj.vektor.render.internal.domain.HALF_TURN_DEGREES
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Rotation that sets vertical text upright along its column, in degrees. */
private const val VERTICAL_TEXT_ANGLE: Float = 90f

private const val DEGREES_PER_RADIAN: Float = HALF_TURN_DEGREES / PI.toFloat()

/** Thickness of the lines of a `text-decoration`, as a fraction of the font size. */
private const val DECORATION_THICKNESS: Float = 0.05f

/** How far slanted letters and marks on top of each other may reach out of their line box, in font sizes. */
private const val INK_REACH_EM: Float = 2f

/** Distance from the baseline down to the middle of an underline, as a fraction of the font size. */
private const val UNDERLINE_DEPTH: Float = 0.1f

/** Distance from the baseline up to the middle of a line through the text, as a fraction of the ascent. */
private const val LINE_THROUGH_HEIGHT: Float = 0.3f

// Text DRAWING: the draw-side consumers of the pure layout
// pass — extracted from ComposeCanvasRenderer so shape/compositing code and
// text code live apart. Layout stays pure ([layoutText], [layoutVerticalText],
// [placeRunsOnPaths]); this file only turns placed runs/glyphs into
// drawText calls and decoration lines.

/**
 * Draw a [TextLike] through the line measurer of [session] (no measurer → nothing
 * drawn; the caller surfaced the issue). Draw-ONLY: the pen model,
 * anchor chunking and baseline are resolved by the pure [layoutText]
 * and [layoutVerticalText], which this consumes; the paints, their order and the
 * opacity by [LetterPainter].
 *
 * SVG's `y` is the BASELINE, so each run is drawn with its baseline at the
 * placed `penY`; a run without paint is laid out but not painted (the
 * skip is a draw concern).
 *
 * Called from [ComposeCanvasRenderer]'s node dispatch — the only
 * text-drawing entry point of the render walk. [replaceInk] paints
 * over an area of the text, where there is ink already.
 */
internal fun drawTextNode(
    scope: DrawScope,
    node: TextLike,
    session: CanvasDrawSession,
    replaceInk: DrawScope.(ResolvedPaint, area: Rect) -> Unit,
) {
    val measurer = session.lineMeasurer ?: return
    // Vertical writing modes take a dedicated per-glyph
    // stacking path; the horizontal pen walk is untouched.
    val lines =
        if (node.writingMode == WritingMode.HORIZONTAL_TB) {
            horizontalLines(layout = layoutText(node = node, measurer = measurer, fontResolver = session.fontResolver))
        } else {
            verticalLines(
                chunks = layoutVerticalText(node = node, measurer = measurer, fontResolver = session.fontResolver),
            )
        }
    scope.applyCtm(transform = node.ctm) {
        withClip(clip = node.clip, paths = session.paths) {
            LetterPainter(node = node, lines = lines, replaceInk = replaceInk).paint(scope = this)
        }
    }
}

/**
 * A measured [line] in its place: its left end is at [start], on the baseline. It is
 * [stretch] times as wide from there on and turned about [pivot] by [turn] degrees.
 */
internal class PlacedLine(
    internal val style: ResolvedTextStyle,
    private val line: MeasuredLine,
    private val start: Offset,
    private val stretch: Float = 1f,
    private val turn: Float = 0f,
    private val pivot: Offset = start,
    private val decorationWidth: Float = line.advance,
) {
    /** The bounds of the line box in its place. */
    internal val box: Rect get() = boxWith(reach = 0f)

    /** A box around all that is drawn as [fillOrOutline]. */
    internal fun inkBox(fillOrOutline: DrawStyle): Rect =
        boxWith(
            reach =
                INK_REACH_EM * style.fontSize + outlineReach(style = fillOrOutline),
        )

    /** Draw the part of the line that [ink] is for. Plain lines cost no transform. */
    internal fun draw(
        scope: DrawScope,
        ink: Ink,
    ) {
        if (turn == 0f && stretch == 1f) {
            scope.drawInPlace(ink = ink)
        } else {
            scope.withTransform(
                transformBlock = {
                    if (turn != 0f) {
                        rotate(degrees = turn, pivot = pivot)
                    }
                    if (stretch != 1f) {
                        scale(scaleX = stretch, scaleY = 1f, pivot = start)
                    }
                },
            ) {
                drawInPlace(ink = ink)
            }
        }
    }

    private fun boxWith(reach: Float): Rect {
        val flat =
            Rect(
                x = start.x - reach * stretch,
                y = start.y - line.ascent - reach,
                width = (line.advance + 2 * reach) * stretch,
                height = line.ascent + line.descent + 2 * reach,
            )
        return Affine.rotate(radians = turn / DEGREES_PER_RADIAN, cx = pivot.x, cy = pivot.y).apply(r = flat)
    }

    private fun DrawScope.drawInPlace(ink: Ink) {
        when (ink.part) {
            TextPart.UNDERLINE -> {
                drawDecoration(ink = ink, middle = start.y + style.fontSize * UNDERLINE_DEPTH)
            }

            TextPart.OVERLINE -> {
                drawDecoration(ink = ink, middle = start.y - line.ascent)
            }

            TextPart.LETTERS -> {
                // In the layout box the glyphs' baseline is painted at the ascent rounded to a whole unit.
                val paintedBaseline = floor(x = line.ascent + 0.5f)
                drawText(
                    textLayoutResult = line.layout,
                    color = ink.color,
                    topLeft = start - Offset(x = line.left, y = paintedBaseline),
                    drawStyle = ink.style,
                )
            }

            TextPart.LINE_THROUGH -> {
                drawDecoration(ink = ink, middle = start.y - line.ascent * LINE_THROUGH_HEIGHT)
            }
        }
    }

    /**
     * Draw one line of a `text-decoration`. Compose's own lines cannot take a gradient or an
     * outline, on Skiko not even a second colour, and it has no overline. It doesn't tell where
     * the font wants its lines either, so these stand where most fonts have them.
     */
    private fun DrawScope.drawDecoration(
        ink: Ink,
        middle: Float,
    ) {
        val thickness = style.fontSize * DECORATION_THICKNESS
        drawRect(
            color = ink.color,
            topLeft = Offset(x = start.x, y = middle - thickness / 2f),
            size = Size(width = decorationWidth, height = thickness),
            style = ink.style,
        )
    }
}

private fun horizontalLines(layout: TextLayout): List<PlacedLine> =
    layout.chunks.flatMap { chunk ->
        chunk.runs.flatMap { placed ->
            if (placed.run.textPath != null) {
                placed.pathGlyphs.map {
                    lineOnPath(
                        style = placed.run.style,
                        glyph = it,
                        rotate =
                            placed.run.rotate ?: 0f,
                    )
                }
            } else {
                // A per-character rotate spins the glyph about its pen point, leaving the pen advance
                // untouched per SVG 1.1 §10.5; a spacingAndGlyphs textLength stretches it from there.
                listOf(
                    element =
                        PlacedLine(
                            style = placed.run.style,
                            line = placed.line,
                            start = Offset(x = placed.penX + chunk.anchorShift, y = placed.penY),
                            stretch = placed.scaleX,
                            turn = placed.run.rotate ?: 0f,
                        ),
                )
            }
        }
    }

/**
 * A glyph of a `<textPath>` run is positioned at its unrotated midpoint on the path, or beside it
 * by its `dy`. [rotate] adds a turn about the glyph's start to the tangent angle. Glyphs whose
 * midpoint is outside the path are absent from the layout.
 */
private fun lineOnPath(
    style: ResolvedTextStyle,
    glyph: PathPlacedGlyph,
    rotate: Float,
): PlacedLine {
    val middle = Offset(x = glyph.point.x, y = glyph.point.y)
    if (rotate != 0f) {
        val halfAdvance = glyph.glyphAdvance / 2f
        val start =
            middle - Offset(x = cos(x = glyph.angleRad) * halfAdvance, y = sin(x = glyph.angleRad) * halfAdvance)
        return PlacedLine(
            style = style,
            line = glyph.line,
            start = start,
            turn = glyph.angleRad * DEGREES_PER_RADIAN + rotate,
            decorationWidth = glyph.advance,
        )
    }
    return PlacedLine(
        style = style,
        line = glyph.line,
        start = middle - Offset(x = glyph.glyphAdvance / 2f, y = 0f),
        turn = glyph.angleRad * DEGREES_PER_RADIAN,
        pivot = middle,
        decorationWidth = glyph.advance,
    )
}

private fun verticalLines(chunks: List<VerticalTextChunk>): List<PlacedLine> =
    chunks.flatMap { chunk -> chunk.glyphs.map { stackedLine(g = it, y = it.y + chunk.anchorShift) } }

/**
 * The glyph [g] of a vertical-writing-mode [TextLike], as [layoutVerticalText]
 * stacked it, with its pen at [y]. Upright (CJK-class) glyphs
 * stand centred on the column with their em box starting at the pen;
 * rotated (Latin-class) glyphs turn 90° clockwise about the pen point
 * so their baseline runs down the column. A per-character `rotate`
 * composes on top.
 */
private fun stackedLine(
    g: VerticalPlacedGlyph,
    y: Float,
): PlacedLine {
    val rotate = g.run.rotate ?: 0f
    return if (g.upright) {
        PlacedLine(
            style = g.run.style,
            line = g.line,
            start = Offset(x = g.x - g.line.advance / 2f, y = y + g.line.baselineAscent),
            turn = rotate,
            pivot = Offset(x = g.x, y = y + g.run.style.fontSize / 2f),
        )
    } else {
        // The baseline half of (ascent − descent) past the pen puts the glyph's CENTRAL baseline
        // on the column line (vertical text anchors the central baseline, SVG §10.7.3)
        // — ink straddles the column instead of hanging off one side.
        PlacedLine(
            style = g.run.style,
            line = g.line,
            start = Offset(x = g.x, y = y + (g.line.baselineAscent - g.line.baselineDescent) / 2f),
            turn = VERTICAL_TEXT_ANGLE + rotate,
            pivot = Offset(x = g.x, y = y),
        )
    }
}
