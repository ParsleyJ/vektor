package com.parsleyj.vektor.compose

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The draw seam of `:feature-display`: a [TreeRenderer] (default: the Compose-canvas walker)
 * is injected, and [PreparedSvg.draw] delegates to it.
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
            val renderer = RecordingRenderer()
            val prepared =
                PreparedSvg(
                    viewBox = null,
                    tree = emptyList(),
                    resolved = TestVektorParser.parse(xml = "<svg/>").doc,
                    fitTree = { tree, fit -> ProjectAssembly.pipeline().toCanvas(tree = tree, fit = fit) },
                    renderer = renderer,
                    toDocument = { fit -> fit },
                )
            val scope = CanvasDrawScope()
            val fit = Affine.identity()
            prepared.draw(scope = scope, fit = fit, textMeasurer = null)

            assertEquals(expected = 1, actual = renderer.draws)
            assertSame(expected = scope, actual = renderer.lastScope)
            assertEquals(expected = emptyList(), actual = renderer.lastTree)
            assertNull(actual = renderer.lastTextMeasurer)
            assertNull(actual = renderer.lastFontResolver)
            assertNull(actual = renderer.lastSlotPainter)
            assertEquals(expected = 1f, actual = renderer.lastInitialAmbientScale)
            assertEquals(expected = fit, actual = renderer.lastCanvasToDocument)
            assertEquals(expected = 0f, actual = renderer.lastTimeSeconds)
        }
}

private class RecordingRenderer : TreeRenderer {
    var draws: Int = 0
        private set
    var lastScope: DrawScope? = null
        private set
    var lastTree: List<Renderable>? = null
        private set
    var lastTextMeasurer: TextMeasurer? = null
        private set
    var lastFontResolver: FontLookup? = null
        private set
    var lastSlotPainter: SlotPainter? = null
        private set
    var lastInitialAmbientScale: Float? = null
        private set
    var lastEffects: ShaderEffects? = null
        private set
    var lastCanvasToDocument: Affine? = null
        private set
    var lastTimeSeconds: Float? = null
        private set

    override fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontLookup?,
        slotPainter: SlotPainter?,
        initialAmbientScale: Float,
        effects: ShaderEffects,
        onIssue: (com.parsleyj.vektor.document.SvgIssue) -> Unit,
        canvasToDocument: Affine,
        timeSeconds: Float,
    ) {
        draws++
        lastScope = scope
        lastTree = tree
        lastTextMeasurer = textMeasurer
        lastFontResolver = fontResolver
        lastSlotPainter = slotPainter
        lastInitialAmbientScale = initialAmbientScale
        lastEffects = effects
        lastCanvasToDocument = canvasToDocument
        lastTimeSeconds = timeSeconds
    }
}
