package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.TextAnchor

// VERTICAL text layout (issue #271): per-glyph block-axis stacking for
// `writing-mode: vertical-*` (issue #205). The horizontal pen walk lives in
// TextLayoutHorizontal.kt; textPath placement in TextPathLayout.kt.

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
    fontResolver: FontResolver? = null,
): List<VerticalTextChunk> {
    val accumulator = VerticalPenAccumulator(node.anchor)
    for (run in node.runs) {
        accumulator.startRun(run)
        for (ch in run.content) {
            val glyph = ch.toString()
            val layout =
                measurer.measure(
                    text = run.style.toComposeAnnotatedString(glyph),
                    style = run.style.toComposeTextStyle(fontResolver),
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
 * `PenAccumulator` (see `TextLayoutHorizontal.kt`), confining the walk's
 * mutation to private members (no-closure house rule).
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
        if (startsChunk) {
            chunks += mutableListOf<VerticalPlacedGlyph>()
        }
    }

    /** Stack one measured [glyph]: upright CJK advances 1 em, rotated Latin by its width. */
    fun place(
        run: ResolvedTextRun,
        glyph: String,
        layout: TextLayoutResult,
    ) {
        if (chunks.isEmpty()) {
            chunks += mutableListOf<VerticalPlacedGlyph>()
        }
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

/** Unicode block bounds (inclusive) whose glyphs stay upright in vertical text. */
private const val HANGUL_JAMO_FIRST: Int = 0x1100
private const val HANGUL_JAMO_LAST: Int = 0x11FF
private const val CJK_RADICALS_AND_PUNCTUATION_FIRST: Int = 0x2E80
private const val CJK_RADICALS_AND_PUNCTUATION_LAST: Int = 0x303F
private const val KANA_FIRST: Int = 0x3040
private const val KANA_LAST: Int = 0x30FF
private const val HANGUL_COMPAT_JAMO_FIRST: Int = 0x3130
private const val HANGUL_COMPAT_JAMO_LAST: Int = 0x318F
private const val CJK_EXTENDED_AND_UNIFIED_FIRST: Int = 0x31F0
private const val CJK_EXTENDED_AND_UNIFIED_LAST: Int = 0x9FFF
private const val HANGUL_SYLLABLES_FIRST: Int = 0xAC00
private const val HANGUL_SYLLABLES_LAST: Int = 0xD7AF
private const val CJK_COMPATIBILITY_IDEOGRAPHS_FIRST: Int = 0xF900
private const val CJK_COMPATIBILITY_IDEOGRAPHS_LAST: Int = 0xFAFF
private const val FULLWIDTH_FORMS_FIRST: Int = 0xFF00
private const val FULLWIDTH_FORMS_LAST: Int = 0xFF60

/**
 * CSS `text-orientation: mixed` approximation (issue #205): CJK and
 * other East-Asian-wide characters stay upright in vertical text;
 * everything else (Latin, digits, most punctuation) rotates 90°.
 */
private fun isUprightInVerticalText(ch: Char): Boolean {
    val code = ch.code
    return code in HANGUL_JAMO_FIRST..HANGUL_JAMO_LAST || // Hangul Jamo
        code in CJK_RADICALS_AND_PUNCTUATION_FIRST..CJK_RADICALS_AND_PUNCTUATION_LAST || // CJK radicals, Kangxi, CJK punctuation
        code in KANA_FIRST..KANA_LAST || // Hiragana, Katakana
        code in HANGUL_COMPAT_JAMO_FIRST..HANGUL_COMPAT_JAMO_LAST || // Hangul compatibility Jamo
        code in CJK_EXTENDED_AND_UNIFIED_FIRST..CJK_EXTENDED_AND_UNIFIED_LAST || // Katakana ext, CJK unified
        code in HANGUL_SYLLABLES_FIRST..HANGUL_SYLLABLES_LAST || // Hangul syllables
        code in CJK_COMPATIBILITY_IDEOGRAPHS_FIRST..CJK_COMPATIBILITY_IDEOGRAPHS_LAST || // CJK compatibility ideographs
        code in FULLWIDTH_FORMS_FIRST..FULLWIDTH_FORMS_LAST // fullwidth forms
}
