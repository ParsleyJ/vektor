package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.model.FilterPrimitive

private const val SECOND_INPUT_ATTRIBUTE: String = "in2"

internal fun blendAttributes(p: FilterPrimitive.Blend): List<XmlAttribute> =
    buildList {
        attr(name = SECOND_INPUT_ATTRIBUTE, value = p.input2)
        attr(name = "mode", value = keyword(name = p.mode.name))
    }

internal fun compositeAttributes(p: FilterPrimitive.Composite): List<XmlAttribute> =
    buildList {
        attr(name = SECOND_INPUT_ATTRIBUTE, value = p.input2)
        attr(name = "operator", value = keyword(name = p.operator.toString()))
        attr(name = "k1", value = num(v = p.k1))
        attr(name = "k2", value = num(v = p.k2))
        attr(name = "k3", value = num(v = p.k3))
        attr(name = "k4", value = num(v = p.k4))
    }

internal fun displacementAttributes(p: FilterPrimitive.DisplacementMap): List<XmlAttribute> =
    buildList {
        attr(name = SECOND_INPUT_ATTRIBUTE, value = p.input2)
        attr(name = "scale", value = num(v = p.scale))
        attr(name = "xChannelSelector", value = p.xChannelSelector.toString())
        attr(name = "yChannelSelector", value = p.yChannelSelector.toString())
    }
