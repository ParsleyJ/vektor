package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.internal.domain.withTransform

/** Writes a nested SVG with its authored children and frame. */
internal fun nestedSvgElement(
    g: SvgG,
    viewport: NestedSvgViewport,
    scope: WriteScope,
): XmlNode.Element {
    val placement = g.transform
    val isTranslation = isTranslation(a = placement)
    val keepsTransform = !isTranslation && (g.nodeId in scope.useTargets || g.style.transformOrigin != null)
    val svg =
        element(
            name = SVG_ELEMENT,
            node =
                if (keepsTransform) {
                    g
                } else {
                    g.withTransform(transform = Affine.identity())
                },
            scope = scope,
            attributes =
                buildList {
                    if (isTranslation) {
                        attr(name = "x", value = offset(v = placement.e))
                        attr(name = "y", value = offset(v = placement.f))
                    }
                    if (viewport.sizeAuthored) {
                        attr(name = "width", value = num(v = viewport.size.width))
                        attr(name = "height", value = num(v = viewport.size.height))
                    }
                    attr(name = "viewBox", value = viewport.viewBox?.let(block = ::viewBox))
                    attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = viewport.preserveAspectRatio))
                },
            style = g.style,
            children = children(nodes = g.children, scope = scope.inside(node = g)),
        )
    return if (isTranslation || keepsTransform) {
        svg
    } else {
        XmlNode.Element(
            name = GROUP_ELEMENT,
            attributes = listOf(element = XmlAttribute(name = "transform", value = matrix(a = placement))),
            children = listOf(element = svg),
        )
    }
}

internal fun isTranslation(a: Affine): Boolean = a.a == 1f && a.b == 0f && a.c == 0f && a.d == 1f

private fun offset(v: Float): String? =
    if (v == 0f) {
        null
    } else {
        num(v = v)
    }
