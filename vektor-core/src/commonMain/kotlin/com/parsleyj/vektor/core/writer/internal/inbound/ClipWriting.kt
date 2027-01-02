package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipEdge
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.ClipValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.ShapeRadius

private const val CIRCLE_FUNCTION: String = "circle"
private const val ELLIPSE_FUNCTION: String = "ellipse"
private const val INSET_FUNCTION: String = "inset"
private const val POLYGON_FUNCTION: String = "polygon"
private const val PATH_FUNCTION: String = "path"
private const val RECT_FUNCTION: String = "rect"
private const val FILL_BOX_KEYWORD: String = "fill-box"
private const val STROKE_BOX_KEYWORD: String = "stroke-box"
private const val VIEW_BOX_KEYWORD: String = "view-box"
private const val CLOSEST_SIDE_KEYWORD: String = "closest-side"
private const val FARTHEST_SIDE_KEYWORD: String = "farthest-side"
private const val AUTO_KEYWORD: String = "auto"
private const val POSITION_KEYWORD: String = "at"
private const val CORNERS_KEYWORD: String = "round"
private const val EVEN_ODD_PREFIX: String = "evenodd, "
private const val ORIGIN: String = "0px 0px"
private const val THIRD_CORNER: Int = 2
private const val FOURTH_CORNER: Int = 3
private const val THREE_CORNERS: Int = 3
private const val FOUR_CORNERS: Int = 4

/** The CSS function of a basic shape, then its box unless that is the default one. */
internal fun shapeClip(clip: ClipPathValue.Shape): String {
    val shape = basicShape(s = clip.shape)
    return when (clip.referenceBox) {
        GeometryBox.BorderBox -> shape
        GeometryBox.FillBox -> "$shape $FILL_BOX_KEYWORD"
        GeometryBox.StrokeBox -> "$shape $STROKE_BOX_KEYWORD"
        GeometryBox.ViewBox -> "$shape $VIEW_BOX_KEYWORD"
    }
}

/** The value of the deprecated `clip` property. */
internal fun clip(c: ClipValue): String =
    when (c) {
        is ClipValue.Auto -> AUTO_KEYWORD

        is ClipValue.Rect -> "$RECT_FUNCTION(${listOf(
            c.top,
            c.right,
            c.bottom,
            c.left,
        ).joinToString(transform = ::edge)})"
    }

private fun edge(e: ClipEdge): String =
    when (e) {
        is ClipEdge.Auto -> AUTO_KEYWORD
        is ClipEdge.Offset -> length(l = e.length)
    }

/** A shape without points or commands is one point: it shows nothing either, and CSS has no empty list. */
private fun basicShape(s: BasicShape): String =
    when (s) {
        is BasicShape.Circle -> {
            "$CIRCLE_FUNCTION(${radius(r = s.radius)} $POSITION_KEYWORD ${length(l = s.cx)} ${length(l = s.cy)})"
        }

        is BasicShape.Ellipse -> {
            "$ELLIPSE_FUNCTION(${radius(
                r = s.rx,
            )} ${radius(r = s.ry)} $POSITION_KEYWORD ${length(l = s.cx)} ${length(l = s.cy)})"
        }

        is BasicShape.Inset -> {
            "$INSET_FUNCTION(${listOf(
                s.top,
                s.right,
                s.bottom,
                s.left,
            ).joinToString(separator = " ", transform = ::length)}${corners(s = s)})"
        }

        is BasicShape.Polygon -> {
            val points = s.points.joinToString { "${length(l = it.first)} ${length(l = it.second)}" }.ifEmpty { ORIGIN }
            "$POLYGON_FUNCTION(${rule(r = s.rule)}$points)"
        }

        is BasicShape.Path -> {
            "$PATH_FUNCTION(${rule(r = s.rule)}'${pathData(d = s.data).ifEmpty { MOVE_TO_ORIGIN }}')"
        }
    }

private fun radius(r: ShapeRadius): String =
    when (r) {
        is ShapeRadius.Fixed -> length(l = r.length)
        is ShapeRadius.ClosestSide -> CLOSEST_SIDE_KEYWORD
        is ShapeRadius.FarthestSide -> FARTHEST_SIDE_KEYWORD
    }

private fun corners(s: BasicShape.Inset): String {
    val radii = s.radii
    val corners = listOf(radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft)
    if (corners.all { it.horizontal.value == 0f && it.vertical.value == 0f }) {
        return ""
    }
    val horizontal = corners.map { it.horizontal }
    val vertical = corners.map { it.vertical }
    val first = shorthand(values = horizontal)
    return if (horizontal == vertical) {
        " $CORNERS_KEYWORD $first"
    } else {
        " $CORNERS_KEYWORD $first / ${shorthand(values = vertical)}"
    }
}

private fun shorthand(values: List<Length>): String {
    val count =
        when {
            values[FOURTH_CORNER] != values[1] -> FOUR_CORNERS
            values[THIRD_CORNER] != values[0] -> THREE_CORNERS
            values[1] != values[0] -> 2
            else -> 1
        }
    return values.take(n = count).joinToString(separator = " ", transform = ::length)
}

private fun rule(r: FillRule): String =
    when (r) {
        FillRule.NonZero -> ""
        FillRule.EvenOdd -> EVEN_ODD_PREFIX
    }
