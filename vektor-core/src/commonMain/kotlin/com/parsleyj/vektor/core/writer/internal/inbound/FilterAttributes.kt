package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.paint.Color

private const val TYPE_ATTRIBUTE: String = "type"
private const val MATRIX_TYPE: String = "matrix"
private const val SATURATE_TYPE: String = "saturate"
private const val HUE_ROTATE_TYPE: String = "hueRotate"
private const val LUMINANCE_TYPE: String = "luminanceToAlpha"
private const val TARGET_OUTSIDE: String = "-1"
private const val TRUE_KEYWORD: String = "true"
private const val STITCH_KEYWORD: String = "stitch"
private const val NOISE_KEYWORD: String = "fractalNoise"

internal fun deviation(v: Float): XmlAttribute = XmlAttribute(name = "stdDeviation", value = num(v = v))

internal fun shadowAttributes(p: FilterPrimitive.DropShadow): List<XmlAttribute> =
    offsets(dx = p.dx, dy = p.dy) + deviation(v = p.stdDeviation) +
        flood(color = p.floodColor, opacity = p.floodOpacity)

internal fun offsets(
    dx: Float,
    dy: Float,
): List<XmlAttribute> =
    listOf(XmlAttribute(name = "dx", value = num(v = dx)), XmlAttribute(name = "dy", value = num(v = dy)))

/** [color] without its alpha, which goes to `flood-opacity`. */
internal fun flood(
    color: Color,
    opacity: Float,
): List<XmlAttribute> =
    listOf(
        XmlAttribute(name = "flood-color", value = color(c = opaque(c = color))),
        XmlAttribute(name = "flood-opacity", value = num(v = opacity * (translucent(c = color)?.a ?: 1f))),
    )

internal fun colorMatrixAttributes(type: ColorMatrixType): List<XmlAttribute> =
    when (type) {
        is ColorMatrixType.Matrix ->
            listOf(
                XmlAttribute(name = TYPE_ATTRIBUTE, value = MATRIX_TYPE),
                XmlAttribute(name = "values", value = numList(values = type.values)),
            )

        is ColorMatrixType.Saturate ->
            listOf(
                XmlAttribute(name = TYPE_ATTRIBUTE, value = SATURATE_TYPE),
                XmlAttribute(name = "values", value = num(v = type.s)),
            )

        is ColorMatrixType.HueRotate ->
            listOf(
                XmlAttribute(name = TYPE_ATTRIBUTE, value = HUE_ROTATE_TYPE),
                XmlAttribute(name = "values", value = num(v = type.degrees)),
            )

        ColorMatrixType.LuminanceToAlpha ->
            listOf(
                element = XmlAttribute(name = TYPE_ATTRIBUTE, value = LUMINANCE_TYPE),
            )
    }

internal fun morphologyAttributes(p: FilterPrimitive.Morphology): List<XmlAttribute> =
    listOf(
        XmlAttribute(name = "operator", value = keyword(name = p.operator.toString())),
        XmlAttribute(name = "radius", value = numList(values = listOf(p.radiusX, p.radiusY))),
    )

/** A target outside the kernel brings an error back that the other attributes no longer show. */
internal fun convolutionAttributes(p: FilterPrimitive.ConvolveMatrix): List<XmlAttribute> =
    buildList {
        val isHiddenError = p.inError && p.kernel.size == p.orderX * p.orderY
        attr(name = "order", value = "${p.orderX} ${p.orderY}")
        attr(name = "kernelMatrix", value = numList(values = p.kernel))
        attr(name = "divisor", value = num(v = p.divisor))
        attr(name = "bias", value = num(v = p.bias))
        attr(
            name = "targetX",
            value =
                if (isHiddenError) {
                    TARGET_OUTSIDE
                } else {
                    p.targetX.toString()
                },
        )
        attr(name = "targetY", value = p.targetY.toString())
        attr(name = "edgeMode", value = keyword(name = p.edgeMode.toString()))
        if (p.preserveAlpha) {
            attr(name = "preserveAlpha", value = TRUE_KEYWORD)
        }
    }

internal fun turbulenceAttributes(p: FilterPrimitive.Turbulence): List<XmlAttribute> =
    buildList {
        if (p.fractalNoise) {
            attr(name = TYPE_ATTRIBUTE, value = NOISE_KEYWORD)
        }
        attr(name = "baseFrequency", value = numList(values = listOf(p.baseFrequencyX, p.baseFrequencyY)))
        attr(name = "numOctaves", value = p.numOctaves.toString())
        attr(name = "seed", value = num(v = p.seed))
        if (p.stitchTiles) {
            attr(name = "stitchTiles", value = STITCH_KEYWORD)
        }
    }
