package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.SvgFilter

private const val FILTER_ELEMENT: String = "filter"

internal fun filterElement(
    f: SvgFilter,
    scope: WriteScope,
): XmlNode.Element {
    if (f.primitives.any(::hasOnlyPicture)) {
        scope.unsupported(FILTER_ELEMENT, f.id, "has an <feImage> with a resolved asset and no href; it is written empty")
    }
    if (f.primitives.any(::isErrorOnlyInFile)) {
        scope.unsupported(FILTER_ELEMENT, f.id, "has an <feConvolveMatrix> whose order, kernel, divisor or target is an error in a file")
    }
    if (f.primitives.any { p -> resultNames(p).any { it.isEmpty() || it != it.trim() } }) {
        scope.unsupported(FILTER_ELEMENT, f.id, "has a result name that is empty or has spaces around it, which a reader takes away")
    }
    return element(
        FILTER_ELEMENT,
        f,
        scope,
        buildList {
            attr("x", f.x?.let(::length))
            attr("y", f.y?.let(::length))
            attr("width", f.width?.let(::length))
            attr("height", f.height?.let(::length))
            when (f.filterUnits) {
                FilterUnits.USER_SPACE_ON_USE -> attr("filterUnits", USER_SPACE)
                FilterUnits.OBJECT_BOUNDING_BOX -> Unit
            }
            when (f.primitiveUnits) {
                FilterUnits.USER_SPACE_ON_USE -> Unit
                FilterUnits.OBJECT_BOUNDING_BOX -> attr("primitiveUnits", BOUNDING_BOX)
            }
            filterColorSpace(f.colorInterpolationOverride)
        },
        null,
        f.primitives.map(::primitiveElement),
    )
}

private fun hasOnlyPicture(p: FilterPrimitive): Boolean = p is FilterPrimitive.Image && p.href.isBlank() && p.image is ImageRef.Resolved

/** A reader finds an error in the attributes of [p], and the element with the filter is not drawn. */
private fun isErrorOnlyInFile(p: FilterPrimitive): Boolean =
    p is FilterPrimitive.ConvolveMatrix &&
        !p.inError &&
        (p.kernel.size != p.orderX * p.orderY || p.divisor == 0f || p.targetX !in 0 until p.orderX || p.targetY !in 0 until p.orderY)

/** The names of results that [p] reads and gives. */
private fun resultNames(p: FilterPrimitive): List<String> {
    val others =
        when (p) {
            is FilterPrimitive.Merge -> p.nodeInputs

            is FilterPrimitive.Blend -> listOf(p.input2)

            is FilterPrimitive.Composite -> listOf(p.input2)

            is FilterPrimitive.DisplacementMap -> listOf(p.input2)

            is FilterPrimitive.GaussianBlur,
            is FilterPrimitive.DropShadow,
            is FilterPrimitive.Flood,
            is FilterPrimitive.ColorMatrix,
            is FilterPrimitive.Offset,
            is FilterPrimitive.Morphology,
            is FilterPrimitive.ConvolveMatrix,
            is FilterPrimitive.Tile,
            is FilterPrimitive.Turbulence,
            is FilterPrimitive.Image,
            is FilterPrimitive.ComponentTransfer,
            is FilterPrimitive.DiffuseLighting,
            is FilterPrimitive.SpecularLighting,
            -> emptyList()
        }
    return (others + p.input + p.result).filterNotNull()
}

private fun primitiveElement(p: FilterPrimitive): XmlNode.Element =
    when (p) {
        is FilterPrimitive.GaussianBlur -> element("feGaussianBlur", p, listOf(deviation(p.stdDeviation)))

        is FilterPrimitive.DropShadow -> element("feDropShadow", p, shadowAttributes(p))

        is FilterPrimitive.Flood -> element("feFlood", p, flood(p.floodColor, p.floodOpacity))

        is FilterPrimitive.ColorMatrix -> element("feColorMatrix", p, colorMatrixAttributes(p.type))

        is FilterPrimitive.Offset -> element("feOffset", p, offsets(p.dx, p.dy))

        is FilterPrimitive.Morphology -> element("feMorphology", p, morphologyAttributes(p))

        is FilterPrimitive.ConvolveMatrix -> element("feConvolveMatrix", p, convolutionAttributes(p))

        is FilterPrimitive.Blend -> element("feBlend", p, blendAttributes(p))

        is FilterPrimitive.Composite -> element("feComposite", p, compositeAttributes(p))

        is FilterPrimitive.DisplacementMap -> element("feDisplacementMap", p, displacementAttributes(p))

        is FilterPrimitive.Tile -> element("feTile", p, emptyList())

        is FilterPrimitive.Turbulence -> element("feTurbulence", p, turbulenceAttributes(p))

        is FilterPrimitive.Image,
        is FilterPrimitive.ComponentTransfer,
        is FilterPrimitive.Merge,
        is FilterPrimitive.DiffuseLighting,
        is FilterPrimitive.SpecularLighting,
        -> compoundElement(p)
    }

/** The primitives that hold other elements or show one. */
private fun compoundElement(p: FilterPrimitive): XmlNode.Element =
    when (p) {
        is FilterPrimitive.Image -> {
            element("feImage", p, imageAttributes(p))
        }

        is FilterPrimitive.ComponentTransfer -> {
            element("feComponentTransfer", p, emptyList(), transferElements(p))
        }

        is FilterPrimitive.Merge -> {
            element("feMerge", p, emptyList(), mergeNodes(p))
        }

        is FilterPrimitive.DiffuseLighting -> {
            element(
                "feDiffuseLighting",
                p,
                diffuseAttributes(p),
                listOfNotNull(p.light?.let(::lightElement)),
            )
        }

        is FilterPrimitive.SpecularLighting -> {
            element(
                "feSpecularLighting",
                p,
                specularAttributes(p),
                listOfNotNull(p.light?.let(::lightElement)),
            )
        }

        is FilterPrimitive.GaussianBlur,
        is FilterPrimitive.DropShadow,
        is FilterPrimitive.Flood,
        is FilterPrimitive.ColorMatrix,
        is FilterPrimitive.Offset,
        is FilterPrimitive.Morphology,
        is FilterPrimitive.ConvolveMatrix,
        is FilterPrimitive.Blend,
        is FilterPrimitive.Composite,
        is FilterPrimitive.DisplacementMap,
        is FilterPrimitive.Tile,
        is FilterPrimitive.Turbulence,
        -> {
            error("not a compound primitive: ${p::class}")
        }
    }

/** The element [name] for [primitive], with its [own] attributes between those that every primitive has. */
private fun element(
    name: String,
    primitive: FilterPrimitive,
    own: List<XmlAttribute>,
    children: List<XmlNode> = emptyList(),
): XmlNode.Element =
    XmlNode.Element(
        name,
        buildList {
            val region = primitive.subregion
            attr("x", region?.x?.let(::length))
            attr("y", region?.y?.let(::length))
            attr("width", region?.width?.let(::length))
            attr("height", region?.height?.let(::length))
            filterColorSpace(primitive.colorInterpolationLinear)
            attr("in", primitive.input)
            addAll(own)
            attr("result", primitive.result)
        },
        children,
    )
