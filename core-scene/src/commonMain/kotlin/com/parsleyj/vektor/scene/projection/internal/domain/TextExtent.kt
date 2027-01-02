package com.parsleyj.vektor.scene.projection.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLengthGroup
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.TextPathPlacement
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.WritingMode
import kotlin.math.PI
import kotlin.math.abs

/** How far the layer box reaches past the pen and the baseline, in font sizes: one for the letter, one to spare. */
private const val LAYER_REACH_EM: Float = 2f

/** Rotated path glyphs reach past the midpoint used to place them on the path. */
private const val ROTATED_PATH_GEOMETRY_REACH_EM: Float = 2f
private const val ROTATED_PATH_LAYER_REACH_EM: Float = 3f

/** The em box of a letter above and below its baseline, in font sizes. */
private const val ASCENT_EM: Float = 1f
private const val DESCENT_EM: Float = 0.3f

/** The width of an "i" or a space, in font sizes: negative spacing takes such letters furthest back. */
private const val NARROW_LETTER_EM: Float = 0.25f

/** The baselines that the edges of the em box don't give, in font sizes above the alphabetic one. */
private const val HANGING_EM: Float = 0.8f
private const val MATHEMATICAL_EM: Float = 0.5f
private const val MIDDLE_EM: Float = 0.25f

private const val RADIANS_PER_DEGREE: Float = (PI / 180.0).toFloat()

private val NOTHING: Rect = Rect(x = 0f, y = 0f, width = 0f, height = 0f)

/** The two boxes of [estimatedTextBounds], in the space of the text. */
@InternalVektorApi
public data class TextBounds(
    /** Meant to hold everything that is painted, and often much larger; [estimatedTextBounds] has the exceptions. */
    val layer: Rect,
    /** The best guess at the em boxes of the letters; `null` when there are none. */
    val geometry: Rect?,
) {
    /** What bounding-box units measure. */
    val reference: Rect get() = geometry ?: layer
}

/**
 * The boxes of a text with these [runs]. Core cannot measure letters, so both boxes count each as one
 * font size wide; they follow the pen as the renderer does with measured letters.
 *
 * [TextBounds.layer] is for places where a box too small cuts letters off, which is worse than one too large. It
 * is [TextLike.localBounds], which the bounds of a container and so the layer of a group with opacity, blend
 * mode, mask or filter add up, and which viewport culling, the intrinsic bounds of a document, the debug
 * overlay, input targets and the region of a link read. It counts every move as one to either side of the
 * start of its line.
 *
 * [TextBounds.geometry] is for places that measure the text. It is [TextLike.geometryBox], which bounding-box units and
 * reference boxes of clip paths, masks and filters use, for the text itself and for a group around it, as do
 * the boxes of slots and hit tests.
 *
 * Text on a path takes the box of the whole path, moved out by the size of the letters and `dy`. Letters
 * wider than one font size can be larger than either box, also a single one as wide as `﷽` or `⸻`, and so can letters
 * that `textLength` stretches after negative spacing or a new `x` has made their own length small.
 */
@InternalVektorApi
public fun estimatedTextBounds(
    anchor: Point,
    runs: List<ResolvedTextRun>,
    lengthGroups: List<TextLengthGroup> = emptyList(),
    writingMode: WritingMode = WritingMode.HORIZONTAL_TB,
): TextBounds {
    val isVertical = writingMode != WritingMode.HORIZONTAL_TB
    // Vertical text has no textLength.
    val groups =
        if (isVertical || lengthGroups.isEmpty()) {
            emptyList()
        } else {
            measured(groups = lengthGroups, start = anchor.x, runs = runs)
        }
    val extent = TextExtent(anchor = anchor, isVertical = isVertical)
    runs.forEachIndexed { i, run ->
        val group = run.groupIn(groups = groups)
        extent.add(run = run, stretch = group?.stretch, gap = group?.gapAfter(index = i) ?: 0f)
    }
    return extent.bounds()
}

/** The [groups] with the natural length of their [runs] on a line from [start]. */
private fun measured(
    groups: List<TextLengthGroup>,
    start: Float,
    runs: List<ResolvedTextRun>,
): List<LengthGroup> {
    val measured = groups.map(transform = ::LengthGroup)
    var pen = start
    runs.forEachIndexed { i, run ->
        pen = (run.x ?: pen) + run.dx
        val end = pen + run.letters(isVertical = false).advance
        run.groupIn(groups = measured)?.add(index = i, from = pen, to = end)
        pen = end
    }
    return measured
}

