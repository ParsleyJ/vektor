package com.parsleyj.vektor.raster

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
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.headless.inkIn
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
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
        val first = platformTextMeasurer().let(block = ::assertNotNull)
        assertNotSame(illegal = first, actual = platformTextMeasurer())
    }

    @Test
    fun `the headless measurer defaults to density 1 and left to right`() {
        val layout = platformTextMeasurer().let(block = ::assertNotNull).measure(text = "x")
        assertEquals(expected = 1f, actual = layout.layoutInput.density.density)
        assertEquals(expected = 1f, actual = layout.layoutInput.density.fontScale)
        assertEquals(expected = LayoutDirection.Ltr, actual = layout.layoutInput.layoutDirection)
    }

    @Test
    fun `prepared svg draw passes the caller's measurer to the renderer`() {
        val recorder = RecordingRenderer()
        val rasterizer = rasterizerWith(renderer = recorder)
        val prepared =
            PreparedSvg(
                viewBox = null,
                tree = emptyList(),
                resolved = textDocument(family = "serif"),
                fitTree = { tree, fit -> rasterizer.pipeline.toCanvas(tree = tree, fit = fit) },
                renderer = recorder,
                toDocument = { fit -> fit },
            )
        val own =
            TextMeasurer(
                defaultFontFamilyResolver = createFontFamilyResolver(),
                defaultDensity = Density(density = 1f),
                defaultLayoutDirection = LayoutDirection.Ltr,
            )

        prepared.draw(scope = CanvasDrawScope(), fit = Affine.identity(), textMeasurer = null)
        prepared.draw(scope = CanvasDrawScope(), fit = Affine.identity(), textMeasurer = own)

        assertEquals(expected = 2, actual = recorder.measurers.size)
        assertNull(actual = recorder.measurers[0])
        assertSame(expected = own, actual = recorder.measurers[1])
    }

    @Test
    fun `each rasterize draws once with the shared measurer and that call's own font resolver`() {
        val recorder = RecordingRenderer()
        val rasterizer = rasterizerWith(renderer = recorder)
        val doc = textDocument(family = "serif")
        val first = RasterFontResolver { _, _, _ -> null }
        val second = RasterFontResolver { _, _, _ -> null }

        runBlocking {
            rasterizer.rasterize(
                document = doc,
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                fontResolver = first,
            )
            rasterizer.rasterize(
                document = doc,
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                fontResolver = second,
            )
            rasterizer.rasterize(document = doc, size = PixelSize(width = SIZE.width, height = SIZE.height))
        }

        assertEquals(expected = 3, actual = recorder.measurers.size)
        recorder.measurers.forEach { assertSame(expected = recorder.measurers.first(), actual = it) }
        assertEquals(expected = 3, actual = recorder.fontResolvers.size)
        assertNotNull(actual = recorder.fontResolvers[0])
        assertNotNull(actual = recorder.fontResolvers[1])
        assertNull(actual = recorder.fontResolvers[2])
    }

    @Test
    fun `rasterize of text with a measurer reports only the font miss, never the headless warning`() {
        val withoutResolver = mutableListOf<SvgIssue>()
        val withResolver = mutableListOf<SvgIssue>()
        val doc = textDocument(family = "Missing, monospace")

        runBlocking {
            VektorRasterizer.rasterize(
                document = doc,
                size =
                    PixelSize(
                        width = SIZE.width,
                        height = SIZE.height,
                    ),
                onIssue = {
                    withoutResolver +=
                        it
                },
            )
            VektorRasterizer.rasterize(
                document = doc,
                size =
                    PixelSize(
                        width = SIZE.width,
                        height = SIZE.height,
                    ),
                fontResolver = {
                    _,
                    _,
                    _,
                    ->
                    null
                },
                onIssue = {
                    withResolver +=
                        it
                },
            )
        }

        assertTrue(actual = withoutResolver.isEmpty(), message = withoutResolver.toString())
        val miss = withResolver.single()
        assertTrue(
            actual = miss.message.startsWith(prefix = "font-family \"Missing, monospace\""),
            message = miss.message,
        )
    }

    @Test
    fun `text draws nothing without a measurer and ink with the default one`() {
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = textDocument(family = "serif"))

        val skipped =
            drawIntoBitmap { scope -> prepared.draw(scope = scope, fit = Affine.identity(), textMeasurer = null) }
        val drawn =
            drawIntoBitmap { scope ->
                drawTree(scope = scope, tree = prepared.canvasTree(fit = Affine.identity()))
            }

        assertEquals(expected = 0, actual = skipped.inkIn(x0 = 0, y0 = 0, x1 = SIZE.width, y1 = SIZE.height))
        assertTrue(
            actual = drawn.inkIn(x0 = 0, y0 = 0, x1 = SIZE.width, y1 = SIZE.height) > 0,
            message = "the default measurer draws the text",
        )
    }
}

private val SIZE: IntSize = IntSize(width = 120, height = 40)

/** Records the text measurer and font resolver of each draw. */
private class RecordingRenderer : TreeRenderer {
    val measurers: MutableList<TextMeasurer?> = mutableListOf()
    val fontResolvers: MutableList<FontLookup?> = mutableListOf()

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
        measurers += textMeasurer
        fontResolvers += fontResolver
    }
}

private fun rasterizerWith(renderer: TreeRenderer): VektorRasterizer =
    VektorRasterizer(
        pipeline = ProjectAssembly.pipeline(),
        treeRenderer = renderer,
        projectionCache = RenderAssembly.inMemoryDocumentProjectionCache(),
        textHolder = textMeasureCache(),
    )

private fun textDocument(family: String): SvgDocument =
    runBlocking {
        VektorParser
            .parse(
                xml = """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="40" viewBox="0 0 120 40">
                <text x="4" y="30" font-size="28" font-family="$family">Wg</text></svg>""",
            ).doc
    }

/** Draws [block] onto a white [SIZE] bitmap at density 1 and returns its pixels. */
private fun drawIntoBitmap(block: (DrawScope) -> Unit): PixelMap {
    val bitmap = ImageBitmap(width = SIZE.width, height = SIZE.height, config = ImageBitmapConfig.Argb8888)
    val canvas = Canvas(image = bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = SIZE.width.toFloat(),
        bottom = SIZE.height.toFloat(),
        paint =
            Paint().apply {
                color =
                    Color.White
            },
    )
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(width = SIZE.width.toFloat(), height = SIZE.height.toFloat()),
    ) {
        block(this)
    }
    return bitmap.toPixelMap()
}
