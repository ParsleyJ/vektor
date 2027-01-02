package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.WHITESPACE_RUN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementMatchKey
import com.parsleyj.vektor.parser.internal.inbound.svg.css.clearsProperty
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue

private const val PARSE_PREFIX: String = "could not parse "
private const val UNSET_SUFFIX: String = "; treating as unset"
private const val IGNORE_SUFFIX: String = "; ignoring the attribute"
private const val QUOTE: String = "\""
private const val TRANSFORM_ATTR: String = "transform"
private const val ID_ATTR: String = "id"
private const val CLASS_ATTR: String = "class"

/**
 * Read a presentation attribute by [name], apply [parse], and warn on failure.
 * Returns `null` when the attribute is absent, when the value [clearsProperty], or
 * when [parse] returns `null` (the last case records a `Warning` with the
 * canonical phrasing `could not parse $name="$raw"; treating as unset`, [raw] bounded by [issueValue]).
 *
 * This is the single funnel for every NON-style attribute read — geometry/float,
 * length, viewBox, preserveAspectRatio, clipPathUnits, gradientTransform,
 * gradientUnits, spreadMethod, color, text coords, and stop offset/color/opacity
 * all route through here. Callers keep their own `?: DEFAULT` fallback; the
 * funnel never substitutes a default itself.
 *
 * Gotcha: a keyword that [clearsProperty] short-circuits BEFORE [parse] and unsets WITHOUT a warning;
 * only a genuine parse failure warns. A property that declarations can set too
 * goes through [readColor] or [readOpacity]; `transform` ([readTransformAttr]) and the valid-prefix
 * readers ([readPathDataAttr]) deliberately do not use this contract.
 */
internal fun <T> ParseContext.readAttr(
    name: String,
    parse: (String) -> T?,
): T? {
    val raw = pull.attribute(name = name) ?: return null
    if (clearsProperty(raw = raw)) {
        return null
    }
    return parse(raw) ?: run {
        recordIssue(
            severity = Severity.Warning,
            message = "$PARSE_PREFIX$name=$QUOTE${raw.issueValue()}$QUOTE$UNSET_SUFFIX",
            source = currentLoc(),
        )
        null
    }
}

/**
 * Read the `transform` attribute of the current element. Returns
 * [Affine.identity] when absent. On a parse error the WHOLE
 * attribute is ignored with a warning (no valid-prefix recovery —
 * see `parseSvgTransform`), so the element renders untransformed.
 */
internal fun ParseContext.readTransformAttr(): Affine {
    val raw = pull.attribute(name = TRANSFORM_ATTR) ?: return Affine.identity()
    return parseSvgTransform(raw = raw) ?: run {
        recordIssue(
            severity = Severity.Warning,
            message = "$PARSE_PREFIX$TRANSFORM_ATTR=$QUOTE${raw.issueValue()}$QUOTE$IGNORE_SUFFIX",
            source = currentLoc(),
        )
        Affine.identity()
    }
}

/**
 * Read the SVG `id=` attribute of the current element verbatim.
 * Any non-empty string is a legal id at this layer; uniqueness is
 * resolved at lookup (first occurrence wins).
 */
internal fun ParseContext.readIdAttr(): String? = pull.attribute(name = ID_ATTR)

/**
 * Read the current element's `class` attribute as its whitespace-separated
 * tokens, in source order. Returns an empty list when the attribute is
 * absent or blank. Used to build an [ElementMatchKey] for author-CSS matching.
 */
internal fun ParseContext.readClassAttr(): List<String> =
    pull
        .attribute(name = CLASS_ATTR)
        ?.split(regex = WHITESPACE_RUN)
        ?.filter { it.isNotEmpty() }
        ?: emptyList()

/**
 * Collect all raw attribute name→value pairs from the current START event
 * into a map. Used to populate [ElementMatchKey.rawAttributes] so attribute
 * selectors (`[attr]`, `[attr=value]`) can match against the element's
 * actual attributes at cascade time.
 */
internal fun ParseContext.readRawAttributes(): Map<String, String> {
    val result = mutableMapOf<String, String>()
    for (i in 0 until pull.attributeCount) {
        result[pull.attributeName(i = i)] = pull.attributeValue(i = i)
    }
    return result
}
