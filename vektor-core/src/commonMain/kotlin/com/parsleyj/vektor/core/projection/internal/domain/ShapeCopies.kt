package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.core.model.internal.domain.withChildren
import com.parsleyj.vektor.core.model.internal.domain.withNodeId
import com.parsleyj.vektor.core.model.internal.domain.withStyle
import com.parsleyj.vektor.core.model.internal.domain.withTransform
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList

// A `<use>` of one shape becomes a bare shape, with the two transforms in one
// matrix. With a `transform-origin` on one of them that matrix is not known
// before the cascade, so the expansion writes a group around the shape and the
// projection makes the bare shape of it.

/** The copy that [use] makes of the shape in [content], with [outerTransform] in a group around it. */
internal fun shapeCopyGroup(
    use: SvgUse,
    outerTransform: Affine,
    content: SvgNode,
): SvgG =
    SvgG(
        nodeId = NodeId.mint(),
        children = persistentListOf(content),
        style = Style(fontSize = use.style.fontSize, transformOrigin = use.style.transformOrigin),
        transform = outerTransform,
        id = use.id,
        data = shapeCopyData(use.data),
    )

/**
 * The copy that [use] makes of [expanded] when that is itself the copy of a shape in a group, else `null`.
 * [use] owns the shape and lends it its style.
 */
internal fun copyOfShapeCopy(
    use: SvgUse,
    expanded: SvgNode,
    outerTransform: Affine,
): SvgG? {
    val copied = expanded.asShapeCopyOrNull() ?: return null
    val shape = copied.children.map { it.shapeOf(use) }.toPersistentList()
    return shapeCopyGroup(use, outerTransform, copied.copy(id = null, data = shapeCopyData(persistentMapOf()), children = shape))
}

private fun SvgNode.shapeOf(use: SvgUse): SvgNode =
    when (this) {
        is SvgGraphic -> {
            withStyle(style.foldUseLayer(use.style).copy(transformOrigin = style.transformOrigin)).withNodeId(use.nodeId)
        }

        is SvgContainer -> {
            withChildren(children.map { it.shapeOf(use) }.toPersistentList())
        }

        is SvgUse,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        -> {
            this
        }
    }

/**
 * The bare shape when this node, which stands in [viewport], is the copy of a shape, with every transform
 * around the shape and its origin in the transform of the shape; else this node.
 * [inheritedFontSize] is for a node that the cascade does not reach.
 */
internal fun SvgNode.withoutCopyGroup(
    viewport: Size?,
    inheritedFontSize: Float? = null,
): SvgNode {
    val group = asShapeCopyOrNull() ?: return this
    val fontSize = group.style.fontSize ?: inheritedFontSize
    val shape =
        group.children
            .single()
            .withoutCopyGroup(viewport, fontSize)
            .withFoldedOrigin(viewport, fontSize)
    return shape.withTransform(group.withFoldedOrigin(viewport, inheritedFontSize).transform * shape.transform)
}

/**
 * This node, which stands in [viewport], and everything below it without copy groups and with every
 * `transform-origin` in the transform: for the tile of a pattern, which the cascade does not reach.
 */
internal fun SvgNode.withFoldedOrigins(
    viewport: Size?,
    inheritedFontSize: Float? = null,
): SvgNode {
    val placed = withoutCopyGroup(viewport, inheritedFontSize).withFoldedOrigin(viewport, inheritedFontSize)
    val container = placed.asContainerOrNull() ?: return placed
    val inside = viewportInside(container, viewport)
    val fontSize = container.style.fontSize ?: inheritedFontSize
    return container.withChildren(container.children.map { it.withFoldedOrigins(inside, fontSize) }.toPersistentList())
}
