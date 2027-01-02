package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import kotlinx.coroutines.runBlocking
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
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
    fun `prepared svg draw delegates to the injected TreeRenderer`() {
        val renderer =
            mock<TreeRenderer> {
                every { draw(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
                    Unit
            }
        val rasterizer =
            VektorRasterizer(VektorParser.Default, VektorPipeline.Default, renderer, InMemoryDocumentProjectionCache())
        val prepared = PreparedSvg(rasterizer, null, emptyList(), runBlocking { VektorParser.Default.parse("<svg/>").doc })
        val scope = CanvasDrawScope()
        prepared.draw(scope, Affine.identity(), textMeasurer = null)
        verify(exactly(1)) {
            renderer.draw(scope, any(), null, null, null, 1f, any(), any(), any(), 0f)
        }
    }
}
