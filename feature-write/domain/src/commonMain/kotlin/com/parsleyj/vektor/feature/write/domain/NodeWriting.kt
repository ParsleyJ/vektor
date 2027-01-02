package com.parsleyj.vektor.feature.write.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.asStylableOrNull
import com.parsleyj.vektor.document.style.Style

private const val SVG_NS = "http://www.w3.org/2000/svg"
private const val XLINK_NS = "http://www.w3.org/1999/xlink"
private const val VEKTOR_NS = "https://github.com/ParsleyJ/vektor"
private const val METADATA_ELEMENT = "metadata"

/** The root `<svg>`, with the namespace declarations (ADR-0027 §3). */
@InternalVektorApi
public fun rootElement(
    root: SvgSvg,
    scope: WriteScope,
): XmlNode.Element {
    val svg = containerElement(node = withStatedOrigin(root = root), scope = scope)
    val namespaces =
        buildList {
            add(element = XmlAttribute(name = "xmlns", value = SVG_NS))
            add(element = XmlAttribute(name = "xmlns:xlink", value = XLINK_NS))
            if (subtreeCarriesEffect(node = root)) {
                add(element = XmlAttribute(name = "xmlns:vk", value = VEKTOR_NS))
            }
        }
    return svg.copy(attributes = namespaces + svg.attributes)
}

/**
 * Whether [node] or anything the writer emits inside it carries a
 * `vk:effect` — the root declares `xmlns:vk` exactly then, so a written
 * `vk:effect` never has an unbound prefix.
 */
private fun subtreeCarriesEffect(node: SvgNode): Boolean =
    node.asStylableOrNull()?.effect != null || node.writtenChildren().any(predicate = ::subtreeCarriesEffect)

/**
 * The child nodes the writer emits inside [this] node: a container's
 * children, or a pattern's tile ([SvgPattern] is no [SvgContainer], but
 * [patternElement] writes its tile). Every other node writes no child
 * elements, so nothing inside it can carry a `vk:effect`.
 */
private fun SvgNode.writtenChildren(): List<SvgNode> =
    when (this) {
        is SvgSvg -> children

        is SvgG -> children

        is SvgDefs -> children

        is SvgSymbol -> children

        is SvgClipPath -> children

        is SvgMask -> children

        is SvgMarker -> children

        is SvgPattern -> tile

        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgText,
        is SvgUse,
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgGradient,
        is SvgSolidColor,
        is SvgView,
        -> emptyList()
    }

private fun svgElement(
    svg: SvgSvg,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = SVG_ELEMENT,
        node = svg,
        scope = scope,
        attributes =
            buildList {
                attr(name = "width", value = svg.width?.let(block = ::length))
                attr(name = "height", value = svg.height?.let(block = ::length))
                attr(name = "viewBox", value = svg.viewBox?.let(block = ::viewBox))
                attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = svg.preserveAspectRatio))
            },
        style = svg.style,
        children = children(nodes = svg.children, scope = scope),
    )

/** One model node as an element, or null when it is unsupported (reported, ADR-0027 §2). */
internal fun writeNode(
    node: SvgNode,
    parentScope: WriteScope,
): XmlNode.Element? {
    val scope = parentScope.at(node = node)
    return when (val placed = originInMatrix(node = node, viewport = scope.viewport)) {
        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgUse,
        is SvgText,
        is SvgGradient,
        is SvgPattern,
        is SvgSolidColor,
        -> {
            containerElement(node = placed, scope = scope)
        }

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
        is SvgView,
        -> {
            leafElement(node = placed, scope = scope)
        }

        // Its content is kept as text whose prefixes may be declared outside of it.
        is SvgMetadata -> {
            scope.unsupported(element = METADATA_ELEMENT, id = placed.id, what = "is not supported; element dropped")
            null
        }
    }
}

