package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.model.FilterPrimitive

private const val SECOND_INPUT_ATTRIBUTE: String = "in2"

internal fun blendAttributes(p: FilterPrimitive.Blend): List<XmlAttribute> =
    buildList {
        attr(SECOND_INPUT_ATTRIBUTE, p.input2)
        attr("mode", keyword(p.mode.name))
    }

internal fun compositeAttributes(p: FilterPrimitive.Composite): List<XmlAttribute> =
    buildList {
        attr(SECOND_INPUT_ATTRIBUTE, p.input2)
        attr("operator", keyword(p.operator.toString()))
        attr("k1", num(p.k1))
        attr("k2", num(p.k2))
        attr("k3", num(p.k3))
        attr("k4", num(p.k4))
    }

internal fun displacementAttributes(p: FilterPrimitive.DisplacementMap): List<XmlAttribute> =
    buildList {
        attr(SECOND_INPUT_ATTRIBUTE, p.input2)
        attr("scale", num(p.scale))
        attr("xChannelSelector", p.xChannelSelector.toString())
        attr("yChannelSelector", p.yChannelSelector.toString())
    }
