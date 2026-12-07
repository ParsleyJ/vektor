package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipValue

// Clip coercers (#269, split from AttributeCoercion.kt): clip-path
// references, clipPathUnits, and the deprecated clip property.

/**
 * Parse the `clipPathUnits` attribute keyword. Case-sensitive per the
 * SVG enumeration. Returns `null` on anything else; the caller warns
 * and keeps the default ([ClipPathUnits.USER_SPACE_ON_USE]).
 */
internal fun parseSvgClipPathUnits(raw: String): ClipPathUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> ClipPathUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> ClipPathUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Outcome of parsing a `clip-path` property value via the `url(#ref)`
 * grammar. CSS basic shapes (`circle(...)`, `ellipse(...)`, etc.) are
 * handled upstream by the `isBasicShapeClip` branch in
 * [StyleAttributeReader] before this parser is reached.
 *
 * [Ref] carries the bare id from `url(#id)`; [None] is the explicit
 * `none` keyword (valid, no warning — same stored value as unset);
 * [Invalid] is anything not matched by the above — the caller warns and
 * leaves the property unset.
 */
internal sealed interface ClipRefParse {
    public data class Ref(
        val id: String,
    ) : ClipRefParse

    public data object None : ClipRefParse

    public data object Invalid : ClipRefParse
}

/**
 * Parse a `clip-path` property value: `url(#id)` or `none`. Reuses the
 * paint URL grammar's strictness: no whitespace inside `url(…)`, only
 * `#`-prefixed fragments. Trailing content after `url(...)` is
 * invalid (clip-path has no fallback form).
 */
internal fun parseSvgClipRef(raw: String): ClipRefParse {
    val trimmed = raw.trim()
    if (trimmed.equals("none", ignoreCase = true)) {
        return ClipRefParse.None
    }
    val match = URL_PATTERN.matchEntire(trimmed) ?: return ClipRefParse.Invalid
    val ref = match.groups["ref"]?.value ?: return ClipRefParse.Invalid
    val trailing = match.groups["trailing"]?.value ?: ""
    if (!ref.startsWith("#") || trailing.isNotBlank()) {
        return ClipRefParse.Invalid
    }
    return ClipRefParse.Ref(ref.substring(1))
}

/**
 * Parse the deprecated `clip` property value (`auto` or
 * `rect(top, right, bottom, left)`) into a [ClipValue], or `null` on a
 * parse failure so the caller can warn and leave the property unset.
 *
 * The `rect(...)` body accepts comma- or whitespace-separated edges, each
 * of which is `auto` or an SVG `<length>`.
 *
 * Note: `none` is accepted as a lenient synonym for `auto` (not strict CSS grammar).
 */
internal fun parseSvgClip(raw: String): ClipValue? {
    val trimmed = raw.trim().lowercase()
    if (trimmed == "auto" || trimmed == "none") {
        return ClipValue.Auto
    }
    if (!trimmed.startsWith("rect(") || !trimmed.endsWith(")")) {
        return null
    }
    val body = trimmed.substring("rect(".length, trimmed.length - 1).trim()
    val tokens = body.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
    if (tokens.size != 4) {
        return null
    }
    val edges = tokens.map { parseSvgClipEdge(it) ?: return null }
    return ClipValue.Rect(top = edges[0], right = edges[1], bottom = edges[2], left = edges[3])
}

private fun parseSvgClipEdge(token: String): ClipEdge? =
    if (token == "auto") {
        ClipEdge.Auto
    } else {
        parseSvgLength(token)?.let { ClipEdge.Offset(it) }
    }
