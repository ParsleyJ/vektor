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
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.FontStyle
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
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
 * without a per-glyph loop. The lines of a `text-decoration` are not Compose's:
 * [LetterPainter] draws them with the paints of the letters.
 *
 * **Gotcha — trailing spacing:** EVERY glyph gets the spacing, including
 * the LAST one in the run. It stands after the glyph; for some fonts Skia
 * puts half of it before the glyph instead. The measured run width is
 * therefore wider than the actual ink by one `letterSpacing` unit.
 * This shifts MIDDLE/END-anchored chunks (known limitation).
 */
internal fun ResolvedTextStyle.toComposeTextStyle(fontResolver: FontResolver? = null): TextStyle {
    val weight = FontWeight(weight = fontWeight)
    val style = fontStyle.toComposeFontStyle()
    return TextStyle(
        fontSize = fontSize.sp,
        fontWeight = weight,
        fontStyle = style,
        fontFamily = matchFontFamily(raw = fontFamily, weight = weight, style = style, resolver = fontResolver).family,
        letterSpacing = letterSpacing.sp,
        platformStyle = platformTextStyle,
        // Android fits every glyph's advance to whole pixels otherwise, and a pixel is a user unit here.
        textMotion = TextMotion.Animated,
        // best-effort: CMP exposes no per-run bidi override
        textDirection = directionToTextDirection(d = direction),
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
        return AnnotatedString(text = content)
    }
    return buildAnnotatedString {
        append(text = content)
        content.forEachIndexed { i, ch ->
            if (ch == ' ') {
                addStyle(style = SpanStyle(letterSpacing = (letterSpacing + wordSpacing).sp), start = i, end = i + 1)
            }
        }
    }
}

/** SVG user units ARE the layout units — see [layoutText]. */
internal val MEASURE_DENSITY: Density = Density(density = 1f)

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
