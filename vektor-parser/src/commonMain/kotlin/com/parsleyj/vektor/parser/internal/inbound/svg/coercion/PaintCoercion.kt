package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.PaintOrderSlot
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
internal fun parseSvgColor(raw: String): Color? = Color.parse(raw)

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

internal const val URL_REFERENCE_GROUP: String = "ref"
internal const val URL_TRAILING_GROUP: String = "trailing"
private const val URL_REFERENCE_PATTERN = "^url\\((?<$URL_REFERENCE_GROUP>[^)]+)\\)(?<$URL_TRAILING_GROUP>.*)$"

/**
 * Shared `url(<ref>)` reference microgrammar (paint and clip-path).
 *
 * Matches `url(<ref>)<trailing>` where `<ref>` is the content inside the
 * parentheses (anything except `)`) and `<trailing>` is everything after the
 * closing `)`.
 *
 * Gotcha: no whitespace is tolerated inside `url(…)` — `url( #id )` will not
 * match `#id` with `startsWith("#")` and will correctly return null for that
 * unsupported form.
 */
internal val URL_PATTERN: Regex = Regex(URL_REFERENCE_PATTERN)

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
 * Whitespace inside `url(…)` is not tolerated: `url( #id )` does not match
 * and returns `paint = null`. Only `url(#id)` with a `#`-prefixed fragment
 * is accepted; bare ids (`url(id)`) also return `paint = null`.
 *
 * @return a [PaintParse]; never throws on bad input — failures surface as
 *   `paint = null`.
 */
internal fun parseSvgPaint(raw: String): PaintParse {
    val trimmed = raw.trim()
    if (trimmed.equals(NONE_KEYWORD, ignoreCase = true)) {
        return PaintParse(Paint.None)
    }
    // SVG 2 context paints: sentinels resolved at the
    // shadow-tree boundary (marker/use expansion). Keywords are
    // case-sensitive per the SVG 2 <paint> grammar.
    if (trimmed == CONTEXT_FILL_KEYWORD) {
        return PaintParse(Paint.ContextFill)
    }
    if (trimmed == CONTEXT_STROKE_KEYWORD) {
        return PaintParse(Paint.ContextStroke)
    }
    if (trimmed.startsWith(CSS_URL_PREFIX)) {
        val match = URL_PATTERN.matchEntire(trimmed) ?: return PaintParse(null)
        val ref = match.groups[URL_REFERENCE_GROUP]?.value ?: return PaintParse(null)
        val trailing = match.groups[URL_TRAILING_GROUP]?.value ?: ""
        if (!ref.startsWith(FRAGMENT_PREFIX)) {
            return PaintParse(null)
        }
        val id = ref.substring(1)
        val fallbackText = trailing.trim()
        val fallback =
            if (fallbackText.isEmpty()) {
                null
            } else {
                parseFallbackPaint(fallbackText)
            }
        return PaintParse(Paint.Ref(id, fallback))
    }
    return when (val color = parseSvgColor(trimmed)) {
        null -> PaintParse(null)
        Color.CurrentColor -> PaintParse(Paint.CurrentColor)
        is Color.Resolved -> PaintParse(Paint.Solid(color))
    }
}

/**
 * Parse the `<color> | none` fallback that may trail a `url(#id)` paint reference
 * (SVG `<paint>` grammar). Returns [Paint.None] for `none`, [Paint.Solid] /
 * [Paint.CurrentColor] for a color, or `null` when the token is not a valid fallback
 * (in which case the reference simply carries no fallback).
 */
private fun parseFallbackPaint(text: String): Paint? {
    if (text.equals(NONE_KEYWORD, ignoreCase = true)) {
        return Paint.None
    }
    return when (val color = parseSvgColor(text)) {
        null -> null
        Color.CurrentColor -> Paint.CurrentColor
        is Color.Resolved -> Paint.Solid(color)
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
 * - `inherit` / blank → `null` (unset); the caller leaves the property unset so
 *   the cascade/initial value applies.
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
    val tokens = lower.split(WHITESPACE_RUN).filter { it.isNotEmpty() }
    val slots = mutableListOf<PaintOrderSlot>()
    // Only three valid keywords exist, so the unknown-token and duplicate guards
    // below transitively cap the result at exactly three distinct slots: a 4th
    // token is necessarily either a duplicate or unknown and rejects the whole list.
    for (token in tokens) {
        val slot = paintOrderTokenToSlot(token) ?: return null
        if (slot in slots) {
            return null
        } // duplicate
        slots.add(slot)
    }
    // Append missing canonical slots in FILL, STROKE, MARKERS order.
    for (canonical in CANONICAL_PAINT_ORDER) {
        if (canonical !in slots) {
            slots.add(canonical)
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
