package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.ShapeRadius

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
private val NO_LENGTH = Length(0f, LengthUnit.USER)

/** The CSS function of a basic shape, then its box unless that is the default one. */
internal fun shapeClip(clip: ClipPathValue.Shape): String {
    val shape = basicShape(clip.shape)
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
        is ClipValue.Rect -> "$RECT_FUNCTION(${listOf(c.top, c.right, c.bottom, c.left).joinToString(transform = ::edge)})"
    }

private fun edge(e: ClipEdge): String =
    when (e) {
        is ClipEdge.Auto -> AUTO_KEYWORD
        is ClipEdge.Offset -> length(e.length)
    }

/** A shape without points or commands is one point: it shows nothing either, and CSS has no empty list. */
private fun basicShape(s: BasicShape): String =
    when (s) {
        is BasicShape.Circle -> {
            "$CIRCLE_FUNCTION(${radius(s.radius)} $POSITION_KEYWORD ${length(s.cx)} ${length(s.cy)})"
        }

        is BasicShape.Ellipse -> {
            "$ELLIPSE_FUNCTION(${radius(s.rx)} ${radius(s.ry)} $POSITION_KEYWORD ${length(s.cx)} ${length(s.cy)})"
        }

        is BasicShape.Inset -> {
            "$INSET_FUNCTION(${listOf(s.top, s.right, s.bottom, s.left).joinToString(" ", transform = ::length)}${corners(s)})"
        }

        is BasicShape.Polygon -> {
            val points = s.points.joinToString { "${length(it.first)} ${length(it.second)}" }.ifEmpty { ORIGIN }
            "$POLYGON_FUNCTION(${rule(s.rule)}$points)"
        }

        is BasicShape.Path -> {
            "$PATH_FUNCTION(${rule(s.rule)}'${pathData(s.data).ifEmpty { MOVE_TO_ORIGIN }}')"
        }
    }

private fun radius(r: ShapeRadius): String =
    when (r) {
        is ShapeRadius.Fixed -> length(r.length)
        is ShapeRadius.ClosestSide -> CLOSEST_SIDE_KEYWORD
        is ShapeRadius.FarthestSide -> FARTHEST_SIDE_KEYWORD
    }

/** One radius when both are equal, else `rx / ry`: without the slash CSS reads two radii as two pairs of corners. */
private fun corners(s: BasicShape.Inset): String =
    when {
        s.rx == NO_LENGTH && s.ry == NO_LENGTH -> ""
        s.rx == s.ry -> " $CORNERS_KEYWORD ${length(s.rx)}"
        else -> " $CORNERS_KEYWORD ${length(s.rx)} / ${length(s.ry)}"
    }

private fun rule(r: FillRule): String =
    when (r) {
        FillRule.NonZero -> ""
        FillRule.EvenOdd -> EVEN_ODD_PREFIX
    }
