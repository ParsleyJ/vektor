package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.TextAnchor

// HORIZONTAL text layout: the straight-baseline pen walk —
// anchor chunking, textLength corrections and baseline offsets. The other
// layout modes live in TextLayoutVertical.kt (vertical stacking) and
// TextPathLayout.kt (textPath arc-length placement); the Compose-facing
// style/string converters live in ComposeTextInterop.kt.

/**
 * One measured+positioned run: where (SVG pen space, pre-CTM) and what
 * to draw.
 *
 * @property penX pen x at the run's start, BEFORE the chunk's
 *   [TextChunk.anchorShift] is added (anchoring is folded once at draw).
 * @property penY pen y, which is the SVG BASELINE (not the glyph
 *   top-left).
 * @property scaleX horizontal glyph scale from a
 *   `lengthAdjust="spacingAndGlyphs"` group: the draw step
 *   scales the run about its pen point `(penX + anchorShift, penY)` and
 *   the pen advance already accounts for it. `1` (the default) = natural.
 * @property pathGlyphs the glyphs of a run on a path, which are drawn there
 *   instead of at the pen.
 */
internal data class PlacedRun(
    val run: ResolvedTextRun,
    val line: MeasuredLine,
    val penX: Float,
    val penY: Float,
    val scaleX: Float = 1f,
    val pathGlyphs: List<PathPlacedGlyph> = emptyList(),
) {
    /** Scaled run width, excluding any extra gap before the next run. */
    internal val advance: Float = line.advance * scaleX
}

/**
 * One anchor chunk: its placed runs and the resolved x-shift to apply
 * to all of them (START 0, MIDDLE −w/2, END −w — folded once, here).
 */
internal data class TextChunk(
    val runs: List<PlacedRun>,
    val anchorShift: Float,
)

/**
 * The full pen-space layout of a [TextLike]: anchor and per-chunk
 * shift already resolved. Positions are SVG pen space, pre-CTM.
 */
internal data class TextLayout(
    val chunks: List<TextChunk>,
)

/**
 * Lay out a [TextLike] in SVG pen space using [measurer] — PURE: no
 * DrawScope, no canvas. [measurer] shares state between threads, so call
 * this under the renderer's text lock.
 *
 * Layout model: a PEN starts at the element anchor; each run may reset
 * it absolutely (`x`/`y`, starting a new anchor CHUNK) and shift it
 * relatively (`dx`/`dy`), then advances by its measured width. Each
 * chunk carries the whole-chunk x-shift resolved from its FIRST run's
 * `text-anchor` (START 0, MIDDLE −w/2, END −w) — note this reads the
 * run's own [ResolvedTextStyle.textAnchor], NOT [TextLike.textAnchor].
 * SVG's `y` is the BASELINE, so each placed run keeps its baseline
 * [PlacedRun.penY], and the draw step puts the painted baseline there.
 * A run on a path moves the pen the same way, but its glyphs stand where
 * [placeRunsOnPaths] puts them.
 *
 * Measurement passes an explicit `Density(1f)` ([MEASURE_DENSITY]) —
 * SVG user units are the drawing units; any device scale arrives
 * through the canvas transform, never through font scaling.
 */
internal fun layoutText(
    node: TextLike,
    measurer: LineMeasurer,
    fontResolver: FontResolver? = null,
): TextLayout {
    val pathGlyphs = placeRunsOnPaths(node = node, measurer = measurer, fontResolver = fontResolver)
    val measured =
        node.runs.mapIndexed { i, run ->
            MeasuredRun(
                run = run,
                line =
                    measurer.measure(
                        text = run.style.toComposeAnnotatedString(content = run.content),
                        style = run.style.toComposeTextStyle(fontResolver = fontResolver),
                        direction = run.style.direction,
                    ),
                pathGlyphs = pathGlyphs[i],
            )
        }
    val adjustments = resolveLengthAdjustments(node = node, measured = measured)
    return PenAccumulator(start = node.anchor)
        .also { accumulator ->
            measured.forEachIndexed { i, m ->
                accumulator.place(measured = m, adjustment = adjustments[i])
            }
        }.finish()
}

/** One run with its measured text and its glyphs on a path, paired once in [layoutText]. */
private data class MeasuredRun(
    val run: ResolvedTextRun,
    val line: MeasuredLine,
    val pathGlyphs: List<PathPlacedGlyph>,
)

