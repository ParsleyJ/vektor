package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData

private const val WHOLE_NUMBER_SUFFIX: String = ".0"
private const val PERCENT_SUFFIX: String = "%"
private const val MATRIX_FUNCTION: String = "matrix"
private const val PAR_SLICE_KEYWORD: String = "slice"
private const val ARC_FLAG_SET: String = "1"
private const val ARC_FLAG_CLEAR: String = "0"
private const val MOVE_TO_COMMAND: String = "M"

/** The move to where a path begins that has none. */
internal const val MOVE_TO_ORIGIN: String = "$MOVE_TO_COMMAND 0 0"
private const val LINE_TO_COMMAND: String = "L"
private const val CUBIC_TO_COMMAND: String = "C"
private const val QUAD_TO_COMMAND: String = "Q"
private const val ARC_TO_COMMAND: String = "A"
private const val CLOSE_COMMAND: String = "Z"

/**
 * A number that reads back to the same [Float] (ADR-0027 §3). A non-finite value has no SVG form: it becomes
 * [NON_FINITE_MARK], and [serialize] drops and reports any attribute
 * holding it.
 */
internal fun num(v: Float): String =
    if (v.isFinite()) {
        v.toString().removeSuffix(suffix = WHOLE_NUMBER_SUFFIX)
    } else {
        NON_FINITE_MARK
    }

/**
 * U+FFFF is not an XML character, so no valid value holds it; an authored
 * value that does is dropped and reported the same way.
 */
internal const val NON_FINITE_MARK: String = "\uFFFF"

internal fun numList(values: List<Float>): String = values.joinToString(separator = " ") { num(v = it) }

internal fun length(l: Length): String =
    num(v = l.value) +
        when (l.unit) {
            LengthUnit.USER -> ""
            LengthUnit.PX -> "px"
            LengthUnit.PT -> "pt"
            LengthUnit.PC -> "pc"
            LengthUnit.MM -> "mm"
            LengthUnit.CM -> "cm"
            LengthUnit.IN -> "in"
            LengthUnit.EM -> "em"
            LengthUnit.EX -> "ex"
            LengthUnit.PERCENT -> PERCENT_SUFFIX
        }

/** `matrix(...)`, or null for the identity (the attribute is then omitted). */
internal fun transform(a: Affine): String? =
    if (a == Affine.identity()) {
        null
    } else {
        matrix(a = a)
    }

internal fun matrix(a: Affine): String = "$MATRIX_FUNCTION(${numList(values = listOf(a.a, a.b, a.c, a.d, a.e, a.f))})"

internal fun viewBox(r: Rect): String = numList(values = listOf(r.x, r.y, r.width, r.height))

internal fun points(ps: List<Point>): String = ps.joinToString(separator = " ") { "${num(v = it.x)},${num(v = it.y)}" }

/** The attribute value, or null for the default (`xMidYMid meet`), which is then omitted. */
internal fun preserveAspectRatio(par: PreserveAspectRatio): String? {
    if (par == PreserveAspectRatio.DEFAULT) {
        return null
    }
    val align =
        when (par.align) {
            ParAlignment.NONE -> NONE_KEYWORD
            ParAlignment.XMIN_YMIN -> "xMinYMin"
            ParAlignment.XMID_YMIN -> "xMidYMin"
            ParAlignment.XMAX_YMIN -> "xMaxYMin"
            ParAlignment.XMIN_YMID -> "xMinYMid"
            ParAlignment.XMID_YMID -> "xMidYMid"
            ParAlignment.XMAX_YMID -> "xMaxYMid"
            ParAlignment.XMIN_YMAX -> "xMinYMax"
            ParAlignment.XMID_YMAX -> "xMidYMax"
            ParAlignment.XMAX_YMAX -> "xMaxYMax"
        }
    return when (par.meetOrSlice) {
        MeetOrSlice.MEET -> align
        MeetOrSlice.SLICE -> "$align $PAR_SLICE_KEYWORD"
    }
}

internal fun pathData(d: PathData): String {
    val written =
        d.commands.joinToString(separator = " ") { c ->
            when (c) {
                is PathCommand.MoveTo -> "$MOVE_TO_COMMAND ${num(v = c.x)} ${num(v = c.y)}"

                is PathCommand.LineTo -> "$LINE_TO_COMMAND ${num(v = c.x)} ${num(v = c.y)}"

                is PathCommand.CubicTo -> "$CUBIC_TO_COMMAND ${numList(
                    values = listOf(c.x1, c.y1, c.x2, c.y2, c.x, c.y),
                )}"

                is PathCommand.QuadTo -> "$QUAD_TO_COMMAND ${numList(values = listOf(c.x1, c.y1, c.x, c.y))}"

                is PathCommand.ArcTo -> arc(c = c)

                is PathCommand.Close -> CLOSE_COMMAND
            }
        }
    return when (d.commands.firstOrNull()) {
        null,
        is PathCommand.MoveTo,
        -> written

        is PathCommand.LineTo,
        is PathCommand.CubicTo,
        is PathCommand.QuadTo,
        is PathCommand.ArcTo,
        is PathCommand.Close,
        -> "$MOVE_TO_ORIGIN $written"
    }
}

private fun arc(c: PathCommand.ArcTo): String {
    val large =
        if (c.largeArc) {
            ARC_FLAG_SET
        } else {
            ARC_FLAG_CLEAR
        }
    val sweep =
        if (c.sweep) {
            ARC_FLAG_SET
        } else {
            ARC_FLAG_CLEAR
        }
    return "$ARC_TO_COMMAND ${numList(
        values = listOf(c.rx, c.ry, degrees(rad = c.xAxisRotation)),
    )} $large $sweep ${num(v = c.x)} ${num(v = c.y)}"
}
