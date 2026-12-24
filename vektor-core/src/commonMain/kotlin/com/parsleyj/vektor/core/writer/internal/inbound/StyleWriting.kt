package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.internal.domain.CURRENT_COLOR_KEYWORD
import com.parsleyj.vektor.core.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.internal.domain.issueValue
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.clipPathProp
import com.parsleyj.vektor.core.style.internal.domain.clipRuleProp
import com.parsleyj.vektor.core.style.internal.domain.colorProp
import com.parsleyj.vektor.core.style.internal.domain.displayProp
import com.parsleyj.vektor.core.style.internal.domain.fillOpacityProp
import com.parsleyj.vektor.core.style.internal.domain.fillProp
import com.parsleyj.vektor.core.style.internal.domain.fillRuleProp
import com.parsleyj.vektor.core.style.internal.domain.fontFamilyProp
import com.parsleyj.vektor.core.style.internal.domain.fontSizeProp
import com.parsleyj.vektor.core.style.internal.domain.fontStyleProp
import com.parsleyj.vektor.core.style.internal.domain.fontWeightProp
import com.parsleyj.vektor.core.style.internal.domain.imageRenderingProp
import com.parsleyj.vektor.core.style.internal.domain.markerEndProp
import com.parsleyj.vektor.core.style.internal.domain.markerMidProp
import com.parsleyj.vektor.core.style.internal.domain.markerStartProp
import com.parsleyj.vektor.core.style.internal.domain.maskProp
import com.parsleyj.vektor.core.style.internal.domain.opacityProp
import com.parsleyj.vektor.core.style.internal.domain.overflowProp
import com.parsleyj.vektor.core.style.internal.domain.presentationProps
import com.parsleyj.vektor.core.style.internal.domain.shapeRenderingProp
import com.parsleyj.vektor.core.style.internal.domain.strokeDashArrayProp
import com.parsleyj.vektor.core.style.internal.domain.strokeDashOffsetProp
import com.parsleyj.vektor.core.style.internal.domain.strokeLineCapProp
import com.parsleyj.vektor.core.style.internal.domain.strokeLineJoinProp
import com.parsleyj.vektor.core.style.internal.domain.strokeMiterLimitProp
import com.parsleyj.vektor.core.style.internal.domain.strokeOpacityProp
import com.parsleyj.vektor.core.style.internal.domain.strokeProp
import com.parsleyj.vektor.core.style.internal.domain.strokeWidthProp
import com.parsleyj.vektor.core.style.internal.domain.textAnchorProp
import com.parsleyj.vektor.core.style.internal.domain.visibilityProp

/** Presentation properties the writer expresses (ADR-0027 §2); every other set field is reported. */
private val WRITTEN_PROPERTIES =
    setOf(
        fillProp,
        strokeProp,
        strokeWidthProp,
        strokeLineCapProp,
        strokeLineJoinProp,
        strokeMiterLimitProp,
        strokeDashArrayProp,
        strokeDashOffsetProp,
        fillOpacityProp,
        strokeOpacityProp,
        opacityProp,
        fillRuleProp,
        colorProp,
        clipPathProp,
        clipRuleProp,
        maskProp,
        fontFamilyProp,
        fontSizeProp,
        fontWeightProp,
        fontStyleProp,
        textAnchorProp,
        displayProp,
        visibilityProp,
        imageRenderingProp,
        shapeRenderingProp,
        overflowProp,
    )

/**
 * The presentation attributes for [style], in `Style` constructor order
 * (ADR-0027 §4). Each set field the writer cannot express goes to
 * [report] by its CSS name.
 */
internal fun styleAttributes(
    style: Style,
    report: (String) -> Unit,
): List<XmlAttribute> {
    presentationProps
        .filter { it.get(style) != null && it !in WRITTEN_PROPERTIES }
        .forEach {
            report(
                "drops unsupported property '${it.cssName}'" +
                    if (it in MARKER_PROPS) {
                        MARKER_NOTE
                    } else {
                        ""
                    },
            )
        }
    return buildList {
        strokeAndFill(style, report)
        attr(clipPathProp.cssName, style.clipPath?.let { clipPath(it, report) })
        attr(clipRuleProp.cssName, style.clipRule?.name?.lowercase())
        attr(maskProp.cssName, style.mask?.let { mask(it, report) })
        fontAndRest(style)
    }
}

private val MARKER_PROPS = setOf(markerStartProp, markerMidProp, markerEndProp)
private const val MARKER_NOTE = " (its <marker> is not written)"
private const val CSS_URL_FUNCTION: String = "url"
private const val CONTEXT_FILL_KEYWORD: String = "context-fill"
private const val CONTEXT_STROKE_KEYWORD: String = "context-stroke"

/**
 * `url(#id)`, or null (reported) when [id] holds `)` or whitespace, which the
 * unquoted form cannot carry (ADR-0027 §2).
 */
private fun url(
    id: String,
    property: String,
    report: (String) -> Unit,
): String? {
    if (id.none { it == ')' || it.isWhitespace() }) {
        return "$CSS_URL_FUNCTION($FRAGMENT_PREFIX$id)"
    }
    report("drops '$property': its url() target id '${id.issueValue()}' holds ')' or whitespace")
    return null
}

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

// The enum names below lower-case to the CSS keyword the parser reads back.
private fun MutableList<XmlAttribute>.fontAndRest(style: Style) {
    attr(fontFamilyProp.cssName, style.fontFamily)
    attr(fontSizeProp.cssName, style.fontSize?.let(::num))
    attr(fontWeightProp.cssName, style.fontWeight?.toString())
    attr(fontStyleProp.cssName, style.fontStyle?.name?.lowercase())
    attr(textAnchorProp.cssName, style.textAnchor?.name?.lowercase())
    attr(displayProp.cssName, style.display?.name?.lowercase())
    attr(visibilityProp.cssName, style.visibility?.name?.lowercase())
    attr(imageRenderingProp.cssName, style.imageRendering?.name?.lowercase())
    attr(shapeRenderingProp.cssName, style.shapeRendering?.let(::shapeRendering))
    attr(overflowProp.cssName, style.overflow?.name?.lowercase())
}

private fun shapeRendering(s: ShapeRendering): String =
    when (s) {
        ShapeRendering.GeometricPrecision -> "geometricPrecision"
        ShapeRendering.CrispEdges -> "crispEdges"
    }

private fun clipPath(
    c: ClipPathValue,
    report: (String) -> Unit,
): String? =
    when (c) {
        is ClipPathValue.Ref -> {
            url(c.id, clipPathProp.cssName, report)
        }

        is ClipPathValue.Shape -> {
            report("drops unsupported property 'clip-path' (basic shape)")
            null
        }
    }

private fun mask(
    m: MaskValue,
    report: (String) -> Unit,
): String? =
    when (m) {
        is MaskValue.Ref -> url(m.id, maskProp.cssName, report)
        is MaskValue.None -> NONE_KEYWORD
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
