package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import com.parsleyj.vektor.core.Renderable
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The DI seam of `:vektor-render`: the container must bind a
 * [TreeRenderer] (default: the Compose-canvas walker), and the public
 * [SvgRenderer] façade must delegate to whatever is bound — that
 * substitution point is what lets a future Skia-direct backend swap
 * in without touching `:vektor-compose` or `rasterize`.
 */
class TreeRendererBindingTest {
    @Test
    fun `container binds the Compose-canvas walker as the default TreeRenderer`() {
        val renderer = RenderKoin.koin.get<TreeRenderer>()
        assertTrue(renderer is ComposeCanvasRenderer)
    }

    @Test
    fun `SvgRenderer facade delegates to the bound TreeRenderer`() {
        var calls = 0
        var seenTree: List<Renderable>? = null
        val recording =
            TreeRenderer { _, tree, _ ->
                calls++
                seenTree = tree
            }
        withRenderOverride(module { single<TreeRenderer> { recording } }) {
            // Distinct list instance so assertSame is meaningful
            // (emptyList() is a shared singleton).
            val tree: List<Renderable> = ArrayList()
            SvgRenderer.draw(CanvasDrawScope(), tree)
            assertEquals(1, calls)
            assertSame(tree, seenTree)
        }
    }

    /**
     * Load [override] into the isolated render container for the
     * duration of [block], then restore the default bindings by
     * re-loading [renderModule] (unload drops shared definition keys
     * entirely; see ADR 0001).
     */
    private fun withRenderOverride(
        override: Module,
        block: () -> Unit,
    ) {
        RenderKoin.koin.loadModules(listOf(override))
        try {
            block()
        } finally {
            RenderKoin.koin.unloadModules(listOf(override))
            RenderKoin.koin.loadModules(listOf(renderModule))
        }
    }
}
