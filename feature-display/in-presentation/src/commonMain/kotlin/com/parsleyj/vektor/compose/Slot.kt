package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.parsleyj.vektor.document.geometry.Rect

/**
 * Where a slot sits in the template's paint order. Ids are SVG `id` attributes. What a `<use>`
 * draws again has no slot: the slot is at the original only.
 *
 * A slot is part of the group it is painted in. The transform, clip, mask, filter, opacity and
 * blend of that group and of its ancestors apply to it, and those of the elements beside it don't.
 *
 * A placement that can't be painted places nothing and reports a Warning, once for each problem
 * while the slot stays declared:
 * - the id matches no element, or an element that is not painted, such as one in `<defs>` or
 *   with `display="none"`;
 * - the element is inside an element another slot replaces, or a [TopOfGroup] names a group
 *   another slot replaces; the Warning names that slot;
 * - the slot's frame is under a transform without an inverse, such as `scale(0)`; the Warning
 *   names the element that has it. When the transform gets an inverse again, the slot comes back.
 *
 * The content of a slot that places nothing stays composed, so it keeps its state.
 */
public sealed interface SlotPlacement {
    /**
     * Replaces element [id]. The slot box defaults to the element's bounds, and the element's
     * clip, mask, opacity, blend and filter apply to the slot content. A `<tspan>` is a piece of
     * its `<text>`, not an element a slot can stand on; the Warning says so.
     */
    public data class Element(
        val id: String,
    ) : SlotPlacement

    /** Painted just below element [id], in [id]'s parent frame. */
    public data class Below(
        val id: String,
    ) : SlotPlacement

    /** Painted just above element [id], in [id]'s parent frame. */
    public data class Above(
        val id: String,
    ) : SlotPlacement

    /**
     * Painted right after everything element [id] paints, in the innermost group that can hold
     * the slot:
     * - A group (`<g>`, `<a>`, `<svg>`) holds the slot itself, above every child and in its child
     *   frame, so the group's own transform and effects apply to the slot.
     * - A single element (a shape with its markers, an `<image>`, a `<text>`) holds no slot, so
     *   its parent does: this is the same place as [Above]. The element's own transform, clip,
     *   mask, filter and opacity don't apply to the slot, whether it has them or not.
     *
     * A `<use>` counts as what it draws: a group, or a single element. The slot lies in the frame of
     * the `<use>` itself then, moved by its `x` and `y`: the `viewBox` of the `<symbol>` or
     * `<svg>` it shows doesn't scale the slot, while the viewport of a `<symbol>` cuts it.
     */
    public data class TopOfGroup(
        val id: String,
    ) : SlotPlacement

    /** Painted above the whole document, in root user space (template coordinates). */
    public data object Top : SlotPlacement
}

/**
 * A slot box plus rotation and scale. [box] is in user units of the slot's frame; for
 * [SlotPlacement.Element] that is the element's local frame (the frame of its bounds), for
 * [SlotPlacement.Below] and [SlotPlacement.Above] the anchor's parent frame, for
 * [SlotPlacement.TopOfGroup] the group's child frame, or the parent frame of a single element,
 * and for [SlotPlacement.Top] root user space.
 *
 * The slot content is measured at the box's on-screen pixel size. Rotation and scale apply
 * about the box centre as a visual transform, like `graphicsLayer`: they do not change the
 * content's layout constraints.
 *
 * @property box The slot box, in user units of the slot's frame.
 * @property rotationDegrees Clockwise rotation about the box centre, in degrees.
 * @property scaleX Horizontal scale about the box centre; visual only.
 * @property scaleY Vertical scale about the box centre; visual only.
 */
@Immutable
public data class SlotGeometry(
    val box: Rect,
    val rotationDegrees: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
)

/** How the template clips a slot's content. */
public enum class SlotClipping {
    /**
     * Clipped as print would clip a raster image there: by the element's and its ancestors'
     * clip paths and masks, plus a rectangular clip to the slot box.
     */
    Template,

    /**
     * No box clip, and the clip paths of the element and its ancestors are lifted off the
     * slot. Masks, opacity, blend and filters still apply.
     */
    None,
}

/** Receiver of [Vektor]'s `slots` lambda. Sealed: implemented only by vektor. */
public sealed interface VektorSlotScope {
    /**
     * Declares one slot. Emit it conditionally to add or remove it.
     *
     * The content is laid out at the slot box's on-screen pixel size and recorded, not drawn
     * in place: the template draws the recording at the slot's position in its paint order,
     * so template elements painted later cover it and enclosing clips, masks, opacity and
     * blend apply to it like to a raster image there.
     *
     * - [key] is the stable host key of the slot: its content state survives a change of
     *   [order], [placement] or [geometry]. To keep state across a reorder of the
     *   declarations themselves, declare slots in a loop under Compose's own `key(key)`, as for
     *   any list.
     * - [order] breaks ties between slots at the same place: a higher value paints higher;
     *   equal orders keep declaration order. On a single element, [SlotPlacement.Above] and
     *   [SlotPlacement.TopOfGroup] are the same place.
     * - [geometry] is read only in layout, never in composition, so changing the state it
     *   reads moves the slot without recomposition. For [SlotPlacement.Element], `null` means
     *   the element's own box; for every other placement, `null` hides the slot and reports a
     *   Warning.
     * - [modifier] applies to the box the content is laid out in; what it draws is recorded
     *   with the content.
     */
    @Composable
    public fun Slot(
        key: Any,
        placement: SlotPlacement,
        geometry: () -> SlotGeometry? = { null },
        order: Int = 0,
        clipping: SlotClipping = SlotClipping.Template,
        modifier: Modifier = Modifier,
        content: @Composable () -> Unit,
    )
}