private fun containerElement(
    node: SvgNode,
    scope: WriteScope,
): XmlNode.Element =
    when (node) {
        is SvgSvg -> svgElement(svg = node, scope = scope)

        is SvgG -> groupElement(g = node, scope = scope)

        is SvgDefs ->
            element(
                name = "defs",
                node = node,
                scope = scope,
                attributes = emptyList(),
                style = node.style,
                children = children(nodes = node.children, scope = scope),
            )

        is SvgSymbol -> symbolElement(s = node, scope = scope)

        is SvgClipPath -> clipPathElement(c = node, scope = scope)

        is SvgMask -> maskElement(m = node, scope = scope)

        is SvgMarker -> markerElement(m = node, scope = scope)

        is SvgUse -> useElement(u = node, scope = scope)

        is SvgText -> textElement(t = node, scope = scope)

        is SvgGradient -> gradientElement(g = node, scope = scope)

        is SvgPattern -> patternElement(p = node, scope = scope)

        is SvgSolidColor -> solidColorElement(s = node, scope = scope)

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
        is SvgView,
        -> error(message = "not a container: ${node::class}")
    }

private fun leafElement(
    node: SvgNode,
    scope: WriteScope,
): XmlNode.Element? =
    when (node) {
        is SvgCircle -> circleElement(c = node, scope = scope)

        is SvgRect -> rectElement(r = node, scope = scope)

        is SvgEllipse -> ellipseElement(e = node, scope = scope)

        is SvgLine -> lineElement(l = node, scope = scope)

        is SvgPolygon ->
            element(
                name = "polygon",
                node = node,
                scope = scope,
                attributes = listOf(element = XmlAttribute(name = "points", value = points(ps = node.points))),
                style = node.style,
            )

        is SvgPolyline ->
            element(
                name = "polyline",
                node = node,
                scope = scope,
                attributes = listOf(element = XmlAttribute(name = "points", value = points(ps = node.points))),
                style = node.style,
            )

        is SvgPath ->
            element(
                name = "path",
                node = node,
                scope = scope,
                attributes = listOf(element = XmlAttribute(name = "d", value = pathData(d = node.d))),
                style = node.style,
            )

        is SvgImage -> imageElement(img = node, scope = scope)

        is SvgTitle ->
            element(
                name = "title",
                node = node,
                scope = scope,
                attributes = emptyList(),
                style = null,
                children = listOf(element = XmlNode.Text(content = node.text)),
            )

        is SvgDesc ->
            element(
                name = "desc",
                node = node,
                scope = scope,
                attributes = emptyList(),
                style = null,
                children = listOf(element = XmlNode.Text(content = node.text)),
            )

        is SvgFilter -> filterElement(f = node, scope = scope)

        is SvgView -> viewElement(v = node, scope = scope)

        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgUse,
        is SvgText,
        is SvgGradient,
        is SvgMetadata,
        is SvgMarker,
        is SvgPattern,
        is SvgSolidColor,
        -> error(message = "not a leaf: ${node::class}")
    }

internal fun children(
    nodes: List<SvgNode>,
    scope: WriteScope,
): List<XmlNode> = nodes.mapNotNull { writeNode(node = it, parentScope = scope) }

/**
 * Assemble an element in the ADR-0027 §4 attribute order: `id`, the
 * element's own [attributes], `transform`, `vk:effect`, the [style]
 * properties, then `data-*` in document order.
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
            attr(name = ID_ATTRIBUTE, value = node.id)
            addAll(elements = attributes)
            attr(name = "transform", value = transform(a = node.transform))
            attr(name = "vk:effect", value = node.asStylableOrNull()?.effect)
            style?.let {
                addAll(
                    elements =
                        styleAttributes(
                            style = it,
                        ) { what -> scope.unsupported(element = name, id = node.id, what = what) },
                )
            }
            node.data.forEach { attr(name = "$DATA_ATTRIBUTE_PREFIX${it.key}", value = it.value) }
        }
    return XmlNode.Element(name = name, attributes = all, children = children)
}

private fun groupElement(
    g: SvgG,
    scope: WriteScope,
): XmlNode.Element =
    g.viewport?.let { nestedSvgElement(g = g, viewport = it, scope = scope) } ?: element(
        name =
            if (g.href == null) {
                GROUP_ELEMENT
            } else {
                ANCHOR_ELEMENT
            },
        node = g,
        scope = scope,
        attributes = buildList { attr(name = XLINK_HREF_ATTRIBUTE, value = g.href) },
        style = g.style,
        children = children(nodes = g.children, scope = scope.inside(node = g)),
    )
