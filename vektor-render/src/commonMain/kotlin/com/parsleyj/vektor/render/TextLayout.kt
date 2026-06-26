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
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TextDecoration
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
 */
internal data class PlacedRun(
    val run: ResolvedTextRun,
    val layout: TextLayoutResult,
    val penX: Float,
    val penY: Float,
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
): TextLayout =
    PenAccumulator(node.anchor)
        .also { accumulator ->
            for (run in node.runs) {
                accumulator.place(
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
        }.finish()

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
     * The run is placed at `penY − run.baselineShift`: SVG Y grows downward,
     * so the upward-positive shift subtracts from the pen's Y coordinate. The
     * running [penY] field is NOT modified by the shift — the offset applies
     * only to the placed run and does not propagate to subsequent runs. Horizontal
     * advance ([penX]) is unaffected by the shift.
     *
     * @param run the resolved text run to place.
     * @param layout the pre-measured Compose layout result for [run].
     */
    fun place(
        run: ResolvedTextRun,
        layout: TextLayoutResult,
    ) {
        val startsChunk = chunks.isEmpty() || run.x != null
        run.x?.let { penX = it }
        run.y?.let { penY = it }
        penX += run.dx
        penY += run.dy
        if (startsChunk) chunks += mutableListOf<PlacedRun>()
        // Apply baseline-shift to the PLACED penY only — the running penY is
        // not modified so the shift does not propagate to the next run.
        // SVG Y grows downward; upward-positive shift subtracts from penY.
        // Horizontal advance (penX) is unaffected.
        chunks.last() += PlacedRun(run, layout, penX, penY - run.baselineShift)
        penX += layout.size.width.toFloat()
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
                                .toFloat()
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
 * Lower a run style to a Compose [TextStyle]. Font sizes are in SP
 * only nominally — measurement always passes `Density(1f)`, so one sp
 * IS one user unit. Family names map onto the CSS generic families;
 * any other name falls back to the platform default (by-name lookup
 * needs platform font APIs — out of v1 scope).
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
 * reason (v1 known gap).
 */
private fun ResolvedTextStyle.toComposeTextStyle(): TextStyle =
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
private val MEASURE_DENSITY: Density = Density(1f)

/** Map a [Direction] to the Compose [LayoutDirection] for the `measure` call. */
private fun directionToLayout(d: Direction): LayoutDirection =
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
