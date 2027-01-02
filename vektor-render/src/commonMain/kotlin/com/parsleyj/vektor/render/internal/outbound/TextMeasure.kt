package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.MultiParagraph
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import com.parsleyj.vektor.document.style.Direction

/**
 * How many layouts a [TextMeasurer] should keep from draw to draw. The texts of a drawing and, on
 * Skiko, one empty text for each of their styles ([halfLineGap]) take a place each. Android also
 * keeps higher-density layouts for the lines that need precise baseline metrics. As soon as one
 * place is missing, texts may be laid out again at every draw.
 */
internal const val KEPT_TEXT_LAYOUTS: Int = 16

/**
 * The headless [TextMeasurer] used when a caller does not supply one
 * (the `rasterize` path; the `Vektor` composable passes
 * `rememberTextMeasurer()` instead).
 *
 * - **Skiko targets**: constructed from the platform font-family
 *   resolver; text measures and draws headlessly.
 * - **Android**: `null` — building a resolver requires a `Context`,
 *   which a headless library call does not have. `rasterize` reports
 *   an issue and skips text; the composable path is unaffected.
 *
 * The drawable layout uses `Density(1f)` (SVG user units ARE the drawing
 * units); higher-density layouts supply Android baseline metrics when needed.
 * The measurer's own fallback density never matters.
 */
internal expect fun platformTextMeasurer(): TextMeasurer?

/**
 * Platform settings of every run's text style; `null` keeps the platform's own. Text is measured
 * in user units and scaled when it is painted, so glyph advances must not be fitted to whole units.
 */
internal expect val platformTextStyle: PlatformTextStyle?

/** Where the line begins below the top of its layout; [selection] is the box around all of its letters. */
internal expect fun lineTop(selection: Rect): Float

/**
 * Half the line gap of the font a style asks for: the text engine leaves that much above and below
 * every line in the style, also when another font supplies the letters. [emptyText] lays out an
 * empty text in the style.
 */
internal expect fun halfLineGap(emptyText: () -> TextLayoutResult): Float

/** Density used for scale-independent baseline metrics, or null when the layout metrics suffice. */
internal expect fun baselineMetricDensity(style: TextStyle): Density?

/** Where the platform puts the letter spacing. SVG wants it after each letter, and [LineMeasurer] sees to that. */
internal enum class SpacingPlace {
    AFTER_LETTERS,

    /** One half on each side of a letter. */
    AROUND_LETTERS,

    /** As [AROUND_LETTERS], but without the outer half of the first and of the last letter of a line. */
    INSIDE_LINE,
}

internal expect val spacingPlace: SpacingPlace

/**
 * A text laid out on one line, with the metrics it is placed by, in user units. The size of
 * [layout] cannot serve: its width is rounded up to a whole unit and its height to the nearest one.
 *
 * With a negative word spacing the width of a text that ends in a space is not exact on Skiko, and a
 * text with a line break, which only a document from the builder can have, is as wide as its widest
 * line.
 *
 * @property layout the text's layout, for drawing.
 * @property left where the text's [advance] begins in the layout box, which can be left of it. A
 *   right-to-left text stands at the right of the box, whose width is rounded up.
 * @property advance width of the text, spaces at its end included.
 * @property ascent distance from the line's top to the baseline its glyphs are painted on, half of
 *   the font's line gap included; a whole number on Android. On Skiko it is not rounded, but the
 *   engine paints at the nearest whole unit.
 * @property descent distance from that baseline to the line's bottom, the other half of the line gap
 *   included; a whole number on Android.
 */
internal class MeasuredLine(
    internal val layout: TextLayoutResult,
    internal val left: Float,
    internal val advance: Float,
    internal val ascent: Float,
    internal val descent: Float,
    measureBaseline: () -> TextLayoutResult?,
) {
    private val baselineMetrics: TextLayoutResult? by lazy(
        mode = LazyThreadSafetyMode.NONE,
        initializer = measureBaseline,
    )

    /** Line ascent for named baselines and vertical placement, precise on Android. */
    internal val baselineAscent: Float get() =
        baselineMetrics?.let { it.firstBaseline / it.layoutInput.density.density }
            ?: ascent

    /** Line descent for named baselines and vertical placement, precise on Android. */
    internal val baselineDescent: Float get() =
        baselineMetrics?.let { (it.size.height - it.firstBaseline) / it.layoutInput.density.density } ?: descent
}

