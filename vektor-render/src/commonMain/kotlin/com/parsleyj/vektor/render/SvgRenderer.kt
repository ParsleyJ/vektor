package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.projection.Renderable

/**
 * The public drawing entry point: a thin façade over whatever
 * [TreeRenderer] is bound in the render container (default:
 * [ComposeCanvasRenderer]).
 *
 * Callers (`:vektor-compose`'s `Vektor`, `rasterize`) depend on this
 * object, not on a concrete renderer, so backends can swap behind
 * the container without touching call sites.
 */
public object SvgRenderer {
    /**
     * Draw every element of [tree] into [scope].
     *
     * [textMeasurer] lays out `TextLike` nodes; the default is the
     * platform's headless measurer (`null` on Android, where the
     * composable path supplies `rememberTextMeasurer()` instead).
     * With a `null` measurer text nodes draw nothing.
     * [fontResolver] supplies fonts by family name during layout.
     */
    public fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer? = platformTextMeasurer(),
        fontResolver: FontResolver? = null,
    ) {
        RenderKoin.koin.get<TreeRenderer>().draw(scope, tree, textMeasurer, fontResolver)
    }
}
