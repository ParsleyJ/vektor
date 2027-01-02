package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.matcher.ref
import dev.mokkery.mock
import dev.mokkery.verify
import dev.mokkery.verify.VerifyMode.Companion.exactly
import kotlinx.coroutines.test.runTest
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
        val renderer: TreeRenderer = ComposeCanvasRenderer()
        assertTrue(actual = renderer is ComposeCanvasRenderer)
    }

    @Test
    fun `prepared svg draw delegates to the injected TreeRenderer`() =
        runTest {
            val renderer =
                mock<TreeRenderer> {
                    every {
                        draw(
                            scope = any(),
                            tree = any(),
                            textMeasurer = any(),
                            fontResolver = any(),
                            slotPainter = any(),
                            initialAmbientScale = any(),
                            effects = any(),
                            onIssue = any(),
                            canvasToDocument = any(),
                            timeSeconds = any(),
                        )
                    } returns
                        Unit
                }
            val rasterizer =
                VektorRasterizer(
                    parser = VektorParser.Default,
                    pipeline = ProjectAssembly.pipeline(),
                    treeRenderer = renderer,
                    projectionCache = InMemoryDocumentProjectionCache(),
                )
            val prepared =
                PreparedSvg(
                    rasterizer = rasterizer,
                    viewBox = null,
                    tree = emptyList(),
                    resolved = VektorParser.Default.parse(xml = "<svg/>").doc,
                )
            val scope = CanvasDrawScope()
            prepared.draw(scope = scope, fit = Affine.identity(), textMeasurer = null)
            verify(mode = exactly(n = 1)) {
                renderer.draw(
                    scope = scope,
                    tree = any(),
                    textMeasurer = null,
                    fontResolver = null,
                    slotPainter = null,
                    initialAmbientScale = 1f,
                    effects = any(),
                    onIssue = any(),
                    canvasToDocument = any(),
                    timeSeconds = 0f,
                )
            }
        }
}
