package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.parser.internal.inbound.svg.css.decodeCssEscapes
import com.parsleyj.vektor.parser.internal.inbound.svg.css.endOfString
import com.parsleyj.vektor.parser.internal.inbound.svg.css.endOfUnescaped
import com.parsleyj.vektor.parser.internal.inbound.svg.css.withEndClosed
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

// Paint coercers (split from AttributeCoercion.kt): color, paint
// (incl. url() references), paint-server units, paint-order.

/**
 * Parse an SVG color attribute value. Accepts any CSS3 color form
 * recognised by [Color.parse]. Surrounding whitespace is tolerated.
 * Returns `null` on unrecognised input.
 */
internal fun parseSvgColor(raw: String): Color? = Color.parse(input = withEndClosed(value = raw))

/**
 * Outcome of coercing a paint-valued attribute (`fill` / `stroke`).
 *
 * [paint] is `null` when the value did not parse at all (the caller warns
 * and leaves the attribute unset). For the `url(#id) <fallback>` form the
 * trailing fallback is captured on [Paint.Ref.fallback] and honored at paint
 * resolution, so there is no separate signal here.
 */
internal data class PaintParse(
    val paint: Paint?,
)

/** A `url(#id)` at the start of a value: the bare [id], and the [trailing] text after the closing parenthesis. */
internal class UrlReference(
    internal val id: String,
    internal val trailing: String,
)

/**
 * Parse the `url(#id)` at the start of [text], for every property that takes one
 * (paint, clip-path, mask, marker and filter). The reference may stand in single
 * or double quotes and between blanks.
 *
 * CSS escapes in the reference are decoded ([decodeCssEscapes]), and an escaped
 * quote or parenthesis does not end it. In an unquoted reference a comment marker
 * is ordinary text and stays part of the id.
 *
 * Returns `null` when there is no complete `url(...)`, or when its reference does
 * not start with `#`: only elements of the same document can be referenced.
 */
internal fun parseUrlReference(text: String): UrlReference? {
    if (!text.startsWith(prefix = CSS_URL_PREFIX, ignoreCase = true)) {
        return null
    }
    val content = text.drop(n = CSS_URL_PREFIX.length).trimStart()
    val isQuoted = content.startsWith(char = '\'') || content.startsWith(char = '"')
    val quoteLength =
        if (isQuoted) {
            1
        } else {
            0
        }
    val end =
        if (isQuoted) {
            endOfString(text = content, start = 0, spansLines = true)
        } else {
            endOfUnescaped(text = content, delimiter = ')')
        }
    if (end >= content.length) {
        return null
    }
    val reference = decodeCssEscapes(text = content.substring(startIndex = quoteLength, endIndex = end))
    val rest = content.substring(startIndex = end + quoteLength).trimStart()
    if (!reference.startsWith(prefix = FRAGMENT_PREFIX) || !rest.startsWith(char = ')')) {
        return null
    }
    return UrlReference(id = reference.drop(n = FRAGMENT_PREFIX.length).trimEnd(), trailing = rest.drop(n = 1))
}

private const val CONTEXT_FILL_KEYWORD = "context-fill"
private const val CONTEXT_STROKE_KEYWORD = "context-stroke"

/**
 * Parse a paint-valued attribute (`fill` / `stroke`) into a [PaintParse].
 *
 * Grammar (minimal bundle):
 * - `none` (case-insensitive) → [Paint.None].
 * - `currentColor` → [Paint.CurrentColor].
 * - `url(#id)` → [Paint.Ref] with the bare `id` (no `#`); a trailing
 *   `<color>`/`none` fallback after the `url(...)` is captured on
 *   [Paint.Ref.fallback] and honored when the server paints nothing.
 * - otherwise any [Color.parse] form → [Paint.Solid] (or
 *   [Paint.CurrentColor] if [Color.parse] yields [Color.CurrentColor]).
 * - unparseable → [PaintParse] with `paint = null`.
 *
 * The reference may be quoted: see [parseUrlReference]. One to another file
 * (`url(file.svg#id)`) or a bare id (`url(id)`) returns `paint = null`.
 *
 * @return a [PaintParse]; never throws on bad input — failures surface as
 *   `paint = null`.
 */
internal fun parseSvgPaint(raw: String): PaintParse {
    val trimmed = raw.trim()
    if (trimmed.equals(other = NONE_KEYWORD, ignoreCase = true)) {
        return PaintParse(paint = Paint.None)
    }
    // SVG 2 context paints: sentinels resolved at the
    // shadow-tree boundary (marker/use expansion).
    if (trimmed.equals(other = CONTEXT_FILL_KEYWORD, ignoreCase = true)) {
        return PaintParse(paint = Paint.ContextFill)
    }
    if (trimmed.equals(other = CONTEXT_STROKE_KEYWORD, ignoreCase = true)) {
        return PaintParse(paint = Paint.ContextStroke)
    }
    if (trimmed.startsWith(prefix = CSS_URL_PREFIX, ignoreCase = true)) {
        val reference = parseUrlReference(text = trimmed) ?: return PaintParse(paint = null)
        val fallbackText = reference.trailing.trim()
        val fallback =
            if (fallbackText.isEmpty()) {
                null
            } else {
                parseFallbackPaint(text = fallbackText)
            }
        return PaintParse(paint = Paint.Ref(id = reference.id, fallback = fallback))
    }
    return when (val color = parseSvgColor(raw = trimmed)) {
        null -> PaintParse(paint = null)
        Color.CurrentColor -> PaintParse(paint = Paint.CurrentColor)
        is Color.Resolved -> PaintParse(paint = Paint.Solid(color = color))
    }
}

