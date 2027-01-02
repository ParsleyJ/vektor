package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.internal.domain.DATA_URI_SCHEME
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.style.FilterValue

/**
 * The parts of one document that hold a picture, decoded or as the text of its
 * `data:` URI, and that the [ProjectionCache] therefore does not keep. The cache
 * lives as long as the process, so it would hold pictures that nothing shows any
 * more, and its limit in bytes does not count them.
 *
 * Little is lost: every load decodes a new picture, equal to no earlier one, so
 * after a load such a part is found again only when the loaded document itself
 * is edited. The parts without a picture are kept as always.
 *
 * A part holds what is beneath it and, through its key, every node of
 * [defsEpoch]. With a picture in a definition no part of the document is kept.
 */
internal class PictureParts(
    root: SvgNode,
    defsEpoch: DefsEpoch,
) {
    private val holders: MutableSet<NodeId> = mutableSetOf()
    private val isInDefinition: Boolean

    init {
        collect(node = root)
        isInDefinition = holders.isNotEmpty() && defsEpoch.containsAny(ids = holders)
    }

    /** Whether the cache entry of [node] would hold a picture. */
    internal fun includes(node: SvgNode): Boolean = isInDefinition || node.nodeId in holders

    /** Collect [node] and the nodes beneath it that hold a picture; `true` when [node] does. */
    private fun collect(node: SvgNode): Boolean {
        val isHolder =
            when (node) {
                is SvgImage -> isPicture(image = node.href)

                is SvgFilter -> node.primitives.any(predicate = ::drawsPicture)

                is SvgPattern -> collectAll(nodes = node.tile)

                is SvgContainer -> collectAll(nodes = node.children)

                is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine, is SvgPolygon,
                is SvgPolyline, is SvgPath, is SvgText, is SvgUse, is SvgGradient,
                is SvgSolidColor, is SvgView, is SvgTitle, is SvgDesc, is SvgMetadata,
                -> false
            }
        if (isHolder || hasPictureInStyle(node = node)) {
            holders += node.nodeId
            return true
        }
        return false
    }

    /** Visits every one of [nodes], as each that holds a picture is a part of its own. */
    private fun collectAll(nodes: List<SvgNode>): Boolean = nodes.count(predicate = ::collect) > 0
}

private fun hasPictureInStyle(node: SvgNode): Boolean {
    // SvgStylable is a capability interface, not a sealed subtype narrowing.
    if (node !is SvgStylable) {
        return false
    }
    return when (val filter = node.style.filter) {
        is FilterValue.Inline -> filter.primitives.any(predicate = ::drawsPicture)

        is FilterValue.Ref,
        null,
        -> false
    }
}

private fun drawsPicture(primitive: FilterPrimitive): Boolean =
    primitive is FilterPrimitive.Image && isPicture(image = primitive.image)

private fun isPicture(image: ImageRef): Boolean =
    when (image) {
        is ImageRef.Resolved -> true
        is ImageRef.Unresolved -> image.href.startsWith(prefix = DATA_URI_SCHEME)
    }
