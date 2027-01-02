package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import com.parsleyj.vektor.compose.internal.domain.overlayPlacement
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.feature.display.domain.hitTestAll
import com.parsleyj.vektor.scene.projection.walk

/** A template node that catches taps: [nodeId] at its local [bounds], under the canvas-space [ctm]. */
@InternalVektorApi
public data class TapRegion(
    val nodeId: NodeId,
    val bounds: Rect,
    val ctm: Affine,
)

/** The layout id of a tap box in [SlotHost]: the node whose paint order sets its z-index. */
@InternalVektorApi
public data class TapEntry(
    val nodeId: NodeId,
)

/** A resolved input target: the listed [id] and the [region] of its element. */
@InternalVektorApi
public data class InputTarget(
    val id: String,
    val region: TapRegion,
)

/**
 * The input targets of [ids] in this canvas tree: each id names an element of [document] and
 * takes the first node of that element in paint order. Ids naming no painted element are
 * skipped.
 */
@InternalVektorApi
public fun List<Renderable>.collectInputTargets(
    document: SvgDocument,
    ids: Set<String>,
): List<InputTarget> {
    val wanted = HashMap<NodeId, String>()
    for (id in ids) {
        document.getElementById(svgId = id)?.let { node -> wanted[node.nodeId] = id }
    }
    val found = LinkedHashMap<NodeId, InputTarget>()
    walk(parentCtm = Affine.identity()) { node, abs ->
        val id = wanted[node.nodeId]
        if (id != null && node.nodeId !in found) {
            found[node.nodeId] =
                InputTarget(id = id, region = TapRegion(nodeId = node.nodeId, bounds = node.localBounds, ctm = abs))
        }
    }
    return found.values.toList()
}

/**
 * Lays an invisible tap box over [region] and calls [onTap] with the canvas point of each tap on
 * its node's painted shape.
 *
 * The box is placed like [LinkOverlayBox], under [viewState]'s view transform read in the layer
 * block, and shares pointer input with the other [SlotHost] children. On a down inside the box
 * it hit-tests the published spliced tree: a down on the node or a descendant is consumed, which
 * blocks the boxes below, and its up (if not cancelled) taps; a down elsewhere in the box is left
 * for the boxes below.
 */
@Composable
@InternalVektorApi
public fun TemplateTapBox(
    region: TapRegion,
    viewState: VektorViewState,
    onTap: (Point) -> Unit,
) {
    val placement = remember(key1 = region) { overlayPlacement(bounds = region.bounds, ctm = region.ctm) }
    val currentOnTap = rememberUpdatedState(newValue = onTap)
    Layout(
        content = {},
        modifier =
            Modifier
                .layoutId(layoutId = TapEntry(nodeId = region.nodeId))
                .graphicsLayer {
                    applyPlacement(
                        placement =
                            overlayPlacement(
                                bounds = region.bounds,
                                ctm =
                                    viewState.viewTransform * region.ctm,
                            ),
                    )
                }.sharedSlotInput()
                .pointerInput(key1 = region) {
                    awaitTemplateTaps(region = region, slotHost = viewState.slotHost, onTap = currentOnTap)
                },
    ) { _, _ ->
        layout(width = placement.widthPx, height = placement.heightPx) {}
    }
}

/** Reports each tap on [region]'s painted node through [onTap]; see [TemplateTapBox]. */
private suspend fun PointerInputScope.awaitTemplateTaps(
    region: TapRegion,
    slotHost: SlotHostState,
    onTap: State<(Point) -> Unit>,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        val point = region.canvasPoint(local = down.position)
        val tree =
            slotHost.published
                ?.spliced
                ?.tree
                .orEmpty()
        if (tree.hitsSubtree(id = region.nodeId, point = point)) {
            down.consume()
            val up = waitForUpOrCancellation()
            if (up != null) {
                up.consume()
                onTap.value(point)
            }
        }
    }
}

/** The canvas point under [local], a position in the tap box's pixels. */
private fun TapRegion.canvasPoint(local: Offset): Point =
    ctm.apply(
        p =
            Point(
                x = bounds.x + local.x,
                y =
                    bounds.y + local.y,
            ),
    )

/** Whether a painted leaf under [point] is the node [id] or one of its descendants. */
private fun List<Renderable>.hitsSubtree(
    id: NodeId,
    point: Point,
): Boolean {
    val subtree = HashSet<NodeId>()
    findNode(id = id)?.let { node ->
        listOf(element = node).walk(parentCtm = Affine.identity()) { visited, _ ->
            subtree +=
                visited.nodeId
        }
    }
    return subtree.isNotEmpty() && hitTestAll(point = point).any { hit -> hit in subtree }
}

/** The first node with [id], depth first in paint order. */
private fun List<Renderable>.findNode(id: NodeId): Renderable? {
    for (node in this) {
        if (node.nodeId == id) {
            return node
        }
        val found =
            when (node) {
                is Container -> node.children.findNode(id = id)

                is PathLike,
                is ImageLike,
                is TextLike,
                is SlotMarker,
                -> null
            }
        if (found != null) {
            return found
        }
    }
    return null
}
