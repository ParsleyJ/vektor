package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.internal.domain.CURRENT_COLOR_KEYWORD
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.clipPathProp
import com.parsleyj.vektor.core.style.internal.domain.clipProp
import com.parsleyj.vektor.core.style.internal.domain.clipRuleProp
import com.parsleyj.vektor.core.style.internal.domain.colorInterpolationProp
import com.parsleyj.vektor.core.style.internal.domain.colorProp
import com.parsleyj.vektor.core.style.internal.domain.displayProp
import com.parsleyj.vektor.core.style.internal.domain.enableBackgroundProp
import com.parsleyj.vektor.core.style.internal.domain.fillOpacityProp
import com.parsleyj.vektor.core.style.internal.domain.fillProp
import com.parsleyj.vektor.core.style.internal.domain.fillRuleProp
import com.parsleyj.vektor.core.style.internal.domain.filterColorInterpolationProp
import com.parsleyj.vektor.core.style.internal.domain.filterProp
import com.parsleyj.vektor.core.style.internal.domain.imageRenderingProp
import com.parsleyj.vektor.core.style.internal.domain.markerEndProp
import com.parsleyj.vektor.core.style.internal.domain.markerMidProp
import com.parsleyj.vektor.core.style.internal.domain.markerStartProp
import com.parsleyj.vektor.core.style.internal.domain.maskProp
import com.parsleyj.vektor.core.style.internal.domain.maskTypeProp
import com.parsleyj.vektor.core.style.internal.domain.opacityProp
import com.parsleyj.vektor.core.style.internal.domain.overflowProp
import com.parsleyj.vektor.core.style.internal.domain.paintOrderProp
import com.parsleyj.vektor.core.style.internal.domain.shapeRenderingProp
import com.parsleyj.vektor.core.style.internal.domain.strokeDashArrayProp
import com.parsleyj.vektor.core.style.internal.domain.strokeDashOffsetProp
import com.parsleyj.vektor.core.style.internal.domain.strokeLineCapProp
import com.parsleyj.vektor.core.style.internal.domain.strokeLineJoinProp
import com.parsleyj.vektor.core.style.internal.domain.strokeMiterLimitProp
import com.parsleyj.vektor.core.style.internal.domain.strokeOpacityProp
import com.parsleyj.vektor.core.style.internal.domain.strokeProp
import com.parsleyj.vektor.core.style.internal.domain.strokeWidthProp
import com.parsleyj.vektor.core.style.internal.domain.transformOriginProp
import com.parsleyj.vektor.core.style.internal.domain.vectorEffectProp
import com.parsleyj.vektor.core.style.internal.domain.viewportFillOpacityProp
import com.parsleyj.vektor.core.style.internal.domain.viewportFillProp
import com.parsleyj.vektor.core.style.internal.domain.visibilityProp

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
        strokeAndFill(style, report)
        attr(clipPathProp.cssName, style.clipPath?.let { clipPath(it, report) })
        attr(clipRuleProp.cssName, style.clipRule?.name?.lowercase())
        attr(clipProp.cssName, style.clip?.let(::clip))
        attr(filterProp.cssName, style.filter?.let { filter(it, report) })
        attr(maskProp.cssName, style.mask?.let { mask(it, report) })
        attr(maskTypeProp.cssName, style.maskType?.name?.let(::keyword))
        fontAndDecoration(style)
        visibilityAndRendering(style, report)
        attr(transformOriginProp.cssName, style.transformOrigin?.let(::transformOrigin))
        directionAndBaseline(style)
        attr(vectorEffectProp.cssName, style.vectorEffect?.name?.let(::keyword))
        viewportFill(style, report)
        enableBackground(style)
        attr("style", cssDeclarations(style))
    }

private const val NEW_KEYWORD: String = "new"

/**
 * `enable-background`: `new` or `new x y w h` as a presentation attribute;
 * [EnableBackground.Accumulate] (the initial value) and unset write nothing.
 */
private fun MutableList<XmlAttribute>.enableBackground(style: Style) {
    attr(enableBackgroundProp.cssName, style.enableBackground?.let(::enableBackgroundValue))
}

private fun enableBackgroundValue(value: EnableBackground): String? =
    when (value) {
        EnableBackground.Accumulate -> null
        is EnableBackground.New -> {
            val region = value.region
            if (region == null) {
                NEW_KEYWORD
            } else {
                listOf(NEW_KEYWORD, num(region.x), num(region.y), num(region.width), num(region.height)).joinToString(" ")
            }
        }
    }

