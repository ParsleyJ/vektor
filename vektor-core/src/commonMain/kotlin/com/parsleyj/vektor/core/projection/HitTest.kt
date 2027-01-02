package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.core.projection.internal.domain.containerAccepts
import com.parsleyj.vektor.core.projection.internal.domain.imageHits
import com.parsleyj.vektor.core.projection.internal.domain.pathHits
import com.parsleyj.vektor.core.projection.internal.domain.slotHits
import com.parsleyj.vektor.core.projection.internal.domain.textHits
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike

/**
 * The [NodeId] of the topmost painted leaf under [point], or `null` when nothing is hit.
 *
 * Same semantics as the first element of [hitTestAll]. [point] is in the space
 * the roots' CTMs are applied in: user space for `prepared.tree`, pixel space
 * for `canvasTree(fit)`.
 */
public fun List<Renderable>.hitTest(point: Point): NodeId? =
    // ponytail: full traversal per query, no early exit; stop at the first hit if pointer moves get hot.
    hitTestAll(point = point).firstOrNull()

/**
 * Every painted leaf under [point], topmost first.
 *
 * Leaves are [PathLike], [ImageLike], [TextLike] and [SlotMarker]; containers are
 * never returned. A leaf's hit is reported under its own [NodeId], so a `<use>`
 * whose expanded geometry carries the `<use>` id resolves to the `<use>`. Each id
 * is reported once, also for a shape that `paint-order` splits around its markers.
 *
 * Rules (mirror `pointer-events: visiblePainted`):
 * - Later siblings are on top. Children are visited in reverse, depth first.
 * - A node whose absolute CTM is not invertible is skipped with its subtree.
 * - A [PathLike] hits by fill (painted, under its fill rule) or by stroke (within
 *   half the stroke width of any segment). Stroke caps, joins and dashes are ignored:
 *   the stroke band is a round-ended distance test, not the exact stroke outline.
 * - A [ClipDefinition] on a node must also admit the point. Text clips use
 *   estimated text boxes. Authored masks and filters are ignored.
 * - A [Container]'s clip gates its whole subtree. Its viewport rectangle does not, because the
 *   painter never clips to it.
 * - Text hits on the estimated box of its letters, which is smaller than [TextLike.localBounds]:
 *   it does not measure glyphs.
 */
public fun List<Renderable>.hitTestAll(point: Point): List<NodeId> {
    val hits = mutableListOf<NodeId>()
    collectHits(parentCtm = Affine.identity(), point = point, hits = hits)
    return hits.distinct()
}

private fun List<Renderable>.collectHits(
    parentCtm: Affine,
    point: Point,
    hits: MutableList<NodeId>,
) {
    for (node in asReversed()) {
        val abs = parentCtm * node.ctm
        val inverse = abs.inverseOrNull() ?: continue
        val local = inverse.apply(p = point)
        when (node) {
            is Container -> {
                if (containerAccepts(node = node, local = local)) {
                    node.children.collectHits(parentCtm = abs, point = point, hits = hits)
                }
            }

            is PathLike -> {
                if (pathHits(node = node, local = local)) {
                    hits.add(element = node.nodeId)
                }
            }

            is ImageLike -> {
                if (imageHits(node = node, local = local)) {
                    hits.add(element = node.nodeId)
                }
            }

            is TextLike -> {
                if (textHits(node = node, local = local)) {
                    hits.add(element = node.nodeId)
                }
            }

            is SlotMarker -> {
                if (slotHits(node = node, local = local)) {
                    hits.add(element = node.nodeId)
                }
            }
        }
    }
}
