package com.parsleyj.vektor.core.writer.internal

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.MeetOrSlice
import com.parsleyj.vektor.core.geometry.ParAlignment
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData

/**
 * A number that reads back to the same [Float] (ADR-0027 §3). A non-finite value has no SVG form: it becomes
 * [NON_FINITE_MARK], and [serialize] drops and reports any attribute
 * holding it.
 */
internal fun num(v: Float): String =
    if (v.isFinite()) {
        v.toString().removeSuffix(".0")
    } else {
        NON_FINITE_MARK
    }

/**
 * U+FFFF is not an XML character, so no valid value holds it; an authored
 * value that does is dropped and reported the same way.
 */
internal const val NON_FINITE_MARK: String = "\uFFFF"

internal fun numList(values: List<Float>): String = values.joinToString(" ") { num(it) }

internal fun length(l: Length): String =
    num(l.value) +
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
            LengthUnit.PERCENT -> "%"
        }

/** `matrix(...)`, or null for the identity (the attribute is then omitted). */
internal fun transform(a: Affine): String? =
    if (a == Affine.identity()) {
        null
    } else {
        matrix(a)
    }

internal fun matrix(a: Affine): String = "matrix(${numList(listOf(a.a, a.b, a.c, a.d, a.e, a.f))})"

internal fun viewBox(r: Rect): String = numList(listOf(r.x, r.y, r.width, r.height))

internal fun points(ps: List<Point>): String = ps.joinToString(" ") { "${num(it.x)},${num(it.y)}" }

/** The attribute value, or null for the default (`xMidYMid meet`), which is then omitted. */
internal fun preserveAspectRatio(par: PreserveAspectRatio): String? {
    if (par == PreserveAspectRatio.DEFAULT) {
        return null
    }
    val align =
        when (par.align) {
            ParAlignment.NONE -> "none"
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
        MeetOrSlice.SLICE -> "$align slice"
    }
}

internal fun pathData(d: PathData): String =
    d.commands.joinToString(" ") { c ->
        when (c) {
            is PathCommand.MoveTo -> "M ${num(c.x)} ${num(c.y)}"
            is PathCommand.LineTo -> "L ${num(c.x)} ${num(c.y)}"
            is PathCommand.CubicTo -> "C ${numList(listOf(c.x1, c.y1, c.x2, c.y2, c.x, c.y))}"
            is PathCommand.QuadTo -> "Q ${numList(listOf(c.x1, c.y1, c.x, c.y))}"
            is PathCommand.ArcTo -> arc(c)
            is PathCommand.Close -> "Z"
        }
    }

private fun arc(c: PathCommand.ArcTo): String {
    val large =
        if (c.largeArc) {
            "1"
        } else {
            "0"
        }
    val sweep =
        if (c.sweep) {
            "1"
        } else {
            "0"
        }
    return "A ${numList(listOf(c.rx, c.ry, degrees(c.xAxisRotation)))} $large $sweep ${num(c.x)} ${num(c.y)}"
}
