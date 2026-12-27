package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.style.Style

private const val SVG_NS = "http://www.w3.org/2000/svg"
private const val XLINK_NS = "http://www.w3.org/1999/xlink"

/** The root `<svg>`, with the namespace declarations (ADR-0027 §3). */
internal fun rootElement(
    root: SvgSvg,
    scope: WriteScope,
): XmlNode.Element {
    val svg = containerElement(originInMatrix(root, scope.viewport), scope)
    return svg.copy(attributes = listOf(XmlAttribute("xmlns", SVG_NS), XmlAttribute("xmlns:xlink", XLINK_NS)) + svg.attributes)
}

private fun svgElement(
    svg: SvgSvg,
    scope: WriteScope,
): XmlNode.Element =
    element(
        SVG_ELEMENT,
        svg,
        scope,
        buildList {
            attr("width", svg.width?.let(::length))
            attr("height", svg.height?.let(::length))
            attr("viewBox", svg.viewBox?.let(::viewBox))
            attr("preserveAspectRatio", preserveAspectRatio(svg.preserveAspectRatio))
        },
        svg.style,
        children(svg.children, scope),
    )

/** One model node as an element, or null when it is unsupported (reported, ADR-0027 §2). */
internal fun writeNode(
    node: SvgNode,
    parentScope: WriteScope,
): XmlNode.Element? {
    val scope = parentScope.at(node)
    return when (val placed = originInMatrix(node, scope.viewport)) {
        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgUse,
        is SvgText,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        -> containerElement(placed, scope)

        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgTitle,
        is SvgDesc,
        is SvgFilter,
        -> leafElement(placed, scope)

        is SvgMetadata,
        is SvgSolidColor,
        is SvgView,
        -> dropped(placed, scope)
    }
}

private fun containerElement(
    node: SvgNode,
    scope: WriteScope,
): XmlNode.Element =
    when (node) {
        is SvgSvg -> svgElement(node, scope)

        is SvgG -> groupElement(node, scope)

        is SvgDefs -> element("defs", node, scope, emptyList(), node.style, children(node.children, scope))

        is SvgSymbol -> symbolElement(node, scope)

        is SvgClipPath -> clipPathElement(node, scope)

        is SvgMask -> maskElement(node, scope)

        is SvgMarker -> markerElement(node, scope)

        is SvgUse -> useElement(node, scope)

        is SvgText -> textElement(node, scope)

        is SvgLinearGradient -> linearGradientElement(node, scope)

        is SvgRadialGradient -> radialGradientElement(node, scope)

        is SvgPattern -> patternElement(node, scope)

        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        -> error("not a container: ${node::class}")
    }

private fun leafElement(
    node: SvgNode,
    scope: WriteScope,
): XmlNode.Element? =
    when (node) {
        is SvgCircle -> circleElement(node, scope)

        is SvgRect -> rectElement(node, scope)

        is SvgEllipse -> ellipseElement(node, scope)

        is SvgLine -> lineElement(node, scope)

        is SvgPolygon -> element("polygon", node, scope, listOf(XmlAttribute("points", points(node.points))), node.style)

        is SvgPolyline -> element("polyline", node, scope, listOf(XmlAttribute("points", points(node.points))), node.style)

        is SvgPath -> element("path", node, scope, listOf(XmlAttribute("d", pathData(node.d))), node.style)

        is SvgImage -> imageElement(node, scope)

        is SvgTitle -> element("title", node, scope, emptyList(), null, listOf(XmlNode.Text(node.text)))

        is SvgDesc -> element("desc", node, scope, emptyList(), null, listOf(XmlNode.Text(node.text)))

        is SvgFilter -> filterElement(node, scope)

        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgUse,
        is SvgText,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgMetadata,
        is SvgMarker,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        -> error("not a leaf: ${node::class}")
    }

private fun dropped(
    node: SvgNode,
    scope: WriteScope,
): XmlNode.Element? {
    val name =
        when (node) {
            is SvgMetadata -> "metadata"

            is SvgSolidColor -> "solidColor"

            is SvgView -> "view"

            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgMask,
            is SvgMarker,
            is SvgUse,
            is SvgText,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgTitle,
            is SvgDesc,
            is SvgFilter,
            -> error("supported element: ${node::class}")
        }
    scope.unsupported(name, node.id, "is not supported; element dropped")
    return null
}

internal fun children(
    nodes: List<SvgNode>,
    scope: WriteScope,
): List<XmlNode> = nodes.mapNotNull { writeNode(it, scope) }

/**
 * Assemble an element in the ADR-0027 §4 attribute order: `id`, the
 * element's own [attributes], `transform`, the [style] properties, then
 * `data-*` in document order.
 */
internal fun element(
    name: String,
    node: SvgNode,
    scope: WriteScope,
    attributes: List<XmlAttribute>,
    style: Style?,
    children: List<XmlNode> = emptyList(),
): XmlNode.Element {
    val all =
        buildList {
            attr(ID_ATTRIBUTE, node.id)
            addAll(attributes)
            attr("transform", transform(node.transform))
            style?.let { addAll(styleAttributes(it) { what -> scope.unsupported(name, node.id, what) }) }
            node.data.forEach { attr("$DATA_ATTRIBUTE_PREFIX${it.key}", it.value) }
        }
    return XmlNode.Element(name, all, children)
}

private fun groupElement(
    g: SvgG,
    scope: WriteScope,
): XmlNode.Element =
    g.viewport?.let { nestedSvgElement(g, it, scope) } ?: element(
        if (g.href == null) {
            GROUP_ELEMENT
        } else {
            ANCHOR_ELEMENT
        },
        g,
        scope,
        buildList { attr(XLINK_HREF_ATTRIBUTE, g.href) },
        g.style,
        children(g.children, scope.inside(g)),
    )
