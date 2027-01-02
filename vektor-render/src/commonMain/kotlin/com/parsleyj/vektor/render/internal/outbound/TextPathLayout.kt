package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.arcToCubics
import com.parsleyj.vektor.document.path.frameAtLength
import com.parsleyj.vektor.document.path.length
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.TextPathPlacement
import com.parsleyj.vektor.document.projection.graphemes
import com.parsleyj.vektor.document.style.TextAnchor
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.atan2

/** Value of a percentage of the path length: 100 percent is the whole path. */
private const val PERCENT_SCALE: Float = 100f

// TEXTPATH layout: per-glyph arc-length placement along a
// referenced path (`<textPath>`, ADR-0015). The straight-baseline pen walk
// lives in TextLayoutHorizontal.kt; vertical stacking in TextLayoutVertical.kt.

/**
 * One glyph placed along a `<textPath>`'s referenced path: where to draw it
 * (in SVG pen space, pre-CTM), how far to rotate it so its baseline is tangent
 * to the path, and its measured text, which the draw step uses directly.
 *
 * Produced by [placeGlyphsOnPath] for a run carrying a
 * [ResolvedTextRun.textPath], distinct from the straight-baseline position of
 * a [PlacedRun]: a path-laid run breaks into per-glyph placements because each
 * glyph rides a different point and tangent along the curve. The draw step aligns
 * its baseline with the tangent, then applies any extra rotation about its start.
 *
 * Carrying [line] here avoids a redundant re-measure in the draw step:
 * [placeGlyphsOnPath] already measured every glyph to determine its advance
 * and baseline; the draw step consumes the same result rather than calling
 * `measure` a second time per glyph.
 *
 * @property point the glyph's anchor in SVG pen space (pre-CTM): on the path,
 *   or beside it by the `dy` so far.
 * @property angleRad the path tangent angle at the glyph, radians, for the
 *   per-glyph rotation that keeps the baseline tangent to the curve.
 * @property glyph the single glyph (grapheme) to draw at [point].
 * @property line the measured text of [glyph], without trailing spacing.
 * @property glyphAdvance advance of the glyph without the spacing after it.
 * @property advance advance including trailing spacing, for the pen and decorations.
 */
internal data class PathPlacedGlyph(
    val point: Point,
    val angleRad: Float,
    val glyph: String,
    val line: MeasuredLine,
    val glyphAdvance: Float,
    val advance: Float,
)

/**
 * The glyphs of each of [node]'s runs that lie on a path, none for the others.
 * The runs of one `<textPath>` share their placement and are laid out as one line.
 */
internal fun placeRunsOnPaths(
    node: TextLike,
    measurer: LineMeasurer,
    fontResolver: FontResolver?,
): List<List<PathPlacedGlyph>> {
    val glyphs = mutableListOf<List<PathPlacedGlyph>>()
    while (glyphs.size < node.runs.size) {
        val rest = node.runs.subList(fromIndex = glyphs.size, toIndex = node.runs.size)
        val placement = rest.first().textPath
        val runs = rest.takeWhile { it.textPath === placement }
        glyphs +=
            if (placement == null) {
                runs.map { emptyList() }
            } else {
                val startX =
                    if (glyphs.isEmpty()) {
                        node.anchor.x
                    } else {
                        0f
                    }
                placeGlyphsOnPath(
                    runs = runs,
                    placement = placement,
                    measurer = measurer,
                    fontResolver = fontResolver,
                    startX = startX,
                )
            }
    }
    return glyphs
}

/**
 * Lay the [runs] of one `<textPath>` along its referenced path — PURE: no
 * DrawScope, no canvas, mirroring [layoutText], and like it called under
 * the renderer's text lock. Returns the glyphs of each run.
 *
 * The path is first brought into the coordinates of the text, so that
 * distances along it and its angles are those of the drawn path. The text
 * starts at [placement]'s start offset plus [startX], the `x` of the `<text>`.
 * One grapheme at a time, the distance along the path grows by the glyph's
 * measured width; a run's `dx` moves it along the path and its `dy` away from
 * the path, both for all that follows, and an `x` sets the distance anew from
 * the start offset. A `y` means nothing here (SVG §10.13.3). The path frame
 * (`PathData.frameAtLength`) at the middle of each glyph gives its point and
 * tangent. Glyphs whose middle falls outside the path are dropped.
 *
 * As on a straight line, each `x` opens an anchor chunk, shifted as a whole by
 * the `text-anchor` of its first run: `0` (START), `−width/2` (MIDDLE), or
 * `−width` (END).
 */
internal fun placeGlyphsOnPath(
    runs: List<ResolvedTextRun>,
    placement: TextPathPlacement,
    measurer: LineMeasurer,
    fontResolver: FontResolver? = null,
    startX: Float = 0f,
): List<List<PathPlacedGlyph>> {
    val path = placement.path.transformedBy(transform = placement.pathTransform)
    val total = path.length()
    if (total <= 0f) {
        return runs.map { emptyList() }
    }
    val origin = placement.startOffset.alongPath(total = total, fontSize = runs.first().style.fontSize)
    val pen = PathPen(origin = origin, startX = startX)
    for (run in runs) {
        val plain = run.style.copy(letterSpacing = 0f, wordSpacing = 0f)
        val style = plain.toComposeTextStyle(fontResolver = fontResolver)
        val lines =
            graphemes(text = run.content).map { grapheme ->
                measurer.measure(
                    text = plain.toComposeAnnotatedString(content = grapheme),
                    style = style,
                    direction = plain.direction,
                )
            }
        pen.place(run = run, lines = lines)
    }
    return pen.finish().map { it.glyphsOn(path = path, total = total) }
}

