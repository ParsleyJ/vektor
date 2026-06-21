package com.parsleyj.vektor.compose

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.ImageLike
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Renderable
import com.parsleyj.vektor.core.SlotMarker
import com.parsleyj.vektor.core.TextLike

private val NodeBoundsColor = Color(0xCCE91E63.toInt())
private val SlotRegionStrokeColor = Color(0xFF00BCD4.toInt())
private val SlotRegionFillColor = Color(0x1A00BCD4.toInt())
private val LabelBackingColor = Color(0x66000000.toInt())

/**
 * Opt-in toggle set for the debug/inspector overlay drawn on top of the rendered SVG.
 *
 * Pass a `DebugOverlay` instance to [Vektor]'s `debug` parameter to enable the overlay;
 * `null` (the default) keeps the normal draw paths byte-identical — zero overhead.
 * Flags are independently combinable: set any subset, or use the all-off default
 * `DebugOverlay()` to reserve the parameter slot without drawing anything.
 *
 * **Not intended for production UI.** The overlay is a developer/inspection aid.
 *
 * @property bounds when `true`, draws a stroked axis-aligned bounding box for every
 *   drawable node in the tree (geometry, image, text, container, and slot nodes).
 * @property ids when `true`, draws the node-id label at the top-left of each emitted
 *   bounding rect. For slotted nodes the label is the SVG `id` attribute of the
 *   source element (when present); for all other nodes it is the opaque internal
 *   node id.
 * @property slots when `true`, draws a filled + stroked region box for each
 *   [SlotMarker] in the canvas tree. Slot regions only appear for nodes that were
 *   actually matched by the active [SlotResolver] during tree preparation; if no
 *   resolver is wired (or the resolver matches nothing), no slot regions are emitted.
 *
 * @see computeOverlay
 * @see Vektor
 */
@Immutable
data class DebugOverlay(
    val bounds: Boolean = false,
    val ids: Boolean = false,
    val slots: Boolean = false,
)

/**
 * A single overlay primitive in canvas space, produced by [computeOverlay].
 *
 * @property rect the node's axis-aligned bounding box in canvas (device) coordinates,
 *   already accounting for all ancestor transforms. The rect is a core
 *   [com.parsleyj.vektor.core.Rect] — no Compose types — so [OverlayItem]s are
 *   usable in headless tests without a composition.
 * @property label the id text to render at the rect's top-left corner, or `null` when
 *   [DebugOverlay.ids] is `false` or the node carries no id.
 * @property kind the visual category; drives stroke colour, fill, and line width when
 *   the item is rendered.
 */
data class OverlayItem(
    val rect: Rect,
    val label: String?,
    val kind: OverlayKind,
)

/**
 * Visual category for an [OverlayItem]; controls the colour and fill applied during
 * rendering.
 */
enum class OverlayKind {
    /** The axis-aligned bounding box of a drawable node (geometry, image, text, or container). */
    NodeBounds,

    /** The region occupied by a slot node matched by the active [SlotResolver]. */
    SlotRegion,
}

/**
 * Produces the flat list of [OverlayItem]s that the active [overlay] flags call for,
 * by walking [canvasTree] and accumulating ancestor transforms.
 *
 * Returns an empty list when all [DebugOverlay] flags are `false` (`DebugOverlay()` default).
 * Compose-free (only core [Rect] types); safe to call in headless tests without a composition.
 *
 * @param canvasTree the already-fitted canvas-space renderable tree, as returned by
 *   `PreparedSvg.canvasTree(fit)`. Rects in the result are emitted in the same canvas
 *   coordinate space, with all ancestor CTMs composed in. Passing a viewBox-space
 *   (unfitted) tree produces rects in the wrong coordinate space.
 * @param overlay the set of flags controlling which items are emitted.
 * @return the overlay primitives to render, in tree-walk order (parent before children).
 */
fun computeOverlay(canvasTree: List<Renderable>, overlay: DebugOverlay): List<OverlayItem> {
    val out = ArrayList<OverlayItem>()
    accumulateOverlay(canvasTree, Affine.identity(), overlay, out)
    return out
}

private fun accumulateOverlay(
    tree: List<Renderable>,
    parent: Affine,
    overlay: DebugOverlay,
    out: MutableList<OverlayItem>,
) {
    for (node in tree) {
        val abs = parent * node.ctm
        when (node) {
            is Container -> {
                if (overlay.bounds) {
                    out += OverlayItem(
                        rect = abs.apply(node.localBounds),
                        label = if (overlay.ids) node.nodeId.raw.toString() else null,
                        kind = OverlayKind.NodeBounds,
                    )
                }
                accumulateOverlay(node.children, abs, overlay, out)
            }

            is SlotMarker -> {
                if (overlay.bounds || overlay.slots) {
                    out += OverlayItem(
                        rect = abs.apply(node.localBounds),
                        label = if (overlay.ids) node.node.id ?: node.nodeId.raw.toString() else null,
                        kind = OverlayKind.SlotRegion,
                    )
                }
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            -> {
                if (overlay.bounds) {
                    out += OverlayItem(
                        rect = abs.apply(node.localBounds),
                        label = if (overlay.ids) node.nodeId.raw.toString() else null,
                        kind = OverlayKind.NodeBounds,
                    )
                }
            }
        }
    }
}

/**
 * Renders [items] (as produced by [computeOverlay]) into [scope].
 * Supplies a [textMeasurer] to enable id-label drawing; pass `null` to skip labels.
 */
internal fun drawDebugOverlay(scope: DrawScope, items: List<OverlayItem>, textMeasurer: TextMeasurer?) {
    for (item in items) {
        val topLeft = Offset(item.rect.x, item.rect.y)
        val size = Size(item.rect.width, item.rect.height)
        when (item.kind) {
            OverlayKind.NodeBounds -> {
                scope.drawRect(
                    color = NodeBoundsColor,
                    topLeft = topLeft,
                    size = size,
                    style = Stroke(width = 1f),
                )
                drawOverlayLabel(scope, item, textMeasurer, NodeBoundsColor)
            }

            OverlayKind.SlotRegion -> {
                scope.drawRect(
                    color = SlotRegionFillColor,
                    topLeft = topLeft,
                    size = size,
                )
                scope.drawRect(
                    color = SlotRegionStrokeColor,
                    topLeft = topLeft,
                    size = size,
                    style = Stroke(width = 1.5f),
                )
                drawOverlayLabel(scope, item, textMeasurer, SlotRegionStrokeColor)
            }
        }
    }
}

private fun drawOverlayLabel(
    scope: DrawScope,
    item: OverlayItem,
    textMeasurer: TextMeasurer?,
    color: Color,
) {
    val label = item.label ?: return
    if (textMeasurer == null) return
    val style = TextStyle(color = color, fontSize = 10.sp)
    val measured = textMeasurer.measure(label, style)
    val labelTopLeft = Offset(item.rect.x, item.rect.y)
    scope.drawRect(
        color = LabelBackingColor,
        topLeft = labelTopLeft,
        size = Size(measured.size.width.toFloat(), measured.size.height.toFloat()),
    )
    scope.drawText(
        textLayoutResult = measured,
        topLeft = labelTopLeft,
    )
}
