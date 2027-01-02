package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.InsetCorner
import com.parsleyj.vektor.document.style.InsetRadii
import com.parsleyj.vektor.document.style.ShapeRadius
import kotlinx.collections.immutable.toPersistentList

private const val INSET_ROUND_KEYWORD = "round"
private const val RADII_SEPARATOR = "/"
private const val EVEN_ODD_FILL_KEYWORD = "evenodd"
private const val NON_ZERO_FILL_KEYWORD = "nonzero"
private const val MAX_INSET_EDGES = 4
private const val LEFT_INSET_INDEX = 3
private const val MAX_INSET_CORNERS = 4
private const val BOTTOM_LEFT_CORNER_INDEX = 3
private const val COMMA_SEPARATOR = ","
private const val BORDER_BOX_KEYWORD = "border-box"
private const val FILL_BOX_KEYWORD = "fill-box"
private const val STROKE_BOX_KEYWORD = "stroke-box"
private const val VIEW_BOX_KEYWORD = "view-box"
private const val MARGIN_BOX_KEYWORD = "margin-box"
private const val PADDING_BOX_KEYWORD = "padding-box"
private const val CONTENT_BOX_KEYWORD = "content-box"

// CSS basic-shape clip coercers (split from AttributeCoercion.kt):
// clip-path shape functions (circle/ellipse/inset/polygon/path).

/**
 * The CSS `<basic-shape>` function names valid in `clip-path`
 * (`circle()`, `ellipse()`, `inset()`, `polygon()`, `path()`). A
 * `clip-path` value whose last word before the first `(` is one of
 * these — an optional `<geometry-box>` keyword may stand before it — is
 * routed to [parseSvgBasicShapeClip] rather than the `url(#ref)` grammar.
 */
private val BASIC_SHAPE_CLIP_FUNCTIONS: List<String> =
    listOf("circle", "ellipse", "inset", "polygon", "path")

/**
 * Whether [raw] is a CSS `<basic-shape>` function value (`circle(...)`,
 * `ellipse(...)`, `inset(...)`, `polygon(...)`, `path(...)`), with an
 * optional `<geometry-box>` keyword before or after it, as opposed to a
 * `url(#ref)` / `none` clip-path. Matches the function name — the last
 * word before the first `(` — so a box keyword may stand before it and
 * the quoted body of `path('…')` cannot confuse the match. The body is
 * parsed (or stubbed) by [parseSvgBasicShapeClip].
 */
internal fun isBasicShapeClip(raw: String): Boolean {
    val trimmed = raw.trim()
    val paren = trimmed.indexOf(char = '(')
    if (paren <= 0) {
        return false
    }
    val words =
        trimmed
            .substring(startIndex = 0, endIndex = paren)
            .trim()
            .lowercase()
            .split(regex = WHITESPACE_RUN)
            .filter { it.isNotEmpty() }
    val fn = words.lastOrNull() ?: return false
    return fn in BASIC_SHAPE_CLIP_FUNCTIONS
}

/**
 * Parse a CSS `<basic-shape>` `clip-path` value
 * (`circle()`/`ellipse()`/`inset()`/`polygon()`/`path()`, with an
 * optional `<geometry-box>` keyword before or after the function) into a
 * [ClipPathValue.Shape].
 *
 * Returns `null` on any parse failure — a word that is no box where the
 * box may stand, two box keywords, a negative radius — so the caller can
 * warn and ignore the value.
 */
internal fun parseSvgBasicShapeClip(raw: String): ClipPathValue? {
    val trimmed = raw.trim()
    val parenOpen = trimmed.indexOf(char = '(')
    if (parenOpen <= 0) {
        return null
    }
    val parenClose = trimmed.lastIndexOf(char = ')')
    if (parenClose <= parenOpen) {
        return null
    }

    val beforeWords =
        trimmed
            .substring(startIndex = 0, endIndex = parenOpen)
            .trim()
            .lowercase()
            .split(regex = WHITESPACE_RUN)
            .filter { it.isNotEmpty() }
    val body = trimmed.substring(startIndex = parenOpen + 1, endIndex = parenClose).trim()
    val after = trimmed.substring(startIndex = parenClose + 1).trim()

    val fn = beforeWords.lastOrNull() ?: return null
    val referenceBox = parseGeometryBox(leadingWords = beforeWords.dropLast(n = 1), after = after) ?: return null

    val shape =
        when (fn) {
            "circle" -> parseBasicShapeCircle(body = body)
            "ellipse" -> parseBasicShapeEllipse(body = body)
            "inset" -> parseBasicShapeInset(body = body)
            "polygon" -> parseBasicShapePolygon(body = body)
            "path" -> parseBasicShapePath(body = body)
            else -> null
        } ?: return null

    return ClipPathValue.Shape(shape = shape, referenceBox = referenceBox)
}

