package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.style.FontKerning
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.FontVariant

private const val XX_SMALL_FONT_SIZE = DEFAULT_FONT_SIZE * 3f / 5f
private const val X_SMALL_FONT_SIZE = DEFAULT_FONT_SIZE * 3f / 4f
private const val SMALL_FONT_SIZE = DEFAULT_FONT_SIZE * 8f / 9f
private const val LARGE_FONT_SIZE = DEFAULT_FONT_SIZE * 6f / 5f
private const val X_LARGE_FONT_SIZE = DEFAULT_FONT_SIZE * 3f / 2f
private const val XX_LARGE_FONT_SIZE = DEFAULT_FONT_SIZE * 2f
private const val NORMAL_FONT_WEIGHT = 400
private const val BOLD_FONT_WEIGHT = 700
private const val LIGHTER_FALLBACK_WEIGHT = 300
private const val MAX_FONT_WEIGHT = 1000

// Font coercers (split from AttributeCoercion.kt): the font-*
// presentation attributes.

/** Keep the declared list as written for draw-time matching; an entirely empty list inherits (ADR-0026). */
internal fun parseSvgFontFamily(raw: String): String? {
    val list = raw.trim()
    // Only test emptiness here. A comma inside quotes leaves unmatched quotes in
    // the fragments and therefore counts as content. The renderer splits the names.
    val hasContent =
        list.splitToSequence(',').any {
            it
                .trim()
                .removeSurrounding("\"")
                .removeSurrounding("'")
                .isNotBlank()
        }
    return if (hasContent) {
        list
    } else {
        null
    }
}

/**
 * Parse `font-size` to USER UNITS. Absolute units convert exactly;
 * relative units (em/ex/%) resolve against the INITIAL 16 — a
 * documented best-effort (true relative sizing needs the parent's
 * resolved size, which the parser does not track).
 */
internal fun parseSvgFontSize(raw: String): Float? {
    val keyword =
        when (raw.trim()) {
            // CSS absolute-size keywords, scaled from medium = 16.
            "xx-small" -> XX_SMALL_FONT_SIZE

            "x-small" -> X_SMALL_FONT_SIZE

            "small" -> SMALL_FONT_SIZE

            "medium" -> DEFAULT_FONT_SIZE

            "large" -> LARGE_FONT_SIZE

            "x-large" -> X_LARGE_FONT_SIZE

            "xx-large" -> XX_LARGE_FONT_SIZE

            else -> null
        }
    if (keyword != null) {
        return keyword
    }
    val length = parseSvgLength(raw) ?: return null
    return length
        .resolve(
            LengthContext(viewportRefLength = DEFAULT_FONT_SIZE, fontSize = DEFAULT_FONT_SIZE),
        ).let {
            if (it > 0f) {
                it
            } else {
                null
            }
        }
}

/** Parse `font-weight`: 1-1000 numeric, `normal`, or `bold`; else null. */
internal fun parseSvgFontWeight(raw: String): Int? =
    when (val t = raw.trim()) {
        "normal" -> {
            NORMAL_FONT_WEIGHT
        }

        "bold" -> {
            BOLD_FONT_WEIGHT
        }

        // bolder/lighter need the parent weight; approximate from normal.
        "bolder" -> {
            BOLD_FONT_WEIGHT
        }

        "lighter" -> {
            LIGHTER_FALLBACK_WEIGHT
        }

        else -> {
            t.toFloatOrNull()?.toInt()?.let {
                if (it in 1..MAX_FONT_WEIGHT) {
                    it
                } else {
                    null
                }
            }
        }
    }

/** Parse `font-style`: `oblique` lowers to italic; else null. */
internal fun parseSvgFontStyle(raw: String): FontStyle? =
    when (raw.trim().substringBefore(' ')) {
        "normal" -> FontStyle.NORMAL
        "italic", "oblique" -> FontStyle.ITALIC
        else -> null
    }

/**
 * Parse a `font-stretch` attribute/property value into a [FontStretch].
 *
 * Grammar (CSS Fonts Level 4, case-insensitive keywords):
 * `normal | ultra-condensed | extra-condensed | condensed | semi-condensed |
 * semi-expanded | expanded | extra-expanded | ultra-expanded | <percentage>`.
 *
 * - `normal` → [FontStretch.Normal].
 * - Each named width keyword → its matching [FontStretch] singleton.
 * - A value ending with `%` → [FontStretch.Percentage] with
 *   `fraction = numericPart / 100` (e.g. `"50%"` → `Percentage(0.5f)`); a
 *   negative percentage is invalid per CSS → `null`.
 * - `inherit` → `null` (unset; handled by the style-property plumbing, no
 *   special inherit path).
 * - Blank or unrecognised input → `null`; the caller leaves the attribute
 *   unset so the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [FontStretch], or `null` on `inherit`/blank/unrecognised input.
 */
internal fun parseSvgFontStretch(raw: String): FontStretch? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    if (trimmed.endsWith(PERCENT_SUFFIX)) {
        val pct = trimmed.dropLast(1).toFloatOrNull() ?: return null
        if (!pct.isFinite() || pct < 0f) {
            return null
        }
        return FontStretch.Percentage(fraction = pct / PERCENT_SCALE)
    }
    return when (trimmed.lowercase()) {
        "normal" -> FontStretch.Normal
        "ultra-condensed" -> FontStretch.UltraCondensed
        "extra-condensed" -> FontStretch.ExtraCondensed
        "condensed" -> FontStretch.Condensed
        "semi-condensed" -> FontStretch.SemiCondensed
        "semi-expanded" -> FontStretch.SemiExpanded
        "expanded" -> FontStretch.Expanded
        "extra-expanded" -> FontStretch.ExtraExpanded
        "ultra-expanded" -> FontStretch.UltraExpanded
        else -> null
    }
}

/**
 * Parse a `font-variant` attribute/property value into a [FontVariant].
 *
 * Grammar (supported subset, case-insensitive): `normal | small-caps`.
 *
 * - `normal` → [FontVariant.NORMAL].
 * - `small-caps` → [FontVariant.SMALL_CAPS].
 * - `inherit` → `null` (unset).
 * - Blank or any other keyword → `null`; the caller leaves the attribute unset
 *   so the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [FontVariant], or `null` on `inherit`/blank/unrecognised input.
 */
internal fun parseSvgFontVariant(raw: String): FontVariant? =
    when (raw.trim().lowercase()) {
        "normal" -> FontVariant.NORMAL
        "small-caps" -> FontVariant.SMALL_CAPS
        else -> null
    }

/**
 * Parse a `font-kerning` attribute/property value into a [FontKerning].
 *
 * Grammar (CSS Fonts, case-insensitive): `auto | normal | none`.
 *
 * - `auto` → [FontKerning.AUTO].
 * - `normal` → [FontKerning.NORMAL].
 * - `none` → [FontKerning.NONE].
 * - `inherit` → `null` (unset).
 * - Blank or any other keyword → `null`; the caller leaves the attribute unset
 *   so the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [FontKerning], or `null` on `inherit`/blank/unrecognised input.
 */
internal fun parseSvgFontKerning(raw: String): FontKerning? =
    when (raw.trim().lowercase()) {
        "auto" -> FontKerning.AUTO
        "normal" -> FontKerning.NORMAL
        "none" -> FontKerning.NONE
        else -> null
    }
