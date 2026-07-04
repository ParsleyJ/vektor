package com.parsleyj.vektor.render

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.path.frameAtLength
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.AlignmentBaseline
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TextDecoration
import kotlin.math.atan2
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.style.TextDecoration as ComposeTextDecoration
import androidx.compose.ui.text.style.TextDirection as ComposeTextDirection

/**
 * One measured+positioned run: where (SVG pen space, pre-CTM) and what
 * to draw.
 *
 * @property penX pen x at the run's start, BEFORE the chunk's
 *   [TextChunk.anchorShift] is added (anchoring is folded once at draw).
 * @property penY pen y, which is the SVG BASELINE (not the glyph
 *   top-left) — a draw step gets the top-left as
 *   `penY − [TextLayoutResult.firstBaseline]`.
 * @property scaleX horizontal glyph scale from a
 *   `lengthAdjust="spacingAndGlyphs"` group (issue #200): the draw step
 *   scales the run about its pen point `(penX + anchorShift, penY)` and
 *   the pen advance already accounts for it. `1` (the default) = natural.
 */
internal data class PlacedRun(
    val run: ResolvedTextRun,
    val layout: TextLayoutResult,
    val penX: Float,
    val penY: Float,
    val scaleX: Float = 1f,
)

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
 * DrawScope, no canvas, no shared mutable state.
 *
 * Layout model: a PEN starts at the element anchor; each run may reset
 * it absolutely (`x`/`y`, starting a new anchor CHUNK) and shift it
 * relatively (`dx`/`dy`), then advances by its measured width. Each
 * chunk carries the whole-chunk x-shift resolved from its FIRST run's
 * `text-anchor` (START 0, MIDDLE −w/2, END −w) — note this reads the
 * run's own [ResolvedTextStyle.textAnchor], NOT [TextLike.textAnchor].
 * SVG's `y` is the BASELINE, so each placed run keeps its baseline
 * [PlacedRun.penY]; the draw step subtracts [TextLayoutResult.firstBaseline].
 *
 * Measurement passes an explicit `Density(1f)` ([MEASURE_DENSITY]) —
 * SVG user units are the drawing units; any device scale arrives
 * through the canvas transform, never through font scaling.
 */
internal fun layoutText(
    node: TextLike,
    measurer: TextMeasurer,
): TextLayout {
    val measured =
        node.runs.map { run ->
            MeasuredRun(
                run,
                measurer.measure(
                    text = run.style.toComposeAnnotatedString(run.content),
                    style = run.style.toComposeTextStyle(),
                    softWrap = false,
                    density = MEASURE_DENSITY,
                    layoutDirection = directionToLayout(run.style.direction),
                ),
            )
        }
    val adjustments = resolveLengthAdjustments(node, measured)
    return PenAccumulator(node.anchor)
        .also { accumulator ->
            measured.forEachIndexed { i, m ->
                accumulator.place(m.run, m.layout, adjustments[i])
            }
        }.finish()
}

/** One run with its pre-measured Compose layout, paired once in [layoutText]. */
private data class MeasuredRun(
    val run: ResolvedTextRun,
    val layout: TextLayoutResult,
)

/**
 * A run's `textLength` correction (issue #200), resolved BEFORE the pen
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
 * Resolve the per-run `textLength` corrections for [node] (issue #200).
 *
 * A dry pen walk (x only — `textLength` is a horizontal correction)
 * replays absolute-`x` resets, `dx` shifts and natural advances to find
 * each group's natural extent `endX − startX`; the delta vs the group's
 * [TextLengthGroup.targetLength] then becomes per-run corrections:
 *
 * - [LengthAdjust.SPACING]: the delta splits evenly over the group's
 *   `count − 1` inter-glyph gaps (per-character runs = one glyph each) as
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
    if (node.lengthGroups.isEmpty()) return List(measured.size) { RunAdjustment.NONE }
    val extents = arrayOfNulls<GroupExtent>(node.lengthGroups.size)
    var penX = node.anchor.x
    measured.forEachIndexed { i, m ->
        m.run.x?.let { penX = it }
        penX += m.run.dx
        val width =
            m.layout.size.width
                .toFloat()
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
        val extent = extents.getOrNull(group) ?: return@mapIndexed RunAdjustment.NONE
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
 * run or any absolute `x` reset. [finish] folds each chunk's anchor
 * shift from its first run's `text-anchor`.
 *
 * Exists so the pen-walk mutation is confined to private members rather
 * than closed-over `var`s in [layoutText] (no-closure house rule;
 * mirrors `PenCarry` in `ProjectGeometry.kt` and `BoundsAccumulator`
 * in `PathBounds.kt`).
 */
