package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.LightSource
import com.parsleyj.vektor.document.model.TransferFunction

private const val TABLE_TYPE: String = "table"
private const val DISCRETE_TYPE: String = "discrete"
private const val LINEAR_TYPE: String = "linear"
private const val GAMMA_TYPE: String = "gamma"

internal fun imageAttributes(p: FilterPrimitive.Image): List<XmlAttribute> =
    buildList {
        attr(name = XLINK_HREF_ATTRIBUTE, value = p.href)
        attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = p.preserveAspectRatio))
    }

internal fun mergeNodes(p: FilterPrimitive.Merge): List<XmlNode> =
    p.nodeInputs.map { XmlNode.Element(name = "feMergeNode", attributes = buildList { attr(name = "in", value = it) }) }

internal fun diffuseAttributes(p: FilterPrimitive.DiffuseLighting): List<XmlAttribute> =
    listOf(
        XmlAttribute(name = "surfaceScale", value = num(v = p.surfaceScale)),
        XmlAttribute(name = "diffuseConstant", value = num(v = p.diffuseConstant)),
        XmlAttribute(name = "lighting-color", value = color(c = p.lightingColor)),
    )

internal fun specularAttributes(p: FilterPrimitive.SpecularLighting): List<XmlAttribute> =
    listOf(
        XmlAttribute(name = "surfaceScale", value = num(v = p.surfaceScale)),
        XmlAttribute(name = "specularConstant", value = num(v = p.specularConstant)),
        XmlAttribute(name = "specularExponent", value = num(v = p.specularExponent)),
        XmlAttribute(name = "lighting-color", value = color(c = p.lightingColor)),
    )

internal fun transferElements(p: FilterPrimitive.ComponentTransfer): List<XmlNode> =
    listOfNotNull(
        transfer(f = p.r)?.let { XmlNode.Element(name = "feFuncR", attributes = it) },
        transfer(f = p.g)?.let { XmlNode.Element(name = "feFuncG", attributes = it) },
        transfer(f = p.b)?.let { XmlNode.Element(name = "feFuncB", attributes = it) },
        transfer(f = p.a)?.let { XmlNode.Element(name = "feFuncA", attributes = it) },
    )

/** The attributes of the element for [f], or null for the identity, which needs none. */
private fun transfer(f: TransferFunction): List<XmlAttribute>? =
    when (f) {
        TransferFunction.Identity -> {
            null
        }

        is TransferFunction.Table -> {
            listOf(
                XmlAttribute(name = "type", value = TABLE_TYPE),
                XmlAttribute(name = "tableValues", value = numList(values = f.values)),
            )
        }

        is TransferFunction.Discrete -> {
            listOf(
                XmlAttribute(name = "type", value = DISCRETE_TYPE),
                XmlAttribute(name = "tableValues", value = numList(values = f.values)),
            )
        }

        is TransferFunction.Linear -> {
            listOf(
                XmlAttribute(name = "type", value = LINEAR_TYPE),
                XmlAttribute(name = "slope", value = num(v = f.slope)),
                XmlAttribute(name = "intercept", value = num(v = f.intercept)),
            )
        }

        is TransferFunction.Gamma -> {
            listOf(
                XmlAttribute(name = "type", value = GAMMA_TYPE),
                XmlAttribute(name = "amplitude", value = num(v = f.amplitude)),
                XmlAttribute(name = "exponent", value = num(v = f.exponent)),
                XmlAttribute(name = "offset", value = num(v = f.offset)),
            )
        }
    }

internal fun lightElement(light: LightSource): XmlNode.Element =
    when (light) {
        is LightSource.Distant -> {
            XmlNode.Element(
                name = "feDistantLight",
                attributes =
                    listOf(
                        XmlAttribute(name = "azimuth", value = num(v = light.azimuth)),
                        XmlAttribute(name = "elevation", value = num(v = light.elevation)),
                    ),
            )
        }

        is LightSource.Point -> {
            XmlNode.Element(name = "fePointLight", attributes = position(x = light.x, y = light.y, z = light.z))
        }

        is LightSource.Spot -> {
            XmlNode.Element(
                name = "feSpotLight",
                attributes =
                    buildList {
                        addAll(elements = position(x = light.x, y = light.y, z = light.z))
                        attr(name = "pointsAtX", value = num(v = light.pointsAtX))
                        attr(name = "pointsAtY", value = num(v = light.pointsAtY))
                        attr(name = "pointsAtZ", value = num(v = light.pointsAtZ))
                        attr(name = "specularExponent", value = num(v = light.specularExponent))
                        attr(name = "limitingConeAngle", value = light.limitingConeAngle?.let(block = ::num))
                    },
            )
        }
    }

private fun position(
    x: Float,
    y: Float,
    z: Float,
): List<XmlAttribute> =
    listOf(
        XmlAttribute(name = "x", value = num(v = x)),
        XmlAttribute(name = "y", value = num(v = y)),
        XmlAttribute(name = "z", value = num(v = z)),
    )
