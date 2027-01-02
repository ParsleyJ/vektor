package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.internal.domain.OverlayPlacement
import com.parsleyj.vektor.compose.internal.domain.overlayPlacement
import com.parsleyj.vektor.document.model.NodeId

/**
 * One declared slot, carried to [SlotHost] as the [SlotBox]'s layout id. [key] is its host key;
 * [markerId] is the id of the slot's marker in the spliced tree; [layer] holds the content's
 * recording.
 */
internal data class SlotEntry(
    val key: Any,
    val markerId: NodeId,
    val placement: SlotPlacement,
    val geometry: () -> SlotGeometry?,
    val order: Int,
    val clipping: SlotClipping,
    val layer: GraphicsLayer,
)

/**
 * The box a slot's [content] is laid out in. [SlotHost] measures it at the slot box's
 * on-screen pixel size and places it under the slot's transform, so input, focus and
 * semantics land where the slot paints. The box draws nothing in place: its drawing,
 * [modifier]'s included, is recorded into the entry's layer, which the template draws at
 * the slot's marker.
 *
 * The box shares pointer input with the other [SlotHost] children, so a change its content
 * leaves unconsumed reaches the slot or tap box below.
 *
 * Hit bounds track the visible box: [content] runs under a [SlotViewConfiguration] that
 * reports a zero `minimumTouchTargetSize`, so a small slot does not pick up the framework's
 * 48dp accessibility hit-slop, which would extend its touch area past its visible bounds.
 */
@Composable
internal fun SlotBox(
    entry: SlotEntry,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .sharedSlotInput()
                .layoutId(layoutId = entry)
                .drawWithContent { recordInto(entry = entry) }
                .then(other = modifier),
        propagateMinConstraints = true,
    ) {
        val viewConfiguration = LocalViewConfiguration.current
        val slotViewConfiguration =
            remember(key1 = viewConfiguration) { SlotViewConfiguration(delegate = viewConfiguration) }
        CompositionLocalProvider(value = LocalViewConfiguration provides slotViewConfiguration) {
            content()
        }
    }
}

/**
 * Records this box's drawing into [entry]'s layer, clipped to the box under
 * [SlotClipping.Template]. The clip is part of the recording, not `GraphicsLayer.clip`: on
 * skiko a clipping layer drawn inside another node's draw paints nothing.
 */
private fun ContentDrawScope.recordInto(entry: SlotEntry) {
    entry.layer.record {
        when (entry.clipping) {
            SlotClipping.Template -> clipRect { this@recordInto.drawContent() }
            SlotClipping.None -> this@recordInto.drawContent()
        }
    }
}

/**
 * Translate, scale and rotate a node by [placement], pivoting at its top-left
 * ([TransformOrigin] `(0f, 0f)`) so the node's local origin lands where [overlayPlacement]
 * computed it.
 */
internal fun GraphicsLayerScope.applyPlacement(placement: OverlayPlacement) {
    transformOrigin = TransformOrigin(pivotFractionX = 0f, pivotFractionY = 0f)
    translationX = placement.translationX
    translationY = placement.translationY
    scaleX = placement.scaleX
    scaleY = placement.scaleY
    rotationZ = placement.rotationDegrees
}

/**
 * A [ViewConfiguration] that delegates everything to [delegate] except
 * [minimumTouchTargetSize], which it reports as [DpSize.Zero] so slot
 * content's hit region matches its visible bounds instead of the
 * framework's 48dp accessibility minimum. See [SlotBox].
 */
private class SlotViewConfiguration(
    delegate: ViewConfiguration,
) : ViewConfiguration by delegate {
    override val minimumTouchTargetSize: DpSize get() = DpSize.Zero
}