/**
 * A run's `textLength` correction, resolved BEFORE the pen
 * walk so [PenAccumulator.place] can fold it in one pass.
 *
 * @property extraAdvance extra pen advance AFTER the run
 *   (`lengthAdjust="spacing"`: the group delta split over its inter-glyph
 *   gaps; zero on the group's last run).
 * @property scaleX horizontal glyph scale (`spacingAndGlyphs`: the ratio
 *   `textLength / natural advance`, applied to glyphs AND advances).
 */
private data class RunAdjustment(
    val extraAdvance: Float,
    val scaleX: Float,
) {
    companion object {
        val NONE = RunAdjustment(extraAdvance = 0f, scaleX = 1f)
    }
}

/**
 * Natural extent of one `textLength` group, accumulated by the
 * [resolveLengthAdjustments] pre-pass: the pen x where the group's first
 * glyph starts, the pen x after its last glyph's natural advance, how many
 * runs it covers, and the index of its last run (SPACING adds no gap
 * after it).
 */
private class GroupExtent(
    val startX: Float,
) {
    var endX: Float = startX
    var count: Int = 0
    var lastIndex: Int = -1
}

/**
 * Resolve the per-run `textLength` corrections for [node].
 *
 * A dry pen walk (x only — `textLength` is a horizontal correction)
 * replays absolute-`x` resets, `dx` shifts and natural advances to find
 * each group's natural extent `endX − startX`; the delta vs the group's
 * [TextLengthGroup.targetLength][com.parsleyj.vektor.scene.projection.TextLengthGroup.targetLength]
 * then becomes per-run corrections:
 *
 * - [LengthAdjust.SPACING]: the delta splits evenly over the group's
 *   `count − 1` gaps between graphemes (one per positioned run) as
 *   [RunAdjustment.extraAdvance]; a single-glyph group has no gap and is
 *   left at its natural advance (matching resvg).
 * - [LengthAdjust.SPACING_AND_GLYPHS]: every run in the group gets
 *   [RunAdjustment.scaleX] `= target / natural`, scaling glyphs and
 *   advances together (internal `dx` shifts stay unscaled — documented
 *   approximation; the resvg fixtures do not combine both).
 *
 * Fast path: no groups → all [RunAdjustment.NONE] (zero-cost for the
 * overwhelmingly common `textLength`-less text).
 */
private fun resolveLengthAdjustments(
    node: TextLike,
    measured: List<MeasuredRun>,
): List<RunAdjustment> {
    if (node.lengthGroups.isEmpty()) {
        return List(size = measured.size) { RunAdjustment.NONE }
    }
    val extents = arrayOfNulls<GroupExtent>(size = node.lengthGroups.size)
    var penX = node.anchor.x
    measured.forEachIndexed { i, m ->
        m.run.x?.let { penX = it }
        penX += m.run.dx
        val width = m.line.advance
        val group = m.run.lengthGroup
        if (group != null && group in node.lengthGroups.indices) {
            val extent = extents[group] ?: GroupExtent(startX = penX).also { extents[group] = it }
            extent.endX = penX + width
            extent.count++
            extent.lastIndex = i
        }
        penX += width
    }
    return measured.mapIndexed { i, m ->
        val group = m.run.lengthGroup ?: return@mapIndexed RunAdjustment.NONE
        val extent = extents.getOrNull(index = group) ?: return@mapIndexed RunAdjustment.NONE
        val spec = node.lengthGroups[group]
        val natural = extent.endX - extent.startX
        when (spec.adjust) {
            LengthAdjust.SPACING -> {
                val gaps = extent.count - 1
                if (gaps <= 0 || i == extent.lastIndex) {
                    RunAdjustment.NONE
                } else {
                    RunAdjustment(extraAdvance = (spec.targetLength - natural) / gaps, scaleX = 1f)
                }
            }

            LengthAdjust.SPACING_AND_GLYPHS -> {
                if (natural <= 0f) {
                    RunAdjustment.NONE
                } else {
                    RunAdjustment(extraAdvance = 0f, scaleX = spec.targetLength / natural)
                }
            }
        }
    }
}

