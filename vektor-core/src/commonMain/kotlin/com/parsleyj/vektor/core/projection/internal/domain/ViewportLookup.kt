package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.core.model.internal.domain.pathFromRoot
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE

/**
 * What 100% of a user-space length of the definition at [nodeId] is: the size,
 * in its own user units, of the nearest nested `<svg>` around the definition,
 * else of the root's `viewBox`, else of the root's absolute `width` and
 * `height`. `null` when the document has none of these.
 *
 * A `<symbol>` around the definition does not count, although it sets up a
 * viewport of its own: browsers measure the viewport outside it, and an id
 * inside a `<symbol>` also names its copy in every `<use>`, so the result would
 * depend on which of the two comes first.
 */
internal fun SvgDocument.viewportAround(nodeId: NodeId): Size? {
    var viewport = rootViewportOf(root)
    var node: SvgNode = root
    for (id in pathFromRoot(nodeId).orEmpty().dropLast(1).asReversed()) {
        viewport = nestedViewportOf(node) ?: viewport
        node = node.asContainerOrNull()?.children?.get(childIndexOf.getValue(id)) ?: return viewport
    }
    return viewport
}

/** The size of the viewport that [root] sets up for its content, or `null` when it states none. */
internal fun rootViewportOf(root: SvgSvg): Size? = root.viewBox?.let { box -> Size(box.width, box.height) } ?: absoluteSizeOf(root)

/** The size of the viewport that a nested `<svg>`, lowered to the group [node], sets up for its content. */
internal fun nestedViewportOf(node: SvgNode): Size? =
    when (val container = node.asContainerOrNull()) {
        is SvgG -> {
            container.viewport?.let { viewport -> viewport.viewBox?.let { box -> Size(box.width, box.height) } ?: viewport.size }
        }

        is SvgSvg,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        null,
        -> {
            null
        }
    }

/** The `width` and `height` of [root], or `null` unless both are given and neither is a percentage. */
private fun absoluteSizeOf(root: SvgSvg): Size? {
    val fontSize = root.style.fontSize ?: DEFAULT_FONT_SIZE
    val width = absoluteOrNull(root.width, fontSize) ?: return null
    val height = absoluteOrNull(root.height, fontSize) ?: return null
    return Size(width, height)
}

private fun absoluteOrNull(
    length: Length?,
    fontSize: Float,
): Float? =
    if (length == null || length.unit == LengthUnit.PERCENT) {
        null
    } else {
        length.resolve(LengthContext(viewportRefLength = 0f, fontSize = fontSize))
    }
