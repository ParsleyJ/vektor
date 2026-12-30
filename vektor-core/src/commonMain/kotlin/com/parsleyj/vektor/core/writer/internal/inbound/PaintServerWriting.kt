package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.style.internal.domain.colorInterpolationProp

internal fun gradientElement(
    g: SvgGradient,
    scope: WriteScope,
): XmlNode.Element =
    when (g) {
        is SvgLinearGradient -> linearGradientElement(g, scope)
        is SvgRadialGradient -> radialGradientElement(g, scope)
    }

private fun linearGradientElement(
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

private fun radialGradientElement(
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

internal fun patternElement(
    p: SvgPattern,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "pattern",
        p,
        scope,
        buildList {
            attr("x", p.x?.let(::length))
            attr("y", p.y?.let(::length))
            attr("width", p.width?.let(::length))
            attr("height", p.height?.let(::length))
            attr("patternUnits", p.patternUnits?.let(::patternUnits))
            attr("patternContentUnits", p.patternContentUnits?.let(::patternContentUnits))
            attr("patternTransform", p.patternTransform?.let(::matrix))
            attr("viewBox", p.viewBox?.let(::viewBox))
            attr("preserveAspectRatio", p.preserveAspectRatio?.let { preserveAspectRatio(it) ?: DEFAULT_PATTERN_ASPECT_RATIO })
            attr(XLINK_HREF_ATTRIBUTE, p.href?.let { "$FRAGMENT_PREFIX$it" })
        },
        p.style,
        // Without children the pattern would take the tile of its href, so an empty group stands for one that isn't written.
        children(p.tile, scope).ifEmpty { p.tile.take(1).map { XmlNode.Element("g", emptyList(), emptyList()) } },
    )

private const val DEFAULT_PATTERN_ASPECT_RATIO = "xMidYMid meet"

internal fun solidColorElement(
    s: SvgSolidColor,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "solidColor",
        s,
        scope,
        listOf(
            XmlAttribute("solid-color", color(opaque(s.solidColor))),
            XmlAttribute("solid-opacity", num(s.solidOpacity * (translucent(s.solidColor)?.a ?: 1f))),
        ),
        null,
    )

private fun patternUnits(units: PatternUnits): String =
    when (units) {
        PatternUnits.USER_SPACE_ON_USE -> USER_SPACE
        PatternUnits.OBJECT_BOUNDING_BOX -> BOUNDING_BOX
    }

private fun patternContentUnits(units: PatternContentUnits): String =
    when (units) {
        PatternContentUnits.USER_SPACE_ON_USE -> USER_SPACE
        PatternContentUnits.OBJECT_BOUNDING_BOX -> BOUNDING_BOX
    }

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
        attr(colorInterpolationProp.cssName, g.colorInterpolation?.let(::colorInterpolation))
    }

private fun spreadMethod(s: SpreadMethod): String =
    when (s) {
        SpreadMethod.PAD -> "pad"
        SpreadMethod.REFLECT -> "reflect"
        SpreadMethod.REPEAT -> "repeat"
    }

private fun stops(g: SvgGradient): List<XmlNode> =
    g.stops.map {
        XmlNode.Element(
            "stop",
            listOf(
                XmlAttribute("offset", num(it.offset)),
                XmlAttribute("stop-color", color(opaque(it.stopColor))),
                XmlAttribute("stop-opacity", num(it.stopOpacity * (translucent(it.stopColor)?.a ?: 1f))),
            ),
        )
    }