/**
 * The reference box of a clip shape: the single `<geometry-box>` keyword that may stand
 * before or after the function, or [GeometryBox.BorderBox] when there is none.
 * [leadingWords] are the lower-cased words before the function name, [after] the text
 * after its closing `)`. Returns `null` when those words are no box keyword or two
 * boxes, so the caller can warn and ignore the value. For SVG elements `margin-box`
 * means the stroke box and `padding-box` and `content-box` the fill box.
 */
private fun parseGeometryBox(
    leadingWords: List<String>,
    after: String,
): GeometryBox? {
    val boxWords = leadingWords + after.split(regex = WHITESPACE_RUN).filter { it.isNotEmpty() }
    if (boxWords.size > 1) {
        return null
    }
    if (boxWords.isEmpty()) {
        return GeometryBox.BorderBox
    }
    return when (boxWords.first().trim().lowercase()) {
        BORDER_BOX_KEYWORD -> GeometryBox.BorderBox
        FILL_BOX_KEYWORD -> GeometryBox.FillBox
        STROKE_BOX_KEYWORD -> GeometryBox.StrokeBox
        VIEW_BOX_KEYWORD -> GeometryBox.ViewBox
        MARGIN_BOX_KEYWORD -> GeometryBox.StrokeBox
        PADDING_BOX_KEYWORD -> GeometryBox.FillBox
        CONTENT_BOX_KEYWORD -> GeometryBox.FillBox
        else -> null
    }
}

/**
 * Parse inset edges and the optional border-radius shorthand.
 * Negative edges stay allowed; a negative corner radius makes the value unreadable.
 */
private fun parseBasicShapeInset(body: String): BasicShape.Inset? {
    val tokens = tokeniseShapeArgs(body = body.replace(oldValue = RADII_SEPARATOR, newValue = " $RADII_SEPARATOR "))
    val roundIdx = tokens.indexOfFirst { it.equals(other = INSET_ROUND_KEYWORD, ignoreCase = true) }
    val edgeTokens =
        if (roundIdx < 0) {
            tokens
        } else {
            tokens.subList(fromIndex = 0, toIndex = roundIdx)
        }
    val roundTokens =
        if (roundIdx < 0) {
            emptyList()
        } else {
            tokens.subList(fromIndex = roundIdx + 1, toIndex = tokens.size)
        }

    if (edgeTokens.isEmpty() || edgeTokens.size > MAX_INSET_EDGES) {
        return null
    }
    val lengths = edgeTokens.map { parseSvgLength(raw = it) ?: return null }
    val top = lengths[0]
    val right = lengths.getOrElse(index = 1) { top }
    val bottom = lengths.getOrElse(index = 2) { top }
    val left = lengths.getOrElse(index = LEFT_INSET_INDEX) { right }
    if (roundIdx < 0) {
        return BasicShape.Inset(top = top, right = right, bottom = bottom, left = left, radii = InsetRadii.SHARP)
    }
    val slash = roundTokens.indexOf(element = RADII_SEPARATOR)
    val horizontalTokens =
        if (slash < 0) {
            roundTokens
        } else {
            roundTokens.subList(fromIndex = 0, toIndex = slash)
        }
    val horizontal = parseInsetRadii(tokens = horizontalTokens) ?: return null
    val vertical =
        if (slash < 0) {
            horizontal
        } else {
            parseInsetRadii(tokens = roundTokens.subList(fromIndex = slash + 1, toIndex = roundTokens.size))
                ?: return null
        }
    val corners = horizontal.indices.map { InsetCorner(horizontal = horizontal[it], vertical = vertical[it]) }
    return BasicShape.Inset(
        top = top,
        right = right,
        bottom = bottom,
        left = left,
        radii =
            InsetRadii(
                topLeft = corners[0],
                topRight = corners[1],
                bottomRight = corners[2],
                bottomLeft = corners[BOTTOM_LEFT_CORNER_INDEX],
            ),
    )
}

