package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.ShapeRadius
import kotlinx.collections.immutable.toPersistentList

private const val SHAPE_POSITION_KEYWORD = "at"
private const val INSET_ROUND_KEYWORD = "round"
private const val EVEN_ODD_FILL_KEYWORD = "evenodd"
private const val NON_ZERO_FILL_KEYWORD = "nonzero"
private const val CENTER_PERCENT = 50f
private const val MAX_INSET_EDGES = 4
private const val LEFT_INSET_INDEX = 3
private const val COMMA_SEPARATOR = ","

// CSS basic-shape clip coercers (split from AttributeCoercion.kt):
// clip-path shape functions (circle/ellipse/inset/polygon/path).

/**
 * The CSS `<basic-shape>` function names valid in `clip-path`
 * (`circle()`, `ellipse()`, `inset()`, `polygon()`, `path()`). A
 * `clip-path` value whose trimmed form starts with one of these (before
 * the `(`) is routed to [parseSvgBasicShapeClip] rather than the
 * `url(#ref)` grammar.
 */
private val BASIC_SHAPE_CLIP_FUNCTIONS: List<String> =
    listOf("circle", "ellipse", "inset", "polygon", "path")

/**
 * Whether [raw] is a CSS `<basic-shape>` function value (`circle(...)`,
 * `ellipse(...)`, `inset(...)`, `polygon(...)`, `path(...)`) as opposed
 * to a `url(#ref)` / `none` clip-path. Matches the function token up to
 * the first `(`; the body is parsed (or stubbed) by
 * [parseSvgBasicShapeClip].
 */
internal fun isBasicShapeClip(raw: String): Boolean {
    val trimmed = raw.trim()
    val paren = trimmed.indexOf('(')
    if (paren <= 0) {
        return false
    }
    val fn = trimmed.substring(0, paren).trim().lowercase()
    return fn in BASIC_SHAPE_CLIP_FUNCTIONS
}

/**
 * Parse a CSS `<basic-shape>` `clip-path` value
 * (`circle()`/`ellipse()`/`inset()`/`polygon()`/`path()`, with an
 * optional trailing `<geometry-box>`) into a [ClipPathValue.Shape].
 *
 * Returns `null` on any parse failure so the caller can warn and leave
 * the property unset.
 */
internal fun parseSvgBasicShapeClip(raw: String): ClipPathValue? {
    val trimmed = raw.trim()
    val parenOpen = trimmed.indexOf('(')
    if (parenOpen <= 0) {
        return null
    }
    val parenClose = trimmed.lastIndexOf(')')
    if (parenClose <= parenOpen) {
        return null
    }

    val fn = trimmed.substring(0, parenOpen).trim().lowercase()
    val body = trimmed.substring(parenOpen + 1, parenClose).trim()
    val after = trimmed.substring(parenClose + 1).trim()

    val referenceBox = parseGeometryBox(after)

    val shape =
        when (fn) {
            "circle" -> parseBasicShapeCircle(body)
            "ellipse" -> parseBasicShapeEllipse(body)
            "inset" -> parseBasicShapeInset(body)
            "polygon" -> parseBasicShapePolygon(body)
            "path" -> parseBasicShapePath(body)
            else -> null
        } ?: return null

    return ClipPathValue.Shape(shape, referenceBox ?: GeometryBox.BorderBox)
}

/** Parse an optional trailing `<geometry-box>` keyword; `null` if absent or unrecognised. */
private fun parseGeometryBox(after: String): GeometryBox? =
    when (after.trim().lowercase()) {
        "border-box" -> GeometryBox.BorderBox
        "fill-box" -> GeometryBox.FillBox
        "stroke-box" -> GeometryBox.StrokeBox
        "view-box" -> GeometryBox.ViewBox
        "" -> null
        else -> null
    }

/**
 * Parse `circle( <radius>? (at <cx> <cy>)? )`.
 * Radius: length | `%` | `closest-side` | `farthest-side`; defaults to ClosestSide.
 * `at` position defaults to 50% 50%.
 *
 * Accepted forms: `circle()`, `circle(at <cx> <cy>)`,
 * `circle(<radius> at <cx> <cy>)`.
 * A radius without `at` (e.g. `circle(40%)`) is not accepted; return null.
 */
