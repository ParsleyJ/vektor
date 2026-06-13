package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.SvgNode

/**
 * Maps a (post-expansion) source [SvgNode] to the composable that
 * REPLACES it in the rendered document, or `null` to render the node
 * normally onto the canvas.
 *
 * The resolver runs during projection (on the expanded, cascaded tree),
 * so a node it accepts projects to a slot marker — its whole subtree is
 * pruned from the canvas — and [Vektor] overlays the returned composable
 * at the node's place, sized and clipped to its bounds and transformed
 * by its absolute CTM. The composable receives a [SlotInfo] each
 * composition.
 *
 * Matching is by node, not id: the marker carries the post-expansion
 * source node directly, so a `<use>`-cloned slot (fresh node identity,
 * no resolvable id) still resolves.
 */
typealias SlotResolver = (SvgNode) -> (@Composable (SlotInfo) -> Unit)?

/**
 * Placement and identity handed to a slot composable.
 *
 * [bounds] is the node-local AABB the slot is sized and clipped to —
 * exact geometry for shapes/images/containers, the generous core
 * estimate for `<text>`. [ctm] is the ABSOLUTE transform (fit ·
 * ancestors · node-local) mapping that box into canvas pixels. [node]
 * is the matched source node, so the composable can read its attributes.
 *
 * `@Immutable` makes [SlotInfo] a stable, skip-eligible Compose
 * parameter even though the core types it wraps are compiled without the
 * Compose compiler: an unrelated document mutation re-projects to a
 * value-equal `SlotInfo` (structural sharing keeps the slot's node,
 * bounds, and ctm equal), so the slot's `SlotBox` skips — the v1
 * recomposition-skip contract. A mutation to the slot's OWN node changes
 * [node] (and usually [bounds]/[ctm]), so the box recomposes.
 */
@Immutable
data class SlotInfo(
    val bounds: Rect,
    val ctm: Affine,
    val node: SvgNode,
)
