package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.MeetOrSlice
import com.parsleyj.vektor.core.ParAlignment
import com.parsleyj.vektor.core.Point
import com.parsleyj.vektor.core.PreserveAspectRatio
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
 * Parses the SVG `preserveAspectRatio` attribute value.
 *
 * The accepted grammar is `[defer] <align> [<meetOrSlice>]` where:
 * - `defer` is an optional leading token; when present it is silently consumed
 *   (the `defer` semantics apply to `<image>` only and are not implemented).
 *   No warning is emitted by this function; callers may warn on the `null`
 *   return path but `defer` alone does not cause a null return.
 * - `<align>` is one of the ten case-sensitive keywords:
 *   `none`, `xMinYMin`, `xMidYMin`, `xMaxYMin`, `xMinYMid`, `xMidYMid`,
 *   `xMaxYMid`, `xMinYMax`, `xMidYMax`, `xMaxYMax`.
 * - `<meetOrSlice>` is the optional trailing `meet` or `slice` token;
 *   omitting it defaults to `meet` per the SVG spec.
 *
 * Returns `null` when the input cannot be matched (unrecognised align keyword,
 * unrecognised meetOrSlice token, trailing tokens after the grammar ends, or
 * empty input after trimming), so the caller can fall back to
 * [PreserveAspectRatio.DEFAULT] and record a parse warning.
 *
 * @param raw The raw attribute string as it appears in the SVG source.
 * @return The parsed [PreserveAspectRatio], or `null` on parse failure.
 */
internal fun parseSvgPreserveAspectRatio(raw: String): PreserveAspectRatio? {
    val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return null

    var index = 0

    // Consume optional leading "defer" token silently (semantics unimplemented).
    if (tokens[index] == "defer") {
        index++
        if (index >= tokens.size) return null
    }

    val alignKeyword = tokens[index]
    index++

    val align = when (alignKeyword) {
        "none"     -> ParAlignment.NONE
        "xMinYMin" -> ParAlignment.XMIN_YMIN
        "xMidYMin" -> ParAlignment.XMID_YMIN
        "xMaxYMin" -> ParAlignment.XMAX_YMIN
        "xMinYMid" -> ParAlignment.XMIN_YMID
        "xMidYMid" -> ParAlignment.XMID_YMID
        "xMaxYMid" -> ParAlignment.XMAX_YMID
        "xMinYMax" -> ParAlignment.XMIN_YMAX
        "xMidYMax" -> ParAlignment.XMID_YMAX
        "xMaxYMax" -> ParAlignment.XMAX_YMAX
        else       -> return null
    }

    val meetOrSlice = if (index < tokens.size) {
        val token = tokens[index]
        index++
        when (token) {
            "meet"  -> MeetOrSlice.MEET
            "slice" -> MeetOrSlice.SLICE
            else    -> return null
        }
    } else {
        MeetOrSlice.MEET
    }

    // The grammar ends after <meetOrSlice>; trailing tokens invalidate.
    if (index != tokens.size) return null

    return PreserveAspectRatio(align, meetOrSlice)
}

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
