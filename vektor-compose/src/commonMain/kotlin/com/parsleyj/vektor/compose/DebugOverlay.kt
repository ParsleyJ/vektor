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
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.walk

/** Overlay colours as ARGB, one per kind of highlight drawn by the debug overlay. */
private const val NODE_BOUNDS_ARGB: Int = 0xCCE91E63.toInt()
private const val SLOT_REGION_STROKE_ARGB: Int = 0xFF00BCD4.toInt()
private const val SLOT_REGION_FILL_ARGB: Int = 0x1A00BCD4.toInt()
private const val LABEL_BACKING_ARGB: Int = 0x66000000.toInt()
private const val FLASH_HIGHLIGHT_ARGB: Int = 0xFFFFEB3B.toInt()

/** Font size of overlay labels, in scaled pixels. */
private const val LABEL_FONT_SIZE_SP: Int = 10

/** Default time for a flash highlight to fade out, in milliseconds. */
private const val DEFAULT_FADE_MILLIS: Long = 450L

/** Stroke width of slot-region outlines, in pixels. */
private const val SLOT_REGION_STROKE_WIDTH: Float = 1.5f

/** Nanoseconds in one millisecond, to convert the flash fade from milliseconds to frame time. */
internal const val NANOS_PER_MILLI: Long = 1_000_000L

private val NodeBoundsColor = Color(NODE_BOUNDS_ARGB)
private val SlotRegionStrokeColor = Color(SLOT_REGION_STROKE_ARGB)
private val SlotRegionFillColor = Color(SLOT_REGION_FILL_ARGB)
private val LabelBackingColor = Color(LABEL_BACKING_ARGB)

private val FlashHighlightColor = Color(FLASH_HIGHLIGHT_ARGB)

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
 * @property flash when non-`null`, enables the recomposition-flash highlight: each
 *   node whose projected canvas rect newly appears or changes is briefly filled with
 *   the flash colour and fades out over [FlashConfig.fadeMillis]. Unlike [bounds],
 *   [ids], and [slots] — which are STATIC per-frame flags — flash is TEMPORAL: it
 *   needs frame advancement (a frame clock) to fade, so it is gated and driven
 *   separately from the static overlay. `null` (default) leaves the static-overlay
 *   paths byte-identical. **Gotcha:** on the no-slot (fast) path the change signal
 *   is document re-projection (a new `prepared` identity), so a pure canvas resize
 *   does NOT flash — by design.
 *
 * @see computeOverlay
 * @see Vektor
 */
@Immutable
public data class DebugOverlay(
    val bounds: Boolean = false,
    val ids: Boolean = false,
    val slots: Boolean = false,
    val flash: FlashConfig? = null,
)

/**
 * Configuration for the recomposition-flash highlight (see [DebugOverlay.flash]).
 *
 * When a node's projected canvas rect newly appears or changes between snapshots, it
 * is filled with [color] at full alpha and fades to transparent over [fadeMillis].
 * Each changed node fades from its own start time (per-node decay), so a burst of
 * changes does not reset earlier flashes.
 *
 * @property fadeMillis how long a single flash takes to fade from full alpha to zero,
 *   in milliseconds. Default: 450 ms.
 * @property color the fill colour of the flash highlight. Default: amber
 *   (`0xFFFFEB3B`), distinct from the bounds/slot overlay colours. Drawn as a FILLED
 *   rect at decaying alpha.
 */
@Immutable
public data class FlashConfig(
    val fadeMillis: Long = DEFAULT_FADE_MILLIS,
    val color: Color = FlashHighlightColor,
)

/**
 * A single overlay primitive in canvas space, produced by [computeOverlay].
 *
 * @property rect the node's axis-aligned bounding box in canvas (device) coordinates,
 *   already accounting for all ancestor transforms. The rect is a core
 *   [com.parsleyj.vektor.core.geometry.Rect] — no Compose types — so [OverlayItem]s are
 *   usable in headless tests without a composition.
 * @property label the id text to render at the rect's top-left corner, or `null` when
 *   [DebugOverlay.ids] is `false` or the node carries no id.
 * @property kind the visual category; drives stroke colour, fill, and line width when
 *   the item is rendered.
 */
public data class OverlayItem(
    val rect: Rect,
    val label: String?,
    val kind: OverlayKind,
)

/**
 * Visual category for an [OverlayItem]; controls the colour and fill applied during
 * rendering.
 */
