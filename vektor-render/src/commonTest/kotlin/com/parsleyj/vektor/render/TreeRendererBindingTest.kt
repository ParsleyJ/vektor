package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.di.RenderKoin
import com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.matcher.ref
import dev.mokkery.mock
import dev.mokkery.verify
import dev.mokkery.verify.VerifyMode.Companion.exactly
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The DI seam of `:vektor-render`: the container must bind a
 * [TreeRenderer] (default: the Compose-canvas walker), and
 * [VektorRasterizer.draw] must delegate to the injected one — that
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
    fun `draw delegates to the injected TreeRenderer`() {
        val renderer =
            mock<TreeRenderer> {
                every { draw(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
                    Unit
            }
        val rasterizer =
            VektorRasterizer(VektorParser.Default, VektorPipeline.Default, renderer, InMemoryDocumentProjectionCache())
        val scope = CanvasDrawScope()
        // Distinct list instance so the ref() identity match is meaningful
        // (emptyList() is a shared singleton).
        val tree: List<Renderable> = ArrayList()
        rasterizer.draw(scope, tree, textMeasurer = null)
        verify(exactly(1)) { renderer.draw(scope, ref(tree), null, null, null, 1f, any(), any(), any(), 0f) }
    }
}
