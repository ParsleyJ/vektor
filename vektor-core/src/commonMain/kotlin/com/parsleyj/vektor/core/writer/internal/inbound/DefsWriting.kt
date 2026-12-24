package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgUse

private const val USER_SPACE = "userSpaceOnUse"
private const val BOUNDING_BOX = "objectBoundingBox"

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

internal fun linearGradientElement(
    g: SvgLinearGradient,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "linearGradient",
        g,
        scope,
        buildList {
            attr("x1", g.x1?.let(::length))
            attr("y1", g.y1?.let(::length))
            attr("x2", g.x2?.let(::length))
            attr("y2", g.y2?.let(::length))
            addAll(gradientAttributes(g))
        },
        null,
        stops(g),
    )

internal fun radialGradientElement(
    g: SvgRadialGradient,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "radialGradient",
        g,
        scope,
        buildList {
            attr("cx", g.cx?.let(::length))
            attr("cy", g.cy?.let(::length))
            attr("r", g.r?.let(::length))
            attr("fx", g.fx?.let(::length))
            attr("fy", g.fy?.let(::length))
            attr("fr", g.fr?.let(::length))
            addAll(gradientAttributes(g))
        },
        null,
        stops(g),
    )

/** The fields shared by both gradients; an identity `gradientTransform` is still written, since it was set. */
private fun gradientAttributes(g: SvgGradient): List<XmlAttribute> =
    buildList {
        attr(
            "gradientUnits",
            g.gradientUnits?.let {
                when (it) {
                    GradientUnits.USER_SPACE_ON_USE -> USER_SPACE
                    GradientUnits.OBJECT_BOUNDING_BOX -> BOUNDING_BOX
                }
            },
        )
        attr("gradientTransform", g.gradientTransform?.let(::matrix))
        attr("spreadMethod", g.spreadMethod?.let(::spreadMethod))
        attr(XLINK_HREF_ATTRIBUTE, g.href?.let { "$FRAGMENT_PREFIX$it" })
        attr("color", g.color?.let(::color))
    }

private fun spreadMethod(s: SpreadMethod): String =
    when (s) {
        SpreadMethod.PAD -> "pad"
        SpreadMethod.REFLECT -> "reflect"
        SpreadMethod.REPEAT -> "repeat"
    }

private fun stops(g: SvgGradient): List<XmlNode> =
    g.stops.map {
        val translucent = translucent(it.stopColor)
        XmlNode.Element(
            "stop",
            listOf(
                XmlAttribute("offset", num(it.offset)),
                XmlAttribute("stop-color", color(translucent?.copy(a = 1f) ?: it.stopColor)),
                XmlAttribute("stop-opacity", num(it.stopOpacity * (translucent?.a ?: 1f))),
            ),
        )
    }
