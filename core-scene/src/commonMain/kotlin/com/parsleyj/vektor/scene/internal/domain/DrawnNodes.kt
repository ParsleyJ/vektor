package com.parsleyj.vektor.scene.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.forEachNode

/**
 * Calls [action] for every node that drawing this list paints: the tree itself,
 * the content of its masks, and the tiles of its pattern paints.
 */
@InternalVektorApi
public fun List<Renderable>.forEachDrawnNode(action: (Renderable) -> Unit) {
    forEachNode(descendMaskContent = true) { node ->
        action(node)
        when (node) {
            is PathLike -> {
                node.fill.forEachTileNode(action = action)
                node.stroke?.paint?.forEachTileNode(action = action)
            }

            is Container -> {
                node.viewportFill?.forEachTileNode(action = action)
            }

            is TextLike -> {
                node.runs
                    .flatMap { it.style.paints() }
                    .distinct()
                    .forEach { it.forEachTileNode(action = action) }
            }

            is ImageLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
}

/** What paints a run of text and the lines along it. */
@InternalVektorApi
public fun ResolvedTextStyle.paints(): List<ResolvedPaint> =
    listOfNotNull(fill, stroke?.paint) + textDecoration.paints.flatMap { listOfNotNull(it.fill, it.stroke?.paint) }

private fun ResolvedPaint.forEachTileNode(action: (Renderable) -> Unit) {
    when (this) {
        is ResolvedPaint.Pattern -> {
            tile.forEachDrawnNode(action = action)
        }

        ResolvedPaint.None,
        is ResolvedPaint.Solid,
        is ResolvedPaint.Linear,
        is ResolvedPaint.Radial,
        -> {
            Unit
        }
    }
}
