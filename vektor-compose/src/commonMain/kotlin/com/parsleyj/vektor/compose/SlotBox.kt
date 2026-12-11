package com.parsleyj.vektor.compose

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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import kotlin.math.PI
import kotlin.math.roundToInt

/** Degrees in a half turn, used to convert a rotation in radians to degrees. */
private const val HALF_TURN_DEGREES: Float = 180f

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
                .layoutId(entry)
                .drawWithContent { recordInto(entry) }
                .then(modifier),
        propagateMinConstraints = true,
    ) {
        val viewConfiguration = LocalViewConfiguration.current
        val slotViewConfiguration = remember(viewConfiguration) { SlotViewConfiguration(viewConfiguration) }
        CompositionLocalProvider(LocalViewConfiguration provides slotViewConfiguration) {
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
 * The [graphicsLayer] that positions a [LinkOverlayBox]'s node at [placement] (see
 * [applyPlacement]). [clip] clips the node to its box.
 */
internal fun Modifier.placedAt(
    placement: OverlayPlacement,
    clip: Boolean,
): Modifier =
    this.graphicsLayer {
        applyPlacement(placement)
        this.clip = clip
    }

/**
 * Translate, scale and rotate a node by [placement], pivoting at its top-left
 * ([TransformOrigin] `(0f, 0f)`) so the node's local origin lands where [overlayPlacement]
 * computed it.
 */
internal fun GraphicsLayerScope.applyPlacement(placement: OverlayPlacement) {
    transformOrigin = TransformOrigin(0f, 0f)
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

/**
 * The [graphicsLayer] terms that place a [bounds]-sized box under the
 * absolute [ctm].
 *
 * The box's local origin is the node-local [bounds] top-left, so the
 * placement decomposes `ctm · translate(bounds)`: same linear part as
 * [ctm], but its translation is `ctm · boundsTopLeft` — exactly where the
 * box origin lands. Skew is dropped: the discrete graphicsLayer terms
 * carry translation, scale and rotation only.
 */
internal fun overlayPlacement(
    bounds: Rect,
    ctm: Affine,
): OverlayPlacement {
    val placed = ctm * Affine.translate(bounds.x, bounds.y)
    val d = placed.decompose()
    return OverlayPlacement(
        widthPx = bounds.width.roundToInt().coerceAtLeast(0),
        heightPx = bounds.height.roundToInt().coerceAtLeast(0),
        translationX = d.translate.x,
        translationY = d.translate.y,
        scaleX = d.scaleX,
        scaleY = d.scaleY,
        rotationDegrees = d.rotation * HALF_TURN_DEGREES / PI.toFloat(),
    )
}

/** Resolved graphicsLayer terms for one overlay node; see [overlayPlacement]. */
internal data class OverlayPlacement(
    val widthPx: Int,
    val heightPx: Int,
    val translationX: Float,
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float,
)
