package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style

/** The most commands a `<rect>`, `<circle>` or `<ellipse>` becomes: a rounded rectangle has four lines and four curves. */
private const val BASIC_SHAPE_VERTICES: Int = 10

private const val LINE_VERTICES: Int = 2

/** At least as many as the vertices of the path [node] is drawn as; `0` for anything but a shape. */
internal fun verticesOf(node: SvgNode): Int =
    when (node) {
        is SvgPath -> node.d.commands.size

        is SvgPolygon -> node.points.size + 1

        is SvgPolyline -> node.points.size

        is SvgLine -> LINE_VERTICES

        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        -> BASIC_SHAPE_VERTICES

        is SvgContainer,
        is SvgUse,
        is SvgImage,
        is SvgText,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        -> 0
    }

/** Whether [node] is hidden, or a shape without any extent: projection skips it with all that it refers to. */
internal fun isSkipped(node: SvgStylable): Boolean = node.style.display == Display.None || hasNoExtent(node = node)

private fun hasNoExtent(node: SvgStylable): Boolean =
    when (node) {
        is SvgRect -> {
            node.width <= 0f || node.height <= 0f
        }

        is SvgCircle -> {
            node.r <= 0f
        }

        is SvgEllipse -> {
            val rx = ShapeGeometry.mirroredEllipseRadius(value = node.rx, fallback = node.ry) ?: 0f
            val ry = ShapeGeometry.mirroredEllipseRadius(value = node.ry, fallback = node.rx) ?: 0f
            rx <= 0f || ry <= 0f
        }

        is SvgPolygon -> {
            node.points.size < LINE_VERTICES
        }

        is SvgPolyline -> {
            node.points.size < LINE_VERTICES
        }

        is SvgPath -> {
            node.d.commands.all { it == PathCommand.Close }
        }

        is SvgLine,
        is SvgImage,
        is SvgText,
        is SvgUse,
        is SvgContainer,
        is SvgPattern,
        -> {
            false
        }
    }

/**
 * The filter primitives and the clip points that [style] holds itself, without
 * a definition: they are built for the element, so each copy builds them again.
 */
internal fun partsOf(style: Style): Int = filterParts(filter = style.filter) + clipParts(clipPath = style.clipPath)

private fun filterParts(filter: FilterValue?): Int =
    when (filter) {
        is FilterValue.Inline -> filter.primitives.size

        is FilterValue.Ref,
        null,
        -> 0
    }

private fun clipParts(clipPath: ClipPathValue?): Int =
    when (clipPath) {
        is ClipPathValue.Shape -> shapeParts(shape = clipPath.shape)

        is ClipPathValue.Ref,
        null,
        -> 0
    }

private fun shapeParts(shape: BasicShape): Int =
    when (shape) {
        is BasicShape.Polygon -> shape.points.size

        is BasicShape.Circle,
        is BasicShape.Ellipse,
        is BasicShape.Inset,
        -> BASIC_SHAPE_VERTICES

        // shared between the copies, like the commands of a <path>
        is BasicShape.Path -> 0
    }
