package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.unit.TextUnit
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.projection.graphemes
import com.parsleyj.vektor.document.style.TextAnchor

// VERTICAL text layout: per-glyph block-axis stacking for
// `writing-mode: vertical-*`. The horizontal pen walk lives in
// TextLayoutHorizontal.kt; textPath placement in TextPathLayout.kt.

/**
 * One glyph placed in a VERTICAL text column: its column
 * centre [x], the pen [y] at the glyph's block-start edge, the glyph
 * text with its measured line, whether it draws [upright]
 * (CJK-class) or rotated 90° clockwise (Latin-class), and the run it
 * came from (fill/visibility at draw time).
 */
internal data class VerticalPlacedGlyph(
    val run: ResolvedTextRun,
    val line: MeasuredLine,
    val x: Float,
    val y: Float,
    val upright: Boolean,
) {
    /** How far the pen moves down the column: one em for an upright glyph, else its width. */
    internal val advance: Float =
        if (upright) {
            run.style.fontSize
        } else {
            line.advance
        }
}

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
 * Lay out a vertical-writing-mode [TextLike] — PURE,
 * mirroring [layoutText]. The pen advances DOWN the block axis from the
 * element anchor: each glyph is measured individually; CJK-class glyphs
 * stack upright with a 1-em advance, everything else rotates 90°
 * clockwise and advances by its measured horizontal width. A run's
 * absolute `y` resets the pen and `x` moves the column, and each opens a
 * new anchor chunk; `dx`/`dy` shift. `text-anchor` shifts each chunk along the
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
    measurer: LineMeasurer,
    fontResolver: FontResolver? = null,
): List<VerticalTextChunk> {
    val accumulator = VerticalPenAccumulator(start = node.anchor)
    for (run in node.runs) {
        accumulator.startRun(run = run)
        for (grapheme in graphemes(text = run.content)) {
            val upright = isUprightInVerticalText(ch = grapheme.first())
            val style = run.style.toComposeTextStyle(fontResolver = fontResolver)
            val line =
                measurer.measure(
                    text = run.style.toComposeAnnotatedString(content = grapheme),
                    style =
                        if (upright) {
                            // The spacing would run across the column and push the letter off it.
                            style.copy(letterSpacing = TextUnit.Unspecified)
                        } else {
                            style
                        },
                    direction = run.style.direction,
                )
            accumulator.place(run = run, line = line, upright = upright)
        }
    }
    return accumulator.finish()
}

/**
 * Running pen state for [layoutVerticalText] — the vertical mirror of
 * `PenAccumulator` (see `TextLayoutHorizontal.kt`), confining the walk's
 * mutation to private members (no-closure house rule).
 */
private class VerticalPenAccumulator(
    start: Point,
) {
    private var penX = start.x
    private var penY = start.y
    private val chunks = mutableListOf<MutableList<VerticalPlacedGlyph>>()

    /** Apply [run]'s pen controls (x column move, y reset, each of them a new chunk, dx/dy shifts). */
    fun startRun(run: ResolvedTextRun) {
        val startsChunk = chunks.isEmpty() || run.x != null || run.y != null
        run.x?.let { penX = it }
        run.y?.let { penY = it }
        penX += run.dx
        penY += run.dy
        if (startsChunk) {
            chunks += mutableListOf<VerticalPlacedGlyph>()
        }
    }

    /** Stack one measured glyph: [upright] CJK advances 1 em, rotated Latin by its width. */
    fun place(
        run: ResolvedTextRun,
        line: MeasuredLine,
        upright: Boolean,
    ) {
        if (chunks.isEmpty()) {
            chunks += mutableListOf<VerticalPlacedGlyph>()
        }
        val placed = VerticalPlacedGlyph(run = run, line = line, x = penX, y = penY, upright = upright)
        chunks.last() += placed
        penY += placed.advance
    }

    /** Fold each chunk's block-axis anchor shift and return the layout. */
    fun finish(): List<VerticalTextChunk> =
        chunks.filter { it.isNotEmpty() }.map { chunk ->
            val first = chunk.first()
            val last = chunk.last()
            val height = last.y + last.advance - first.y
            val anchorShift =
                when (first.run.style.textAnchor) {
                    TextAnchor.START -> 0f
                    TextAnchor.MIDDLE -> -height / 2f
                    TextAnchor.END -> -height
                }
            VerticalTextChunk(glyphs = chunk.toList(), anchorShift = anchorShift)
        }

    private companion object
}

/**
 * CSS `text-orientation: mixed` approximation: CJK and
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
