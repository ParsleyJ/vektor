package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.scene.projection.SlotMarker

/**
 * Paints a slot at its place in the paint order. [scope] is already under the marker's full
 * CTM and inside every enclosing clip, mask, opacity, blend and filter.
 */
public fun interface SlotPainter {
    /** Paint [marker]'s slot content into [scope]. */
    public fun paint(
        scope: DrawScope,
        marker: SlotMarker,
    )
}
