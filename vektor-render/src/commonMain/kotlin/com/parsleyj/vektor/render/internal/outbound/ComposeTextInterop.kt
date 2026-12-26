package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextDecoration
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.style.TextDecoration as ComposeTextDecoration
import androidx.compose.ui.text.style.TextDirection as ComposeTextDirection

// Compose TEXT INTEROP: the lowering of VeKTor's resolved run
// styles onto Compose's text types, shared by every layout mode
// (TextLayoutHorizontal.kt, TextLayoutVertical.kt, TextPathLayout.kt).
// No layout logic lives here — only representation conversion.

/**
 * Lower a run style to a Compose [TextStyle]. Font sizes are in SP
 * only nominally — measurement always passes `Density(1f)`, so one sp
 * IS one user unit. Family lists are matched at draw time (ADR-0026).
 *
 * `letterSpacing` is forwarded as `.sp` at the measure density (1 user
 * unit == 1 sp), so the spacing is absorbed into the whole-run advance
 * without a per-glyph loop.
 *
 * **Gotcha — trailing spacing:** EVERY glyph gets the spacing, including
 * the LAST one in the run. It stands after the glyph; for some fonts Skia
 * puts half of it before the glyph instead. The measured run width is
 * therefore wider than the actual ink by one `letterSpacing` unit.
 * This shifts MIDDLE/END-anchored chunks and inflates the core text
 * bounding-box estimate; the `filter-bbox` fixture is skipped for this
 * reason (known limitation).
 */
internal fun ResolvedTextStyle.toComposeTextStyle(fontResolver: FontResolver? = null): TextStyle {
    val weight = FontWeight(fontWeight)
    val style = fontStyle.toComposeFontStyle()
    return TextStyle(
        fontSize = fontSize.sp,
        fontWeight = weight,
        fontStyle = style,
        fontFamily = matchFontFamily(fontFamily, weight, style, fontResolver).family,
        textDecoration = toComposeTextDecoration(textDecoration),
        letterSpacing = letterSpacing.sp,
        platformStyle = platformTextStyle,
        // Android fits every glyph's advance to whole pixels otherwise, and a pixel is a user unit here.
        textMotion = TextMotion.Animated,
        // best-effort: CMP exposes no per-run bidi override
        textDirection = directionToTextDirection(direction),
    )
}

internal fun FontStyle.toComposeFontStyle(): ComposeFontStyle =
    when (this) {
        FontStyle.NORMAL -> ComposeFontStyle.Normal
        FontStyle.ITALIC -> ComposeFontStyle.Italic
    }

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
 * [SpanStyle] whose `letterSpacing` is the sum of both spacings in `.sp` (1 sp
 * == 1 user unit at [MEASURE_DENSITY]).
 *
 * **Gotcha — trailing-space inclusion:** the span covers the space glyph itself,
 * so a trailing space in [content] carries the bump too, inflating the measured
 * run width by one `wordSpacing` unit beyond the final visible ink — the same
 * anchor/bbox skew the `letterSpacing` trailing-gotcha describes.
 */
internal fun ResolvedTextStyle.toComposeAnnotatedString(content: String): AnnotatedString {
    if (wordSpacing == 0f) {
        return AnnotatedString(content)
    }
    return buildAnnotatedString {
        append(content)
        content.forEachIndexed { i, ch ->
            if (ch == ' ') {
                addStyle(SpanStyle(letterSpacing = (letterSpacing + wordSpacing).sp), i, i + 1)
            }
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
 * It is drawn manually by the renderer via `drawOverline` (in
 * `TextDrawing.kt`) AFTER each run's `drawText` call; this function
 * intentionally ignores the overline bit.
 */
private fun toComposeTextDecoration(decoration: TextDecoration): ComposeTextDecoration {
    val decorations =
        buildList {
            if (decoration.underline) {
                add(ComposeTextDecoration.Underline)
            }
            if (decoration.lineThrough) {
                add(ComposeTextDecoration.LineThrough)
            }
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
