package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.Point
import com.parsleyj.vektor.core.Rect

/**
 * Parse a single floating-point SVG attribute value.
 *
 * Only handles the bare-number form today (used by `cx`, `cy`, `r`
 * on `<circle>`). Unit suffixes (`px`, `em`, `%`, …) land with the
 * `Length` parser in a later phase.
 */
internal fun parseSvgFloat(raw: String): Float? = raw.trim().toFloatOrNull()

/**
 * Parse an SVG color attribute via [Color.parse], delegating to
 * `:vektor-core`'s CSS3 color parser. Surrounding whitespace is
 * tolerated.
 */
internal fun parseSvgColor(raw: String): Color? = Color.parse(raw)

/**
 * Parse the four-number `viewBox` attribute: `"minX minY width height"`,
 * separated by whitespace and/or commas.
 *
 * Returns `null` on any parse failure (wrong number of components,
 * non-numeric token, …) so the caller can record an issue and fall
 * back to a `null` viewBox.
 */
internal fun parseSvgViewBox(raw: String): Rect? {
    val parts = raw.trim().split(VIEWBOX_SEPARATORS).filter { it.isNotEmpty() }
    if (parts.size != 4) return null
    val x = parts[0].toFloatOrNull() ?: return null
    val y = parts[1].toFloatOrNull() ?: return null
    val w = parts[2].toFloatOrNull() ?: return null
    val h = parts[3].toFloatOrNull() ?: return null
    return Rect(x, y, w, h)
}

private val VIEWBOX_SEPARATORS = Regex("[\\s,]+")

/**
 * Result of parsing a `points` attribute: the [points] recovered and
 * whether the source list was [complete] — `false` when a non-numeric
 * token cut the scan short or a trailing odd coordinate was dropped,
 * so the caller can record a warning while still rendering the valid
 * prefix (matching resvg's error recovery).
 */
internal data class PointsParse(val points: List<Point>, val complete: Boolean)

/**
 * Parse the `points` attribute of `<polygon>`/`<polyline>`:
 * coordinates separated by whitespace and/or commas, paired in order.
 */
internal fun parseSvgPoints(raw: String): PointsParse {
    val tokens = raw.trim().split(VIEWBOX_SEPARATORS).filter { it.isNotEmpty() }
    val coords = mutableListOf<Float>()
    var complete = true
    for (token in tokens) {
        val value = token.toFloatOrNull()
        if (value == null) {
            complete = false
            break
        }
        coords.add(value)
    }
    if (complete && coords.size % 2 != 0) complete = false
    val points = List(coords.size / 2) { i -> Point(coords[2 * i], coords[2 * i + 1]) }
    return PointsParse(points, complete)
}
