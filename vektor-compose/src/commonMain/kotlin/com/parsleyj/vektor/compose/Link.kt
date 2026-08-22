package com.parsleyj.vektor.compose

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike

// Link activation (issue #237): the Compose activation hook for `<a>`
// hyperlinks. Modeled after the SlotResolver/SlotBox precedent
// (SlotBox.kt) — a projection-time tree walk collects absolute placement
// information the Compose adapter overlays a click region onto — but a link
// does NOT replace its subtree's rendered content the way a slot does: the
// canvas keeps drawing the anchor's children/glyphs, and the activation
// region is layered on top purely for hit-testing.

/**
 * One activatable `<a>` region resolved from the projected tree
 * (issue #237): the hyperlink [href] plus the placement needed to lay a
 * click-catching overlay over it.
 *
 * [bounds] is the node-local AABB the region occupies — exact geometry for
 * a container anchor ([Container.href]), or the enclosing `<text>`
 * element's generous, glyph-less estimate ([TextLike.localBounds]) for an
 * inline anchor ([com.parsleyj.vektor.core.projection.ResolvedTextRun.href]).
 * Text hit-testing is therefore coarser than shape hit-testing today: core
 * cannot measure glyphs (R5), so a `<text>` with only PART of its content
 * wrapped in an inline `<a>` reports the WHOLE element's bounds as the
 * activatable region, not just the linked run's glyphs. Per-run/per-glyph
 * precision is a known follow-up (a render-side re-measurement, mirroring
 * how [TextLike]'s own bounds are documented as re-measurable at draw
 * time), not addressed here.
 *
 * [ctm] is the ABSOLUTE transform (fit · ancestors · node-local) mapping
 * [bounds] into canvas pixels — the same contract as [SlotInfo.ctm].
 *
 * @property href the hyperlink target, after `xlink:href` fallback.
 * @property bounds the node-local AABB the activation region covers.
 * @property ctm the absolute transform placing [bounds] in canvas space.
 */
@Immutable
public data class LinkActivation(
    val href: String,
    val bounds: Rect,
    val ctm: Affine,
)

/**
 * Walk this canvas-space tree and collect every activatable `<a>` region
 * (issue #237): a [Container] whose [Container.href] is non-null
 * contributes one [LinkActivation] at its own bounds; a [TextLike] with
 * at least one [com.parsleyj.vektor.core.projection.ResolvedTextRun.href]
 * contributes one [LinkActivation] per distinct href at the element's
 * [TextLike.localBounds] (see [LinkActivation]'s KDoc for the coarse
 * text-granularity rationale). Unlike [collectSlots], a linked container's
 * children are NOT pruned from the canvas — the walk recurses into every
 * [Container]'s children regardless of whether the container itself
 * carries a link, so nesting one anchor inside another (or inside plain
 * groups) is fully supported.
 */
internal fun List<Renderable>.collectLinks(): List<LinkActivation> {
    val out = ArrayList<LinkActivation>()
    accumulateLinks(this, Affine.identity(), out)
    return out
}

/**
 * True when this canvas-space tree holds any activatable `<a>` region — a
 * [Container] with a non-null [Container.href], or a [TextLike] with at
 * least one linked run. Lets [Vektor] gate the link-overlay path (issue
 * #237) on a cheap boolean without allocating [collectLinks]' full list
 * when a document has no anchors at all, mirroring [anySlot]'s role for
 * the slot overlay.
 */
internal fun List<Renderable>.anyLink(): Boolean =
    any { node ->
        when (node) {
            is Container -> node.href != null || node.children.anyLink()

            is TextLike -> node.runs.any { it.href != null }

            is PathLike,
            is ImageLike,
            is SlotMarker,
            -> false
        }
    }

private fun accumulateLinks(
    tree: List<Renderable>,
    parent: Affine,
    out: MutableList<LinkActivation>,
) {
    for (node in tree) {
        val abs = parent * node.ctm
        when (node) {
            is Container -> {
                node.href?.let { out += LinkActivation(it, node.bounds, abs) }
                accumulateLinks(node.children, abs, out)
            }

            is TextLike -> {
                node.runs.mapNotNull { it.href }.distinct().forEach { href ->
                    out += LinkActivation(href, node.localBounds, abs)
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
}

/**
 * Lay an invisible click-catcher over the canvas at [link]'s region and
 * invoke [onActivate] with it on a tap (issue #237's activation dispatch).
 * Placed via [slotPlacement] — the same `graphicsLayer` decomposition
 * [SlotBox] uses to position a slot — so a rotated/scaled anchor region
 * is hit-tested where it visually sits. Unlike [SlotBox], this draws no
 * content and does not clip: the anchor's own children keep painting on
 * the canvas underneath (an activation region overlays hit-testing only,
 * it never replaces drawn content the way a slot does).
 *
 * The empty [Layout] reports [link]'s bounds (in pixels) as its own size
 * from `layout()` — there is no child to measure, only the sized,
 * positioned, tap-detecting node itself.
 */
@Composable
internal fun LinkOverlayBox(
    link: LinkActivation,
    onActivate: (LinkActivation) -> Unit,
) {
    val placement = remember(link.bounds, link.ctm) { slotPlacement(link.bounds, link.ctm) }
    Layout(
        content = {},
        modifier =
            Modifier
                .placedAt(placement, clip = false)
                .pointerInput(link) {
                    detectTapGestures { onActivate(link) }
                },
    ) { _, _ ->
        layout(placement.widthPx, placement.heightPx) {}
    }
}