/** The runs under one `textLength`, and what it does to them. */
private class LengthGroup(
    private val spec: TextLengthGroup,
) {
    private var start: Float? = null
    private var natural = 0f
    private var count = 0
    private var last = -1

    /** How much wider each letter gets; `null` when it keeps its width. */
    val stretch: Float?
        get() =
            when (spec.adjust) {
                LengthAdjust.SPACING -> {
                    null
                }

                LengthAdjust.SPACING_AND_GLYPHS -> {
                    if (natural > 0f) {
                        spec.targetLength / natural
                    } else {
                        null
                    }
                }
            }

    /** The run at [index] is in this group and takes the pen from [from] to [to]. */
    fun add(
        index: Int,
        from: Float,
        to: Float,
    ) {
        val first = start ?: from
        start = first
        natural = to - first
        count++
        last = index
    }

    /** The space added after the run at [index]. */
    fun gapAfter(index: Int): Float =
        when (spec.adjust) {
            LengthAdjust.SPACING -> {
                if (index == last) {
                    0f
                } else {
                    (spec.targetLength - natural) / (count - 1)
                }
            }

            LengthAdjust.SPACING_AND_GLYPHS -> {
                0f
            }
        }
}

private fun ResolvedTextRun.groupIn(groups: List<LengthGroup>): LengthGroup? =
    lengthGroup?.let(block = groups::getOrNull)

/**
 * The letters of a run along the line, from its start: their boxes go from [from] to [to], and the pen moves
 * on by [advance], which includes the spacing after the last one. They take up [length] at most.
 */
private data class Letters(
    val from: Float,
    val to: Float,
    val advance: Float,
    val length: Float,
)

/**
 * Where the letters of this run stand. As in the renderer, the pen never ends before the start of the run,
 * although negative spacing takes the letters there: back from the start, or on from it when they are read
 * from right to left. In vertical text that holds for each letter, so none goes back. A word space takes the
 * place of the letter spacing.
 */
private fun ResolvedTextRun.letters(isVertical: Boolean): Letters {
    val fontSize = style.fontSize
    var from = 0f
    var to = 0f
    var pen = 0f
    var narrowPen = 0f
    var length = 0f
    for (char in content) {
        from = minOf(a = from, b = narrowPen)
        to = maxOf(a = to, b = pen + fontSize)
        val own =
            if (char == ' ' && style.wordSpacing != 0f) {
                style.wordSpacing
            } else {
                style.letterSpacing
            }
        val spacing =
            if (isVertical) {
                own.coerceAtLeast(minimumValue = -NARROW_LETTER_EM * fontSize)
            } else {
                own
            }
        pen += fontSize + spacing
        narrowPen += NARROW_LETTER_EM * fontSize + spacing
        length += fontSize + abs(x = spacing)
    }
    val advance = pen.coerceAtLeast(minimumValue = 0f)
    return when (style.direction) {
        Direction.LTR -> Letters(from = from, to = to, advance = advance, length = length)

        Direction.RTL ->
            Letters(
                from = 0f,
                to = maxOf(a = to, b = fontSize - narrowPen),
                advance = advance,
                length = length,
            )
    }
}

/**
 * Follows the pen from run to run. "Along" is the direction of writing, "across" the other axis. The runs from
 * one position to the next, along or across the line, are a chunk, which `text-anchor` moves as a whole.
 */