private class PenAccumulator(
    start: Point,
) {
    private var penX = start.x
    private var penY = start.y
    private val chunks = mutableListOf<MutableList<PlacedRun>>()

    /**
     * Measure and position one [run] in the running pen state, appending a
     * [PlacedRun] to the current chunk (or opening a new chunk if [run] carries
     * an absolute `x` reset).
     *
     * The run is placed at `penY − run.baselineShift + baselineOffset`: SVG Y
     * grows downward, so the upward-positive shift subtracts from the pen's Y
     * coordinate, while the dominant/alignment-baseline offset (issue #195,
     * see [baselineOffsetFor]) adds — a named baseline ABOVE the alphabetic
     * one pushes the glyphs DOWN so that baseline lands on the pen. The
     * running [penY] field is NOT modified by either — the offsets apply
     * only to the placed run and do not propagate to subsequent runs.
     *
     * Horizontal advance folds the run's `textLength` correction (issue
     * #200): the natural width scales by [RunAdjustment.scaleX] and
     * [RunAdjustment.extraAdvance] appends the spacing share.
     *
     * @param run the resolved text run to place.
     * @param layout the pre-measured Compose layout result for [run].
     * @param adjustment the run's pre-resolved `textLength` correction.
     */
    fun place(
        run: ResolvedTextRun,
        layout: TextLayoutResult,
        adjustment: RunAdjustment,
    ) {
        val startsChunk = chunks.isEmpty() || run.x != null
        run.x?.let { penX = it }
        run.y?.let { penY = it }
        penX += run.dx
        penY += run.dy
        if (startsChunk) chunks += mutableListOf<PlacedRun>()
        val baselineOffset = baselineOffsetFor(run.style, layout)
        chunks.last() += PlacedRun(run, layout, penX, penY - run.baselineShift + baselineOffset, adjustment.scaleX)
        penX += layout.size.width.toFloat() * adjustment.scaleX + adjustment.extraAdvance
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
            chunks.map { chunk ->
                val first = chunk.first()
                val last = chunk.last()
                val width =
                    (
                        last.penX +
                            last.layout.size.width
                                .toFloat() * last.scaleX
                    ) - first.penX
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
                TextChunk(chunk.toList(), anchorShift)
            },
        )
}

/**
 * Approximate the dominant/alignment-baseline offset for one run (issue
 * #195): the amount to ADD to the pen's `y` (SVG Y grows downward) so the
 * run's effective baseline lands on the pen.
 *
 * `alignment-baseline` other than its `baseline` initial wins for the run;
 * otherwise `dominant-baseline` applies (its `auto` initial = alphabetic in
 * horizontal writing = offset `0`, the pre-#195 behaviour).
 *
 * Compose exposes no font baseline table, so the named baselines are
 * DOCUMENTED APPROXIMATIONS from the measured layout box:
 * ascent = [TextLayoutResult.firstBaseline], descent = height − ascent;
 * `hanging` ≈ 80% of ascent above alphabetic, `mathematical` ≈ 50% of
 * ascent, `middle` ≈ half the x-height with x-height ≈ half the font size,
 * `central` = the layout-box centre, the edge baselines = the layout-box
 * edges. Floors in `expected.toml` are pinned at what these achieve.
 */
private fun baselineOffsetFor(
    style: ResolvedTextStyle,
    layout: TextLayoutResult,
): Float {
    val ascent = layout.firstBaseline
    val descent = layout.size.height.toFloat() - ascent
    return when (style.alignmentBaseline) {
        AlignmentBaseline.BASELINE -> dominantBaselineOffset(style.dominantBaseline, style.fontSize, ascent, descent)
        AlignmentBaseline.ALPHABETIC -> 0f
        AlignmentBaseline.BEFORE_EDGE, AlignmentBaseline.TEXT_BEFORE_EDGE -> ascent
        AlignmentBaseline.AFTER_EDGE, AlignmentBaseline.TEXT_AFTER_EDGE, AlignmentBaseline.IDEOGRAPHIC -> -descent
        AlignmentBaseline.MIDDLE -> style.fontSize * X_HEIGHT_FRACTION / 2f
        AlignmentBaseline.CENTRAL -> (ascent - descent) / 2f
        AlignmentBaseline.HANGING -> ascent * HANGING_ASCENT_FRACTION
        AlignmentBaseline.MATHEMATICAL -> ascent * MATHEMATICAL_ASCENT_FRACTION
    }
}

