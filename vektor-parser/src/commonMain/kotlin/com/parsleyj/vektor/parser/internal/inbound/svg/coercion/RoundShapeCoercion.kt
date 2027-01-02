package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ShapeRadius

private const val SHAPE_POSITION_KEYWORD = "at"
private const val CENTER_KEYWORD = "center"
private const val LEFT_KEYWORD = "left"
private const val RIGHT_KEYWORD = "right"
private const val TOP_KEYWORD = "top"
private const val BOTTOM_KEYWORD = "bottom"
private const val CENTER_PERCENT = 50f
private const val END_PERCENT = 100f

private val START = Length(value = 0f, unit = LengthUnit.PERCENT)
private val CENTER = Length(value = CENTER_PERCENT, unit = LengthUnit.PERCENT)
private val END = Length(value = END_PERCENT, unit = LengthUnit.PERCENT)
private val HORIZONTAL_SIDES = mapOf(LEFT_KEYWORD to START, CENTER_KEYWORD to CENTER, RIGHT_KEYWORD to END)
private val VERTICAL_SIDES = mapOf(TOP_KEYWORD to START, CENTER_KEYWORD to CENTER, BOTTOM_KEYWORD to END)

/**
 * Parse `circle( <radius>? (at <position>)? )`.
 * Radius: length | `%` | `closest-side` | `farthest-side`; defaults to ClosestSide.
 */
internal fun parseBasicShapeCircle(body: String): BasicShape.Circle? {
    val round = parseRoundShape(body = body) ?: return null
    val radius =
        when (round.radii.size) {
            0 -> ShapeRadius.ClosestSide
            1 -> round.radii.single()
            else -> return null
        }
    return BasicShape.Circle(radius = radius, cx = round.cx, cy = round.cy)
}

/** Parse `ellipse( (<rx> <ry>)? (at <position>)? )`. Both radii default to ClosestSide. */
internal fun parseBasicShapeEllipse(body: String): BasicShape.Ellipse? {
    val round = parseRoundShape(body = body) ?: return null
    return when (round.radii.size) {
        0 ->
            BasicShape.Ellipse(
                rx = ShapeRadius.ClosestSide,
                ry = ShapeRadius.ClosestSide,
                cx = round.cx,
                cy = round.cy,
            )

        2 -> BasicShape.Ellipse(rx = round.radii[0], ry = round.radii[1], cx = round.cx, cy = round.cy)

        else -> null
    }
}

/** What `circle()` and `ellipse()` have in common. */
private class RoundShape(
    val radii: List<ShapeRadius>,
    val cx: Length,
    val cy: Length,
)

private fun parseRoundShape(body: String): RoundShape? {
    val tokens = tokeniseShapeArgs(body = body).map { it.lowercase() }
    val at = tokens.indexOf(element = SHAPE_POSITION_KEYWORD)
    val position: List<String>
    val written: List<String>
    if (at < 0) {
        written = tokens
        position = listOf(element = CENTER_KEYWORD)
    } else {
        written = tokens.take(n = at)
        position = tokens.drop(n = at + 1)
    }
    val radii = written.map { parseShapeRadius(token = it) ?: return null }
    return parsePosition(words = position) { cx, cy -> RoundShape(radii = radii, cx = cx, cy = cy) }
}

/**
 * Give [create] the place that one or two [words] name: lengths, percentages or the keywords of `transform-origin`.
 * Two keywords can come in any order. A missing one is `center`.
 */
private fun <T> parsePosition(
    words: List<String>,
    create: (Length, Length) -> T,
): T? {
    if (words.size !in 1..2) {
        return null
    }
    val first = words.first()
    val second = words.getOrElse(index = 1) { CENTER_KEYWORD }
    val x = HORIZONTAL_SIDES[second]
    val y = VERTICAL_SIDES[first]
    if (x != null && y != null) {
        return create(x, y)
    }
    return create(
        HORIZONTAL_SIDES[first] ?: parseSvgLength(raw = first) ?: return null,
        VERTICAL_SIDES[second] ?: parseSvgLength(raw = second) ?: return null,
    )
}
