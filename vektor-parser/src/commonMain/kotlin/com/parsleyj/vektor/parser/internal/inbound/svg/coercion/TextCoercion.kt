package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.document.style.UnicodeBidi
import com.parsleyj.vektor.document.style.WritingMode

private const val UNDERLINE_KEYWORD = "underline"
private const val OVERLINE_KEYWORD = "overline"
private const val LINE_THROUGH_KEYWORD = "line-through"
private const val BLINK_KEYWORD = "blink"

// Text coercers (split from AttributeCoercion.kt): anchoring,
// decoration, spacing, baselines, writing direction.

/** Parse `text-anchor`: the three spec keywords, else null. */
internal fun parseSvgTextAnchor(raw: String): TextAnchor? =
    when (raw.trim().lowercase()) {
        "start" -> TextAnchor.START
        "middle" -> TextAnchor.MIDDLE
        "end" -> TextAnchor.END
        else -> null
    }

/** Valid `text-decoration` keyword tokens (including vestigial `blink`). */
private val TEXT_DECORATION_KEYWORDS =
    listOf(UNDERLINE_KEYWORD, OVERLINE_KEYWORD, LINE_THROUGH_KEYWORD, NONE_KEYWORD, BLINK_KEYWORD)

/**
 * Parse a `text-decoration` attribute value into a [TextDecoration].
 *
 * Accepts a space-separated list of the keywords `underline`, `overline`,
 * `line-through`, `none`, and `blink` (case-insensitive). Sets the
 * corresponding boolean(s) on [TextDecoration]; the three line flags
 * compose — any combination is valid. `none` contributes no bits.
 * Returns `null` on blank input or input that contains none of the
 * recognised keywords even as substrings; the caller leaves the attribute
 * unset so the cascade supplies the value.
 *
 * **Gotcha — comma separation and concatenated tokens:** comma is NOT a valid
 * separator per the SVG spec. A token such as `"underline,overline"` or
 * `"underlineoverline"` is not itself a valid keyword; if the raw input
 * contains a recognised keyword anywhere as a substring, this function
 * returns [TextDecoration.NONE] instead of `null` (the "attempted but
 * malformed" signal). If no recognised keyword appears even as a substring,
 * `null` is returned (completely unrelated value — caller warns).
 *
 * **Gotcha — `blink`:** the CSS2 vestigial `blink` keyword is
 * parsed-and-silently-ignored. It contributes no bits; the remaining
 * valid keywords on the same value still take effect.
 *
 * @return the parsed [TextDecoration], or `null` on blank/unrecognised input.
 */
internal fun parseSvgTextDecoration(raw: String): TextDecoration? {
    val s = raw.trim().lowercase()
    if (s.isEmpty()) {
        return null
    }

    val hasKnownKeyword = TEXT_DECORATION_KEYWORDS.any { s.contains(other = it) }

    val tokens = s.split(regex = WHITESPACE_RUN).filter { it.isNotEmpty() }
    var underline = false
    var overline = false
    var lineThrough = false

    for (token in tokens) {
        when (token) {
            UNDERLINE_KEYWORD -> underline = true

            OVERLINE_KEYWORD -> overline = true

            LINE_THROUGH_KEYWORD -> lineThrough = true

            NONE_KEYWORD -> Unit

            BLINK_KEYWORD -> Unit

            else -> return if (hasKnownKeyword) {
                TextDecoration.NONE
            } else {
                null
            }
        }
    }

    return TextDecoration(underline = underline, overline = overline, lineThrough = lineThrough)
}

/**
 * Parse a `letter-spacing` value to user units (SVG §10.10 / CSS Text Level 3).
 *
 * Grammar: `normal | <length>`. `normal` lowers to `0f`; `em`, `ex` and
 * percentages are measured with the element's font size. Negative values are
 * valid and tighten the gaps. Blank or unrecognised input → `null`.
 */
internal fun parseSvgLetterSpacing(
    raw: String,
    sizes: FontSizes = FontSizes(),
): Float? =
    if (raw.trim().equals(other = NORMAL_KEYWORD, ignoreCase = true)) {
        0f
    } else {
        parseSvgLength(raw = raw)?.toUserUnits { sizes.own }
    }

/** Parse a `word-spacing` value, which has the grammar of [parseSvgLetterSpacing], for the gaps at space characters. */
internal fun parseSvgWordSpacing(
    raw: String,
    sizes: FontSizes = FontSizes(),
): Float? = parseSvgLetterSpacing(raw = raw, sizes = sizes)

/**
 * Parse a `baseline-shift` attribute/property value into a [BaselineShift].
 *
 * Grammar: `baseline | sub | super | <percentage> | <length>` (case-insensitive
 * for the keywords).
 *
 * - `baseline` → [BaselineShift.Baseline].
 * - `sub` → [BaselineShift.Sub].
 * - `super` → [BaselineShift.Super].
 * - A value ending with `%` → [BaselineShift.Percentage] with
 *   `fraction = numericPart / 100` (e.g. `"50%"` → `Percentage(0.5f)`,
 *   `"-25%"` → `Percentage(-0.25f)`). Resolution against the element's
 *   font-size is deferred to layout time.
 * - Any other non-empty token → [BaselineShift.Length] resolved to user units
 *   with [parseLengthInUserUnits].
 * - `inherit` → `null`. `baseline-shift` is NOT inherited; explicit `inherit`
 *   on a non-inherited property is treated as unset — there is no
 *   special inherit path in the style-property plumbing. This is why
 *   `inheritance-3.svg` is skipped in the test suite.
 * - Unrecognised input → `null`; the caller leaves the attribute unset so the
 *   cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [BaselineShift], or `null` on `inherit` or unrecognised input.
 */
