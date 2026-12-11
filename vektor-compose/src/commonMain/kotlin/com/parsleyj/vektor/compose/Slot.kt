package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId

/** Where a slot sits in the template's paint order. Ids are SVG `id` attributes. */
public sealed interface SlotPlacement {
    /**
     * Replaces element [id]. The slot box defaults to the element's bounds, and the element's
     * clip, mask, opacity, blend and filter apply to the slot content. An id that matches no
     * element places nothing.
     */
    public data class Element(
        val id: String,
    ) : SlotPlacement
}

/**
 * A slot box plus rotation and scale. [box] is in user units of the slot's frame; for
 * [SlotPlacement.Element] that is the element's local frame (the frame of its bounds).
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
     * - [key] is the stable host key of the slot.
     * - [order] breaks ties between slots at the same placement: a higher value paints higher;
     *   equal orders keep declaration order.
     * - [geometry] is read only in layout, never in composition, so changing the state it
     *   reads moves the slot without recomposition. For [SlotPlacement.Element], `null` means
     *   the element's own box.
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

/** The one [VektorSlotScope]: each [Slot] emits a [SlotBox] into the enclosing [SlotHost]. */
internal object DefaultVektorSlotScope : VektorSlotScope {
    @Composable
    override fun Slot(
        key: Any,
        placement: SlotPlacement,
        geometry: () -> SlotGeometry?,
        order: Int,
        clipping: SlotClipping,
        modifier: Modifier,
        content: @Composable () -> Unit,
    ) {
        androidx.compose.runtime.key(key) {
            val markerId = remember { NodeId.mint() }
            val layer = rememberGraphicsLayer()
            val entry = SlotEntry(markerId, placement, geometry, order, clipping, layer)
            SlotBox(entry, modifier, content)
        }
    }
}

/** The default `slots` lambda: declares nothing, so [Vektor] keeps its canvas-only path. */
internal val NoSlots: @Composable VektorSlotScope.() -> Unit = {}
