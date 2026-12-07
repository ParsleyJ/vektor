package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.projection.Renderable

/**
 * Strategy for emitting a projected [Renderable] tree onto a Compose
 * [DrawScope].
 *
 * The default binding is the Compose-canvas walker
 * ([ComposeCanvasRenderer]); an alternate backend (e.g. Skia-direct)
 * swaps in by rebinding this interface in the render container —
 * callers go through [com.parsleyj.vektor.VektorRasterizer.draw] and never
 * see which implementation is live.
 */
public fun interface TreeRenderer {
    /**
     * Draw every element of [tree] into [scope] using [fontResolver] for named families. [textMeasurer] lays
     * out `TextLike` nodes; when `null`, text draws nothing (the
     * caller is responsible for surfacing the gap as an issue).
     */
    public fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver?,
    )
}