/** This `startOffset` in user units, on a path of length [total]. */
private fun Length.alongPath(
    total: Float,
    fontSize: Float,
): Float =
    when (unit) {
        LengthUnit.PERCENT -> value / PERCENT_SCALE * total
        else -> resolve(ctx = LengthContext(viewportRefLength = total, fontSize = fontSize))
    }

/**
 * One run on a path: its first glyph starts [start] along the path, and all
 * stand [away] from it, to the right of its direction.
 */
private data class PathRun(
    val run: ResolvedTextRun,
    val lines: List<MeasuredLine>,
    val start: Float,
    val away: Float,
) {
    private val advances: List<Float> =
        lines.map { line ->
            val wordSpacing =
                if (' ' in line.layout.layoutInput.text.text) {
                    run.style.wordSpacing
                } else {
                    0f
                }
            (line.advance + run.style.letterSpacing + wordSpacing).coerceAtLeast(minimumValue = 0f)
        }
    private val starts: List<Float> = advances.runningFold(initial = start) { along, advance -> along + advance }
    val end: Float = starts.last()

    fun glyphsOn(
        path: PathData,
        total: Float,
    ): List<PathPlacedGlyph> =
        lines.mapIndexedNotNull { i, line ->
            val glyphAdvance = line.advance
            val middle = starts[i] + glyphAdvance / 2f
            if (middle in 0f..total) {
                val frame = path.frameAtLength(t = middle / total)
                PathPlacedGlyph(
                    point =
                        Point(
                            x = frame.point.x - frame.tangent.y * away,
                            y = frame.point.y + frame.tangent.x * away,
                        ),
                    angleRad = atan2(y = frame.tangent.y, x = frame.tangent.x),
                    glyph = line.layout.layoutInput.text.text,
                    line = line,
                    glyphAdvance = glyphAdvance,
                    advance = advances[i],
                )
            } else {
                null
            }
        }
}

/**
 * Running pen state for [placeGlyphsOnPath], as `PenAccumulator` in
 * `TextLayoutHorizontal.kt` holds it for a straight line: distances along the
 * path count from [origin], the start offset.
 */
private class PathPen(
    private val origin: Float,
    startX: Float,
) {
    private var along = origin + startX
    private var away = 0f
    private val chunks = mutableListOf<MutableList<PathRun>>()

    fun place(
        run: ResolvedTextRun,
        lines: List<MeasuredLine>,
    ) {
        if (chunks.isEmpty() || run.x != null) {
            chunks += mutableListOf<PathRun>()
        }
        run.x?.let { along = origin + it }
        along += run.dx
        away += run.dy
        val placed = PathRun(run = run, lines = lines, start = along, away = away)
        chunks.last() += placed
        along = placed.end
    }

    /** The runs in order, each moved by the anchor shift of its chunk. */
    fun finish(): List<PathRun> =
        chunks.flatMap { chunk ->
            val width = chunk.last().end - chunk.first().start
            val anchorShift =
                when (
                    chunk
                        .first()
                        .run.style.textAnchor
                ) {
                    TextAnchor.START -> 0f
                    TextAnchor.MIDDLE -> -width / 2f
                    TextAnchor.END -> -width
                }
            chunk.map { it.copy(start = it.start + anchorShift) }
        }
}

/** This path with [transform] applied to its points; an arc becomes the cubics that draw it. */
private fun PathData.transformedBy(transform: Affine): PathData {
    if (transform == Affine.identity()) {
        return this
    }
    val moved = mutableListOf<PathCommand>()
    var start = Point(x = 0f, y = 0f)
    var pen = start
    for (command in commands) {
        when (command) {
            is PathCommand.MoveTo -> {
                pen = Point(x = command.x, y = command.y)
                start = pen
                val to = transform.apply(p = pen)
                moved += PathCommand.MoveTo(x = to.x, y = to.y)
            }

            is PathCommand.LineTo -> {
                pen = Point(x = command.x, y = command.y)
                moved += transform.lineTo(point = pen)
            }

            is PathCommand.CubicTo -> {
                pen = Point(x = command.x, y = command.y)
                moved += transform.cubicTo(cubic = command)
            }

            is PathCommand.QuadTo -> {
                pen = Point(x = command.x, y = command.y)
                val control = transform.apply(p = Point(x = command.x1, y = command.y1))
                val to = transform.apply(p = pen)
                moved += PathCommand.QuadTo(x1 = control.x, y1 = control.y, x = to.x, y = to.y)
            }

            is PathCommand.ArcTo -> {
                val cubics = arcToCubics(x0 = pen.x, y0 = pen.y, arc = command)
                pen = Point(x = command.x, y = command.y)
                moved +=
                    cubics
                        .map(
                            transform = transform::cubicTo,
                        ).ifEmpty { listOf(element = transform.lineTo(point = pen)) }
            }

            PathCommand.Close -> {
                pen = start
                moved += command
            }
        }
    }
    return PathData(commands = moved.toPersistentList())
}

private fun Affine.lineTo(point: Point): PathCommand.LineTo {
    val to = apply(p = point)
    return PathCommand.LineTo(x = to.x, y = to.y)
}

private fun Affine.cubicTo(cubic: PathCommand.CubicTo): PathCommand.CubicTo {
    val control1 = apply(p = Point(x = cubic.x1, y = cubic.y1))
    val control2 = apply(p = Point(x = cubic.x2, y = cubic.y2))
    val to = apply(p = Point(x = cubic.x, y = cubic.y))
    return PathCommand.CubicTo(x1 = control1.x, y1 = control1.y, x2 = control2.x, y2 = control2.y, x = to.x, y = to.y)
}
