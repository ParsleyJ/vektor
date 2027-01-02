package com.parsleyj.vektor.scene.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike

/**
 * The children that make up this node's geometry. In the group of a shape and
 * its markers those are the parts of the shape, which carry the group's own node
 * id; everywhere else, all children.
 */
@InternalVektorApi
public val Container.geometryChildren: List<Renderable>
    get() = children.filter { child -> child.nodeId == nodeId }.ifEmpty { children }

/**
 * The object bounding box of [children] together, in the space of their parent, or `null` when they have no
 * geometry. A line counts, although its own box has no area.
 */
@InternalVektorApi
public fun objectBoundingBoxOf(children: List<Renderable>): Rect? =
    children
        .mapNotNull { child -> child.objectBoundingBox()?.let { box -> child.ctm.apply(r = box) } }
        .reduceOrNull { all, box ->
            val left = minOf(a = all.x, b = box.x)
            val top = minOf(a = all.y, b = box.y)
            Rect(
                x = left,
                y = top,
                width = maxOf(a = all.right, b = box.right) - left,
                height =
                    maxOf(a = all.bottom, b = box.bottom) - top,
            )
        }

/**
 * The object bounding box of this node in its own space: its geometry, without stroke, markers, clip path,
 * mask and filter; `null` when it has no geometry. Bounding-box units measure it.
 */
@InternalVektorApi
public fun Renderable.objectBoundingBox(): Rect? =
    when (this) {
        is Container -> objectBoundingBoxOf(children = geometryChildren)
        is PathLike -> pathTightBounds(data = path)
        is ImageLike -> dst
        is TextLike -> geometryBox
        is SlotMarker -> null
    }