private const val CONTEXT_FILL_KEYWORD: String = "context-fill"
private const val CONTEXT_STROKE_KEYWORD: String = "context-stroke"
private const val SRGB_KEYWORD: String = "sRGB"
private const val LINEAR_RGB_KEYWORD: String = "linearRGB"

private fun MutableList<XmlAttribute>.strokeAndFill(
    style: Style,
    report: (String) -> Unit,
) {
    attr(fillProp.cssName, style.fill?.let { paint(it, fillProp.cssName, report) })
    attr(strokeProp.cssName, style.stroke?.let { paint(it, strokeProp.cssName, report) })
    attr(strokeWidthProp.cssName, style.strokeWidth?.let(::num))
    attr(strokeLineCapProp.cssName, style.strokeLineCap?.name?.lowercase())
    attr(strokeLineJoinProp.cssName, style.strokeLineJoin?.name?.lowercase())
    attr(strokeMiterLimitProp.cssName, style.strokeMiterLimit?.let(::num))
    attr(
        strokeDashArrayProp.cssName,
        style.strokeDashArray?.let {
            if (it.isEmpty()) {
                NONE_KEYWORD
            } else {
                numList(it)
            }
        },
    )
    attr(strokeDashOffsetProp.cssName, style.strokeDashOffset?.let(::num))
    attr(fillOpacityProp.cssName, style.fillOpacity?.let(::num))
    attr(strokeOpacityProp.cssName, style.strokeOpacity?.let(::num))
    attr(opacityProp.cssName, style.opacity?.let(::num))
    attr(fillRuleProp.cssName, style.fillRule?.name?.lowercase())
    attr(colorProp.cssName, style.color?.let(::color))
}

private fun MutableList<XmlAttribute>.visibilityAndRendering(
    style: Style,
    report: (String) -> Unit,
) {
    attr(displayProp.cssName, style.display?.name?.lowercase())
    attr(visibilityProp.cssName, style.visibility?.name?.lowercase())
    attr(paintOrderProp.cssName, style.paintOrder?.let { paintOrder(it, report) })
    attr(markerStartProp.cssName, style.markerStart?.let { markerValue(it, markerStartProp.cssName, report) })
    attr(markerMidProp.cssName, style.markerMid?.let { markerValue(it, markerMidProp.cssName, report) })
    attr(markerEndProp.cssName, style.markerEnd?.let { markerValue(it, markerEndProp.cssName, report) })
    attr(colorInterpolationProp.cssName, style.colorInterpolation?.let(::colorInterpolation))
    filterColorSpace(style.colorInterpolationLinear)
    attr(imageRenderingProp.cssName, style.imageRendering?.name?.lowercase())
    attr(shapeRenderingProp.cssName, style.shapeRendering?.let(::shapeRendering))
    attr(overflowProp.cssName, style.overflow?.name?.lowercase())
}

private fun markerValue(
    id: String,
    property: String,
    report: (String) -> Unit,
): String? =
    if (id.isEmpty()) {
        NONE_KEYWORD
    } else {
        url(id, property, report)
    }

/** `viewport-fill`, with the alpha of its colour in `viewport-fill-opacity`: no element inherits either of them. */
private fun MutableList<XmlAttribute>.viewportFill(
    style: Style,
    report: (String) -> Unit,
) {
    val translucent = style.viewportFill?.let(::translucentColor)
    val fill = translucent?.let { Paint.Solid(it.copy(a = 1f)) } ?: style.viewportFill
    val opacity = translucent?.let { (style.viewportFillOpacity ?: 1f) * it.a } ?: style.viewportFillOpacity
    attr(viewportFillProp.cssName, fill?.let { paint(it, viewportFillProp.cssName, report) })
    attr(viewportFillOpacityProp.cssName, opacity?.let(::num))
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
    return slots.joinToString(" ") { keyword(it.name) }
}

/** `color-interpolation-filters`, where the element sets it. */
internal fun MutableList<XmlAttribute>.filterColorSpace(isLinear: Boolean?) {
    val space =
        when (isLinear) {
            true -> ColorInterpolation.LINEAR_RGB
            false -> ColorInterpolation.SRGB
            null -> null
        }
    attr(filterColorInterpolationProp.cssName, space?.let(::colorInterpolation))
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
            color(p.color)
        }

        is Paint.None -> {
            NONE_KEYWORD
        }

        is Paint.CurrentColor -> {
            CURRENT_COLOR_KEYWORD
        }

        is Paint.Ref -> {
            url(p.id, property, report)?.let { u ->
                u +
                    p.fallback
                        ?.let { paint(it, property, report) }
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
