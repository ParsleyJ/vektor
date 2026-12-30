package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgG

/** Writes a nested SVG with its authored children and frame. */
internal fun nestedSvgElement(
    g: SvgG,
    viewport: NestedSvgViewport,
    scope: WriteScope,
): XmlNode.Element {
    val placement = g.transform
    val isTranslation = isTranslation(placement)
    val keepsTransform = !isTranslation && (g.nodeId in scope.useTargets || g.style.transformOrigin != null)
    val svg =
        element(
            SVG_ELEMENT,
            if (keepsTransform) {
                g
            } else {
                g.copy(transform = Affine.identity())
            },
            scope,
            buildList {
                if (isTranslation) {
                    attr("x", offset(placement.e))
                    attr("y", offset(placement.f))
                }
                if (viewport.sizeAuthored) {
                    attr("width", num(viewport.size.width))
                    attr("height", num(viewport.size.height))
                }
                attr("viewBox", viewport.viewBox?.let(::viewBox))
                attr("preserveAspectRatio", preserveAspectRatio(viewport.preserveAspectRatio))
            },
            g.style,
            children(g.children, scope.inside(g)),
        )
    return if (isTranslation || keepsTransform) {
        svg
    } else {
        XmlNode.Element(GROUP_ELEMENT, listOf(XmlAttribute("transform", matrix(placement))), listOf(svg))
    }
}

internal fun isTranslation(a: Affine): Boolean = a.a == 1f && a.b == 0f && a.c == 0f && a.d == 1f

private fun offset(v: Float): String? =
    if (v == 0f) {
        null
    } else {
        num(v)
    }
