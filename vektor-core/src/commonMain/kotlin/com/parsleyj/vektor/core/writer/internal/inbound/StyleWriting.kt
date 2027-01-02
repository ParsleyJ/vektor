package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.internal.domain.CURRENT_COLOR_KEYWORD
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.clipPathProp
import com.parsleyj.vektor.document.style.internal.domain.clipProp
import com.parsleyj.vektor.document.style.internal.domain.clipRuleProp
import com.parsleyj.vektor.document.style.internal.domain.colorInterpolationProp
import com.parsleyj.vektor.document.style.internal.domain.colorProp
import com.parsleyj.vektor.document.style.internal.domain.displayProp
import com.parsleyj.vektor.document.style.internal.domain.fillOpacityProp
import com.parsleyj.vektor.document.style.internal.domain.fillProp
import com.parsleyj.vektor.document.style.internal.domain.fillRuleProp
import com.parsleyj.vektor.document.style.internal.domain.filterColorInterpolationProp
import com.parsleyj.vektor.document.style.internal.domain.filterProp
import com.parsleyj.vektor.document.style.internal.domain.imageRenderingProp
import com.parsleyj.vektor.document.style.internal.domain.markerEndProp
import com.parsleyj.vektor.document.style.internal.domain.markerMidProp
import com.parsleyj.vektor.document.style.internal.domain.markerStartProp
import com.parsleyj.vektor.document.style.internal.domain.maskProp
import com.parsleyj.vektor.document.style.internal.domain.maskTypeProp
import com.parsleyj.vektor.document.style.internal.domain.opacityProp
import com.parsleyj.vektor.document.style.internal.domain.overflowProp
import com.parsleyj.vektor.document.style.internal.domain.paintOrderProp
import com.parsleyj.vektor.document.style.internal.domain.shapeRenderingProp
import com.parsleyj.vektor.document.style.internal.domain.strokeDashArrayProp
import com.parsleyj.vektor.document.style.internal.domain.strokeDashOffsetProp
import com.parsleyj.vektor.document.style.internal.domain.strokeLineCapProp
import com.parsleyj.vektor.document.style.internal.domain.strokeLineJoinProp
import com.parsleyj.vektor.document.style.internal.domain.strokeMiterLimitProp
import com.parsleyj.vektor.document.style.internal.domain.strokeOpacityProp
import com.parsleyj.vektor.document.style.internal.domain.strokeProp
import com.parsleyj.vektor.document.style.internal.domain.strokeWidthProp
import com.parsleyj.vektor.document.style.internal.domain.transformOriginProp
import com.parsleyj.vektor.document.style.internal.domain.vectorEffectProp
import com.parsleyj.vektor.document.style.internal.domain.viewportFillOpacityProp
import com.parsleyj.vektor.document.style.internal.domain.viewportFillProp
import com.parsleyj.vektor.document.style.internal.domain.visibilityProp

/**
 * The presentation attributes for [style], in `Style` constructor order
 * (ADR-0027 §4), then a `style` attribute with the properties that have no
 * attribute of their own. Each set field the writer cannot express goes to
 * [report] by its CSS name.
 */
internal fun styleAttributes(
    style: Style,
    report: (String) -> Unit,
): List<XmlAttribute> =
    buildList {
        strokeAndFill(style = style, report = report)
        attr(name = clipPathProp.cssName, value = style.clipPath?.let { clipPath(c = it, report = report) })
        attr(name = clipRuleProp.cssName, value = style.clipRule?.name?.lowercase())
        attr(name = clipProp.cssName, value = style.clip?.let(block = ::clip))
        attr(name = filterProp.cssName, value = style.filter?.let { filter(f = it, report = report) })
        attr(name = maskProp.cssName, value = style.mask?.let { mask(m = it, report = report) })
        attr(name = maskTypeProp.cssName, value = style.maskType?.name?.let(block = ::keyword))
        fontAndDecoration(style = style)
        visibilityAndRendering(style = style, report = report)
        attr(name = transformOriginProp.cssName, value = style.transformOrigin?.let(block = ::transformOrigin))
        directionAndBaseline(style = style)
        attr(name = vectorEffectProp.cssName, value = style.vectorEffect?.name?.let(block = ::keyword))
        viewportFill(style = style, report = report)
        enableBackground(style = style)
        attr(name = "style", value = cssDeclarations(style = style))
    }

private const val CONTEXT_FILL_KEYWORD: String = "context-fill"
private const val CONTEXT_STROKE_KEYWORD: String = "context-stroke"
private const val SRGB_KEYWORD: String = "sRGB"
private const val LINEAR_RGB_KEYWORD: String = "linearRGB"