/** The `dominant-baseline` arm of [baselineOffsetFor] — same approximations. */
private fun dominantBaselineOffset(
    baseline: DominantBaseline,
    fontSize: Float,
    ascent: Float,
    descent: Float,
): Float =
    when (baseline) {
        DominantBaseline.AUTO,
        DominantBaseline.ALPHABETIC,
        DominantBaseline.USE_SCRIPT,
        DominantBaseline.NO_CHANGE,
        DominantBaseline.RESET_SIZE,
        -> 0f

        DominantBaseline.IDEOGRAPHIC, DominantBaseline.TEXT_AFTER_EDGE -> -descent

        DominantBaseline.HANGING -> ascent * HANGING_ASCENT_FRACTION

        DominantBaseline.MATHEMATICAL -> ascent * MATHEMATICAL_ASCENT_FRACTION

        DominantBaseline.CENTRAL -> (ascent - descent) / 2f

        DominantBaseline.MIDDLE -> fontSize * X_HEIGHT_FRACTION / 2f

        DominantBaseline.TEXT_BEFORE_EDGE -> ascent
    }

/** x-height ≈ half the font size (no font metrics table on Compose). */
private const val X_HEIGHT_FRACTION = 0.5f

/** The hanging baseline sits ≈ 80% of the ascent above the alphabetic one. */
private const val HANGING_ASCENT_FRACTION = 0.8f

/** The mathematical baseline sits ≈ 50% of the ascent above the alphabetic one. */
private const val MATHEMATICAL_ASCENT_FRACTION = 0.5f

/**
 * Lower a run style to a Compose [TextStyle]. Font sizes are in SP
 * only nominally — measurement always passes `Density(1f)`, so one sp
 * IS one user unit. Family names map onto the CSS generic families;
 * any other name falls back to the platform default (by-name lookup
 * needs platform font APIs — not currently supported).
 *
 * `letterSpacing` is forwarded as `.sp` at the measure density (1 user
 * unit == 1 sp), so the spacing is absorbed into the whole-run advance
 * without a per-glyph loop.
 *
 * **Gotcha — trailing spacing:** Compose appends the spacing after EVERY
 * glyph, including the LAST one in the run. The measured run width is
 * therefore wider than the actual ink by one `letterSpacing` unit.
 * This shifts MIDDLE/END-anchored chunks and inflates the core text
 * bounding-box estimate; the `filter-bbox` fixture is skipped for this
 * reason (known limitation).
 */
internal fun ResolvedTextStyle.toComposeTextStyle(): TextStyle =
    TextStyle(
        fontSize = fontSize.sp,
        fontWeight = FontWeight(fontWeight),
        fontStyle =
            when (fontStyle) {
                FontStyle.NORMAL -> ComposeFontStyle.Normal
                FontStyle.ITALIC -> ComposeFontStyle.Italic
            },
        fontFamily =
            when (fontFamily?.lowercase()) {
                null -> FontFamily.Default
                "serif" -> FontFamily.Serif
                "sans-serif" -> FontFamily.SansSerif
                "monospace" -> FontFamily.Monospace
                "cursive" -> FontFamily.Cursive
                else -> FontFamily.Default
            },
        textDecoration = toComposeTextDecoration(textDecoration),
        letterSpacing = letterSpacing.sp,
        // best-effort: CMP exposes no per-run bidi override
        textDirection = directionToTextDirection(direction),
    )

/**
 * Build the [AnnotatedString] for a run, applying `word-spacing` as a
 * per-space `SpanStyle` letter-spacing bump over each ` ` (U+0020) code point.
 *
 * Unlike `letter-spacing` (forwarded once via [toComposeTextStyle] for the whole
 * run), `word-spacing` must widen ONLY the gaps at space characters, so it is
 * expressed as spans covering the individual space code points rather than a
 * single run-wide `TextStyle.letterSpacing`.
 *
 * Fast path: when `wordSpacing == 0f` (the common case), a plain [AnnotatedString]
 * is returned without any spans. Otherwise, every U+0020 in [content] gets a
 * [SpanStyle] whose `letterSpacing` equals the `wordSpacing` value in `.sp` (1 sp
 * == 1 user unit at [MEASURE_DENSITY]).
 *
 * **Gotcha — trailing-space inclusion:** the span covers the space glyph itself,
 * so a trailing space in [content] carries the bump too, inflating the measured
 * run width by one `wordSpacing` unit beyond the final visible ink — the same
 * anchor/bbox skew the `letterSpacing` trailing-gotcha describes.
 */