private fun parseBasicShapeCircle(body: String): BasicShape.Circle? {
    val tokens = tokeniseShapeArgs(body)
    val atIdx = tokens.indexOfFirst { it.equals(SHAPE_POSITION_KEYWORD, ignoreCase = true) }
    val radius: ShapeRadius
    var idx: Int
    when {
        tokens.isEmpty() -> {
            // circle() — all defaults
            radius = ShapeRadius.ClosestSide
            idx = 0
        }

        atIdx == 0 -> {
            // circle(at <cx> <cy>) — default radius, explicit position
            radius = ShapeRadius.ClosestSide
            idx = 1
        }

        atIdx > 0 -> {
            // circle(<radius> at <cx> <cy>)
            radius = parseShapeRadius(tokens[0]) ?: return null
            if (atIdx != 1) {
                return null
            } // unexpected tokens before "at"
            idx = atIdx + 1
        }

        else -> {
            // No "at" and non-empty body — unsupported form (e.g. circle(40%))
            return null
        }
    }
    val cx: Length
    val cy: Length
    if (idx < tokens.size) {
        if (tokens.size - idx < 2) {
            return null
        }
        cx = parseSvgLength(tokens[idx++]) ?: return null
        cy = parseSvgLength(tokens[idx++]) ?: return null
    } else {
        cx = Length(CENTER_PERCENT, LengthUnit.PERCENT)
        cy = Length(CENTER_PERCENT, LengthUnit.PERCENT)
    }
    if (idx != tokens.size) {
        return null
    }
    return BasicShape.Circle(radius, cx, cy)
}

/**
 * Parse `ellipse( (<rx> <ry>)? (at <cx> <cy>)? )`.
 * Defaults: rx/ry = ClosestSide; cx/cy = 50% 50%.
 */
private fun parseBasicShapeEllipse(body: String): BasicShape.Ellipse? {
    val tokens = tokeniseShapeArgs(body)
    val atIdx = tokens.indexOfFirst { it.equals(SHAPE_POSITION_KEYWORD, ignoreCase = true) }
    val rx: ShapeRadius
    val ry: ShapeRadius
    val cx: Length
    val cy: Length
    if (atIdx < 0) {
        when (tokens.size) {
            0 -> {
                rx = ShapeRadius.ClosestSide
                ry = ShapeRadius.ClosestSide
                cx = Length(CENTER_PERCENT, LengthUnit.PERCENT)
                cy = Length(CENTER_PERCENT, LengthUnit.PERCENT)
            }

            2 -> {
                rx = parseShapeRadius(tokens[0]) ?: return null
                ry = parseShapeRadius(tokens[1]) ?: return null
                cx = Length(CENTER_PERCENT, LengthUnit.PERCENT)
                cy = Length(CENTER_PERCENT, LengthUnit.PERCENT)
            }

            else -> {
                return null
            }
        }
    } else {
        val radialPart = tokens.subList(0, atIdx)
        val positionPart = tokens.subList(atIdx + 1, tokens.size)
        when (radialPart.size) {
            0 -> {
                rx = ShapeRadius.ClosestSide
                ry = ShapeRadius.ClosestSide
            }

            2 -> {
                rx = parseShapeRadius(radialPart[0]) ?: return null
                ry = parseShapeRadius(radialPart[1]) ?: return null
            }

            else -> {
                return null
            }
        }
        if (positionPart.size != 2) {
            return null
        }
        cx = parseSvgLength(positionPart[0]) ?: return null
        cy = parseSvgLength(positionPart[1]) ?: return null
    }
    return BasicShape.Ellipse(rx, ry, cx, cy)
}

/**
 * Parse `inset( <t> <r>? <b>? <l>? (round <rx> <ry>?)? )`.
 * 1-4 edge shorthand expansion; optional `round <rx> [<ry>]`.
 */
private fun parseBasicShapeInset(body: String): BasicShape.Inset? {
    val tokens = tokeniseShapeArgs(body)
    val roundIdx = tokens.indexOfFirst { it.equals(INSET_ROUND_KEYWORD, ignoreCase = true) }
    val edgeTokens =
        if (roundIdx < 0) {
            tokens
        } else {
            tokens.subList(0, roundIdx)
        }
    val roundTokens =
        if (roundIdx < 0) {
            emptyList()
        } else {
            tokens.subList(roundIdx + 1, tokens.size)
        }

    if (edgeTokens.isEmpty() || edgeTokens.size > MAX_INSET_EDGES) {
        return null
    }
    val lengths = edgeTokens.map { parseSvgLength(it) ?: return null }
    val top = lengths[0]
    val right =
        if (lengths.size > 1) {
            lengths[1]
        } else {
            top
        }
    val bottom =
        if (lengths.size > 2) {
            lengths[2]
        } else {
            top
        }
    val left =
        if (lengths.size == MAX_INSET_EDGES) {
            lengths[LEFT_INSET_INDEX]
        } else {
            right
        }

    val rx: Length
    val ry: Length
    when (roundTokens.size) {
        0 -> {
            rx = Length(0f, LengthUnit.USER)
            ry = Length(0f, LengthUnit.USER)
        }

        1 -> {
            rx = parseSvgLength(roundTokens[0]) ?: return null
            ry = rx
        }

        2 -> {
            rx = parseSvgLength(roundTokens[0]) ?: return null
            ry = parseSvgLength(roundTokens[1]) ?: return null
        }

        else -> {
            return null
        }
    }
    return BasicShape.Inset(top, right, bottom, left, rx, ry)
}

