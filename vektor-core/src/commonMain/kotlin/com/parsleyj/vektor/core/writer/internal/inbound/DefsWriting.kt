package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView

internal fun symbolElement(
    s: SvgSymbol,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "symbol",
        s,
        scope,
        buildList {
            attr("viewBox", s.viewBox?.let(::viewBox))
            attr("preserveAspectRatio", preserveAspectRatio(s.preserveAspectRatio))
        },
        s.style,
        children(s.children, scope),
    )

internal fun clipPathElement(
    c: SvgClipPath,
    scope: WriteScope,
): XmlNode.Element {
    val units =
        when (c.clipPathUnits) {
            ClipPathUnits.USER_SPACE_ON_USE -> emptyList()
            ClipPathUnits.OBJECT_BOUNDING_BOX -> listOf(XmlAttribute("clipPathUnits", BOUNDING_BOX))
        }
    return element("clipPath", c, scope, units, c.style, children(c.children, scope))
}

internal fun maskElement(
    m: SvgMask,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "mask",
        m,
        scope,
        buildList {
            when (m.maskUnits) {
                MaskUnits.USER_SPACE_ON_USE -> attr("maskUnits", USER_SPACE)
                MaskUnits.OBJECT_BOUNDING_BOX -> Unit
            }
            when (m.maskContentUnits) {
                MaskContentUnits.USER_SPACE_ON_USE -> Unit
                MaskContentUnits.OBJECT_BOUNDING_BOX -> attr("maskContentUnits", BOUNDING_BOX)
            }
            attr("x", m.x?.let(::length))
            attr("y", m.y?.let(::length))
            attr("width", m.width?.let(::length))
            attr("height", m.height?.let(::length))
        },
        m.style,
        children(m.children, scope),
    )

internal fun markerElement(
    m: SvgMarker,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "marker",
        m,
        scope,
        buildList {
            attr("refX", length(m.refX))
            attr("refY", length(m.refY))
            attr("markerWidth", length(m.markerWidth))
            attr("markerHeight", length(m.markerHeight))
            when (m.markerUnits) {
                MarkerUnits.STROKE_WIDTH -> Unit
                MarkerUnits.USER_SPACE_ON_USE -> attr("markerUnits", USER_SPACE)
            }
            attr("orient", orient(m.orient))
            attr("viewBox", m.viewBox?.let(::viewBox))
            attr("preserveAspectRatio", preserveAspectRatio(m.preserveAspectRatio))
        },
        m.style,
        children(m.children, scope),
    )

private fun orient(o: MarkerOrient): String =
    when (o) {
        MarkerOrient.Auto, MarkerOrient.AutoStartReverse -> keyword(o.toString())
        is MarkerOrient.Angle -> num(o.degrees)
    }

internal fun viewElement(
    v: SvgView,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "view",
        v,
        scope,
        buildList {
            attr("viewBox", v.viewBox?.let(::viewBox))
            attr("preserveAspectRatio", preserveAspectRatio(v.preserveAspectRatio))
        },
        null,
    )

internal fun useElement(
    u: SvgUse,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "use",
        u,
        scope,
        buildList {
            attr(XLINK_HREF_ATTRIBUTE, "$FRAGMENT_PREFIX${u.href}")
            attr("x", num(u.x))
            attr("y", num(u.y))
            attr("width", u.width?.let(::num))
            attr("height", u.height?.let(::num))
        },
        u.style,
    )