private fun ResolvedTextStyle.toComposeAnnotatedString(content: String): AnnotatedString {
    if (wordSpacing == 0f) return AnnotatedString(content)
    return buildAnnotatedString {
        append(content)
        content.forEachIndexed { i, ch ->
            if (ch == ' ') addStyle(SpanStyle(letterSpacing = wordSpacing.sp), i, i + 1)
        }
    }
}

/**
 * Map a [TextDecoration] onto the Compose [ComposeTextDecoration] for the
 * lines the Compose text system natively supports.
 *
 * Maps [TextDecoration.underline] → [ComposeTextDecoration.Underline] and
 * [TextDecoration.lineThrough] → [ComposeTextDecoration.LineThrough].
 * Returns [ComposeTextDecoration.None] when neither bit is set.
 *
 * **Gotcha — overline:** [TextDecoration.overline] is NOT a
 * [ComposeTextDecoration] variant (Compose has no native overline decoration).
 * It is drawn manually by the renderer via [drawOverline] AFTER each run's
 * [drawText] call; this function intentionally ignores the overline bit.
 */
private fun toComposeTextDecoration(decoration: TextDecoration): ComposeTextDecoration {
    val decorations =
        buildList {
            if (decoration.underline) add(ComposeTextDecoration.Underline)
            if (decoration.lineThrough) add(ComposeTextDecoration.LineThrough)
        }
    return when (decorations.size) {
        0 -> ComposeTextDecoration.None
        1 -> decorations.first()
        else -> ComposeTextDecoration.combine(decorations)
    }
}

/** SVG user units ARE the layout units — see [layoutText]. */
internal val MEASURE_DENSITY: Density = Density(1f)

/** Map a [Direction] to the Compose [LayoutDirection] for the `measure` call. */
internal fun directionToLayout(d: Direction): LayoutDirection =
    when (d) {
        Direction.LTR -> LayoutDirection.Ltr
        Direction.RTL -> LayoutDirection.Rtl
    }

/**
 * Map a [Direction] to the Compose [ComposeTextDirection] for the paragraph-
 * level text direction in [TextStyle]. This sets the paragraph base direction
 * so the Unicode bidi algorithm runs with the correct default; it is also the
 * best-effort approximation for `unicode-bidi: bidi-override` (Compose has no
 * per-run embedding-level override API).
 */