/**
 * Parse `polygon( (<fill-rule>)? x1 y1, x2 y2, … )`.
 * Optional leading `nonzero`/`evenodd`; defaults NonZero.
 * Points are comma-separated pairs.
 */
private fun parseBasicShapePolygon(body: String): BasicShape.Polygon? {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) {
        return null
    }

    var rule = FillRule.NonZero
    var rest = trimmed
    val lcTrimmed = trimmed.lowercase()
    if (lcTrimmed.startsWith(EVEN_ODD_FILL_KEYWORD)) {
        rule = FillRule.EvenOdd
        rest =
            trimmed
                .substring(EVEN_ODD_FILL_KEYWORD.length)
                .trimStart()
                .removePrefix(COMMA_SEPARATOR)
                .trimStart()
    } else if (lcTrimmed.startsWith(NON_ZERO_FILL_KEYWORD)) {
        rest =
            trimmed
                .substring(NON_ZERO_FILL_KEYWORD.length)
                .trimStart()
                .removePrefix(COMMA_SEPARATOR)
                .trimStart()
    }

    if (rest.isEmpty()) {
        return null
    }
    val pointPairs = rest.split(',')
    val points = mutableListOf<Pair<Length, Length>>()
    for (pair in pointPairs) {
        val parts = pair.trim().split(WHITESPACE_RUN).filter { it.isNotEmpty() }
        if (parts.size != 2) {
            return null
        }
        val x = parseSvgLength(parts[0]) ?: return null
        val y = parseSvgLength(parts[1]) ?: return null
        points.add(x to y)
    }
    if (points.isEmpty()) {
        return null
    }
    return BasicShape.Polygon(rule, points.toPersistentList())
}

/**
 * Parse `path( (<fill-rule>,)? "<d>" )`.
 * Optional leading `nonzero`/`evenodd` followed by comma and quoted d-string.
 */
private fun parseBasicShapePath(body: String): BasicShape.Path? {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) {
        return null
    }

    var rule = FillRule.NonZero
    var rest = trimmed
    val lcTrimmed = trimmed.lowercase()
    if (lcTrimmed.startsWith(EVEN_ODD_FILL_KEYWORD)) {
        rule = FillRule.EvenOdd
        rest =
            trimmed
                .substring(EVEN_ODD_FILL_KEYWORD.length)
                .trim()
                .removePrefix(COMMA_SEPARATOR)
                .trim()
    } else if (lcTrimmed.startsWith(NON_ZERO_FILL_KEYWORD)) {
        rest =
            trimmed
                .substring(NON_ZERO_FILL_KEYWORD.length)
                .trim()
                .removePrefix(COMMA_SEPARATOR)
                .trim()
    }

    // The d-string must be quoted (single or double quotes)
    val dStr =
        rest.removeSurrounding("'").let {
            if (it != rest) {
                it
            } else {
                rest.removeSurrounding("\"")
            }
        }
    if (dStr == rest && (rest.startsWith('\'') || rest.startsWith('"'))) {
        return null
    }
    if (dStr == rest) {
        return null
    } // No quotes found

    val parsed = parseSvgPathData(dStr)
    if (parsed.data.commands.isEmpty()) {
        return null
    }
    return BasicShape.Path(rule, parsed.data)
}

/** Parse a `<shape-radius>`: `closest-side`, `farthest-side`, or a `<length>`. */
private fun parseShapeRadius(token: String): ShapeRadius? =
    when (token.trim().lowercase()) {
        "closest-side" -> {
            ShapeRadius.ClosestSide
        }

        "farthest-side" -> {
            ShapeRadius.FarthestSide
        }

        else -> {
            val len = parseSvgLength(token) ?: return null
            ShapeRadius.Fixed(len)
        }
    }

/**
 * Split a shape function body into whitespace-separated tokens,
 * preserving commas as token separators but NOT as separate tokens
 * (commas are treated as whitespace between coordinate pairs for
 * everything except polygon, which handles its own comma splitting).
 */
private fun tokeniseShapeArgs(body: String): List<String> = body.trim().split(LIST_SEPARATORS).filter { it.isNotEmpty() }