private class TextExtent(
    anchor: Point,
    private val isVertical: Boolean,
) {
    private var pen = along(x = anchor.x, y = anchor.y)
    private var line = across(x = anchor.x, y = anchor.y)
    private var chunk: TextChunk? = null
    private var path: PathText? = null
    private var layer = NOTHING
    private var geometry = NOTHING

    /** The em box around the line, in font sizes. A vertical line goes through its middle. */
    private val ascentEm =
        if (isVertical) {
            (ASCENT_EM + DESCENT_EM) / 2f
        } else {
            ASCENT_EM
        }
    private val descentEm = ASCENT_EM + DESCENT_EM - ascentEm

    fun add(
        run: ResolvedTextRun,
        stretch: Float?,
        gap: Float,
    ) {
        val scale = stretch ?: 1f
        val position = along(x = run.x, y = run.y)
        val move = along(x = run.dx, y = run.dy)
        pen = position ?: pen
        val open = chunk
        val current =
            if (open == null || run.x != null || run.y != null) {
                finishChunk()
                TextChunk(start = pen, first = pen + move, style = run.style)
            } else {
                open
            }
        chunk = current
        pen += move
        line = (across(x = run.x, y = run.y) ?: line) + across(x = run.dx, y = run.dy)
        val letters = run.letters(isVertical = isVertical)
        val placement = run.textPath
        // Vertical text does not follow a path.
        if (placement != null && !isVertical) {
            addToPath(run = run, placement = placement)
        } else if (run.content.isNotEmpty()) {
            addToLine(chunk = current, run = run, letters = letters, stretch = stretch)
        }
        current.length += abs(x = move) + letters.length * abs(x = scale) + abs(x = gap)
        current.end = pen + letters.advance * scale
        pen = current.end + gap
    }

    fun bounds(): TextBounds {
        finishChunk()
        return TextBounds(
            layer = layer.union(other = geometry),
            geometry =
                if (geometry.isEmpty) {
                    null
                } else {
                    geometry
                },
        )
    }

    private fun addToLine(
        chunk: TextChunk,
        run: ResolvedTextRun,
        letters: Letters,
        stretch: Float?,
    ) {
        val fontSize = run.style.fontSize
        val scale = stretch ?: 1f
        val baseline =
            if (isVertical) {
                line
            } else {
                line - run.baselineShift + run.style.baselineEm() * fontSize
            }
        val upright =
            box(
                from = pen + letters.from * scale,
                to = pen + letters.to * scale,
                top = baseline - ascentEm * fontSize,
                bottom = baseline + descentEm * fontSize,
            )
        val turn =
            Affine.rotate(
                radians = (run.rotate ?: 0f) * RADIANS_PER_DEGREE,
                cx = along(x = pen, y = baseline),
                cy = across(x = pen, y = baseline),
            )
        chunk.letters = chunk.letters.union(other = turn.apply(r = upright))
        // Among narrow letters, which stretch more than estimated, a wide one gets that much wider.
        val widest = stretch?.let { maxOf(a = 1f, b = abs(x = it) / NARROW_LETTER_EM) } ?: 1f
        // Letter spacing also moves the letter itself away from the pen.
        chunk.reach = maxOf(a = chunk.reach, b = LAYER_REACH_EM * fontSize * widest + abs(x = run.style.letterSpacing))
        chunk.top = minOf(a = chunk.top, b = baseline - chunk.reach)
        chunk.bottom = maxOf(a = chunk.bottom, b = baseline + chunk.reach)
    }

    private fun addToPath(
        run: ResolvedTextRun,
        placement: TextPathPlacement,
    ) {
        val open = path
        val current =
            if (open == null || open.placement !== placement) {
                PathText(placement = placement)
            } else {
                open
            }
        path = current
        current.away += run.dy
        val box = current.box ?: return
        val fontSize = run.style.fontSize
        val away = abs(x = current.away)
        val rotated = run.rotate != null && run.rotate != 0f
        val geometryReach =
            if (rotated) {
                ROTATED_PATH_GEOMETRY_REACH_EM
            } else {
                1f
            }
        val layerReach =
            if (rotated) {
                ROTATED_PATH_LAYER_REACH_EM
            } else {
                LAYER_REACH_EM
            }
        geometry = geometry.union(other = ShapeGeometry.outset(rect = box, d = geometryReach * fontSize + away))
        layer =
            layer.union(
                other =
                    ShapeGeometry.outset(
                        rect = box,
                        d =
                            layerReach * fontSize + abs(x = run.style.letterSpacing) + away,
                    ),
            )
    }

    private fun finishChunk() {
        val done = chunk ?: return
        val shift = done.anchorShift(isVertical = isVertical)
        geometry =
            geometry.union(
                other =
                    Affine
                        .translate(
                            tx = along(x = shift, y = 0f),
                            ty = across(x = shift, y = 0f),
                        ).apply(r = done.letters),
            )
        val reach = done.length + done.reach
        if (done.top < done.bottom) {
            layer =
                layer.union(
                    other =
                        box(
                            from = done.start - reach,
                            to = done.start + reach,
                            top = done.top,
                            bottom = done.bottom,
                        ),
                )
        }
    }

    private fun box(
        from: Float,
        to: Float,
        top: Float,
        bottom: Float,
    ): Rect =
        if (isVertical) {
            Rect(x = top, y = from, width = bottom - top, height = to - from)
        } else {
            Rect(x = from, y = top, width = to - from, height = bottom - top)
        }

    private fun <T> along(
        x: T,
        y: T,
    ): T =
        if (isVertical) {
            y
        } else {
            x
        }

    private fun <T> across(
        x: T,
        y: T,
    ): T =
        if (isVertical) {
            x
        } else {
            y
        }
}