public enum class OverlayKind {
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
public fun computeOverlay(
    canvasTree: List<Renderable>,
    overlay: DebugOverlay,
): List<OverlayItem> {
    val out = ArrayList<OverlayItem>()
    canvasTree.walk(Affine.identity()) { node, abs ->
        when (node) {
            is Container -> {
                if (overlay.bounds) {
                    out +=
                        OverlayItem(
                            rect = abs.apply(node.localBounds),
                            label =
                                if (overlay.ids) {
                                    node.nodeId.raw.toString()
                                } else {
                                    null
                                },
                            kind = OverlayKind.NodeBounds,
                        )
                }
            }

            is SlotMarker -> {
                if (overlay.bounds || overlay.slots) {
                    out +=
                        OverlayItem(
                            rect = abs.apply(node.localBounds),
                            label =
                                if (overlay.ids) {
                                    node.node.id ?: node.nodeId.raw.toString()
                                } else {
                                    null
                                },
                            kind = OverlayKind.SlotRegion,
                        )
                }
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            -> {
                if (overlay.bounds) {
                    out +=
                        OverlayItem(
                            rect = abs.apply(node.localBounds),
                            label =
                                if (overlay.ids) {
                                    node.nodeId.raw.toString()
                                } else {
                                    null
                                },
                            kind = OverlayKind.NodeBounds,
                        )
                }
            }
        }
    }
    return out
}

/**
 * Renders [items] (as produced by [computeOverlay]) into [scope].
 * Supplies a [textMeasurer] to enable id-label drawing; pass `null` to skip labels.
 */
internal fun drawDebugOverlay(
    scope: DrawScope,
    items: List<OverlayItem>,
    textMeasurer: TextMeasurer?,
) {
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
                    style = Stroke(width = SLOT_REGION_STROKE_WIDTH),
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
    if (textMeasurer == null) {
        return
    }
    val style = TextStyle(color = color, fontSize = LABEL_FONT_SIZE_SP.sp)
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

/**
 * Snapshots every node's projected canvas rect, keyed by [NodeId].
 *
 * Pure Compose-free counterpart to [computeOverlay] for the flash seam. Records
 * every [Renderable] node (all five variants, including nested children) with
 * ancestor CTMs accumulated. Diff two snapshots with [flashDiff] to find which
 * nodes changed.
 *
 * @param canvasTree the renderable tree whose rects to snapshot. Both sides of a
 *   [flashDiff] call must use the same coordinate space — either fitted canvas-space
 *   or viewBox-space (for the resize-stable fast path); mixing spaces produces
 *   spurious diffs.
 * @return a map from every node's id to its composed rect in [canvasTree]'s space.
 */
public fun overlaySnapshot(canvasTree: List<Renderable>): Map<NodeId, Rect> {
    val out = mutableMapOf<NodeId, Rect>()
    canvasTree.walk(Affine.identity()) { node, abs -> out[node.nodeId] = abs.apply(node.localBounds) }
    return out
}

/**
 * Returns the set of node ids whose rect newly appeared or changed between two
 * [overlaySnapshot]s.
 *
 * An id flashes if it is NEW (`id !in prev`) or its rect changed
 * (`prev[id] != curr[id]`, exact [Rect] equality). Nodes removed in [curr] are simply
 * absent from the result (they cannot flash).
 *
 * @param prev the previous snapshot.
 * @param curr the current snapshot.
 * @return the ids present in [curr] that are new or whose rect differs from [prev].
 */
public fun flashDiff(
    prev: Map<NodeId, Rect>,
    curr: Map<NodeId, Rect>,
): Set<NodeId> = curr.keys.filter { it !in prev || prev[it] != curr[it] }.toSet()

/**
 * Computes the fade alpha for a flash that started at [start], evaluated at [now],
 * fading linearly over [fadeMillis].
 *
 * Pure and headless-testable (no frame clock). Ramps from `1f` at `now == start`
 * down to `0f` once `now - start >= fadeMillis`, clamped to `[0f, 1f]`.
 *
 * @param start the flash start time, in nanoseconds (the frame-clock timebase).
 * @param now the current time, in nanoseconds (same timebase as [start]).
 * @param fadeMillis the total fade duration, in milliseconds.
 * @return the alpha multiplier in `[0f, 1f]`.
 */
public fun flashAlpha(
    start: Long,
    now: Long,
    fadeMillis: Long,
): Float = (1f - (now - start).toFloat() / (fadeMillis * NANOS_PER_MILLI.toFloat())).coerceIn(0f, 1f)

/** A canvas-space flash highlight with its current fade multiplier. */
internal data class FlashRect(
    val rect: Rect,
    val alpha: Float,
)

/**
 * Draws each flashed node's rect into [scope] as a FILLED highlight at its decaying
 * alpha.
 *
 * @param scope the draw scope of the overlay Canvas.
 * @param flashRects the rects to highlight, each paired with its current fade alpha
 *   (as produced by [flashAlpha]); rects are in canvas (device) space.
 * @param color the flash fill colour; the per-rect alpha is multiplied into it.
 */
internal fun drawFlash(
    scope: DrawScope,
    flashRects: List<FlashRect>,
    color: Color,
) {
    for (flash in flashRects) {
        val rect = flash.rect
        scope.drawRect(
            color = color.copy(alpha = color.alpha * flash.alpha),
            topLeft = Offset(rect.x, rect.y),
            size = Size(rect.width, rect.height),
        )
    }
}
