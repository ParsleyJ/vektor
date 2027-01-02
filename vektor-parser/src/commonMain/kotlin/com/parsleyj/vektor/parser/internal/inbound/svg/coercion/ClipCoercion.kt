package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.style.ClipEdge
import com.parsleyj.vektor.document.style.ClipValue
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader

// Clip coercers (split from AttributeCoercion.kt): clip-path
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
 * `none` keyword (valid, no warning; its stored value depends on the property);
 * [Invalid] is anything not matched by the above — the caller warns and
 * ignores the value.
 */
internal sealed interface ClipRefParse {
    public data class Ref(
        val id: String,
    ) : ClipRefParse

    public data object None : ClipRefParse

    public data object Invalid : ClipRefParse
}

/**
 * Parse a `clip-path` property value: `url(#id)` as [parseUrlReference] reads
 * it, or `none`. Trailing content after `url(...)` is invalid (clip-path has no
 * fallback form).
 */
internal fun parseSvgClipRef(raw: String): ClipRefParse {
    val trimmed = raw.trim()
    if (trimmed.equals(other = NONE_KEYWORD, ignoreCase = true)) {
        return ClipRefParse.None
    }
    val reference = parseUrlReference(text = trimmed)
    return if (reference == null || reference.trailing.isNotBlank()) {
        ClipRefParse.Invalid
    } else {
        ClipRefParse.Ref(id = reference.id)
    }
}

private const val RECT_FUNCTION_PREFIX = "rect("
private const val CLIP_EDGE_COUNT = 4
private const val CLIP_LEFT_EDGE_INDEX = 3

/**
 * Parse the deprecated `clip` property value (`auto` or
 * `rect(top, right, bottom, left)`) into a [ClipValue], or `null` on a
 * parse failure so the caller can warn and ignore the value.
 *
 * The `rect(...)` body accepts comma- or whitespace-separated edges, each
 * of which is `auto` or an SVG `<length>`.
 *
 * Note: `none` is accepted as a lenient synonym for `auto` (not strict CSS grammar).
 */
internal fun parseSvgClip(raw: String): ClipValue? {
    val trimmed = raw.trim().lowercase()
    if (trimmed == AUTO_KEYWORD || trimmed == NONE_KEYWORD) {
        return ClipValue.Auto
    }
    if (!trimmed.startsWith(prefix = RECT_FUNCTION_PREFIX) || !trimmed.endsWith(char = ')')) {
        return null
    }
    val body = trimmed.substring(startIndex = RECT_FUNCTION_PREFIX.length, endIndex = trimmed.length - 1).trim()
    val tokens = body.split(regex = LIST_SEPARATORS).filter { it.isNotEmpty() }
    if (tokens.size != CLIP_EDGE_COUNT) {
        return null
    }
    val edges = tokens.map { parseSvgClipEdge(token = it) ?: return null }
    return ClipValue.Rect(top = edges[0], right = edges[1], bottom = edges[2], left = edges[CLIP_LEFT_EDGE_INDEX])
}

private fun parseSvgClipEdge(token: String): ClipEdge? =
    if (token == AUTO_KEYWORD) {
        ClipEdge.Auto
    } else {
        parseSvgLength(raw = token)?.let { ClipEdge.Offset(length = it) }
    }