private fun MutableList<XmlAttribute>.strokeAndFill(
    style: Style,
    report: (String) -> Unit,
) {
    attr(
        name = fillProp.cssName,
        value = style.fill?.let { paint(p = it, property = fillProp.cssName, report = report) },
    )
    attr(
        name = strokeProp.cssName,
        value =
            style.stroke?.let {
                paint(p = it, property = strokeProp.cssName, report = report)
            },
    )
    attr(name = strokeWidthProp.cssName, value = style.strokeWidth?.let(block = ::num))
    attr(name = strokeLineCapProp.cssName, value = style.strokeLineCap?.name?.lowercase())
    attr(name = strokeLineJoinProp.cssName, value = style.strokeLineJoin?.name?.lowercase())
    attr(name = strokeMiterLimitProp.cssName, value = style.strokeMiterLimit?.let(block = ::num))
    attr(
        name = strokeDashArrayProp.cssName,
        value =
            style.strokeDashArray?.let {
                if (it.isEmpty()) {
                    NONE_KEYWORD
                } else {
                    numList(values = it)
                }
            },
    )
    attr(name = strokeDashOffsetProp.cssName, value = style.strokeDashOffset?.let(block = ::num))
    attr(name = fillOpacityProp.cssName, value = style.fillOpacity?.let(block = ::num))
    attr(name = strokeOpacityProp.cssName, value = style.strokeOpacity?.let(block = ::num))
    attr(name = opacityProp.cssName, value = style.opacity?.let(block = ::num))
    attr(name = fillRuleProp.cssName, value = style.fillRule?.name?.lowercase())
    attr(name = colorProp.cssName, value = style.color?.let(block = ::color))
}

private fun MutableList<XmlAttribute>.visibilityAndRendering(
    style: Style,
    report: (String) -> Unit,
) {
    attr(name = displayProp.cssName, value = style.display?.name?.lowercase())
    attr(name = visibilityProp.cssName, value = style.visibility?.name?.lowercase())
    attr(name = paintOrderProp.cssName, value = style.paintOrder?.let { paintOrder(slots = it, report = report) })
    attr(
        name = markerStartProp.cssName,
        value =
            style.markerStart?.let {
                markerValue(id = it, property = markerStartProp.cssName, report = report)
            },
    )
    attr(
        name = markerMidProp.cssName,
        value =
            style.markerMid?.let {
                markerValue(id = it, property = markerMidProp.cssName, report = report)
            },
    )
    attr(
        name = markerEndProp.cssName,
        value =
            style.markerEnd?.let {
                markerValue(id = it, property = markerEndProp.cssName, report = report)
            },
    )
    attr(name = colorInterpolationProp.cssName, value = style.colorInterpolation?.let(block = ::colorInterpolation))
    filterColorSpace(isLinear = style.colorInterpolationLinear)
    attr(name = imageRenderingProp.cssName, value = style.imageRendering?.name?.lowercase())
    attr(name = shapeRenderingProp.cssName, value = style.shapeRendering?.let(block = ::shapeRendering))
    attr(name = overflowProp.cssName, value = style.overflow?.name?.lowercase())
}

private fun markerValue(
    id: String,
    property: String,
    report: (String) -> Unit,
): String? =
    if (id.isEmpty()) {
        NONE_KEYWORD
    } else {
        url(id = id, property = property, report = report)
    }

/** `viewport-fill`, with the alpha of its colour in `viewport-fill-opacity`: no element inherits either of them. */
private fun MutableList<XmlAttribute>.viewportFill(
    style: Style,
    report: (String) -> Unit,
) {
    val translucent = style.viewportFill?.let(block = ::translucentColor)
    val fill = translucent?.let { Paint.Solid(color = it.copy(a = 1f)) } ?: style.viewportFill
    val opacity = translucent?.let { (style.viewportFillOpacity ?: 1f) * it.a } ?: style.viewportFillOpacity
    attr(
        name = viewportFillProp.cssName,
        value =
            fill?.let {
                paint(p = it, property = viewportFillProp.cssName, report = report)
            },
    )
    attr(name = viewportFillOpacityProp.cssName, value = opacity?.let(block = ::num))
}

/** The layers in order, or null (reported) when one is missing: CSS paints a layer that it does not name last. */
private fun paintOrder(
    slots: List<PaintOrderSlot>,
    report: (String) -> Unit,
): String? {
    if (slots.sorted() != PaintOrderSlot.entries) {
        report("drops unsupported property 'paint-order' (not all three layers, each once)")
        return null
    }
    return slots.joinToString(separator = " ") { keyword(name = it.name) }
}

/** `color-interpolation-filters`, where the element sets it. */
internal fun MutableList<XmlAttribute>.filterColorSpace(isLinear: Boolean?) {
    val space =
        when (isLinear) {
            true -> ColorInterpolation.LINEAR_RGB
            false -> ColorInterpolation.SRGB
            null -> null
        }
    attr(name = filterColorInterpolationProp.cssName, value = space?.let(block = ::colorInterpolation))
}

internal fun colorInterpolation(c: ColorInterpolation): String =
    when (c) {
        ColorInterpolation.SRGB -> SRGB_KEYWORD
        ColorInterpolation.LINEAR_RGB -> LINEAR_RGB_KEYWORD
    }

private fun shapeRendering(s: ShapeRendering): String =
    when (s) {
        ShapeRendering.GeometricPrecision -> "geometricPrecision"
        ShapeRendering.CrispEdges -> "crispEdges"
    }

private fun paint(
    p: Paint,
    property: String,
    report: (String) -> Unit,
): String? =
    when (p) {
        is Paint.Solid -> {
            color(c = p.color)
        }

        is Paint.None -> {
            NONE_KEYWORD
        }

        is Paint.CurrentColor -> {
            CURRENT_COLOR_KEYWORD
        }

        is Paint.Ref -> {
            url(id = p.id, property = property, report = report)?.let { u ->
                u +
                    p.fallback
                        ?.let { paint(p = it, property = property, report = report) }
                        ?.let { " $it" }
                        .orEmpty()
            }
        }

        is Paint.ContextFill -> {
            CONTEXT_FILL_KEYWORD
        }

        is Paint.ContextStroke -> {
            CONTEXT_STROKE_KEYWORD
        }
    }