internal fun parseSvgBaselineShift(
    raw: String,
    sizes: FontSizes = FontSizes(),
): BaselineShift? {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase()
    return when (lower) {
        "baseline" -> {
            BaselineShift.Baseline
        }

        "sub" -> {
            BaselineShift.Sub
        }

        "super" -> {
            BaselineShift.Super
        }

        INHERIT_KEYWORD -> {
            null
        }

        else -> {
            if (lower.endsWith(suffix = PERCENT_SUFFIX)) {
                val num = parseSvgFloat(raw = lower.dropLast(n = 1)) ?: return null
                BaselineShift.Percentage(fraction = num / PERCENT_SCALE)
            } else {
                parseLengthInUserUnits(raw = trimmed, sizes = sizes)?.let(block = BaselineShift::Length)
            }
        }
    }
}

/**
 * Parse a `writing-mode` keyword: the CSS values plus the
 * SVG 1.1 legacy aliases (`lr`/`lr-tb`/`rl`/`rl-tb` are horizontal —
 * inline direction is the separate `direction` property; `tb`/`tb-rl`
 * alias `vertical-rl`). Unknown keywords return `null` (initial applies).
 */
internal fun parseSvgWritingMode(raw: String): WritingMode? =
    when (raw.trim().lowercase()) {
        "horizontal-tb", "lr", "lr-tb", "rl", "rl-tb" -> WritingMode.HORIZONTAL_TB
        "vertical-rl", "tb", "tb-rl" -> WritingMode.VERTICAL_RL
        "vertical-lr" -> WritingMode.VERTICAL_LR
        else -> null
    }

/**
 * Parse a `dominant-baseline` keyword. Returns `null` on
 * unknown keywords (the cascade/initial value applies).
 */
internal fun parseSvgDominantBaseline(raw: String): DominantBaseline? =
    when (raw.trim().lowercase()) {
        "auto" -> DominantBaseline.AUTO
        "use-script" -> DominantBaseline.USE_SCRIPT
        "no-change" -> DominantBaseline.NO_CHANGE
        "reset-size" -> DominantBaseline.RESET_SIZE
        "ideographic" -> DominantBaseline.IDEOGRAPHIC
        "alphabetic" -> DominantBaseline.ALPHABETIC
        "hanging" -> DominantBaseline.HANGING
        "mathematical" -> DominantBaseline.MATHEMATICAL
        "central" -> DominantBaseline.CENTRAL
        "middle" -> DominantBaseline.MIDDLE
        "text-before-edge", "text-top" -> DominantBaseline.TEXT_BEFORE_EDGE
        "text-after-edge", "text-bottom" -> DominantBaseline.TEXT_AFTER_EDGE
        else -> null
    }

/**
 * Parse an `alignment-baseline` keyword. Returns `null` on
 * unknown keywords (the initial value applies).
 */
internal fun parseSvgAlignmentBaseline(raw: String): AlignmentBaseline? =
    when (raw.trim().lowercase()) {
        "baseline" -> AlignmentBaseline.BASELINE
        "before-edge" -> AlignmentBaseline.BEFORE_EDGE
        "text-before-edge", "text-top" -> AlignmentBaseline.TEXT_BEFORE_EDGE
        "middle" -> AlignmentBaseline.MIDDLE
        "central" -> AlignmentBaseline.CENTRAL
        "after-edge" -> AlignmentBaseline.AFTER_EDGE
        "text-after-edge", "text-bottom" -> AlignmentBaseline.TEXT_AFTER_EDGE
        "ideographic" -> AlignmentBaseline.IDEOGRAPHIC
        "alphabetic" -> AlignmentBaseline.ALPHABETIC
        "hanging" -> AlignmentBaseline.HANGING
        "mathematical" -> AlignmentBaseline.MATHEMATICAL
        else -> null
    }

/**
 * Parse a `direction` attribute/property value into a [Direction].
 *
 * Grammar: `ltr | rtl`, case-insensitive — `ltr` → [Direction.LTR], `rtl` →
 * [Direction.RTL]. Blank, `inherit`, or any unrecognised keyword → `null`
 * (caller handles `inherit` before, and warns and ignores the value otherwise;
 * the resolved boundary defaults to [Direction.LTR]).
 *
 * @return the parsed [Direction], or `null` on blank/`inherit`/unrecognised input.
 */
internal fun parseSvgDirection(raw: String): Direction? =
    when (raw.trim().lowercase()) {
        "ltr" -> Direction.LTR
        "rtl" -> Direction.RTL
        else -> null
    }

/**
 * Parse a `unicode-bidi` attribute/property value into a [UnicodeBidi].
 *
 * Grammar (supported subset, case-insensitive): `normal | embed | bidi-override` map
 * to [UnicodeBidi.NORMAL]/[UnicodeBidi.EMBED]/[UnicodeBidi.BIDI_OVERRIDE]. The
 * deferred keywords `isolate`, `isolate-override`, and `plaintext` parse to
 * `null` (treated as unrecognised — isolation is deferred; see [UnicodeBidi]).
 * Blank, `inherit`, or any unrecognised keyword → `null` (caller handles
 * `inherit` before, and warns and ignores the value otherwise; the resolved
 * boundary defaults to [UnicodeBidi.NORMAL]).
 *
 * @return the parsed [UnicodeBidi], or `null` on blank/deferred/`inherit`/unrecognised input.
 */
internal fun parseSvgUnicodeBidi(raw: String): UnicodeBidi? =
    when (raw.trim().lowercase()) {
        "normal" -> UnicodeBidi.NORMAL
        "embed" -> UnicodeBidi.EMBED
        "bidi-override" -> UnicodeBidi.BIDI_OVERRIDE
        else -> null
    }