/** A chunk that begins at [start] and whose first run, moved from there, begins at [first] with [style]. */
private class TextChunk(
    val start: Float,
    private val first: Float,
    private val style: ResolvedTextStyle,
) {
    /** Where the last run ends. */
    var end: Float = first

    /** How far the pen gets from [start] at most, to either side. */
    var length: Float = 0f

    /** What the layer adds around the pen, the same on both axes: a letter can turn. */
    var reach: Float = 0f
    var top: Float = Float.POSITIVE_INFINITY
    var bottom: Float = Float.NEGATIVE_INFINITY

    /** The em boxes of the letters, before `text-anchor` moves them. */
    var letters: Rect = NOTHING

    fun anchorShift(isVertical: Boolean): Float {
        val runsBack = !isVertical && style.direction == Direction.RTL
        val endsAtStart =
            when (style.textAnchor) {
                TextAnchor.START -> runsBack
                TextAnchor.MIDDLE -> return (first - end) / 2f
                TextAnchor.END -> !runsBack
            }
        return if (endsAtStart) {
            first - end
        } else {
            0f
        }
    }
}

/** The text of one `<textPath>`: [away] is how far its `dy` have moved the letters from the path. */
private class PathText(
    val placement: TextPathPlacement,
) {
    val box: Rect? = pathTightBounds(data = placement.path)?.let(block = placement.pathTransform::apply)
    var away: Float = 0f
}

/** How far below the pen the alphabetic baseline goes to put the chosen one there, in font sizes. */
private fun ResolvedTextStyle.baselineEm(): Float =
    when (alignmentBaseline) {
        AlignmentBaseline.BASELINE -> dominantBaselineEm()

        AlignmentBaseline.ALPHABETIC -> 0f

        AlignmentBaseline.BEFORE_EDGE,
        AlignmentBaseline.TEXT_BEFORE_EDGE,
        -> ASCENT_EM

        AlignmentBaseline.AFTER_EDGE,
        AlignmentBaseline.TEXT_AFTER_EDGE,
        AlignmentBaseline.IDEOGRAPHIC,
        -> -DESCENT_EM

        AlignmentBaseline.MIDDLE -> MIDDLE_EM

        AlignmentBaseline.CENTRAL -> (ASCENT_EM - DESCENT_EM) / 2f

        AlignmentBaseline.HANGING -> HANGING_EM

        AlignmentBaseline.MATHEMATICAL -> MATHEMATICAL_EM
    }

private fun ResolvedTextStyle.dominantBaselineEm(): Float =
    when (dominantBaseline) {
        DominantBaseline.AUTO,
        DominantBaseline.ALPHABETIC,
        DominantBaseline.USE_SCRIPT,
        DominantBaseline.NO_CHANGE,
        DominantBaseline.RESET_SIZE,
        -> 0f

        DominantBaseline.TEXT_BEFORE_EDGE -> ASCENT_EM

        DominantBaseline.TEXT_AFTER_EDGE,
        DominantBaseline.IDEOGRAPHIC,
        -> -DESCENT_EM

        DominantBaseline.MIDDLE -> MIDDLE_EM

        DominantBaseline.CENTRAL -> (ASCENT_EM - DESCENT_EM) / 2f

        DominantBaseline.HANGING -> HANGING_EM

        DominantBaseline.MATHEMATICAL -> MATHEMATICAL_EM
    }
