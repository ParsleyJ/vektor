package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.core.Renderable

/**
 * The public drawing entry point: a thin façade over whatever
 * [TreeRenderer] is bound in the render container (default:
 * [ComposeCanvasRenderer]).
 *
 * Callers (`:vektor-compose`'s `Vektor`, `rasterize`) depend on this
 * object, not on a concrete renderer, so backends can swap behind
 * the container without touching call sites.
 */
object SvgRenderer {

    /** Draw every element of [tree] into [scope]. */
    fun draw(scope: DrawScope, tree: List<Renderable>) {
        RenderKoin.koin.get<TreeRenderer>().draw(scope, tree)
    }
}
