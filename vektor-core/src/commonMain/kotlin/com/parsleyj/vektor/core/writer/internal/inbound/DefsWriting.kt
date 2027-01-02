package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.MarkerOrient
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.MaskContentUnits
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView

internal fun symbolElement(
    s: SvgSymbol,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "symbol",
        node = s,
        scope = scope,
        attributes =
            buildList {
                attr(name = "viewBox", value = s.viewBox?.let(block = ::viewBox))
                attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = s.preserveAspectRatio))
            },
        style = s.style,
        children = children(nodes = s.children, scope = scope),
    )

internal fun clipPathElement(
    c: SvgClipPath,
    scope: WriteScope,
): XmlNode.Element {
    val units =
        when (c.clipPathUnits) {
            ClipPathUnits.USER_SPACE_ON_USE -> emptyList()

            ClipPathUnits.OBJECT_BOUNDING_BOX ->
                listOf(
                    element = XmlAttribute(name = "clipPathUnits", value = BOUNDING_BOX),
                )
        }
    return element(
        name = "clipPath",
        node = c,
        scope = scope,
        attributes = units,
        style = c.style,
        children = children(nodes = c.children, scope = scope),
    )
}

internal fun maskElement(
    m: SvgMask,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "mask",
        node = m,
        scope = scope,
        attributes =
            buildList {
                when (m.maskUnits) {
                    MaskUnits.USER_SPACE_ON_USE -> attr(name = "maskUnits", value = USER_SPACE)
                    MaskUnits.OBJECT_BOUNDING_BOX -> Unit
                }
                when (m.maskContentUnits) {
                    MaskContentUnits.USER_SPACE_ON_USE -> Unit
                    MaskContentUnits.OBJECT_BOUNDING_BOX -> attr(name = "maskContentUnits", value = BOUNDING_BOX)
                }
                attr(name = "x", value = m.x?.let(block = ::length))
                attr(name = "y", value = m.y?.let(block = ::length))
                attr(name = "width", value = m.width?.let(block = ::length))
                attr(name = "height", value = m.height?.let(block = ::length))
            },
        style = m.style,
        children = children(nodes = m.children, scope = scope),
    )

internal fun markerElement(
    m: SvgMarker,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "marker",
        node = m,
        scope = scope,
        attributes =
            buildList {
                attr(name = "refX", value = length(l = m.refX))
                attr(name = "refY", value = length(l = m.refY))
                attr(name = "markerWidth", value = length(l = m.markerWidth))
                attr(name = "markerHeight", value = length(l = m.markerHeight))
                when (m.markerUnits) {
                    MarkerUnits.STROKE_WIDTH -> Unit
                    MarkerUnits.USER_SPACE_ON_USE -> attr(name = "markerUnits", value = USER_SPACE)
                }
                attr(name = "orient", value = orient(o = m.orient))
                attr(name = "viewBox", value = m.viewBox?.let(block = ::viewBox))
                attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = m.preserveAspectRatio))
            },
        style = m.style,
        children = children(nodes = m.children, scope = scope),
    )

private fun orient(o: MarkerOrient): String =
    when (o) {
        MarkerOrient.Auto, MarkerOrient.AutoStartReverse -> keyword(name = o.toString())
        is MarkerOrient.Angle -> num(v = o.degrees)
    }

internal fun viewElement(
    v: SvgView,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "view",
        node = v,
        scope = scope,
        attributes =
            buildList {
                attr(name = "viewBox", value = v.viewBox?.let(block = ::viewBox))
                attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = v.preserveAspectRatio))
            },
        style = null,
    )

internal fun useElement(
    u: SvgUse,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "use",
        node = u,
        scope = scope,
        attributes =
            buildList {
                attr(name = XLINK_HREF_ATTRIBUTE, value = "$FRAGMENT_PREFIX${u.href}")
                attr(name = "x", value = num(v = u.x))
                attr(name = "y", value = num(v = u.y))
                attr(name = "width", value = u.width?.let(block = ::num))
                attr(name = "height", value = u.height?.let(block = ::num))
            },
        style = u.style,
    )
