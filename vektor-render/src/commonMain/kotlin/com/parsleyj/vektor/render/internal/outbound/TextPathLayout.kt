package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.arcToCubics
import com.parsleyj.vektor.core.path.frameAtLength
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.projection.graphemes
import com.parsleyj.vektor.core.style.TextAnchor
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
 * glyph rides a different point and tangent along the curve. The draw step
 * rotates the glyph by [angleRad] about [point] and puts its baseline there.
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
 * @property line the measured text of [glyph], including its trailing spacing.
 * @property glyphAdvance advance of the glyph without the spacing after it.
 */
internal data class PathPlacedGlyph(
    val point: Point,
    val angleRad: Float,
    val glyph: String,
    val line: MeasuredLine,
    val glyphAdvance: Float,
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
        val rest = node.runs.subList(glyphs.size, node.runs.size)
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
                placeGlyphsOnPath(runs, placement, measurer, fontResolver, startX)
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
    val path = placement.path.transformedBy(placement.pathTransform)
    val total = path.length()
    if (total <= 0f) {
        return runs.map { emptyList() }
    }
    val origin = placement.startOffset.alongPath(total, fontSize = runs.first().style.fontSize)
    val pen = PathPen(origin, startX)
    for (run in runs) {
        val style = run.style.toComposeTextStyle(fontResolver)
        val lines =
            graphemes(run.content).map { grapheme ->
                measurer.measure(run.style.toComposeAnnotatedString(grapheme), style, run.style.direction)
            }
        val advances =
            if (run.style.letterSpacing == 0f && run.style.wordSpacing == 0f) {
                null
            } else {
                val plain = run.style.copy(letterSpacing = 0f, wordSpacing = 0f)
                val plainStyle = plain.toComposeTextStyle(fontResolver)
                graphemes(run.content).map { grapheme ->
                    measurer.measure(plain.toComposeAnnotatedString(grapheme), plainStyle, plain.direction).advance
                }
            }
        pen.place(run, lines, advances)
    }
    return pen.finish().map { it.glyphsOn(path, total) }
}

/** This `startOffset` in user units, on a path of length [total]. */
private fun Length.alongPath(
    total: Float,
    fontSize: Float,
): Float =
    when (unit) {
        LengthUnit.PERCENT -> value / PERCENT_SCALE * total
        else -> resolve(LengthContext(viewportRefLength = total, fontSize = fontSize))
    }

/**
 * One run on a path: its first glyph starts [start] along the path, and all
 * stand [away] from it, to the right of its direction.
 */
private data class PathRun(
    val run: ResolvedTextRun,
    val lines: List<MeasuredLine>,
    val advances: List<Float>?,
    val start: Float,
    val away: Float,
) {
    private val starts: List<Float> = lines.runningFold(start) { along, line -> along + line.advance }
    val end: Float = starts.last()

    fun glyphsOn(
        path: PathData,
        total: Float,
    ): List<PathPlacedGlyph> =
        lines.mapIndexedNotNull { i, line ->
            val glyphAdvance = advances?.get(i) ?: line.advance
            val middle = starts[i] + glyphAdvance / 2f
            if (middle in 0f..total) {
                val frame = path.frameAtLength(middle / total)
                PathPlacedGlyph(
                    point = Point(frame.point.x - frame.tangent.y * away, frame.point.y + frame.tangent.x * away),
                    angleRad = atan2(frame.tangent.y, frame.tangent.x),
                    glyph = line.layout.layoutInput.text.text,
                    line = line,
                    glyphAdvance = glyphAdvance,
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
        advances: List<Float>?,
    ) {
        if (chunks.isEmpty() || run.x != null) {
            chunks += mutableListOf<PathRun>()
        }
        run.x?.let { along = origin + it }
        along += run.dx
        away += run.dy
        val placed = PathRun(run, lines, advances, along, away)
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
    var start = Point(0f, 0f)
    var pen = start
    for (command in commands) {
        when (command) {
            is PathCommand.MoveTo -> {
                pen = Point(command.x, command.y)
                start = pen
                val to = transform.apply(pen)
                moved += PathCommand.MoveTo(to.x, to.y)
            }

            is PathCommand.LineTo -> {
                pen = Point(command.x, command.y)
                moved += transform.lineTo(pen)
            }

            is PathCommand.CubicTo -> {
                pen = Point(command.x, command.y)
                moved += transform.cubicTo(command)
            }

            is PathCommand.QuadTo -> {
                pen = Point(command.x, command.y)
                val control = transform.apply(Point(command.x1, command.y1))
                val to = transform.apply(pen)
                moved += PathCommand.QuadTo(control.x, control.y, to.x, to.y)
            }

            is PathCommand.ArcTo -> {
                val cubics = arcToCubics(pen.x, pen.y, command)
                pen = Point(command.x, command.y)
                moved += cubics.map(transform::cubicTo).ifEmpty { listOf(transform.lineTo(pen)) }
            }

            PathCommand.Close -> {
                pen = start
                moved += command
            }
        }
    }
    return PathData(moved.toPersistentList())
}

private fun Affine.lineTo(point: Point): PathCommand.LineTo {
    val to = apply(point)
    return PathCommand.LineTo(to.x, to.y)
}

private fun Affine.cubicTo(cubic: PathCommand.CubicTo): PathCommand.CubicTo {
    val control1 = apply(Point(cubic.x1, cubic.y1))
    val control2 = apply(Point(cubic.x2, cubic.y2))
    val to = apply(Point(cubic.x, cubic.y))
    return PathCommand.CubicTo(control1.x, control1.y, control2.x, control2.y, to.x, to.y)
}