private fun directionToTextDirection(d: Direction): ComposeTextDirection =
    when (d) {
        Direction.LTR -> ComposeTextDirection.Ltr
        Direction.RTL -> ComposeTextDirection.Rtl
    }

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
 * DrawScope, no canvas, no shared mutable state, mirroring [layoutText].
 *
 * Walks [run]'s content one grapheme at a time, advancing the along-path
 * distance by each glyph's measured width from [placement]'s start offset, and
 * samples the path frame (`PathData.frameAtLength`, TXT-7) at each step to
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
): List<PathPlacedGlyph> {
    val total = placement.path.length()
    if (total <= 0f) return emptyList()
    val rawOffset =
        when (placement.startOffset.unit) {
            LengthUnit.PERCENT -> {
                placement.startOffset.value / 100f * total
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
    val fullLayout =
        measurer.measure(
            text = run.style.toComposeAnnotatedString(run.content),
            style = run.style.toComposeTextStyle(),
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
                style = run.style.toComposeTextStyle(),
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
 * (mirrors [PenAccumulator] and `BoundsAccumulator`).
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

/**
 * One glyph placed in a VERTICAL text column (issue #205): its column
 * centre [x], the pen [y] at the glyph's block-start edge, the glyph
 * text with its pre-measured layout, whether it draws [upright]
 * (CJK-class) or rotated 90° clockwise (Latin-class), and the run it
 * came from (fill/visibility at draw time).
 */
internal data class VerticalPlacedGlyph(
    val run: ResolvedTextRun,
    val layout: TextLayoutResult,
    val x: Float,
    val y: Float,
    val upright: Boolean,
)

/**
 * One vertical anchor chunk: its glyphs and the y-shift resolved from
 * the first run's `text-anchor` along the BLOCK axis (START 0,
 * MIDDLE −h/2, END −h).
 */
internal data class VerticalTextChunk(
    val glyphs: List<VerticalPlacedGlyph>,
    val anchorShift: Float,
)

/**
 * Lay out a vertical-writing-mode [TextLike] (issue #205) — PURE,
 * mirroring [layoutText]. The pen advances DOWN the block axis from the
 * element anchor: each glyph is measured individually; CJK-class glyphs
 * stack upright with a 1-em advance, everything else rotates 90°
 * clockwise and advances by its measured horizontal width. A run's
 * absolute `y` resets the pen (opening a new anchor chunk); `x` moves
 * the column; `dx`/`dy` shift. `text-anchor` shifts each chunk along the
 * block axis (START/MIDDLE/END → 0/−h/2/−h) — vertical text has no RTL
 * inline flip.
 *
 * Stage-1 scope (documented): `vertical-rl` and `vertical-lr` lay out
 * identically (multi-column flow direction differs only across multiple
 * columns, which the resvg fixtures do not exercise); `textLength`
 * groups and baseline offsets are not applied in vertical mode.
 */
internal fun layoutVerticalText(
    node: TextLike,
    measurer: TextMeasurer,
): List<VerticalTextChunk> {
    val accumulator = VerticalPenAccumulator(node.anchor)
    for (run in node.runs) {
        accumulator.startRun(run)
        for (ch in run.content) {
            val glyph = ch.toString()
            val layout =
                measurer.measure(
                    text = run.style.toComposeAnnotatedString(glyph),
                    style = run.style.toComposeTextStyle(),
                    softWrap = false,
                    density = MEASURE_DENSITY,
                    layoutDirection = directionToLayout(run.style.direction),
                )
            accumulator.place(run, glyph, layout)
        }
    }
    return accumulator.finish()
}

/**
 * Running pen state for [layoutVerticalText] — the vertical mirror of
 * [PenAccumulator], confining the walk's mutation to private members
 * (no-closure house rule).
 */
private class VerticalPenAccumulator(
    start: Point,
) {
    private var penX = start.x
    private var penY = start.y
    private val chunks = mutableListOf<MutableList<VerticalPlacedGlyph>>()

    /** Apply [run]'s pen controls (x column move, y reset = new chunk, dx/dy shifts). */
    fun startRun(run: ResolvedTextRun) {
        val startsChunk = chunks.isEmpty() || run.y != null
        run.x?.let { penX = it }
        run.y?.let { penY = it }
        penX += run.dx
        penY += run.dy
        if (startsChunk) chunks += mutableListOf<VerticalPlacedGlyph>()
    }

    /** Stack one measured [glyph]: upright CJK advances 1 em, rotated Latin by its width. */
    fun place(
        run: ResolvedTextRun,
        glyph: String,
        layout: TextLayoutResult,
    ) {
        if (chunks.isEmpty()) chunks += mutableListOf<VerticalPlacedGlyph>()
        val upright = isUprightInVerticalText(glyph[0])
        chunks.last() += VerticalPlacedGlyph(run, layout, penX, penY, upright)
        penY +=
            if (upright) {
                run.style.fontSize
            } else {
                layout.size.width.toFloat()
            }
    }

    /** Fold each chunk's block-axis anchor shift and return the layout. */
    fun finish(): List<VerticalTextChunk> =
        chunks.filter { it.isNotEmpty() }.map { chunk ->
            val first = chunk.first()
            val last = chunk.last()
            val lastAdvance =
                if (last.upright) {
                    last.run.style.fontSize
                } else {
                    last.layout.size.width
                        .toFloat()
                }
            val height = (last.y + lastAdvance) - first.y
            val anchorShift =
                when (first.run.style.textAnchor) {
                    TextAnchor.START -> 0f
                    TextAnchor.MIDDLE -> -height / 2f
                    TextAnchor.END -> -height
                }
            VerticalTextChunk(chunk.toList(), anchorShift)
        }

    private companion object
}

/**
 * CSS `text-orientation: mixed` approximation (issue #205): CJK and
 * other East-Asian-wide characters stay upright in vertical text;
 * everything else (Latin, digits, most punctuation) rotates 90°.
 */
private fun isUprightInVerticalText(ch: Char): Boolean {
    val code = ch.code
    return code in 0x1100..0x11FF || // Hangul Jamo
        code in 0x2E80..0x303F || // CJK radicals, Kangxi, CJK punctuation
        code in 0x3040..0x30FF || // Hiragana, Katakana
        code in 0x3130..0x318F || // Hangul compatibility Jamo
        code in 0x31F0..0x9FFF || // Katakana ext, CJK unified
        code in 0xAC00..0xD7AF || // Hangul syllables
        code in 0xF900..0xFAFF || // CJK compatibility ideographs
        code in 0xFF00..0xFF60 // fullwidth forms
}
