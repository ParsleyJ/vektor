package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect

private const val VIEW_BOX_COMPONENT_COUNT = 4
private const val VIEW_BOX_HEIGHT_INDEX = 3
private const val DEFER_ASPECT_RATIO_KEYWORD = "defer"

// Document-geometry coercers (split from AttributeCoercion.kt):
// viewBox, preserveAspectRatio, points lists.

/**
 * Parse the four-number `viewBox` attribute: `"minX minY width height"`,
 * separated by whitespace and/or commas.
 *
 * Returns `null` on any parse failure (wrong number of components,
 * non-numeric token, …) so the caller can record an issue and fall
 * back to a `null` viewBox.
 */
internal fun parseSvgViewBox(raw: String): Rect? {
    val parts = raw.trim().split(regex = LIST_SEPARATORS).filter { it.isNotEmpty() }
    if (parts.size != VIEW_BOX_COMPONENT_COUNT) {
        return null
    }
    val x = parseSvgFloat(raw = parts[0]) ?: return null
    val y = parseSvgFloat(raw = parts[1]) ?: return null
    val w = parseSvgFloat(raw = parts[2]) ?: return null
    val h = parseSvgFloat(raw = parts[VIEW_BOX_HEIGHT_INDEX]) ?: return null
    return Rect(x = x, y = y, width = w, height = h)
}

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
    val tokens = raw.trim().split(regex = WHITESPACE_RUN).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) {
        return null
    }

    var index = 0

    // Consume optional leading "defer" token silently (semantics unimplemented).
    if (tokens[index] == DEFER_ASPECT_RATIO_KEYWORD) {
        index++
        if (index >= tokens.size) {
            return null
        }
    }

    val alignKeyword = tokens[index]
    index++

    val align =
        when (alignKeyword) {
            "none" -> ParAlignment.NONE
            "xMinYMin" -> ParAlignment.XMIN_YMIN
            "xMidYMin" -> ParAlignment.XMID_YMIN
            "xMaxYMin" -> ParAlignment.XMAX_YMIN
            "xMinYMid" -> ParAlignment.XMIN_YMID
            "xMidYMid" -> ParAlignment.XMID_YMID
            "xMaxYMid" -> ParAlignment.XMAX_YMID
            "xMinYMax" -> ParAlignment.XMIN_YMAX
            "xMidYMax" -> ParAlignment.XMID_YMAX
            "xMaxYMax" -> ParAlignment.XMAX_YMAX
            else -> return null
        }

    val meetOrSlice =
        if (index < tokens.size) {
            val token = tokens[index]
            index++
            when (token) {
                "meet" -> MeetOrSlice.MEET
                "slice" -> MeetOrSlice.SLICE
                else -> return null
            }
        } else {
            MeetOrSlice.MEET
        }

    // The grammar ends after <meetOrSlice>; trailing tokens invalidate.
    if (index != tokens.size) {
        return null
    }

    return PreserveAspectRatio(align = align, meetOrSlice = meetOrSlice)
}

/**
 * Result of parsing a `points` attribute: the [points] recovered and
 * whether the source list was [complete] — `false` when a non-numeric
 * token cut the scan short or a trailing odd coordinate was dropped,
 * so the caller can record a warning while still rendering the valid
 * prefix (matching resvg's error recovery).
 */
internal data class PointsParse(
    val points: List<Point>,
    val complete: Boolean,
)

/**
 * Parse the `points` attribute of `<polygon>`/`<polyline>`: coordinates
 * separated by whitespace and/or commas or packed (`40-0`), paired in order.
 */
internal fun parseSvgPoints(raw: String): PointsParse {
    val scanner = SvgNumberScanner(s = raw.trim())
    val points = mutableListOf<Point>()
    scanner.skipListSeparators()
    while (!scanner.atEnd) {
        val x = scanner.readNumber()
        scanner.skipListSeparators()
        val y = scanner.readNumber()
        // Junk glued to `y` makes the whole pair unreadable.
        if (x == null || y == null || !scanner.atNumberBoundary) {
            return PointsParse(points = points, complete = false)
        }
        points.add(element = Point(x = x, y = y))
        scanner.skipListSeparators()
    }
    return PointsParse(points = points, complete = true)
}
