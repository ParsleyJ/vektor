package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.VectorEffect
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

// Stroke coercers (split from AttributeCoercion.kt): dash arrays,
// caps, joins, fill-rule, vector-effect.

/**
 * Parse a `stroke-dasharray` value into its dash lengths.
 *
 * Grammar: floats separated by commas and/or whitespace, each permitted a
 * `px` suffix (delegated to [parseSvgNumber]). Semantics, per the
 * minimal-bundle decision:
 * - `"none"` (and the empty/blank string) → an **empty list**, meaning the
 *   stroke is explicitly solid. This is a *valid* result, distinct from the
 *   `null` failure case.
 * - Any **negative** value, or any token that does not parse as a number,
 *   invalidates the **whole** list → `null` (caller warns; attribute stays
 *   unset, so the cascade/initial value applies).
 * - **Odd** counts are KEPT as authored; the list is doubled when the
 *   `ResolvedStroke` is built at resolve time, not here.
 * - An all-zero list is valid output; it is kept as authored.
 *
 * @return the parsed dash lengths (possibly empty for solid), or `null`
 *   when any element is negative or unparseable.
 */
internal fun parseSvgDashArray(raw: String): ImmutableList<Float>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.equals(NONE_KEYWORD, ignoreCase = true)) {
        return persistentListOf()
    }
    val tokens = trimmed.split(LIST_SEPARATORS).filter { it.isNotEmpty() }
    val result = mutableListOf<Float>()
    for (token in tokens) {
        val v = parseSvgNumber(token) ?: return null
        if (v < 0f) {
            return null
        }
        result.add(v)
    }
    return result.toPersistentList()
}

/**
 * Parse a `stroke-linecap` keyword to [StrokeLineCap].
 *
 * Recognises `butt`, `round`, `square`, **case-sensitively** (SVG
 * presentation keywords are lowercase). Anything else → `null`; the caller
 * warns and leaves the attribute unset.
 */
internal fun parseSvgLineCap(raw: String): StrokeLineCap? =
    when (raw.trim()) {
        "butt" -> StrokeLineCap.Butt
        "round" -> StrokeLineCap.Round
        "square" -> StrokeLineCap.Square
        else -> null
    }

/**
 * Parse a `stroke-linejoin` keyword to [StrokeLineJoin].
 *
 * Recognises `miter`, `round`, `bevel`, **case-sensitively**. Anything
 * else → `null`; the caller warns and leaves the attribute unset.
 */
internal fun parseSvgLineJoin(raw: String): StrokeLineJoin? =
    when (raw.trim()) {
        "miter" -> StrokeLineJoin.Miter
        "round" -> StrokeLineJoin.Round
        "bevel" -> StrokeLineJoin.Bevel
        else -> null
    }

/**
 * Parse a `fill-rule` keyword to [FillRule].
 *
 * Recognises `nonzero`, `evenodd`, **case-sensitively**. Anything else →
 * `null`; the caller warns and leaves the attribute unset.
 */
internal fun parseSvgFillRule(raw: String): FillRule? =
    when (raw.trim()) {
        "nonzero" -> FillRule.NonZero
        "evenodd" -> FillRule.EvenOdd
        else -> null
    }

/**
 * Parse a `vector-effect` keyword to [VectorEffect].
 *
 * Recognises the AndroidSVG-supported subset, **case-sensitively**:
 * `non-scaling-stroke` → [VectorEffect.NonScalingStroke], `none` →
 * [VectorEffect.None]. Every other keyword (including SVG2's out-of-scope
 * `non-scaling-size`/`non-rotation`/`fixed-position`) → `null`; the caller
 * warns and leaves the attribute unset. Mirrors [parseSvgFillRule].
 */
internal fun parseSvgVectorEffect(raw: String): VectorEffect? =
    when (raw.trim()) {
        "non-scaling-stroke" -> VectorEffect.NonScalingStroke
        "none" -> VectorEffect.None
        else -> null
    }
