package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.headless.inkIn
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Characterization of text-measurer provision on the Skiko JVM target: the
 * shared headless measurer and its defaults, the three distinct inputs of
 * [VektorRasterizer.draw] (default, explicit `null`, explicit measurer), the
 * measurer and font resolver `rasterize` hands to the renderer, the issues a
 * text document reports here, and the skip of text without a measurer.
 */
class TextMeasurementCharacterizationTest {
    @Test
    fun `platform measurers are not process shared`() {
        val first = platformTextMeasurer().let(::assertNotNull)
        assertNotSame(first, platformTextMeasurer())
    }

    @Test
    fun `the headless measurer defaults to density 1 and left to right`() {
        val layout = platformTextMeasurer().let(::assertNotNull).measure("x")
        assertEquals(1f, layout.layoutInput.density.density)
        assertEquals(1f, layout.layoutInput.density.fontScale)
        assertEquals(LayoutDirection.Ltr, layout.layoutInput.layoutDirection)
    }

    @Test
    fun `draw passes the shared measurer by default, null when null, and a caller's own measurer`() {
        val recorder = RecordingRenderer()
        val rasterizer = rasterizerWith(recorder)
        val own = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
        val tree: List<Renderable> = ArrayList()

        rasterizer.draw(CanvasDrawScope(), tree)
        rasterizer.draw(CanvasDrawScope(), tree, textMeasurer = null)
        rasterizer.draw(CanvasDrawScope(), tree, textMeasurer = own)

        assertEquals(3, recorder.measurers.size)
        assertNotNull(recorder.measurers[0])
        assertNull(recorder.measurers[1])
        assertSame(own, recorder.measurers[2])
    }

    @Test
    fun `two rasterizers do not share the default measurer`() {
        val first = RecordingRenderer()
        val second = RecordingRenderer()

        rasterizerWith(first).draw(CanvasDrawScope(), emptyList())
        rasterizerWith(second).draw(CanvasDrawScope(), emptyList())

        assertNotSame(first.measurers.single(), second.measurers.single())
    }

    @Test
    fun `each rasterize draws once with the shared measurer and that call's own font resolver`() {
        val recorder = RecordingRenderer()
        val rasterizer = rasterizerWith(recorder)
        val doc = textDocument("serif")
        val first = FontResolver { _, _, _ -> null }
        val second = FontResolver { _, _, _ -> null }

        runBlocking {
            rasterizer.rasterize(doc, SIZE, fontResolver = first)
            rasterizer.rasterize(doc, SIZE, fontResolver = second)
            rasterizer.rasterize(doc, SIZE)
        }

        assertEquals(3, recorder.measurers.size)
        recorder.measurers.forEach { assertSame(recorder.measurers.first(), it) }
        assertEquals(3, recorder.fontResolvers.size)
        assertSame(first, recorder.fontResolvers[0])
        assertSame(second, recorder.fontResolvers[1])
        assertNull(recorder.fontResolvers[2])
    }

    @Test
    fun `rasterize of text with a measurer reports only the font miss, never the headless warning`() {
        val withoutResolver = mutableListOf<SvgIssue>()
        val withResolver = mutableListOf<SvgIssue>()
        val doc = textDocument("Missing, monospace")

        runBlocking {
            VektorRasterizer.rasterize(doc, SIZE, onIssue = { withoutResolver += it })
            VektorRasterizer.rasterize(doc, SIZE, fontResolver = { _, _, _ -> null }, onIssue = { withResolver += it })
        }

        assertTrue(withoutResolver.isEmpty(), withoutResolver.toString())
        val miss = withResolver.single()
        assertTrue(miss.message.startsWith("font-family \"Missing, monospace\""), miss.message)
    }

    @Test
    fun `text draws nothing without a measurer and ink with the default one`() {
        val prepared = VektorRasterizer.prepareSvgUnloaded(textDocument("serif"))

        val skipped = drawIntoBitmap { scope -> prepared.draw(scope, Affine.identity(), textMeasurer = null) }
        val drawn = drawIntoBitmap { scope -> VektorRasterizer.draw(scope, prepared.canvasTree(Affine.identity())) }

        assertEquals(0, skipped.inkIn(0, 0, SIZE.width, SIZE.height))
        assertTrue(drawn.inkIn(0, 0, SIZE.width, SIZE.height) > 0, "the default measurer draws the text")
    }
}

private val SIZE: IntSize = IntSize(120, 40)

/** Records the text measurer and font resolver of each draw. */
private class RecordingRenderer : TreeRenderer {
    val measurers: MutableList<TextMeasurer?> = mutableListOf()
    val fontResolvers: MutableList<FontResolver?> = mutableListOf()

    override fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver?,
        slotPainter: SlotPainter?,
        initialAmbientScale: Float,
        effects: ShaderEffects,
        onIssue: (com.parsleyj.vektor.core.SvgIssue) -> Unit,
        canvasToDocument: Affine,
        timeSeconds: Float,
    ) {
        measurers += textMeasurer
        fontResolvers += fontResolver
    }
}

private fun rasterizerWith(renderer: TreeRenderer): VektorRasterizer =
    VektorRasterizer(
        VektorParser.Default,
        VektorPipeline.Default,
        renderer,
        InMemoryDocumentProjectionCache(),
        textHolder = textMeasureCache(),
    )

private fun textDocument(family: String): SvgDocument =
    runBlocking {
        VektorParser
            .parse(
                """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="40" viewBox="0 0 120 40">
                <text x="4" y="30" font-size="28" font-family="$family">Wg</text></svg>""",
            ).doc
    }

/** Draws [block] onto a white [SIZE] bitmap at density 1 and returns its pixels. */
private fun drawIntoBitmap(block: (DrawScope) -> Unit): PixelMap {
    val bitmap = ImageBitmap(SIZE.width, SIZE.height, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, SIZE.width.toFloat(), SIZE.height.toFloat(), Paint().apply { color = Color.White })
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(SIZE.width.toFloat(), SIZE.height.toFloat())) {
        block(this)
    }
    return bitmap.toPixelMap()
}
