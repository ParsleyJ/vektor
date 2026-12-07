package com.parsleyj.vektor.core.writer.internal

import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.presentationProps

/** Presentation properties the writer expresses (ADR-0027 §2); every other set field is reported. */
private val WRITTEN_PROPERTIES =
    setOf(
        "fill",
        "stroke",
        "stroke-width",
        "stroke-linecap",
        "stroke-linejoin",
        "stroke-miterlimit",
        "stroke-dasharray",
        "stroke-dashoffset",
        "fill-opacity",
        "stroke-opacity",
        "opacity",
        "fill-rule",
        "color",
        "clip-path",
        "clip-rule",
        "mask",
        "font-family",
        "font-size",
        "font-weight",
        "font-style",
        "text-anchor",
        "display",
        "visibility",
        "image-rendering",
        "shape-rendering",
        "overflow",
    )

/**
 * The presentation attributes for [style], in `Style` constructor order
 * (ADR-0027 §4). Each set field the writer cannot express goes to
 * [report] by its CSS name.
 */
internal fun styleAttributes(
    style: Style,
    report: (String) -> Unit,
): List<Pair<String, String>> {
    presentationProps
        .filter { it.get(style) != null && it.cssName !in WRITTEN_PROPERTIES }
        .forEach {
            report(
                "drops unsupported property '${it.cssName}'" +
                    if (it.cssName in MARKER_PROPS) {
                        MARKER_NOTE
                    } else {
                        ""
                    },
            )
        }
    return buildList {
        strokeAndFill(style, report)
        attr("clip-path", style.clipPath?.let { clipPath(it, report) })
        attr("clip-rule", style.clipRule?.name?.lowercase())
        attr("mask", style.mask?.let { mask(it, report) })
        fontAndRest(style)
    }
}

private val MARKER_PROPS = setOf("marker-start", "marker-mid", "marker-end")
private const val MARKER_NOTE = " (its <marker> is not written)"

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
        return "url(#$id)"
    }
    report("drops '$property': its url() target id '$id' holds ')' or whitespace")
    return null
}

private fun MutableList<Pair<String, String>>.strokeAndFill(
    style: Style,
    report: (String) -> Unit,
) {
    attr("fill", style.fill?.let { paint(it, "fill", report) })
    attr("stroke", style.stroke?.let { paint(it, "stroke", report) })
    attr("stroke-width", style.strokeWidth?.let(::num))
    attr("stroke-linecap", style.strokeLineCap?.name?.lowercase())
    attr("stroke-linejoin", style.strokeLineJoin?.name?.lowercase())
    attr("stroke-miterlimit", style.strokeMiterLimit?.let(::num))
    attr(
        "stroke-dasharray",
        style.strokeDashArray?.let {
            if (it.isEmpty()) {
                "none"
            } else {
                numList(it)
            }
        },
    )
    attr("stroke-dashoffset", style.strokeDashOffset?.let(::num))
    attr("fill-opacity", style.fillOpacity?.let(::num))
    attr("stroke-opacity", style.strokeOpacity?.let(::num))
    attr("opacity", style.opacity?.let(::num))
    attr("fill-rule", style.fillRule?.name?.lowercase())
    attr("color", style.color?.let(::color))
}

// The enum names below lower-case to the CSS keyword the parser reads back.
private fun MutableList<Pair<String, String>>.fontAndRest(style: Style) {
    attr("font-family", style.fontFamily)
    attr("font-size", style.fontSize?.let(::num))
    attr("font-weight", style.fontWeight?.toString())
    attr("font-style", style.fontStyle?.name?.lowercase())
    attr("text-anchor", style.textAnchor?.name?.lowercase())
    attr("display", style.display?.name?.lowercase())
    attr("visibility", style.visibility?.name?.lowercase())
    attr("image-rendering", style.imageRendering?.name?.lowercase())
    attr("shape-rendering", style.shapeRendering?.let(::shapeRendering))
    attr("overflow", style.overflow?.name?.lowercase())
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
            url(c.id, "clip-path", report)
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
        is MaskValue.Ref -> url(m.id, "mask", report)
        is MaskValue.None -> "none"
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
            "none"
        }

        is Paint.CurrentColor -> {
            "currentColor"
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
            "context-fill"
        }

        is Paint.ContextStroke -> {
            "context-stroke"
        }
    }
