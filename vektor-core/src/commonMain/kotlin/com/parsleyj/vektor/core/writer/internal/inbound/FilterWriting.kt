package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.internal.domain.colorInterpolationOverrideOrNull

private const val FILTER_ELEMENT: String = "filter"

internal fun filterElement(
    f: SvgFilter,
    scope: WriteScope,
): XmlNode.Element {
    if (f.primitives.any(predicate = ::hasOnlyPicture)) {
        scope.unsupported(
            element = FILTER_ELEMENT,
            id = f.id,
            what = "has an <feImage> with a resolved asset and no href; it is written empty",
        )
    }
    if (f.primitives.any { p -> resultNames(p = p).any { it.isEmpty() || it != it.trim() } }) {
        scope.unsupported(
            element = FILTER_ELEMENT,
            id = f.id,
            what = "has a result name that is empty or has spaces around it, which a reader takes away",
        )
    }
    return element(
        name = FILTER_ELEMENT,
        node = f,
        scope = scope,
        attributes =
            buildList {
                attr(name = "x", value = f.x?.let(block = ::length))
                attr(name = "y", value = f.y?.let(block = ::length))
                attr(name = "width", value = f.width?.let(block = ::length))
                attr(name = "height", value = f.height?.let(block = ::length))
                when (f.filterUnits) {
                    FilterUnits.USER_SPACE_ON_USE -> attr(name = "filterUnits", value = USER_SPACE)
                    FilterUnits.OBJECT_BOUNDING_BOX -> Unit
                }
                when (f.primitiveUnits) {
                    FilterUnits.USER_SPACE_ON_USE -> Unit
                    FilterUnits.OBJECT_BOUNDING_BOX -> attr(name = "primitiveUnits", value = BOUNDING_BOX)
                }
                filterColorSpace(isLinear = f.colorInterpolationOverrideOrNull())
            },
        style = null,
        children = f.primitives.map(transform = ::primitiveElement),
    )
}

private fun hasOnlyPicture(p: FilterPrimitive): Boolean =
    p is FilterPrimitive.Image && p.href.isBlank() && p.image is ImageRef.Resolved

/** The names of results that [p] reads and gives. */
private fun resultNames(p: FilterPrimitive): List<String> {
    val others =
        when (p) {
            is FilterPrimitive.Merge -> p.nodeInputs

            is FilterPrimitive.Blend -> listOf(element = p.input2)

            is FilterPrimitive.Composite -> listOf(element = p.input2)

            is FilterPrimitive.DisplacementMap -> listOf(element = p.input2)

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
        is FilterPrimitive.GaussianBlur ->
            element(
                name = "feGaussianBlur",
                primitive = p,
                own = listOf(element = deviation(v = p.stdDeviation)),
            )

        is FilterPrimitive.DropShadow -> element(name = "feDropShadow", primitive = p, own = shadowAttributes(p = p))

        is FilterPrimitive.Flood ->
            element(
                name = "feFlood",
                primitive = p,
                own = flood(color = p.floodColor, opacity = p.floodOpacity),
            )

        is FilterPrimitive.ColorMatrix ->
            element(
                name = "feColorMatrix",
                primitive = p,
                own = colorMatrixAttributes(type = p.type),
            )

        is FilterPrimitive.Offset -> element(name = "feOffset", primitive = p, own = offsets(dx = p.dx, dy = p.dy))

        is FilterPrimitive.Morphology ->
            element(
                name = "feMorphology",
                primitive = p,
                own = morphologyAttributes(p = p),
            )

        is FilterPrimitive.ConvolveMatrix ->
            element(
                name = "feConvolveMatrix",
                primitive = p,
                own = convolutionAttributes(p = p),
            )

        is FilterPrimitive.Blend -> element(name = "feBlend", primitive = p, own = blendAttributes(p = p))

        is FilterPrimitive.Composite -> element(name = "feComposite", primitive = p, own = compositeAttributes(p = p))

        is FilterPrimitive.DisplacementMap ->
            element(
                name = "feDisplacementMap",
                primitive = p,
                own = displacementAttributes(p = p),
            )

        is FilterPrimitive.Tile -> element(name = "feTile", primitive = p, own = emptyList())

        is FilterPrimitive.Turbulence ->
            element(
                name = "feTurbulence",
                primitive = p,
                own = turbulenceAttributes(p = p),
            )

        is FilterPrimitive.Image,
        is FilterPrimitive.ComponentTransfer,
        is FilterPrimitive.Merge,
        is FilterPrimitive.DiffuseLighting,
        is FilterPrimitive.SpecularLighting,
        -> compoundElement(p = p)
    }

/** The primitives that hold other elements or show one. */
private fun compoundElement(p: FilterPrimitive): XmlNode.Element =
    when (p) {
        is FilterPrimitive.Image -> {
            element(name = "feImage", primitive = p, own = imageAttributes(p = p))
        }

        is FilterPrimitive.ComponentTransfer -> {
            element(name = "feComponentTransfer", primitive = p, own = emptyList(), children = transferElements(p = p))
        }

        is FilterPrimitive.Merge -> {
            element(name = "feMerge", primitive = p, own = emptyList(), children = mergeNodes(p = p))
        }

        is FilterPrimitive.DiffuseLighting -> {
            element(
                name = "feDiffuseLighting",
                primitive = p,
                own = diffuseAttributes(p = p),
                children = listOfNotNull(element = p.light?.let(block = ::lightElement)),
            )
        }

        is FilterPrimitive.SpecularLighting -> {
            element(
                name = "feSpecularLighting",
                primitive = p,
                own = specularAttributes(p = p),
                children = listOfNotNull(element = p.light?.let(block = ::lightElement)),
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
            error(message = "not a compound primitive: ${p::class}")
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
        name = name,
        attributes =
            buildList {
                val region = primitive.subregion
                attr(name = "x", value = region?.x?.let(block = ::length))
                attr(name = "y", value = region?.y?.let(block = ::length))
                attr(name = "width", value = region?.width?.let(block = ::length))
                attr(name = "height", value = region?.height?.let(block = ::length))
                filterColorSpace(isLinear = primitive.colorInterpolationLinear)
                attr(name = "in", value = primitive.input)
                addAll(elements = own)
                attr(name = "result", value = primitive.result)
            },
        children = children,
    )