/**
 * Running pen state for [layoutText]: contains the only mutation in the
 * layout pass. Holds the pen position and the open list of chunks; each
 * [place] appends one measured run, opening a fresh chunk on the first
 * run or any absolute `x` or `y`. [finish] folds each chunk's anchor
 * shift from its first run's `text-anchor`.
 *
 * Exists so the pen-walk mutation is confined to private members rather
 * than closed-over `var`s in [layoutText] (no-closure house rule;
 * mirrors `PenCarry` in `projection/internal/domain/TextFlattening.kt` and
 * `BoundsAccumulator` in `PathBounds.kt`).
 */
private class PenAccumulator(
    start: Point,
) {
    private var penX = start.x
    private var penY = start.y
    private val chunks = mutableListOf<MutableList<PlacedRun>>()

    /**
     * Position one [measured] run in the running pen state, appending a
     * [PlacedRun] to the current chunk (or opening a new chunk if the run carries
     * an absolute `x` or `y`).
     *
     * The run is placed at `penY − run.baselineShift + baselineOffset`: SVG Y
     * grows downward, so the upward-positive shift subtracts from the pen's Y
     * coordinate, while the dominant/alignment-baseline offset
     * (see [baselineOffsetFor]) adds — a named baseline ABOVE the alphabetic
     * one pushes the glyphs DOWN so that baseline lands on the pen. The
     * running [penY] field is NOT modified by either — the offsets apply
     * only to the placed run and do not propagate to subsequent runs.
     *
     * Horizontal advance folds the run's `textLength` correction: the natural width scales by
     * [RunAdjustment.scaleX] and
     * [RunAdjustment.extraAdvance] appends the spacing share.
     *
     * @param measured the text run to place.
     * @param adjustment the run's pre-resolved `textLength` correction.
     */
    fun place(
        measured: MeasuredRun,
        adjustment: RunAdjustment,
    ) {
        val run = measured.run
        val startsChunk = chunks.isEmpty() || run.x != null || run.y != null
        run.x?.let { penX = it }
        run.y?.let { penY = it }
        penX += run.dx
        penY += run.dy
        if (startsChunk) {
            chunks += mutableListOf<PlacedRun>()
        }
        val baseline = penY - run.baselineShift + baselineOffsetFor(style = run.style, line = measured.line)
        val placed =
            PlacedRun(
                run = run,
                line = measured.line,
                penX = penX,
                penY = baseline,
                scaleX = adjustment.scaleX,
                pathGlyphs = measured.pathGlyphs,
            )
        chunks.last() += placed
        penX += placed.advance + adjustment.extraAdvance
    }

    /**
     * Fold each chunk's anchor shift from its first run's `text-anchor` and
     * `direction`, then return the completed [TextLayout].
     *
     * **RTL sign flip:** in SVG the `text-anchor` reference edge is direction-
     * relative. For LTR text, START is the left edge (shift 0) and END is the
     * right edge (shift −w). For RTL text the reference edge inverts: START
     * is the right edge (shift −w, so the whole cluster sits left of the anchor
     * x) and END is the left edge (shift 0). MIDDLE is unchanged in both
     * directions. The flip is applied by swapping the shifts for START and END
     * when `direction == RTL`.
     */
    fun finish(): TextLayout =
        TextLayout(
            chunks =
                chunks.map { chunk ->
                    val first = chunk.first()
                    val last = chunk.last()
                    val width = last.penX + last.advance - first.penX
                    val direction = first.run.style.direction
                    val anchorShift =
                        when (direction) {
                            Direction.LTR -> {
                                when (first.run.style.textAnchor) {
                                    TextAnchor.START -> 0f
                                    TextAnchor.MIDDLE -> -width / 2f
                                    TextAnchor.END -> -width
                                }
                            }

                            Direction.RTL -> {
                                when (first.run.style.textAnchor) {
                                    TextAnchor.START -> -width
                                    TextAnchor.MIDDLE -> -width / 2f
                                    TextAnchor.END -> 0f
                                }
                            }
                        }
                    TextChunk(runs = chunk.toList(), anchorShift = anchorShift)
                },
        )
}

