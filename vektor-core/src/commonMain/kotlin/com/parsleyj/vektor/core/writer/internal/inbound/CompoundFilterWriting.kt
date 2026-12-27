package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.TransferFunction

private const val TABLE_TYPE: String = "table"
private const val DISCRETE_TYPE: String = "discrete"
private const val LINEAR_TYPE: String = "linear"
private const val GAMMA_TYPE: String = "gamma"

internal fun imageAttributes(p: FilterPrimitive.Image): List<XmlAttribute> =
    buildList {
        attr(XLINK_HREF_ATTRIBUTE, p.href)
        attr("preserveAspectRatio", preserveAspectRatio(p.preserveAspectRatio))
    }

internal fun mergeNodes(p: FilterPrimitive.Merge): List<XmlNode> =
    p.nodeInputs.map { XmlNode.Element("feMergeNode", buildList { attr("in", it) }) }

internal fun diffuseAttributes(p: FilterPrimitive.DiffuseLighting): List<XmlAttribute> =
    listOf(
        XmlAttribute("surfaceScale", num(p.surfaceScale)),
        XmlAttribute("diffuseConstant", num(p.diffuseConstant)),
        XmlAttribute("lighting-color", color(p.lightingColor)),
    )

internal fun specularAttributes(p: FilterPrimitive.SpecularLighting): List<XmlAttribute> =
    listOf(
        XmlAttribute("surfaceScale", num(p.surfaceScale)),
        XmlAttribute("specularConstant", num(p.specularConstant)),
        XmlAttribute("specularExponent", num(p.specularExponent)),
        XmlAttribute("lighting-color", color(p.lightingColor)),
    )

internal fun transferElements(p: FilterPrimitive.ComponentTransfer): List<XmlNode> =
    listOfNotNull(
        transfer(p.r)?.let { XmlNode.Element("feFuncR", it) },
        transfer(p.g)?.let { XmlNode.Element("feFuncG", it) },
        transfer(p.b)?.let { XmlNode.Element("feFuncB", it) },
        transfer(p.a)?.let { XmlNode.Element("feFuncA", it) },
    )

/** The attributes of the element for [f], or null for the identity, which needs none. */
private fun transfer(f: TransferFunction): List<XmlAttribute>? =
    when (f) {
        TransferFunction.Identity -> {
            null
        }

        is TransferFunction.Table -> {
            listOf(XmlAttribute("type", TABLE_TYPE), XmlAttribute("tableValues", numList(f.values)))
        }

        is TransferFunction.Discrete -> {
            listOf(XmlAttribute("type", DISCRETE_TYPE), XmlAttribute("tableValues", numList(f.values)))
        }

        is TransferFunction.Linear -> {
            listOf(XmlAttribute("type", LINEAR_TYPE), XmlAttribute("slope", num(f.slope)), XmlAttribute("intercept", num(f.intercept)))
        }

        is TransferFunction.Gamma -> {
            listOf(
                XmlAttribute("type", GAMMA_TYPE),
                XmlAttribute("amplitude", num(f.amplitude)),
                XmlAttribute("exponent", num(f.exponent)),
                XmlAttribute("offset", num(f.offset)),
            )
        }
    }

internal fun lightElement(light: LightSource): XmlNode.Element =
    when (light) {
        is LightSource.Distant -> {
            XmlNode.Element(
                "feDistantLight",
                listOf(XmlAttribute("azimuth", num(light.azimuth)), XmlAttribute("elevation", num(light.elevation))),
            )
        }

        is LightSource.Point -> {
            XmlNode.Element("fePointLight", position(light.x, light.y, light.z))
        }

        is LightSource.Spot -> {
            XmlNode.Element(
                "feSpotLight",
                buildList {
                    addAll(position(light.x, light.y, light.z))
                    attr("pointsAtX", num(light.pointsAtX))
                    attr("pointsAtY", num(light.pointsAtY))
                    attr("pointsAtZ", num(light.pointsAtZ))
                    attr("specularExponent", num(light.specularExponent))
                    attr("limitingConeAngle", light.limitingConeAngle?.let(::num))
                },
            )
        }
    }

private fun position(
    x: Float,
    y: Float,
    z: Float,
): List<XmlAttribute> = listOf(XmlAttribute("x", num(x)), XmlAttribute("y", num(y)), XmlAttribute("z", num(z)))
