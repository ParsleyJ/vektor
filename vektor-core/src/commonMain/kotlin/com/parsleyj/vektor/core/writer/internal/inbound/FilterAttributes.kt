package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.paint.Color

private const val TYPE_ATTRIBUTE: String = "type"
private const val MATRIX_TYPE: String = "matrix"
private const val SATURATE_TYPE: String = "saturate"
private const val HUE_ROTATE_TYPE: String = "hueRotate"
private const val LUMINANCE_TYPE: String = "luminanceToAlpha"
private const val TARGET_OUTSIDE: String = "-1"
private const val TRUE_KEYWORD: String = "true"
private const val STITCH_KEYWORD: String = "stitch"
private const val NOISE_KEYWORD: String = "fractalNoise"

internal fun deviation(v: Float): XmlAttribute = XmlAttribute("stdDeviation", num(v))

internal fun shadowAttributes(p: FilterPrimitive.DropShadow): List<XmlAttribute> =
    offsets(p.dx, p.dy) + deviation(p.stdDeviation) + flood(p.floodColor, p.floodOpacity)

internal fun offsets(
    dx: Float,
    dy: Float,
): List<XmlAttribute> = listOf(XmlAttribute("dx", num(dx)), XmlAttribute("dy", num(dy)))

/** [color] without its alpha, which goes to `flood-opacity`. */
internal fun flood(
    color: Color,
    opacity: Float,
): List<XmlAttribute> =
    listOf(
        XmlAttribute("flood-color", color(opaque(color))),
        XmlAttribute("flood-opacity", num(opacity * (translucent(color)?.a ?: 1f))),
    )

internal fun colorMatrixAttributes(type: ColorMatrixType): List<XmlAttribute> =
    when (type) {
        is ColorMatrixType.Matrix -> listOf(XmlAttribute(TYPE_ATTRIBUTE, MATRIX_TYPE), XmlAttribute("values", numList(type.values)))
        is ColorMatrixType.Saturate -> listOf(XmlAttribute(TYPE_ATTRIBUTE, SATURATE_TYPE), XmlAttribute("values", num(type.s)))
        is ColorMatrixType.HueRotate -> listOf(XmlAttribute(TYPE_ATTRIBUTE, HUE_ROTATE_TYPE), XmlAttribute("values", num(type.degrees)))
        ColorMatrixType.LuminanceToAlpha -> listOf(XmlAttribute(TYPE_ATTRIBUTE, LUMINANCE_TYPE))
    }

internal fun morphologyAttributes(p: FilterPrimitive.Morphology): List<XmlAttribute> =
    listOf(
        XmlAttribute("operator", keyword(p.operator.toString())),
        XmlAttribute("radius", numList(listOf(p.radiusX, p.radiusY))),
    )

/** A target outside the kernel brings an error back that the other attributes no longer show. */
internal fun convolutionAttributes(p: FilterPrimitive.ConvolveMatrix): List<XmlAttribute> =
    buildList {
        val isHiddenError = p.inError && p.kernel.size == p.orderX * p.orderY
        attr("order", "${p.orderX} ${p.orderY}")
        attr("kernelMatrix", numList(p.kernel))
        attr("divisor", num(p.divisor))
        attr("bias", num(p.bias))
        attr(
            "targetX",
            if (isHiddenError) {
                TARGET_OUTSIDE
            } else {
                p.targetX.toString()
            },
        )
        attr("targetY", p.targetY.toString())
        attr("edgeMode", keyword(p.edgeMode.toString()))
        if (p.preserveAlpha) {
            attr("preserveAlpha", TRUE_KEYWORD)
        }
    }

internal fun turbulenceAttributes(p: FilterPrimitive.Turbulence): List<XmlAttribute> =
    buildList {
        if (p.fractalNoise) {
            attr(TYPE_ATTRIBUTE, NOISE_KEYWORD)
        }
        attr("baseFrequency", numList(listOf(p.baseFrequencyX, p.baseFrequencyY)))
        attr("numOctaves", p.numOctaves.toString())
        attr("seed", num(p.seed))
        if (p.stitchTiles) {
            attr("stitchTiles", STITCH_KEYWORD)
        }
    }