/**
 * Parse the `<color> | none` fallback that may trail a `url(#id)` paint reference
 * (SVG `<paint>` grammar). Returns [Paint.None] for `none`, [Paint.Solid] /
 * [Paint.CurrentColor] for a color, or `null` when the token is not a valid fallback
 * (in which case the reference simply carries no fallback).
 */
private fun parseFallbackPaint(text: String): Paint? {
    if (text.equals(other = NONE_KEYWORD, ignoreCase = true)) {
        return Paint.None
    }
    return when (val color = parseSvgColor(raw = text)) {
        null -> null
        Color.CurrentColor -> Paint.CurrentColor
        is Color.Resolved -> Paint.Solid(color = color)
    }
}

/** Parse `gradientUnits`: the two spec keywords, else `null`. */
internal fun parseSvgGradientUnits(raw: String): GradientUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> GradientUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> GradientUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse `patternUnits`: the two spec keywords, else `null`. Mirrors
 * [parseSvgGradientUnits] but yields the pattern-specific [PatternUnits]
 * (the tile-box coordinate system; default objectBoundingBox).
 */
internal fun parseSvgPatternUnits(raw: String): PatternUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> PatternUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> PatternUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse `patternContentUnits`: the two spec keywords, else `null`. The
 * tile-CONTENT coordinate system (default userSpaceOnUse) — a separate
 * type from [PatternUnits] because their defaults differ.
 */
internal fun parseSvgPatternContentUnits(raw: String): PatternContentUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> PatternContentUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> PatternContentUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/** Parse `spreadMethod`: the three spec keywords, else `null`. */
internal fun parseSvgSpreadMethod(raw: String): SpreadMethod? =
    when (raw.trim()) {
        "pad" -> SpreadMethod.PAD
        "reflect" -> SpreadMethod.REFLECT
        "repeat" -> SpreadMethod.REPEAT
        else -> null
    }

/**
 * Parse a `paint-order` attribute/property value into an ordered list of
 * [PaintOrderSlot] (a 3-permutation of fill, stroke, markers).
 *
 * Grammar (CSS / SVG2, case-insensitive, whitespace-separated):
 * `normal | [ fill || stroke || markers ]`.
 *
 * - `normal` → the canonical order `FILL, STROKE, MARKERS`.
 * - A SUBSET of slots (e.g. `stroke`, `stroke fill`) → the listed slots in the
 *   given order, then the remaining canonical slots appended in canonical order
 *   (`stroke` → `STROKE, FILL, MARKERS`).
 * - A duplicate slot (e.g. `fill fill`) → `null` (invalid).
 * - An unknown keyword (anything other than `fill`/`stroke`/`markers`/`normal`)
 *   → `null` (invalid).
 * - `inherit` / blank → `null`; the caller handles `inherit` before, and warns
 *   and ignores a blank value.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The completed canonical ordering, or `null` on unset/duplicate/unknown input.
 */
internal fun parseSvgPaintOrder(raw: String): ImmutableList<PaintOrderSlot>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    val lower = trimmed.lowercase()
    if (lower == NORMAL_KEYWORD) {
        return CANONICAL_PAINT_ORDER
    }
    if (lower == INHERIT_KEYWORD) {
        return null
    }
    val tokens = lower.split(regex = WHITESPACE_RUN).filter { it.isNotEmpty() }
    val slots = mutableListOf<PaintOrderSlot>()
    // Only three valid keywords exist, so the unknown-token and duplicate guards
    // below transitively cap the result at exactly three distinct slots: a 4th
    // token is necessarily either a duplicate or unknown and rejects the whole list.
    for (token in tokens) {
        val slot = paintOrderTokenToSlot(token = token) ?: return null
        if (slot in slots) {
            return null
        } // duplicate
        slots.add(element = slot)
    }
    // Append missing canonical slots in FILL, STROKE, MARKERS order.
    for (canonical in CANONICAL_PAINT_ORDER) {
        if (canonical !in slots) {
            slots.add(element = canonical)
        }
    }
    return slots.toPersistentList()
}

/** Canonical `paint-order` initial value: fill, stroke, markers. */
private val CANONICAL_PAINT_ORDER: ImmutableList<PaintOrderSlot> =
    persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS)

/** Map a lowercase paint-order token to its [PaintOrderSlot], or `null` for unknown tokens. */
private fun paintOrderTokenToSlot(token: String): PaintOrderSlot? =
    when (token) {
        "fill" -> PaintOrderSlot.FILL
        "stroke" -> PaintOrderSlot.STROKE
        "markers" -> PaintOrderSlot.MARKERS
        else -> null
    }
