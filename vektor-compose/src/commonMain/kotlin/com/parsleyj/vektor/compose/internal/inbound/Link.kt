package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.runtime.Composable
import com.parsleyj.vektor.compose.LinkActivation
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.internal.domain.overlayPlacement
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.anyNode
import com.parsleyj.vektor.scene.projection.walk

// Link activation: the Compose activation hook for `<a>`
// hyperlinks. A tree walk collects absolute placement information the
// Compose adapter overlays a click region onto. A link does NOT replace its
// subtree's rendered content: the canvas keeps drawing the anchor's
// children/glyphs, and the activation region is layered on top purely for
// hit-testing.

/**
 * Walk this canvas-space tree and collect every activatable `<a>` region
 * A [Container] whose [Container.href] is non-null
 * contributes one [LinkActivation] at its own bounds; a [TextLike] with
 * at least one [com.parsleyj.vektor.scene.projection.ResolvedTextRun.href]
 * contributes one [LinkActivation] per distinct href at the element's
 * [TextLike.localBounds] (see [LinkActivation]'s KDoc for the coarse
 * text-granularity rationale). A linked container's
 * children are NOT pruned from the canvas — the walk recurses into every
 * [Container]'s children regardless of whether the container itself
 * carries a link, so nesting one anchor inside another (or inside plain
 * groups) is fully supported.
 */
internal fun List<Renderable>.collectLinks(): List<LinkActivation> =
    collectLinkTargets().map { link ->
        link.activation
    }

/** One `<a>` region of [collectLinks] with the node it belongs to: the anchor container or the `<text>`. */
internal data class LinkTarget(
    val nodeId: NodeId,
    val activation: LinkActivation,
) {
    /** The region a [LinkOverlayBox] catches taps on. */
    val region: TapRegion
        get() = TapRegion(nodeId = nodeId, bounds = activation.bounds, ctm = activation.ctm)
}

/** [collectLinks] with each region's node. */
internal fun List<Renderable>.collectLinkTargets(): List<LinkTarget> {
    val out = ArrayList<LinkTarget>()
    walk(parentCtm = Affine.identity()) { node, abs ->
        when (node) {
            is Container -> {
                node.href?.let {
                    out +=
                        LinkTarget(
                            nodeId = node.nodeId,
                            activation = LinkActivation(href = it, bounds = node.bounds, ctm = abs),
                        )
                }
            }

            is TextLike -> {
                node.runs.mapNotNull { it.href }.distinct().forEach { href ->
                    out +=
                        LinkTarget(
                            nodeId = node.nodeId,
                            activation = LinkActivation(href = href, bounds = node.localBounds, ctm = abs),
                        )
                }
            }

            is PathLike,
            is ImageLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return out
}

/**
 * True when this canvas-space tree holds any activatable `<a>` region — a
 * [Container] with a non-null [Container.href], or a [TextLike] with at
 * least one linked run. Lets [Vektor] gate the link-overlay path on a cheap
 * boolean without allocating [collectLinks]' full list when a document has no anchors at all.
 */
internal fun List<Renderable>.anyLink(): Boolean =
    anyNode { node ->
        when (node) {
            is Container -> node.href != null

            is TextLike -> node.runs.any { it.href != null }

            is PathLike,
            is ImageLike,
            is SlotMarker,
            -> false
        }
    }

/**
 * Lay an invisible click-catcher over the canvas at [link]'s region and
 * invoke [onActivate] with its activation on a tap on the anchor's painted
 * content. It is a [TemplateTapBox]: placed via [overlayPlacement] under
 * [viewState]'s view transform, stacked at the anchor's paint order among
 * the slots, and consuming only a down that hits the anchor's painted
 * subtree. It draws no content: the anchor's own children keep painting on
 * the canvas underneath.
 */
@Composable
internal fun LinkOverlayBox(
    link: LinkTarget,
    viewState: VektorViewState,
    onActivate: (LinkActivation) -> Unit,
) {
    TemplateTapBox(region = link.region, viewState = viewState) { onActivate(link.activation) }
}
