package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.style.internal.domain.colorInterpolationProp

internal fun gradientElement(
    g: SvgGradient,
    scope: WriteScope,
): XmlNode.Element =
    when (g) {
        is SvgLinearGradient -> linearGradientElement(g = g, scope = scope)
        is SvgRadialGradient -> radialGradientElement(g = g, scope = scope)
    }

private fun linearGradientElement(
    g: SvgLinearGradient,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "linearGradient",
        node = g,
        scope = scope,
        attributes =
            buildList {
                attr(name = "x1", value = g.x1?.let(block = ::length))
                attr(name = "y1", value = g.y1?.let(block = ::length))
                attr(name = "x2", value = g.x2?.let(block = ::length))
                attr(name = "y2", value = g.y2?.let(block = ::length))
                addAll(elements = gradientAttributes(g = g))
            },
        style = null,
        children = stops(g = g),
    )

private fun radialGradientElement(
    g: SvgRadialGradient,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "radialGradient",
        node = g,
        scope = scope,
        attributes =
            buildList {
                attr(name = "cx", value = g.cx?.let(block = ::length))
                attr(name = "cy", value = g.cy?.let(block = ::length))
                attr(name = "r", value = g.r?.let(block = ::length))
                attr(name = "fx", value = g.fx?.let(block = ::length))
                attr(name = "fy", value = g.fy?.let(block = ::length))
                attr(name = "fr", value = g.fr?.let(block = ::length))
                addAll(elements = gradientAttributes(g = g))
            },
        style = null,
        children = stops(g = g),
    )

internal fun patternElement(
    p: SvgPattern,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "pattern",
        node = p,
        scope = scope,
        attributes =
            buildList {
                attr(name = "x", value = p.x?.let(block = ::length))
                attr(name = "y", value = p.y?.let(block = ::length))
                attr(name = "width", value = p.width?.let(block = ::length))
                attr(name = "height", value = p.height?.let(block = ::length))
                attr(name = "patternUnits", value = p.patternUnits?.let(block = ::patternUnits))
                attr(name = "patternContentUnits", value = p.patternContentUnits?.let(block = ::patternContentUnits))
                attr(name = "patternTransform", value = p.patternTransform?.let(block = ::matrix))
                attr(name = "viewBox", value = p.viewBox?.let(block = ::viewBox))
                attr(
                    name = "preserveAspectRatio",
                    value =
                        p.preserveAspectRatio?.let {
                            preserveAspectRatio(par = it)
                                ?: DEFAULT_PATTERN_ASPECT_RATIO
                        },
                )
                attr(name = XLINK_HREF_ATTRIBUTE, value = p.href?.let { "$FRAGMENT_PREFIX$it" })
            },
        style = p.style,
        // Without children the pattern would take the tile of its href, so an empty group stands for one that isn't written.
        children =
            children(nodes = p.tile, scope = scope).ifEmpty {
                p.tile.take(n = 1).map { XmlNode.Element(name = "g", attributes = emptyList(), children = emptyList()) }
            },
    )

private const val DEFAULT_PATTERN_ASPECT_RATIO = "xMidYMid meet"

internal fun solidColorElement(
    s: SvgSolidColor,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "solidColor",
        node = s,
        scope = scope,
        attributes =
            listOf(
                XmlAttribute(name = "solid-color", value = color(c = opaque(c = s.solidColor))),
                XmlAttribute(
                    name = "solid-opacity",
                    value =
                        num(
                            v =
                                s.solidOpacity * (translucent(c = s.solidColor)?.a ?: 1f),
                        ),
                ),
            ),
        style = null,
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
            name = "gradientUnits",
            value =
                g.gradientUnits?.let {
                    when (it) {
                        GradientUnits.USER_SPACE_ON_USE -> USER_SPACE
                        GradientUnits.OBJECT_BOUNDING_BOX -> BOUNDING_BOX
                    }
                },
        )
        attr(name = "gradientTransform", value = g.gradientTransform?.let(block = ::matrix))
        attr(name = "spreadMethod", value = g.spreadMethod?.let(block = ::spreadMethod))
        attr(name = XLINK_HREF_ATTRIBUTE, value = g.href?.let { "$FRAGMENT_PREFIX$it" })
        attr(name = "color", value = g.color?.let(block = ::color))
        attr(name = colorInterpolationProp.cssName, value = g.colorInterpolation?.let(block = ::colorInterpolation))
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
            name = "stop",
            attributes =
                listOf(
                    XmlAttribute(name = "offset", value = num(v = it.offset)),
                    XmlAttribute(name = "stop-color", value = color(c = opaque(c = it.stopColor))),
                    XmlAttribute(
                        name = "stop-opacity",
                        value =
                            num(
                                v =
                                    it.stopOpacity * (translucent(c = it.stopColor)?.a ?: 1f),
                            ),
                    ),
                ),
        )
    }