/**
 * Approximate the dominant/alignment-baseline offset for one run: the amount to ADD to the pen's
 * `y` (SVG Y grows downward) so the
 * run's effective baseline lands on the pen.
 *
 * `alignment-baseline` other than its `baseline` initial wins for the run;
 * otherwise `dominant-baseline` applies (its `auto` initial = alphabetic in
 * horizontal writing = offset `0`, the earlier behaviour).
 *
 * Compose exposes no font baseline table, so the named baselines are
 * DOCUMENTED APPROXIMATIONS from the measured line's
 * [MeasuredLine.baselineAscent] and [MeasuredLine.baselineDescent];
 * `hanging` ≈ 80% of ascent above alphabetic, `mathematical` ≈ 50% of
 * ascent, `middle` ≈ half the x-height with x-height ≈ half the font size,
 * `central` = the line's centre, the edge baselines = the line's
 * edges. `ideographic` approximates the em-box bottom by normalizing the
 * descent to the font size; a zero-height box gives zero offset. Floors in
 * `expected.toml` are pinned at what these achieve.
 */
private fun baselineOffsetFor(
    style: ResolvedTextStyle,
    line: MeasuredLine,
): Float =
    when (style.alignmentBaseline) {
        AlignmentBaseline.BASELINE ->
            dominantBaselineOffset(
                baseline = style.dominantBaseline,
                fontSize = style.fontSize,
                line = line,
            )

        AlignmentBaseline.ALPHABETIC -> 0f

        AlignmentBaseline.BEFORE_EDGE, AlignmentBaseline.TEXT_BEFORE_EDGE -> line.baselineAscent

        AlignmentBaseline.AFTER_EDGE, AlignmentBaseline.TEXT_AFTER_EDGE -> -line.baselineDescent

        AlignmentBaseline.IDEOGRAPHIC ->
            ideographicOffset(
                fontSize = style.fontSize,
                ascent = line.baselineAscent,
                descent = line.baselineDescent,
            )

        AlignmentBaseline.MIDDLE -> style.fontSize * X_HEIGHT_FRACTION / 2f

        AlignmentBaseline.CENTRAL -> (line.baselineAscent - line.baselineDescent) / 2f

        AlignmentBaseline.HANGING -> line.baselineAscent * HANGING_ASCENT_FRACTION

        AlignmentBaseline.MATHEMATICAL -> line.baselineAscent * MATHEMATICAL_ASCENT_FRACTION
    }

/** The `dominant-baseline` arm of [baselineOffsetFor] — same approximations. */
private fun dominantBaselineOffset(
    baseline: DominantBaseline,
    fontSize: Float,
    line: MeasuredLine,
): Float =
    when (baseline) {
        DominantBaseline.AUTO,
        DominantBaseline.ALPHABETIC,
        DominantBaseline.USE_SCRIPT,
        DominantBaseline.NO_CHANGE,
        DominantBaseline.RESET_SIZE,
        -> 0f

        DominantBaseline.IDEOGRAPHIC ->
            ideographicOffset(
                fontSize = fontSize,
                ascent = line.baselineAscent,
                descent = line.baselineDescent,
            )

        DominantBaseline.TEXT_AFTER_EDGE -> -line.baselineDescent

        DominantBaseline.HANGING -> line.baselineAscent * HANGING_ASCENT_FRACTION

        DominantBaseline.MATHEMATICAL -> line.baselineAscent * MATHEMATICAL_ASCENT_FRACTION

        DominantBaseline.CENTRAL -> (line.baselineAscent - line.baselineDescent) / 2f

        DominantBaseline.MIDDLE -> fontSize * X_HEIGHT_FRACTION / 2f

        DominantBaseline.TEXT_BEFORE_EDGE -> line.baselineAscent
    }

/** Synthesize the em-box bottom from layout metrics when no BASE table is available. */
private fun ideographicOffset(
    fontSize: Float,
    ascent: Float,
    descent: Float,
): Float =
    if (ascent + descent == 0f) {
        0f
    } else {
        -fontSize * descent / (ascent + descent)
    }

/** x-height ≈ half the font size (no font metrics table on Compose). */
private const val X_HEIGHT_FRACTION = 0.5f

/** The hanging baseline sits ≈ 80% of the ascent above the alphabetic one. */
private const val HANGING_ASCENT_FRACTION = 0.8f

/** The mathematical baseline sits ≈ 50% of the ascent above the alphabetic one. */
private const val MATHEMATICAL_ASCENT_FRACTION = 0.5f