/**
 * Measures the texts of one draw pass; like [PathTranslator], it is never shared between passes.
 *
 * A [TextMeasurer] hands out the layout of a repeated text again. This class then hands out the
 * metrics again too, because reading them from the text engine costs about as much as drawing. On
 * Skiko it also lays out an empty text for each style, which takes a place of its own among the
 * [KEPT_TEXT_LAYOUTS] of the [TextMeasurer]. Android lays out a higher-density copy only when
 * precise baseline metrics are read; that result is retained by the measured line.
 */
internal class LineMeasurer(
    private val measurer: TextMeasurer,
) {
    private val kept = mutableMapOf<MultiParagraph, MeasuredLine>()
    private val halfLineGaps = mutableMapOf<TextStyle, Float>()

    /** Lay out [text] on one line; called under the renderer's text lock. */
    internal fun measure(
        text: AnnotatedString,
        style: TextStyle,
        direction: Direction,
    ): MeasuredLine {
        val layout = layOut(text = text, style = style, direction = direction)
        val known = kept[layout.multiParagraph]
        if (known != null) {
            return known
        }
        if (kept.size == KEPT_TEXT_LAYOUTS) {
            kept.clear()
        }
        val halfLineGap =
            halfLineGaps.getOrPut(key = style) {
                halfLineGap { layOut(text = AnnotatedString(text = ""), style = style, direction = direction) }
            }
        val metricDensity = baselineMetricDensity(style = style)
        return layout
            .toMeasuredLine(halfLineGap = halfLineGap) {
                metricDensity?.let { layOut(text = text, style = style, direction = direction, density = it) }
            }.also { kept[layout.multiParagraph] = it }
    }

    private fun layOut(
        text: AnnotatedString,
        style: TextStyle,
        direction: Direction,
        density: Density = MEASURE_DENSITY,
    ): TextLayoutResult =
        measurer.measure(
            text = text,
            style = style,
            softWrap = false,
            density = density,
            layoutDirection = directionToLayout(d = direction),
        )
}

private fun TextLayoutResult.letterSpacingAt(index: Int): TextUnit {
    val span = layoutInput.text.spanStyles.lastOrNull { index >= it.start && index < it.end }
    return span?.item?.letterSpacing ?: layoutInput.style.letterSpacing
}

private fun halfOf(spacing: TextUnit): Float =
    if (spacing.isSp) {
        spacing.value / 2f
    } else {
        0f
    }

private fun TextLayoutResult.toMeasuredLine(
    halfLineGap: Float,
    measureBaseline: () -> TextLayoutResult?,
): MeasuredLine {
    val text = layoutInput.text
    val selection = getPathForRange(start = 0, end = text.length).getBounds()
    var advance = selection.width
    var lead = 0f
    if (spacingPlace != SpacingPlace.AFTER_LETTERS) {
        lead = -halfOf(spacing = layoutInput.style.letterSpacing)
    }
    if (spacingPlace == SpacingPlace.INSIDE_LINE && text.isNotEmpty()) {
        // A space at the start has the word spacing too, so it loses more than another letter.
        val cutAtStart = halfOf(spacing = letterSpacingAt(index = 0))
        advance += cutAtStart + halfOf(spacing = letterSpacingAt(index = text.lastIndex))
        lead += cutAtStart
    }
    // The selection's own left end is no help: with letter spacing Skia moves some letters, and
    // their box, to the middle of their advance. RTL layouts align the uncorrected selection
    // to the right edge, so their origin uses its width rather than the corrected advance.
    val left =
        when (layoutInput.layoutDirection) {
            LayoutDirection.Ltr -> -lead
            LayoutDirection.Rtl -> size.width - selection.width - lead
        }
    val ascent = firstBaseline - lineTop(selection = selection) - halfLineGap
    val descent = size.height - firstBaseline + halfLineGap
    return MeasuredLine(
        layout = this,
        left = left,
        advance = advance,
        ascent = ascent,
        descent = descent,
        measureBaseline = measureBaseline,
    )
}