private fun parseInsetRadii(tokens: List<String>): List<Length>? {
    if (tokens.isEmpty() || tokens.size > MAX_INSET_CORNERS) {
        return null
    }
    val values = tokens.map { parseSvgLength(raw = it) ?: return null }
    if (values.any { it.value < 0f }) {
        return null
    }
    val first = values[0]
    val second = values.getOrElse(index = 1) { first }
    return listOf(
        first,
        second,
        values.getOrElse(index = 2) {
            first
        },
        values.getOrElse(index = BOTTOM_LEFT_CORNER_INDEX) { second },
    )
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
    if (lcTrimmed.startsWith(prefix = EVEN_ODD_FILL_KEYWORD)) {
        rule = FillRule.EvenOdd
        rest =
            trimmed
                .substring(startIndex = EVEN_ODD_FILL_KEYWORD.length)
                .trimStart()
                .removePrefix(prefix = COMMA_SEPARATOR)
                .trimStart()
    } else if (lcTrimmed.startsWith(prefix = NON_ZERO_FILL_KEYWORD)) {
        rest =
            trimmed
                .substring(startIndex = NON_ZERO_FILL_KEYWORD.length)
                .trimStart()
                .removePrefix(prefix = COMMA_SEPARATOR)
                .trimStart()
    }

    if (rest.isEmpty()) {
        return null
    }
    val pointPairs = rest.split(',')
    val points = mutableListOf<Pair<Length, Length>>()
    for (pair in pointPairs) {
        val parts = pair.trim().split(regex = WHITESPACE_RUN).filter { it.isNotEmpty() }
        if (parts.size != 2) {
            return null
        }
        val x = parseSvgLength(raw = parts[0]) ?: return null
        val y = parseSvgLength(raw = parts[1]) ?: return null
        points.add(element = x to y)
    }
    if (points.isEmpty()) {
        return null
    }
    return BasicShape.Polygon(rule = rule, points = points.toPersistentList())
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
    if (lcTrimmed.startsWith(prefix = EVEN_ODD_FILL_KEYWORD)) {
        rule = FillRule.EvenOdd
        rest =
            trimmed
                .substring(startIndex = EVEN_ODD_FILL_KEYWORD.length)
                .trim()
                .removePrefix(prefix = COMMA_SEPARATOR)
                .trim()
    } else if (lcTrimmed.startsWith(prefix = NON_ZERO_FILL_KEYWORD)) {
        rest =
            trimmed
                .substring(startIndex = NON_ZERO_FILL_KEYWORD.length)
                .trim()
                .removePrefix(prefix = COMMA_SEPARATOR)
                .trim()
    }

    // The d-string must be quoted (single or double quotes)
    val dStr =
        rest.removeSurrounding(delimiter = "'").let {
            if (it != rest) {
                it
            } else {
                rest.removeSurrounding(delimiter = "\"")
            }
        }
    if (dStr == rest && (rest.startsWith(char = '\'') || rest.startsWith(char = '"'))) {
        return null
    }
    if (dStr == rest) {
        return null
    } // No quotes found

    val parsed = parseSvgPathData(raw = dStr)
    if (parsed.data.commands.isEmpty()) {
        return null
    }
    return BasicShape.Path(rule = rule, data = parsed.data)
}

/** Parse a `<shape-radius>`: `closest-side`, `farthest-side`, or a non-negative `<length>`. */
internal fun parseShapeRadius(token: String): ShapeRadius? =
    when (token.trim().lowercase()) {
        "closest-side" -> {
            ShapeRadius.ClosestSide
        }

        "farthest-side" -> {
            ShapeRadius.FarthestSide
        }

        else -> {
            val len = parseSvgLength(raw = token) ?: return null
            if (len.value < 0f) {
                return null
            }
            ShapeRadius.Fixed(length = len)
        }
    }

/**
 * Split a shape function body into whitespace-separated tokens,
 * preserving commas as token separators but NOT as separate tokens
 * (commas are treated as whitespace between coordinate pairs for
 * everything except polygon, which handles its own comma splitting).
 */
internal fun tokeniseShapeArgs(body: String): List<String> =
    body.trim().split(regex = LIST_SEPARATORS).filter { it.isNotEmpty() }
