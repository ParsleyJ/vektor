package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.testsupport.withModuleOverride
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
            TreeRenderer { _, tree, _, _ ->
                calls++
                seenTree = tree
            }
        withModuleOverride(RenderKoin.koin, renderModule, module { single<TreeRenderer> { recording } }) {
            // Distinct list instance so assertSame is meaningful
            // (emptyList() is a shared singleton).
            val tree: List<Renderable> = ArrayList()
            SvgRenderer.draw(CanvasDrawScope(), tree)
            assertEquals(1, calls)
            assertSame(tree, seenTree)
        }
    }
}
